package net.mappleproject.votify.service;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.bridge.BridgeCodec;
import net.mappleproject.votify.bridge.BridgeMessageType;
import net.mappleproject.votify.bridge.HmacSigner;
import net.mappleproject.votify.database.DatabaseManager;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.platform.YamlConfigAdapter;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Platform-neutral data persistence & aggregation service (SQLite / MySQL / YAML fallback)
 * supporting local or global Vote Party, atomic pending-reward popping, and cluster-safe resets.
 */
public class VoteDataService {

    private final VotifyCore core;
    private final YamlConfigAdapter voteDataConfig = new YamlConfigAdapter();
    private final Path voteDataPath;
    private final Object lock = new Object();

    private List<Map.Entry<UUID, Integer>> cachedTopVoters = new ArrayList<>();
    private long lastCacheUpdate = 0;

    private boolean isSaving = false;
    private boolean hasPendingSave = false;

    public VoteDataService(VotifyCore core) {
        this.core = core;
        this.voteDataPath = core.getPlatform().getDataDirectory().resolve("votedata.yml");
        setup();
        cleanLegacyRootKeys();
        checkMonthlyReset();
        checkWeeklyReset();
    }

    public void setup() {
        try {
            if (!Files.exists(voteDataPath)) {
                net.mappleproject.votify.platform.ConfigTemplateInstaller.ensureResourcePresent(
                        core.getPlatform().getDataDirectory(), "votedata.yml");
            }
            synchronized (lock) {
                voteDataConfig.load(voteDataPath);
            }
        } catch (Exception e) {
            core.getPlatform().getLogger().warning("Could not initialize votedata.yml: " + e.getMessage());
        }
    }

    public YamlConfigAdapter getVoteData() {
        synchronized (lock) {
            return voteDataConfig;
        }
    }

    public void cleanLegacyRootKeys() {
        synchronized (lock) {
            boolean modified = false;
            for (String key : new HashSet<>(voteDataConfig.getKeys(""))) {
                if (key.equals("players") || key.equals("queue") || key.equals("history")
                        || key.equals("unclaimed_rewards") || key.equals("voteparty")) {
                    continue;
                }
                try {
                    UUID.fromString(key);
                    voteDataConfig.set(key, null);
                    modified = true;
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (modified) {
                saveVoteDataSync();
            }
        }
    }

    public void saveVoteData() {
        synchronized (lock) {
            if (isSaving) {
                hasPendingSave = true;
                return;
            }
            isSaving = true;
        }
        core.getPlatform().getScheduler().runAsync(this::performSave);
    }

    private void performSave() {
        synchronized (lock) {
            try {
                voteDataConfig.save(voteDataPath);
            } catch (Exception e) {
                core.getPlatform().getLogger().severe("Could not save votedata.yml: " + e.getMessage());
            } finally {
                isSaving = false;
                if (hasPendingSave) {
                    hasPendingSave = false;
                    saveVoteData();
                }
            }
        }
    }

    public void saveVoteDataSync() {
        synchronized (lock) {
            try {
                voteDataConfig.save(voteDataPath);
            } catch (Exception e) {
                core.getPlatform().getLogger().severe("Could not save votedata.yml synchronously: " + e.getMessage());
            }
        }
    }

    public void reloadVoteData() {
        synchronized (lock) {
            try {
                voteDataConfig.load(voteDataPath);
            } catch (Exception e) {
                core.getPlatform().getLogger().warning("Could not reload votedata.yml: " + e.getMessage());
            }
            lastCacheUpdate = 0;
        }
    }

    public boolean isUsingDatabase() {
        return core.getDatabaseManager() != null;
    }

    private String getVotePartyMetaKey() {
        String scope = core.getConfig().getString("voteparty.scope", "LOCAL").trim().toUpperCase();
        if (scope.equals("LOCAL") && core.getPlatform().getEnvironmentType() == VotifyPlatform.EnvironmentType.BRIDGED_BACKEND) {
            String serverTag = core.getConfig().getString("server-name", "backend")
                    .toLowerCase().replaceAll("[^a-z0-9_-]", "_");
            return "voteparty_local_" + serverTag;
        }
        return "voteparty_current";
    }

    public void addVote(UUID playerUUID, String playerName, String serviceName, boolean incrementVoteParty) {
        if (isUsingDatabase()) {
            synchronized (lock) {
                checkMonthlyReset();
                checkWeeklyReset();
                String resolvedName = (playerName != null && !playerName.isBlank()) ? playerName : "Unknown";
                core.getDatabaseManager().addVote(playerUUID, resolvedName, serviceName);

                if (incrementVoteParty && shouldHandleVotePartyHere()) {
                    incrementVotePartyCounterDb();
                }
                lastCacheUpdate = 0;
            }
            return;
        }

        synchronized (lock) {
            checkMonthlyReset();
            checkWeeklyReset();
            String path = "players." + playerUUID.toString();
            int totalVotes = voteDataConfig.getInt(path + ".total", 0) + 1;
            int monthlyVotes = voteDataConfig.getInt(path + ".monthly", 0) + 1;
            int weeklyVotes = voteDataConfig.getInt(path + ".weekly", 0) + 1;

            voteDataConfig.set(path + ".total", totalVotes);
            voteDataConfig.set(path + ".monthly", monthlyVotes);
            voteDataConfig.set(path + ".weekly", weeklyVotes);
            voteDataConfig.set(path + ".last-vote-service", serviceName);
            voteDataConfig.set(path + ".last-vote-time", System.currentTimeMillis());

            int bestWeekly = voteDataConfig.getInt(path + ".best-weekly", 0);
            if (weeklyVotes > bestWeekly) voteDataConfig.set(path + ".best-weekly", weeklyVotes);

            int bestMonthly = voteDataConfig.getInt(path + ".best-monthly", 0);
            if (monthlyVotes > bestMonthly) voteDataConfig.set(path + ".best-monthly", monthlyVotes);

            int contribution = voteDataConfig.getInt(path + ".voteparty-contribution", 0) + 1;
            voteDataConfig.set(path + ".voteparty-contribution", contribution);

            if (incrementVoteParty && shouldHandleVotePartyHere()) {
                incrementVotePartyCounterYaml();
            }
            lastCacheUpdate = 0;
        }
        saveVoteData();
    }

    public void incrementLocalVotePartyOnly() {
        if (!core.getVoteRewardsConfig().getBoolean("voteparty.enabled", false)) {
            return;
        }
        synchronized (lock) {
            if (isUsingDatabase()) {
                incrementVotePartyCounterDb();
            } else {
                incrementVotePartyCounterYaml();
                saveVoteData();
            }
        }
    }

    private boolean shouldHandleVotePartyHere() {
        if (!core.getVoteRewardsConfig().getBoolean("voteparty.enabled", false)) {
            return false;
        }
        String scope = core.getConfig().getString("voteparty.scope", "LOCAL").trim().toUpperCase();
        VotifyPlatform.EnvironmentType env = core.getPlatform().getEnvironmentType();
        if (env == VotifyPlatform.EnvironmentType.PROXY_VELOCITY || env == VotifyPlatform.EnvironmentType.PROXY_BUNGEECORD) {
            // Proxy only tracks Vote Party counter directly when scope is GLOBAL or bridge is disabled
            return scope.equals("GLOBAL") || !core.isBridgeActive();
        }
        if (env == VotifyPlatform.EnvironmentType.BRIDGED_BACKEND) {
            return scope.equals("LOCAL");
        }
        return true;
    }

    private void incrementVotePartyCounterDb() {
        String metaKey = getVotePartyMetaKey();
        int currentPartyVotes = core.getDatabaseManager().getMetaInt(metaKey, 0) + 1;
        int requiredVotes = core.getVoteRewardsConfig().getInt("voteparty.votes-required", 50);

        if (currentPartyVotes >= requiredVotes) {
            core.getDatabaseManager().setMetaInt(metaKey, 0);
            core.getPlatform().getScheduler().runGlobal(this::triggerVoteParty);
        } else {
            core.getDatabaseManager().setMetaInt(metaKey, currentPartyVotes);
            broadcastPartyProgress(currentPartyVotes, requiredVotes);
            core.getPlatform().updateVotePartyBossBar(currentPartyVotes, requiredVotes);
        }
    }

    private void incrementVotePartyCounterYaml() {
        int currentPartyVotes = voteDataConfig.getInt("voteparty.current", 0) + 1;
        int requiredVotes = core.getVoteRewardsConfig().getInt("voteparty.votes-required", 50);

        if (currentPartyVotes >= requiredVotes) {
            voteDataConfig.set("voteparty.current", 0);
            core.getPlatform().getScheduler().runGlobal(this::triggerVoteParty);
        } else {
            voteDataConfig.set("voteparty.current", currentPartyVotes);
            broadcastPartyProgress(currentPartyVotes, requiredVotes);
            core.getPlatform().updateVotePartyBossBar(currentPartyVotes, requiredVotes);
        }
    }

    private void broadcastPartyProgress(int current, int required) {
        String progressMsg = core.getConfig().getString("messages.voteparty.progress", "");
        if (progressMsg != null && !progressMsg.isEmpty()) {
            String prefix = core.getConfig().getString("messages.prefix", ChatUI.BRAND_PREFIX);
            String formatted = progressMsg.replace("%prefix%", prefix)
                    .replace("%current_votes%", String.valueOf(current))
                    .replace("%required_votes%", String.valueOf(required));
            core.getPlatform().getScheduler().runGlobal(() ->
                    core.getPlatform().broadcast(ColorUtil.colorize(formatted)));
        }
    }

    public void triggerVoteParty() {
        List<String> messages = core.getConfig().getStringList("messages.voteparty.reached");
        for (String msg : messages) {
            core.getPlatform().broadcast(ColorUtil.colorize(msg));
        }

        String titleRaw = core.getConfig().getString("messages.voteparty.title", "");
        String subtitleRaw = core.getConfig().getString("messages.voteparty.subtitle", "");
        String title = (titleRaw == null || titleRaw.isEmpty()) ? "" : ColorUtil.colorize(titleRaw);
        String subtitle = (subtitleRaw == null || subtitleRaw.isEmpty()) ? "" : ColorUtil.colorize(subtitleRaw);
        boolean sendTitle = !title.isEmpty() || !subtitle.isEmpty();

        VotifyPlatform platform = core.getPlatform();
        if (sendTitle) {
            for (PlatformPlayer online : platform.getOnlinePlayers()) {
                online.sendTitle(title, subtitle, 10, 60, 20);
            }
        }
        VotifyPlatform.EnvironmentType env = platform.getEnvironmentType();
        if ((env == VotifyPlatform.EnvironmentType.PROXY_VELOCITY || env == VotifyPlatform.EnvironmentType.PROXY_BUNGEECORD)
                && core.isBridgeActive()) {
            dispatchGlobalBridgeVoteParty();
            platform.updateVotePartyBossBar(0, getVotePartyRequired());
            return;
        }

        List<String> rewards = core.getVoteRewardsConfig().getStringList("voteparty.rewards");
        for (PlatformPlayer player : platform.getOnlinePlayers()) {
            executePartyRewardForSinglePlayer(player, rewards);
        }
        platform.updateVotePartyBossBar(0, getVotePartyRequired());
    }

    private void dispatchGlobalBridgeVoteParty() {
        String secret = core.getConfig().getString("proxy-bridge.shared-secret", "");
        if (!HmacSigner.isValidSecret(secret)) {
            core.getPlatform().getLogger().severe("[Bridge] Cannot dispatch GLOBAL Vote Party: invalid shared-secret.");
            return;
        }

        boolean requireGameplay = core.getConfig().getBoolean("voteparty.global-require-gameplay-server", true);
        Set<String> ignored = new HashSet<>();
        for (String s : core.getConfig().getStringList("proxy-bridge.routing.ignored-servers")) {
            ignored.add(s.toLowerCase());
        }

        // Single atomic snapshot mapping each UUID to exactly ONE server
        Map<String, List<String>> serverTargets = new LinkedHashMap<>();
        for (PlatformPlayer player : core.getPlatform().getOnlinePlayers()) {
            String server = player.getCurrentServerName();
            if (server == null || server.isBlank()) continue;
            if (requireGameplay && ignored.contains(server.toLowerCase())) continue;
            serverTargets.computeIfAbsent(server, k -> new ArrayList<>()).add(player.getUniqueId().toString());
        }

        String partyId = UUID.randomUUID().toString();
        byte[] secretBytes = HmacSigner.secretBytes(secret);
        for (Map.Entry<String, List<String>> entry : serverTargets.entrySet()) {
            JsonObject payload = new JsonObject();
            payload.addProperty("partyId", partyId);
            JsonArray arr = new JsonArray();
            for (String uuidStr : entry.getValue()) {
                arr.add(uuidStr);
            }
            payload.add("targets", arr);
            byte[] frame = BridgeCodec.encode(BridgeMessageType.VOTE_PARTY_CELEBRATE, payload.toString(), secretBytes);
            core.getPlatform().sendBridgeMessage(entry.getKey(), frame);
        }
    }

    public void executePartyRewardForSinglePlayer(PlatformPlayer player, List<String> rewards) {
        if (player == null || !player.isOnline()) return;
        UUID uuid = player.getUniqueId();
        core.getPlatform().getScheduler().runForPlayer(uuid, () -> {
            PlatformPlayer current = core.getPlatform().getOnlinePlayer(uuid);
            if (current == null || !current.isOnline()) return;
            for (String reward : rewards) {
                core.getPlatform().executeRewardForPlayer(current, reward.replace("%player%", current.getName()));
            }
            current.playCelebrationEffects();
            current.sendTitle(
                    ColorUtil.gradient("VOTE PARTY!", ChatUI.BRAND_START_HEX, ChatUI.BRAND_END_HEX, true),
                    ColorUtil.colorize("&7The server vote goal has been reached!"),
                    10, 70, 20
            );
        });
    }

    public int getVotePartyCurrent() {
        if (isUsingDatabase()) {
            return core.getDatabaseManager().getMetaInt(getVotePartyMetaKey(), 0);
        }
        synchronized (lock) {
            return voteDataConfig.getInt("voteparty.current", 0);
        }
    }

    public int getVotePartyRequired() {
        return core.getVoteRewardsConfig().getInt("voteparty.votes-required", 50);
    }

    public void addVotePartyVotes(int amount) {
        synchronized (lock) {
            int required = getVotePartyRequired();
            int current = getVotePartyCurrent() + amount;
            if (current >= required) {
                resetVoteParty();
                core.getPlatform().getScheduler().runGlobal(this::triggerVoteParty);
            } else {
                if (isUsingDatabase()) {
                    core.getDatabaseManager().setMetaInt(getVotePartyMetaKey(), current);
                } else {
                    voteDataConfig.set("voteparty.current", current);
                    saveVoteData();
                }
                core.getPlatform().updateVotePartyBossBar(current, required);
            }
        }
    }

    public void resetVoteParty() {
        synchronized (lock) {
            if (isUsingDatabase()) {
                core.getDatabaseManager().setMetaInt(getVotePartyMetaKey(), 0);
            } else {
                voteDataConfig.set("voteparty.current", 0);
                saveVoteData();
            }
            core.getPlatform().updateVotePartyBossBar(0, getVotePartyRequired());
        }
    }

    public void setPlayerVotes(UUID uuid, String stat, int amount) {
        if (isUsingDatabase()) {
            core.getDatabaseManager().setPlayerStat(uuid, stat, amount);
        } else {
            synchronized (lock) {
                voteDataConfig.set("players." + uuid.toString() + "." + stat.toLowerCase(), amount);
            }
            saveVoteData();
        }
        lastCacheUpdate = 0;
    }

    public void resetPlayerData(UUID uuid) {
        if (isUsingDatabase()) {
            core.getDatabaseManager().resetPlayerStats(uuid);
        } else {
            synchronized (lock) {
                String path = "players." + uuid.toString();
                voteDataConfig.set(path + ".total", 0);
                voteDataConfig.set(path + ".monthly", 0);
                voteDataConfig.set(path + ".weekly", 0);
                voteDataConfig.set(path + ".streak", 0);
                voteDataConfig.set(path + ".claimed-milestones", new ArrayList<String>());
            }
            saveVoteData();
        }
        lastCacheUpdate = 0;
    }

    public boolean hasClaimedMilestone(UUID uuid, int milestone) {
        if (isUsingDatabase()) {
            return core.getDatabaseManager().hasClaimedMilestone(uuid, milestone);
        }
        synchronized (lock) {
            List<String> list = voteDataConfig.getStringList("players." + uuid.toString() + ".claimed-milestones");
            return list.contains(String.valueOf(milestone));
        }
    }

    public void addClaimedMilestone(UUID uuid, int milestone) {
        if (isUsingDatabase()) {
            core.getDatabaseManager().addClaimedMilestone(uuid, milestone);
            return;
        }
        synchronized (lock) {
            String path = "players." + uuid.toString() + ".claimed-milestones";
            List<String> list = voteDataConfig.getStringList(path);
            if (!list.contains(String.valueOf(milestone))) {
                list.add(String.valueOf(milestone));
                voteDataConfig.set(path, list);
            }
        }
        saveVoteData();
    }

    public void addPendingRewards(UUID playerUUID, List<String> rewardStrings) {
        if (rewardStrings == null || rewardStrings.isEmpty()) return;
        if (isUsingDatabase()) {
            core.getDatabaseManager().addPendingRewards(playerUUID, rewardStrings);
            return;
        }
        synchronized (lock) {
            List<String> pending = voteDataConfig.getStringList("queue." + playerUUID.toString());
            pending.addAll(rewardStrings);
            voteDataConfig.set("queue." + playerUUID.toString(), pending);
        }
        saveVoteData();
    }

    public List<String> popPendingRewards(UUID playerUUID) {
        if (isUsingDatabase()) {
            return core.getDatabaseManager().popPendingRewards(playerUUID);
        }
        List<String> pending;
        synchronized (lock) {
            pending = new ArrayList<>(voteDataConfig.getStringList("queue." + playerUUID.toString()));
            if (pending.isEmpty()) {
                return pending;
            }
            voteDataConfig.set("queue." + playerUUID.toString(), null);
        }
        saveVoteData();
        return pending;
    }

    public void checkMonthlyReset() {
        if (!core.getConfig().getBoolean("cluster.allow-scheduled-resets", true)) {
            return;
        }
        synchronized (lock) {
            int currentMonth = LocalDate.now().getMonthValue();
            int lastMonth = core.getConfig().getInt("data.last-month", -1);
            if (lastMonth != -1 && lastMonth != currentMonth) {
                String period = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"));
                if (!isUsingDatabase() || core.getDatabaseManager().tryAcquireResetLock("reset_lock_month", period)) {
                    processMonthlyReset(lastMonth);
                }
            }
            if (lastMonth != currentMonth) {
                core.getConfig().set("data.last-month", currentMonth);
                core.saveConfig();
            }
        }
    }

    public void checkWeeklyReset() {
        if (!core.getConfig().getBoolean("cluster.allow-scheduled-resets", true)) {
            return;
        }
        synchronized (lock) {
            int currentWeek = Calendar.getInstance().get(Calendar.WEEK_OF_YEAR);
            int lastWeek = core.getConfig().getInt("data.last-week", -1);
            if (lastWeek != -1 && lastWeek != currentWeek) {
                String period = LocalDate.now().getYear() + "-W" + currentWeek;
                if (!isUsingDatabase() || core.getDatabaseManager().tryAcquireResetLock("reset_lock_week", period)) {
                    processWeeklyReset();
                }
            }
            if (lastWeek != currentWeek) {
                core.getConfig().set("data.last-week", currentWeek);
                core.saveConfig();
            }
        }
    }

    private void processMonthlyReset(int previousMonth) {
        core.getPlatform().getLogger().info("Processing monthly reset for month: " + previousMonth);
        List<Map.Entry<UUID, Integer>> topVoters = getTopVoters();
        String monthKey = LocalDate.now().minusMonths(1).format(DateTimeFormatter.ofPattern("yyyy-MM"));
        storeUnclaimedRewards(topVoters, monthKey);

        if (isUsingDatabase()) {
            core.getDatabaseManager().processMonthlyReset(monthKey, topVoters);
            if (core.getConfig().getBoolean("discord.top-voter-webhook.enabled", false)) {
                core.getWebhookManager().sendMonthlyTopVoters(topVoters, monthKey);
            }
            lastCacheUpdate = 0;
            return;
        }

        int totalMonthly = 0;
        for (String uuid : voteDataConfig.getKeys("players")) {
            totalMonthly += voteDataConfig.getInt("players." + uuid + ".monthly", 0);
        }
        voteDataConfig.set("history." + monthKey + ".total_server_votes", totalMonthly);

        for (int i = 0; i < Math.min(topVoters.size(), 10); i++) {
            Map.Entry<UUID, Integer> entry = topVoters.get(i);
            String path = "history." + monthKey + "." + (i + 1);
            voteDataConfig.set(path + ".uuid", entry.getKey().toString());
            voteDataConfig.set(path + ".votes", entry.getValue());
            if (i == 0) {
                String pPath = "players." + entry.getKey().toString();
                voteDataConfig.set(pPath + ".wins", voteDataConfig.getInt(pPath + ".wins", 0) + 1);
            }
        }

        for (String uuid : voteDataConfig.getKeys("players")) {
            int monthly = voteDataConfig.getInt("players." + uuid + ".monthly", 0);
            int streak = voteDataConfig.getInt("players." + uuid + ".streak", 0);
            if (monthly > 0) {
                streak++;
                voteDataConfig.set("players." + uuid + ".streak", streak);
                int best = voteDataConfig.getInt("players." + uuid + ".best-streak", 0);
                if (streak > best) voteDataConfig.set("players." + uuid + ".best-streak", streak);
            } else {
                voteDataConfig.set("players." + uuid + ".streak", 0);
            }
            voteDataConfig.set("players." + uuid + ".monthly", 0);
        }

        if (core.getConfig().getBoolean("discord.top-voter-webhook.enabled", false)) {
            core.getWebhookManager().sendMonthlyTopVoters(topVoters, monthKey);
        }
        lastCacheUpdate = 0;
        saveVoteData();
    }

    private void processWeeklyReset() {
        core.getPlatform().getLogger().info("Processing weekly reset.");
        if (isUsingDatabase()) {
            core.getDatabaseManager().processWeeklyReset();
            return;
        }
        for (String uuid : voteDataConfig.getKeys("players")) {
            voteDataConfig.set("players." + uuid + ".weekly", 0);
        }
        saveVoteData();
    }

    private void storeUnclaimedRewards(List<Map.Entry<UUID, Integer>> topVoters, String monthKey) {
        Set<String> rankKeys = core.getVoteRewardsConfig().getKeys("topvoterrewards");
        if (rankKeys.isEmpty()) return;

        for (int i = 0; i < Math.min(topVoters.size(), 10); i++) {
            int rank = i + 1;
            UUID uuid = topVoters.get(i).getKey();
            boolean hasReward = false;
            for (String key : rankKeys) {
                for (String r : key.split(",")) {
                    try {
                        if (Integer.parseInt(r.trim()) == rank) {
                            hasReward = true;
                            break;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (hasReward) break;
            }
            if (hasReward) {
                if (isUsingDatabase()) {
                    core.getDatabaseManager().storeUnclaimedReward(monthKey, uuid, rank);
                } else {
                    voteDataConfig.set("unclaimed_rewards." + monthKey + "." + uuid + ".rank", rank);
                    voteDataConfig.set("unclaimed_rewards." + monthKey + "." + uuid + ".timestamp", System.currentTimeMillis());
                }
            }
        }
    }

    public int getUnclaimedRewardRank(UUID uuid) {
        if (isUsingDatabase()) {
            return core.getDatabaseManager().getUnclaimedRewardRank(uuid);
        }
        synchronized (lock) {
            for (String monthKey : voteDataConfig.getKeys("unclaimed_rewards")) {
                String path = "unclaimed_rewards." + monthKey + "." + uuid;
                if (voteDataConfig.contains(path)) {
                    long ts = voteDataConfig.getLong(path + ".timestamp", 0);
                    if (System.currentTimeMillis() - ts > 2419200000L) {
                        voteDataConfig.set(path, null);
                        saveVoteData();
                        continue;
                    }
                    return voteDataConfig.getInt(path + ".rank", -1);
                }
            }
            return -1;
        }
    }

    public boolean claimReward(UUID uuid) {
        if (isUsingDatabase()) {
            int rank = core.getDatabaseManager().getUnclaimedRewardRank(uuid);
            if (rank == -1) return false;

            PlatformPlayer player = core.getPlatform().getOnlinePlayer(uuid);
            if (player != null && player.isOnline()) {
                List<String> rewards = getRewardsForRank(rank);
                int required = core.getPlatform().countRequiredItemSlots(rewards);
                if (core.getPlatform().getPlayerEmptyInventorySlots(player) < required) {
                    return false;
                }
            }
            distributeRewardForRank(uuid, rank);
            core.getDatabaseManager().removeUnclaimedReward(uuid);
            return true;
        }

        synchronized (lock) {
            for (String monthKey : voteDataConfig.getKeys("unclaimed_rewards")) {
                String path = "unclaimed_rewards." + monthKey + "." + uuid;
                if (voteDataConfig.contains(path)) {
                    int rank = voteDataConfig.getInt(path + ".rank", -1);
                    PlatformPlayer player = core.getPlatform().getOnlinePlayer(uuid);
                    if (player != null && player.isOnline()) {
                        List<String> rewards = getRewardsForRank(rank);
                        int required = core.getPlatform().countRequiredItemSlots(rewards);
                        if (core.getPlatform().getPlayerEmptyInventorySlots(player) < required) {
                            return false;
                        }
                    }
                    distributeRewardForRank(uuid, rank);
                    voteDataConfig.set(path, null);
                    saveVoteData();
                    return true;
                }
            }
            return false;
        }
    }

    private List<String> getRewardsForRank(int rank) {
        List<String> rewards = new ArrayList<>();
        for (String key : core.getVoteRewardsConfig().getKeys("topvoterrewards")) {
            for (String r : key.split(",")) {
                try {
                    if (Integer.parseInt(r.trim()) == rank) {
                        rewards.addAll(core.getVoteRewardsConfig().getStringList("topvoterrewards." + key));
                        break;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return rewards;
    }

    private void distributeRewardForRank(UUID uuid, int rank) {
        List<String> rewards = getRewardsForRank(rank);
        String name = core.getPlatform().resolveKnownPlayerName(uuid);
        String playerName = (name != null && !name.isBlank()) ? name : "Unknown";
        List<String> formatted = new ArrayList<>();
        for (String reward : rewards) {
            formatted.add(reward.replace("%player%", playerName));
        }
        addPendingRewards(uuid, formatted);

        PlatformPlayer online = core.getPlatform().getOnlinePlayer(uuid);
        if (online != null && online.isOnline()) {
            core.getVoteProcessingService().flushPendingRewards(online);
        }
    }

    public int distributeTopVoterRewards(List<Map.Entry<UUID, Integer>> topVoters) {
        synchronized (lock) {
            String monthKey = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"));
            storeUnclaimedRewards(topVoters, monthKey);
            if (!isUsingDatabase()) {
                saveVoteData();
            }
            return Math.min(topVoters.size(), 10);
        }
    }

    public List<Map.Entry<UUID, Integer>> getTopVoters() {
        if (isUsingDatabase()) {
            return core.getDatabaseManager().getTopVoters(10);
        }
        synchronized (lock) {
            if (System.currentTimeMillis() - lastCacheUpdate < 60000 && !cachedTopVoters.isEmpty()) {
                return new ArrayList<>(cachedTopVoters);
            }
            Map<UUID, Integer> votes = new HashMap<>();
            for (String uuidStr : voteDataConfig.getKeys("players")) {
                int monthly = voteDataConfig.getInt("players." + uuidStr + ".monthly", 0);
                if (monthly > 0) {
                    try {
                        votes.put(UUID.fromString(uuidStr), monthly);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            List<Map.Entry<UUID, Integer>> sorted = votes.entrySet().stream()
                    .sorted(Map.Entry.<UUID, Integer>comparingByValue().reversed())
                    .collect(Collectors.toList());
            cachedTopVoters = sorted;
            lastCacheUpdate = System.currentTimeMillis();
            return sorted;
        }
    }

    public List<Map.Entry<UUID, Integer>> getWeeklyTopVoters() {
        if (isUsingDatabase()) {
            return core.getDatabaseManager().getWeeklyTopVoters(10);
        }
        synchronized (lock) {
            Map<UUID, Integer> votes = new HashMap<>();
            for (String uuidStr : voteDataConfig.getKeys("players")) {
                int weekly = voteDataConfig.getInt("players." + uuidStr + ".weekly", 0);
                if (weekly > 0) {
                    try {
                        votes.put(UUID.fromString(uuidStr), weekly);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            return votes.entrySet().stream()
                    .sorted(Map.Entry.<UUID, Integer>comparingByValue().reversed())
                    .collect(Collectors.toList());
        }
    }

    public List<Map.Entry<UUID, Integer>> getAllTimeTopVoters() {
        if (isUsingDatabase()) {
            return core.getDatabaseManager().getAllTimeTopVoters(10);
        }
        synchronized (lock) {
            Map<UUID, Integer> votes = new HashMap<>();
            for (String uuidStr : voteDataConfig.getKeys("players")) {
                int total = voteDataConfig.getInt("players." + uuidStr + ".total", 0);
                if (total > 0) {
                    try {
                        votes.put(UUID.fromString(uuidStr), total);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            return votes.entrySet().stream()
                    .sorted(Map.Entry.<UUID, Integer>comparingByValue().reversed())
                    .collect(Collectors.toList());
        }
    }

    public int getTotalServerVotes() {
        if (isUsingDatabase()) {
            return core.getDatabaseManager().getTotalServerVotes();
        }
        synchronized (lock) {
            int total = 0;
            for (String uuidStr : voteDataConfig.getKeys("players")) {
                total += voteDataConfig.getInt("players." + uuidStr + ".total", 0);
            }
            return total;
        }
    }

    public int getLastMonthTotal() {
        String lastMonthKey = LocalDate.now().minusMonths(1).format(DateTimeFormatter.ofPattern("yyyy-MM"));
        if (isUsingDatabase()) {
            return core.getDatabaseManager().getLastMonthTotal(lastMonthKey);
        }
        synchronized (lock) {
            if (voteDataConfig.contains("history." + lastMonthKey + ".total_server_votes")) {
                return voteDataConfig.getInt("history." + lastMonthKey + ".total_server_votes", 0);
            }
            int total = 0;
            for (String rankKey : voteDataConfig.getKeys("history." + lastMonthKey)) {
                if (!rankKey.equals("total_server_votes")) {
                    total += voteDataConfig.getInt("history." + lastMonthKey + "." + rankKey + ".votes", 0);
                }
            }
            return total;
        }
    }

    public int getPlayerStat(UUID uuid, String statName) {
        if (isUsingDatabase()) {
            Map<String, Object> stats = core.getDatabaseManager().getPlayerStats(uuid);
            Object val = stats.get(statName);
            return (val instanceof Number n) ? n.intValue() : 0;
        }
        synchronized (lock) {
            return voteDataConfig.getInt("players." + uuid + "." + statName, 0);
        }
    }
}
