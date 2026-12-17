package net.mappleproject.votify.service;

import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.platform.CancellableTask;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.platform.PlatformScheduler;
import net.mappleproject.votify.platform.VotifyPlatform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void detectsNewerVersionsIncludingSnapshotsAndDevBuilds() {
        assertTrue(UpdateCheckerService.isNewerVersion("1.2.1", "1.2.0"));
        assertTrue(UpdateCheckerService.isNewerVersion("v1.10.0", "1.2.1"));
        assertTrue(UpdateCheckerService.isNewerVersion("2.0.0", "1.9.9"));
        assertTrue(UpdateCheckerService.isNewerVersion("1.2.1", "1.2.1-SNAPSHOT"));

        // Dev build newer than release must NOT be marked outdated
        assertFalse(UpdateCheckerService.isNewerVersion("1.2.1", "1.2.2"));
        assertFalse(UpdateCheckerService.isNewerVersion("1.2.1", "1.3.0-SNAPSHOT"));
        assertFalse(UpdateCheckerService.isNewerVersion("1.2.1-SNAPSHOT", "1.2.1"));
        assertFalse(UpdateCheckerService.isNewerVersion("1.2.1", "1.2.1"));
    }

    @Test
    void parsesValidGithubReleaseJsonAndEnforcesStrictUrlPrefix() {
        String validJson = """
                {
                  "tag_name": "v1.2.2",
                  "html_url": "https://github.com/ImJopehhh/votify/releases/tag/v1.2.2"
                }
                """;
        UpdateCheckerService.UpdateCheckResult result = UpdateCheckerService.parseLatestRelease(validJson, "1.2.1");

        assertNull(result.errorMessage());
        assertTrue(result.hasUpdate());
        assertEquals("1.2.2", result.latestVersion());
        assertEquals("https://github.com/ImJopehhh/votify/releases/tag/v1.2.2", result.releaseUrl());

        // Arbitrary https URL not under ImJopehhh/votify/ must fall back to /releases/latest
        String foreignHttpsJson = """
                {
                  "tag_name": "v1.2.2&c&lFAKE",
                  "html_url": "https://evil.example.com/ImJopehhh/votify/releases/tag/v1.2.2"
                }
                """;
        UpdateCheckerService.UpdateCheckResult sanitized = UpdateCheckerService.parseLatestRelease(foreignHttpsJson, "1.2.1");
        assertEquals(UpdateCheckerService.DEFAULT_RELEASES_URL, sanitized.releaseUrl());
        assertFalse(sanitized.latestVersion().contains("&"));

        UpdateCheckerService.UpdateCheckResult invalidJson = UpdateCheckerService.parseLatestRelease("{bad", "1.2.1");
        assertNotNull(invalidJson.errorMessage());
        assertFalse(invalidJson.hasUpdate());
    }

    @Test
    void respectsCacheTtlPerAdminCooldownAndPostStartupLogHold() {
        StubPlatform platform = new StubPlatform(tempDir);
        VotifyCore core = new VotifyCore(platform);
        core.getConfig().set("update-checker.enabled", true);
        core.getConfig().set("update-checker.check-interval-hours", 6);
        core.getConfig().set("update-checker.notify-admins-on-join", true);
        core.getConfig().set("update-checker.notify-cooldown-minutes", 60);

        UpdateCheckerService service = new UpdateCheckerService(core);

        long t0 = 1_000_000_000L;
        UpdateCheckerService.UpdateCheckResult outdated = new UpdateCheckerService.UpdateCheckResult(
                false, "1.2.1", "1.2.2",
                "https://github.com/ImJopehhh/votify/releases/tag/v1.2.2",
                t0, null
        );

        // Cache TTL: fresh within 6 hours, stale after 6 hours
        assertTrue(service.isCacheFresh(outdated, t0 + TimeUnit.HOURS.toMillis(5)));
        assertFalse(service.isCacheFresh(outdated, t0 + TimeUnit.HOURS.toMillis(6)));

        // Post-startup log coordination: held until markStartupCompleted()
        service.dispatchStartupLog(outdated);
        assertTrue(service.isStartupLogPendingForTest());
        service.markStartupCompleted();
        assertFalse(service.isStartupLogPendingForTest());

        // Per-UUID 60-minute notification cooldown
        service.setCachedResultForTest(outdated);
        StubAdminPlayer admin = new StubAdminPlayer(UUID.randomUUID(), "ImJopeh");

        service.notifyAdminIfOutdated(admin, t0);
        int firstMessageCount = admin.messages.size();
        assertTrue(firstMessageCount > 0);

        // Within 60 minutes -> suppressed
        service.notifyAdminIfOutdated(admin, t0 + TimeUnit.MINUTES.toMillis(30));
        assertEquals(firstMessageCount, admin.messages.size());

        // After 60 minutes -> notified again
        service.notifyAdminIfOutdated(admin, t0 + TimeUnit.MINUTES.toMillis(61));
        assertTrue(admin.messages.size() > firstMessageCount);
    }

    private static final class StubAdminPlayer implements PlatformPlayer {
        private final UUID uuid;
        private final String name;
        private final List<String> messages = new ArrayList<>();

        private StubAdminPlayer(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }

        @Override public UUID getUniqueId() { return uuid; }
        @Override public String getName() { return name; }
        @Override public boolean isOnline() { return true; }
        @Override public boolean isPlayer() { return true; }
        @Override public boolean hasPermission(String permission) { return true; }
        @Override public void sendMessage(String legacyColoredMessage) { messages.add(legacyColoredMessage); }
        @Override public void sendClickableUrl(String prefixLegacy, String buttonLegacy, String hoverLegacy, String url, String fallbackLabel) { messages.add(url); }
        @Override public void sendTitle(String titleLegacy, String subtitleLegacy, int fadeInTicks, int stayTicks, int fadeOutTicks) {}
        @Override public void playCelebrationEffects() {}
        @Override public String getCurrentServerName() { return "lobby"; }
    }

    private static final class StubPlatform implements VotifyPlatform {
        private final Path dataDir;
        private final PlatformScheduler scheduler = new PlatformScheduler() {
            @Override public void runAsync(Runnable task) { task.run(); }
            @Override public CancellableTask runAsyncRepeating(Runnable task, long d, long p) {
                return new CancellableTask() {
                    @Override public void cancel() {}
                    @Override public boolean isCancelled() { return false; }
                };
            }
            @Override public void runGlobal(Runnable task) { task.run(); }
            @Override public void runForPlayer(UUID u, Runnable task) { task.run(); }
            @Override public void runForPlayerDelayed(UUID u, Runnable task, long d) { task.run(); }
        };

        private StubPlatform(Path dataDir) {
            this.dataDir = dataDir;
        }

        @Override public EnvironmentType getEnvironmentType() { return EnvironmentType.STANDALONE_BUKKIT; }
        @Override public String getPlatformLabel() { return "Stub"; }
        @Override public String getPluginVersion() { return "1.2.1"; }
        @Override public Path getDataDirectory() { return dataDir; }
        @Override public Logger getLogger() { return Logger.getLogger("UpdateCheckerTest"); }
        @Override public PlatformScheduler getScheduler() { return scheduler; }
        @Override public boolean isExternalVotifierPresent() { return false; }
        @Override public PlatformPlayer getOnlinePlayer(UUID uuid) { return null; }
        @Override public PlatformPlayer getOnlinePlayer(String name) { return null; }
        @Override public Collection<PlatformPlayer> getOnlinePlayers() { return List.of(); }
        @Override public PlayerIdentity resolveKnownPlayer(String username) { return null; }
        @Override public String resolveKnownPlayerName(UUID uuid) { return null; }
        @Override public void dispatchConsoleCommand(String command) {}
        @Override public void broadcast(String legacyColoredMessage) {}
        @Override public void executeRewardForPlayer(PlatformPlayer player, String rewardString) {}
        @Override public int getPlayerEmptyInventorySlots(PlatformPlayer player) { return 0; }
        @Override public int countRequiredItemSlots(List<String> rewardStrings) { return 0; }
        @Override public boolean sendBridgeMessage(String serverName, byte[] framedPayload) { return false; }
        @Override public boolean isServerPopulated(String serverName) { return false; }
        @Override public void updateVotePartyBossBar(int current, int required) {}
        @Override public void reloadBossBar() {}
    }
}
