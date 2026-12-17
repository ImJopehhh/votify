package net.mappleproject.votify.service;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.bridge.BridgeCodec;
import net.mappleproject.votify.bridge.BridgeMessageType;
import net.mappleproject.votify.bridge.HmacSigner;
import net.mappleproject.votify.platform.CancellableTask;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.platform.PlatformScheduler;
import net.mappleproject.votify.platform.VotifyPlatform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class VoteProcessingServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void proxyRoutesCurrentServerAndHoldsIgnoredLobbyRewardsUntilGameplayJoin() {
        MockPlatform proxyPlatform = new MockPlatform(tempDir.resolve("proxy"), VotifyPlatform.EnvironmentType.PROXY_VELOCITY);
        VotifyCore proxyCore = new VotifyCore(proxyPlatform);
        proxyCore.enable();

        try {
            proxyCore.getConfig().set("proxy-bridge.enabled", true);
            String secret = "0123456789abcdef0123456789abcdef0123456789abcdef";
            proxyCore.getConfig().set("proxy-bridge.shared-secret", secret);
            proxyCore.getConfig().set("proxy-bridge.routing.mode", "CURRENT_SERVER");
            proxyCore.getConfig().set("proxy-bridge.routing.ignored-servers", List.of("lobby", "auth"));

            UUID uuid = UUID.randomUUID();
            MockPlayer player = new MockPlayer(uuid, "ImJopeh", "surv1");
            proxyPlatform.onlinePlayers.put(uuid, player);

            // 1. Player is in surv1 -> bridge message dispatched strictly to surv1
            proxyCore.getVoteProcessingService().handleIncomingVote("ImJopeh", "Minecraft-MP.com", "198.51.100.24");
            assertEquals(1, proxyPlatform.sentBridgeMessages.size());
            assertEquals("surv1", proxyPlatform.sentBridgeMessages.get(0).server());

            // 2. Move player to ignored lobby -> vote must NOT be sent to lobby, held in queue instead
            proxyPlatform.sentBridgeMessages.clear();
            player.currentServer = "lobby";
            proxyCore.getVoteProcessingService().handleIncomingVote("ImJopeh", "Minecraft-MP.com", "198.51.100.24");
            assertTrue(proxyPlatform.sentBridgeMessages.isEmpty());

            // 3. Player joins surv2 -> queue flushes directly to surv2
            player.currentServer = "surv2";
            proxyCore.getVoteProcessingService().onProxyPlayerServerConnected(uuid, "ImJopeh", "surv2");
            assertEquals(1, proxyPlatform.sentBridgeMessages.size());
            assertEquals("surv2", proxyPlatform.sentBridgeMessages.get(0).server());
        } finally {
            proxyCore.disable();
        }
    }

    @Test
    void backendRejectsDuplicateGlobalVotePartyAndForgedFrames() throws Exception {
        Path backendDir = tempDir.resolve("backend");
        Files.createDirectories(backendDir);
        String secret = "0123456789abcdef0123456789abcdef0123456789abcdef";
        Files.writeString(backendDir.resolve("config.yml"), """
                storage:
                  type: "YAML"
                proxy-bridge:
                  enabled: true
                  role: "BACKEND"
                  shared-secret: "%s"
                voteparty:
                  scope: "GLOBAL"
                """.formatted(secret));
        MockPlatform backendPlatform = new MockPlatform(backendDir, VotifyPlatform.EnvironmentType.BRIDGED_BACKEND);
        VotifyCore backendCore = new VotifyCore(backendPlatform);
        backendCore.enable();

        try {
            backendCore.getVoteRewardsConfig().set("voteparty.rewards", List.of("item: DIAMOND 5"));

            UUID uuid = UUID.randomUUID();
            MockPlayer player = new MockPlayer(uuid, "ImJopeh", "surv1");
            backendPlatform.onlinePlayers.put(uuid, player);

            // Forged frame with wrong secret must be ignored
            byte[] forged = BridgeCodec.encode(BridgeMessageType.DISPATCH_VOTE,
                    "{\"uuid\":\"" + uuid + "\",\"username\":\"ImJopeh\",\"rewards\":[\"item: BEDROCK 64\"]}",
                    HmacSigner.secretBytes("wrong-secret-0123456789abcdef0123456789abcdef"));
            backendCore.getVoteProcessingService().handleBackendBridgeFrame(forged);
            assertTrue(backendPlatform.executedRewards.isEmpty());

            // Valid GLOBAL VoteParty celebration executes once per partyId
            JsonObject partyJson = new JsonObject();
            partyJson.addProperty("partyId", "party-xyz");
            JsonArray arr = new JsonArray();
            arr.add(uuid.toString());
            partyJson.add("targets", arr);

            byte[] validFrame1 = BridgeCodec.encode(BridgeMessageType.VOTE_PARTY_CELEBRATE, partyJson.toString(), HmacSigner.secretBytes(secret));
            byte[] validFrame2 = BridgeCodec.encode(BridgeMessageType.VOTE_PARTY_CELEBRATE, partyJson.toString(), HmacSigner.secretBytes(secret));

            backendCore.getVoteProcessingService().handleBackendBridgeFrame(validFrame1);
            backendCore.getVoteProcessingService().handleBackendBridgeFrame(validFrame2);
            assertEquals(1, backendPlatform.executedRewards.size());

            // Metrics vote counter increments on processed vote and resets to 0 on consume
            assertEquals(0, backendCore.getVoteProcessingService().consumeMetricsVoteCount());
            backendCore.getVoteProcessingService().processVote(uuid, "ImJopeh", "default", true);
            assertEquals(1, backendCore.getVoteProcessingService().consumeMetricsVoteCount());
            assertEquals(0, backendCore.getVoteProcessingService().consumeMetricsVoteCount());
        } finally {
            backendCore.disable();
        }
    }

    private record SentFrame(String server, byte[] bytes) {
    }

    private static final class MockPlatform implements VotifyPlatform {
        private final Path dataDir;
        private final EnvironmentType env;
        private final Map<UUID, PlatformPlayer> onlinePlayers = new ConcurrentHashMap<>();
        private final List<SentFrame> sentBridgeMessages = new ArrayList<>();
        private final List<String> executedRewards = new ArrayList<>();
        private final PlatformScheduler immediateScheduler = new PlatformScheduler() {
            @Override public void runAsync(Runnable task) { task.run(); }
            @Override public CancellableTask runAsyncRepeating(Runnable task, long delayTicks, long periodTicks) {
                return new CancellableTask() {
                    @Override public void cancel() {}
                    @Override public boolean isCancelled() { return false; }
                };
            }
            @Override public void runGlobal(Runnable task) { task.run(); }
            @Override public void runForPlayer(UUID playerUuid, Runnable task) { task.run(); }
            @Override public void runForPlayerDelayed(UUID playerUuid, Runnable task, long delayTicks) { task.run(); }
        };

        private MockPlatform(Path dataDir, EnvironmentType env) {
            this.dataDir = dataDir;
            this.env = env;
        }

        @Override public EnvironmentType getEnvironmentType() { return env; }
        @Override public String getPlatformLabel() { return "Mock"; }
        @Override public String getPluginVersion() { return "1.2.1"; }
        @Override public Path getDataDirectory() { return dataDir; }
        @Override public Logger getLogger() { return Logger.getLogger("Mock"); }
        @Override public PlatformScheduler getScheduler() { return immediateScheduler; }
        @Override public boolean isExternalVotifierPresent() { return true; }
        @Override public PlatformPlayer getOnlinePlayer(UUID uuid) { return onlinePlayers.get(uuid); }
        @Override public PlatformPlayer getOnlinePlayer(String name) {
            return onlinePlayers.values().stream().filter(p -> p.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
        }
        @Override public Collection<PlatformPlayer> getOnlinePlayers() { return onlinePlayers.values(); }
        @Override public PlayerIdentity resolveKnownPlayer(String username) {
            PlatformPlayer p = getOnlinePlayer(username);
            return p != null ? new PlayerIdentity(p.getUniqueId(), p.getName(), true) : null;
        }
        @Override public String resolveKnownPlayerName(UUID uuid) {
            PlatformPlayer p = onlinePlayers.get(uuid);
            return p != null ? p.getName() : null;
        }
        @Override public void dispatchConsoleCommand(String command) {}
        @Override public void broadcast(String legacyColoredMessage) {}
        @Override public void executeRewardForPlayer(PlatformPlayer player, String rewardString) { executedRewards.add(rewardString); }
        @Override public int getPlayerEmptyInventorySlots(PlatformPlayer player) { return 36; }
        @Override public int countRequiredItemSlots(List<String> rewardStrings) { return 0; }
        @Override public boolean sendBridgeMessage(String serverName, byte[] framedPayload) {
            sentBridgeMessages.add(new SentFrame(serverName, framedPayload));
            return true;
        }
        @Override public boolean isServerPopulated(String serverName) { return true; }
        @Override public void updateVotePartyBossBar(int current, int required) {}
        @Override public void reloadBossBar() {}
    }

    private static final class MockPlayer implements PlatformPlayer {
        private final UUID uuid;
        private final String name;
        private String currentServer;

        private MockPlayer(UUID uuid, String name, String currentServer) {
            this.uuid = uuid;
            this.name = name;
            this.currentServer = currentServer;
        }

        @Override public UUID getUniqueId() { return uuid; }
        @Override public String getName() { return name; }
        @Override public void sendMessage(String legacyColoredMessage) {}
        @Override public boolean hasPermission(String permission) { return false; }
        @Override public boolean isPlayer() { return true; }
        @Override public boolean isOnline() { return true; }
        @Override public String getCurrentServerName() { return currentServer; }
        @Override public void sendClickableUrl(String prefixLegacy, String buttonLegacy, String hoverLegacy, String url, String fallbackLabel) {}
        @Override public void sendTitle(String titleLegacy, String subtitleLegacy, int fadeInTicks, int stayTicks, int fadeOutTicks) {}
        @Override public void playCelebrationEffects() {}
    }
}
