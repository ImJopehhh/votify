package net.mappleproject.votify.service;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.bridge.BridgeCodec;
import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.bridge.BridgeMessageType;
import net.mappleproject.votify.bridge.HmacSigner;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;
import net.mappleproject.votify.votifier.VoteInputValidator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Central platform-neutral vote processor handling validation, atomic milestone locking,
 * lucky rolls, proxy-to-backend bridge dispatching, and anti-double-dip Vote Party celebrations.
 */
public class VoteProcessingService {

    private final VotifyCore core;
    private final ConcurrentHashMap<UUID, Object> playerLocks = new ConcurrentHashMap<>();
    private final AtomicInteger votesSinceLastMetrics = new AtomicInteger(0);

    public VoteProcessingService(VotifyCore core) {
        this.core = core;
    }

    public void handleIncomingVote(String username, String serviceName, String address) {
        if (!VoteInputValidator.isValidUsername(username)) {
            core.getPlatform().getLogger().warning("[Security] Rejected incoming vote with invalid username from "
                    + VoteInputValidator.sanitizeAddress(address) + ".");
            return;
        }
        String safeService = (serviceName == null || serviceName.isBlank()) ? "default" : serviceName.trim();
        if (!VoteInputValidator.isValidServiceName(safeService)) {
            core.getPlatform().getLogger().warning("[Security] Rejected incoming vote with invalid service name from "
                    + VoteInputValidator.sanitizeAddress(address) + ".");
            return;
        }

        if (core.getConfig().getBoolean("debug", false)) {
            core.getPlatform().getLogger().info("Received a vote for " + username + " from " + safeService
                    + " (" + VoteInputValidator.sanitizeAddress(address) + ")");
        }

        core.getPlatform().getScheduler().runAsync(() -> {
            VotifyPlatform.PlayerIdentity identity = core.getPlatform().resolveKnownPlayer(username);
            if (identity == null || identity.uuid() == null) {
                core.getPlatform().getLogger().warning("Ignored vote from " + username + " (Player has never joined the server).");
                return;
            }
            processVote(identity.uuid(), identity.name(), safeService, identity.online());
        });
    }

    public void processVote(UUID playerUuid, String resolvedName, String serviceName, boolean onlineHint) {
        if (playerUuid == null || !VoteInputValidator.isValidUsername(resolvedName)) {
            core.getPlatform().getLogger().warning("[Security] Aborted vote processing: invalid resolved player identity.");
            return;
        }
        String safeService = (serviceName != null && VoteInputValidator.isValidServiceName(serviceName))
                ? serviceName
                : "default";

        VotifyPlatform platform = core.getPlatform();
        VotifyPlatform.EnvironmentType env = platform.getEnvironmentType();
        boolean isProxy = (env == VotifyPlatform.EnvironmentType.PROXY_VELOCITY
                || env == VotifyPlatform.EnvironmentType.PROXY_BUNGEECORD);

        List<String> rewards;
        Object lock = playerLocks.computeIfAbsent(playerUuid, k -> new Object());
        synchronized (lock) {
            core.getVoteDataService().addVote(playerUuid, resolvedName, safeService, true);
            rewards = buildVoteRewards(playerUuid, safeService, resolvedName);
            if (!isProxy || !core.isBridgeActive()) {
                core.getVoteDataService().addPendingRewards(playerUuid, rewards);
            }
        }

        String broadcastMsg = core.getConfig().getString("messages.broadcast", "");
        if (broadcastMsg != null && !broadcastMsg.isEmpty()) {
            String prefix = core.getConfig().getString("messages.prefix", ChatUI.BRAND_PREFIX);
            String finalBroadcast = ColorUtil.colorize(broadcastMsg
                    .replace("%prefix%", prefix)
                    .replace("%player%", resolvedName)
                    .replace("%service%", safeService));
            platform.getScheduler().runGlobal(() -> platform.broadcast(finalBroadcast));
        }

        if (isProxy && core.isBridgeActive()) {
            routeProxyVoteToBackend(playerUuid, resolvedName, safeService, rewards);
        } else {
            PlatformPlayer online = platform.getOnlinePlayer(playerUuid);
            if (online != null && online.isOnline()) {
                flushPendingRewards(online);
            }
        }

        core.getWebhookManager().sendVoteNotification(resolvedName, safeService);
        votesSinceLastMetrics.incrementAndGet();
    }

    /**
     * Returns and resets the number of valid votes processed since the last bStats metrics collection.
     */
    public int consumeMetricsVoteCount() {
        return votesSinceLastMetrics.getAndSet(0);
    }

    private void routeProxyVoteToBackend(UUID playerUuid, String playerName, String serviceName, List<String> rewards) {
        String secret = core.getConfig().getString("proxy-bridge.shared-secret", "");
        if (!HmacSigner.isValidSecret(secret)) {
            core.getPlatform().getLogger().severe("[Bridge] Cannot route vote over bridge: invalid shared-secret.");
            core.getVoteDataService().addPendingRewards(playerUuid, rewards);
            return;
        }

        Set<String> ignored = getIgnoredServers();
        String routingMode = core.getConfig().getString("proxy-bridge.routing.mode", "CURRENT_SERVER").trim().toUpperCase();
        boolean localParty = core.getConfig().getString("voteparty.scope", "LOCAL").trim().equalsIgnoreCase("LOCAL");
        byte[] secretBytes = HmacSigner.secretBytes(secret);

        if (routingMode.equals("ALL_SERVERS")) {
            Set<String> targetServers = new HashSet<>();
            for (PlatformPlayer online : core.getPlatform().getOnlinePlayers()) {
                String srv = online.getCurrentServerName();
                if (srv != null && !srv.isBlank() && !ignored.contains(srv.toLowerCase())) {
                    targetServers.add(srv);
                }
            }
            PlatformPlayer targetPlayer = core.getPlatform().getOnlinePlayer(playerUuid);
            if (targetPlayer == null || !targetPlayer.isOnline() || targetServers.isEmpty()) {
                core.getVoteDataService().addPendingRewards(playerUuid, rewards);
                return;
            }
            for (String serverName : targetServers) {
                byte[] frame = encodeDispatchVote(playerUuid, playerName, serviceName, rewards, localParty, secretBytes);
                core.getPlatform().sendBridgeMessage(serverName, frame);
            }
            return;
        }

        // CURRENT_SERVER (Default)
        PlatformPlayer targetPlayer = core.getPlatform().getOnlinePlayer(playerUuid);
        if (targetPlayer == null || !targetPlayer.isOnline()) {
            core.getVoteDataService().addPendingRewards(playerUuid, rewards);
            return;
        }
        String currentServer = targetPlayer.getCurrentServerName();
        if (currentServer == null || currentServer.isBlank() || ignored.contains(currentServer.toLowerCase())) {
            core.getVoteDataService().addPendingRewards(playerUuid, rewards);
            return;
        }

        byte[] frame = encodeDispatchVote(playerUuid, playerName, serviceName, rewards, localParty, secretBytes);
        boolean sent = core.getPlatform().sendBridgeMessage(currentServer, frame);
        if (!sent) {
            core.getVoteDataService().addPendingRewards(playerUuid, rewards);
        }
    }

    public void onProxyPlayerServerConnected(UUID playerUuid, String username, String serverName) {
        if (!core.isBridgeActive() || serverName == null || serverName.isBlank()) {
            return;
        }
        if (getIgnoredServers().contains(serverName.toLowerCase())) {
            return;
        }
        long delayTicks = Math.max(1L, core.getConfig().getLong("proxy-bridge.routing.delay-flush-ticks", 40L));
        core.getPlatform().getScheduler().runForPlayerDelayed(playerUuid, () -> {
            PlatformPlayer current = core.getPlatform().getOnlinePlayer(playerUuid);
            if (current == null || !current.isOnline()) return;
            String nowServer = current.getCurrentServerName();
            if (!serverName.equalsIgnoreCase(nowServer)) return;

            List<String> pending = core.getVoteDataService().popPendingRewards(playerUuid);
            if (pending == null || pending.isEmpty()) return;

            String secret = core.getConfig().getString("proxy-bridge.shared-secret", "");
            if (!HmacSigner.isValidSecret(secret)) {
                core.getVoteDataService().addPendingRewards(playerUuid, pending);
                return;
            }

            byte[] frame = encodeFlushQueue(playerUuid, current.getName(), pending, HmacSigner.secretBytes(secret));
            boolean sent = core.getPlatform().sendBridgeMessage(serverName, frame);
            if (!sent) {
                core.getVoteDataService().addPendingRewards(playerUuid, pending);
            }
        }, delayTicks);
    }

    public void handleBackendBridgeFrame(byte[] rawFrame) {
        if (!core.isBridgeActive()) {
            return;
        }
        String secret = core.getConfig().getString("proxy-bridge.shared-secret", "");
        if (!HmacSigner.isValidSecret(secret)) {
            core.getPlatform().getLogger().severe("[Bridge] Rejected bridge frame: shared-secret is empty or shorter than 32 chars (Fail-Closed).");
            return;
        }
        long maxSkewMs = Math.max(1000L, core.getConfig().getLong("proxy-bridge.max-clock-skew-seconds", 30L) * 1000L);
        BridgeCodec.DecodeResult result = BridgeCodec.decodeAndVerify(
                rawFrame,
                HmacSigner.secretBytes(secret),
                maxSkewMs,
                core.getNonceReplayCache()
        );

        if (!result.valid()) {
            core.getPlatform().getLogger().warning("[Security] Rejected forged/invalid votify:bridge frame: " + result.errorReason() + ".");
            return;
        }

        BridgeCodec.DecodedFrame frame = result.frame();
        try {
            JsonObject json = JsonParser.parseString(frame.payloadJson()).getAsJsonObject();
            switch (frame.type()) {
                case DISPATCH_VOTE -> handleBridgeDispatchVote(json);
                case FLUSH_QUEUE -> handleBridgeFlushQueue(json);
                case VOTE_PARTY_CELEBRATE -> handleBridgeVotePartyCelebrate(json);
            }
        } catch (Exception e) {
            core.getPlatform().getLogger().warning("[Security] Failed to process decoded bridge frame: " + e.getMessage());
        }
    }

    private void handleBridgeDispatchVote(JsonObject json) {
        UUID uuid = UUID.fromString(json.get("uuid").getAsString());
        String username = json.get("username").getAsString();
        if (!VoteInputValidator.isValidUsername(username)) {
            core.getPlatform().getLogger().warning("[Security] Rejected bridge vote payload with invalid username.");
            return;
        }
        List<String> rewards = extractStringList(json.getAsJsonArray("rewards"));
        boolean triggerLocalParty = json.has("triggerLocalParty") && json.get("triggerLocalParty").getAsBoolean();

        deliverOrQueueBridgedRewards(uuid, rewards);

        if (triggerLocalParty && core.getConfig().getString("voteparty.scope", "LOCAL").trim().equalsIgnoreCase("LOCAL")) {
            core.getPlatform().getScheduler().runAsync(() -> core.getVoteDataService().incrementLocalVotePartyOnly());
        }
    }

    private void handleBridgeFlushQueue(JsonObject json) {
        UUID uuid = UUID.fromString(json.get("uuid").getAsString());
        List<String> rewards = extractStringList(json.getAsJsonArray("rewards"));
        deliverOrQueueBridgedRewards(uuid, rewards);
    }

    private void handleBridgeVotePartyCelebrate(JsonObject json) {
        String partyId = json.get("partyId").getAsString();
        JsonArray targets = json.getAsJsonArray("targets");
        if (partyId == null || targets == null) return;

        List<String> partyRewards = core.getVoteRewardsConfig().getStringList("voteparty.rewards");
        for (JsonElement el : targets) {
            try {
                UUID targetUuid = UUID.fromString(el.getAsString());
                if (!core.getVotePartyClaimCache().markIfUnclaimed(partyId, targetUuid)) {
                    continue;
                }
                PlatformPlayer online = core.getPlatform().getOnlinePlayer(targetUuid);
                if (online != null && online.isOnline()) {
                    core.getVoteDataService().executePartyRewardForSinglePlayer(online, partyRewards);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void deliverOrQueueBridgedRewards(UUID uuid, List<String> rewards) {
        if (rewards.isEmpty()) return;
        core.getPlatform().getScheduler().runForPlayer(uuid, () -> {
            PlatformPlayer player = core.getPlatform().getOnlinePlayer(uuid);
            if (player == null || !player.isOnline()) {
                core.getVoteDataService().addPendingRewards(uuid, rewards);
                return;
            }
            for (String reward : rewards) {
                core.getPlatform().executeRewardForPlayer(player, reward.replace("%player%", player.getName()));
            }
        });
    }

    public void flushPendingRewards(PlatformPlayer player) {
        if (player == null || !player.isOnline()) return;
        UUID uuid = player.getUniqueId();
        List<String> pending = core.getVoteDataService().popPendingRewards(uuid);
        if (pending == null || pending.isEmpty()) return;

        core.getPlatform().getScheduler().runForPlayer(uuid, () -> {
            PlatformPlayer current = core.getPlatform().getOnlinePlayer(uuid);
            if (current == null || !current.isOnline()) {
                core.getVoteDataService().addPendingRewards(uuid, pending);
                return;
            }
            for (String rewardString : pending) {
                core.getPlatform().executeRewardForPlayer(current, rewardString);
            }
        });
    }

    private List<String> buildVoteRewards(UUID playerUuid, String serviceName, String playerName) {
        List<String> rewards = new ArrayList<>();
        Set<String> configuredServices = core.getVoteRewardsConfig().getKeys("rewards");
        String resolvedKey = "default";
        if (configuredServices.contains(serviceName)) {
            resolvedKey = serviceName;
        } else {
            String safeServiceKey = serviceName.replace(".", "_");
            if (configuredServices.contains(safeServiceKey)) {
                resolvedKey = safeServiceKey;
            }
        }
        for (String rewardString : core.getVoteRewardsConfig().getStringList("rewards." + resolvedKey)) {
            rewards.add(rewardString.replace("%player%", playerName));
        }

        if (core.getVoteRewardsConfig().getBoolean("lucky-rewards.enabled", false)) {
            Set<String> tiers = core.getVoteRewardsConfig().getKeys("lucky-rewards.tiers");
            if (!tiers.isEmpty()) {
                double roll = ThreadLocalRandom.current().nextDouble() * 100.0;
                for (String tierKey : tiers) {
                    double chance = core.getVoteRewardsConfig().getDouble("lucky-rewards.tiers." + tierKey + ".chance", 0.0);
                    if (roll <= chance) {
                        for (String r : core.getVoteRewardsConfig().getStringList("lucky-rewards.tiers." + tierKey + ".rewards")) {
                            rewards.add(r.replace("%player%", playerName));
                        }
                        String broadcast = core.getVoteRewardsConfig().getString("lucky-rewards.tiers." + tierKey + ".broadcast", "");
                        if (broadcast != null && !broadcast.isEmpty()) {
                            String finalBcast = ColorUtil.colorize(broadcast.replace("%player%", playerName));
                            core.getPlatform().getScheduler().runGlobal(() -> core.getPlatform().broadcast(finalBcast));
                        }
                        break;
                    }
                }
            }
        }

        if (core.getVoteRewardsConfig().getBoolean("milestones.enabled", false)) {
            Set<String> goals = core.getVoteRewardsConfig().getKeys("milestones.goals");
            if (!goals.isEmpty()) {
                int totalVotes = core.getVoteDataService().getPlayerStat(playerUuid, "total");
                for (String goalStr : goals) {
                    try {
                        int goal = Integer.parseInt(goalStr);
                        if (totalVotes >= goal && !core.getVoteDataService().hasClaimedMilestone(playerUuid, goal)) {
                            core.getVoteDataService().addClaimedMilestone(playerUuid, goal);
                            for (String r : core.getVoteRewardsConfig().getStringList("milestones.goals." + goalStr + ".rewards")) {
                                rewards.add(r.replace("%player%", playerName));
                            }
                            String broadcast = core.getVoteRewardsConfig().getString("milestones.goals." + goalStr + ".broadcast", "");
                            if (broadcast != null && !broadcast.isEmpty()) {
                                String finalBcast = ColorUtil.colorize(broadcast.replace("%player%", playerName));
                                core.getPlatform().getScheduler().runGlobal(() -> core.getPlatform().broadcast(finalBcast));
                            }
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return rewards;
    }

    private Set<String> getIgnoredServers() {
        Set<String> ignored = new HashSet<>();
        for (String s : core.getConfig().getStringList("proxy-bridge.routing.ignored-servers")) {
            ignored.add(s.toLowerCase());
        }
        return ignored;
    }

    private static byte[] encodeDispatchVote(UUID uuid, String username, String serviceName, List<String> rewards, boolean triggerLocalParty, byte[] secret) {
        JsonObject payload = new JsonObject();
        payload.addProperty("uuid", uuid.toString());
        payload.addProperty("username", username);
        payload.addProperty("serviceName", serviceName);
        payload.addProperty("triggerLocalParty", triggerLocalParty);
        JsonArray arr = new JsonArray();
        for (String r : rewards) arr.add(r);
        payload.add("rewards", arr);
        return BridgeCodec.encode(BridgeMessageType.DISPATCH_VOTE, payload.toString(), secret);
    }

    private static byte[] encodeFlushQueue(UUID uuid, String username, List<String> rewards, byte[] secret) {
        JsonObject payload = new JsonObject();
        payload.addProperty("uuid", uuid.toString());
        payload.addProperty("username", username);
        JsonArray arr = new JsonArray();
        for (String r : rewards) arr.add(r);
        payload.add("rewards", arr);
        return BridgeCodec.encode(BridgeMessageType.FLUSH_QUEUE, payload.toString(), secret);
    }

    private static List<String> extractStringList(JsonArray arr) {
        List<String> list = new ArrayList<>();
        if (arr == null) return list;
        for (JsonElement el : arr) {
            if (el != null && el.isJsonPrimitive()) {
                list.add(el.getAsString());
            }
        }
        return list;
    }
}
