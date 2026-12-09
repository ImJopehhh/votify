package net.mappleproject.votify.database;

import net.mappleproject.votify.platform.ConfigTemplateInstaller;
import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.platform.YamlConfigAdapter;
import net.mappleproject.votify.service.VotePartyClaimCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseAndConfigTest {

    @TempDir
    Path tempDir;

    @Test
    void sqlitePopPendingRewardsAndAtomicResetLockWorkSafely() throws Exception {
        YamlConfigAdapter cfg = new YamlConfigAdapter();
        DatabaseManager db = new DatabaseManager(tempDir, cfg, Logger.getLogger("test"), DatabaseType.SQLITE);
        db.initialize();

        try {
            UUID player = UUID.randomUUID();
            db.addPendingRewards(player, List.of("command: eco give Steve 100", "item: DIAMOND 1"));

            List<String> firstPop = db.popPendingRewards(player);
            assertEquals(2, firstPop.size());

            // Second pop must be empty
            List<String> secondPop = db.popPendingRewards(player);
            assertTrue(secondPop.isEmpty());

            // Cluster reset lock allows only one winner per period
            assertTrue(db.tryAcquireResetLock("reset_lock_month", "2026-12"));
            assertFalse(db.tryAcquireResetLock("reset_lock_month", "2026-12"));
            assertTrue(db.tryAcquireResetLock("reset_lock_month", "2027-01"));
        } finally {
            db.close();
        }
    }

    @Test
    void installsProfileConfigsPreservingCommentsAndGeneratingSecrets() throws Exception {
        Path proxyDir = tempDir.resolve("proxy");
        ConfigTemplateInstaller.ensureConfigPresent(proxyDir, VotifyPlatform.EnvironmentType.PROXY_VELOCITY, Logger.getLogger("test"));
        Path proxyCfgFile = proxyDir.resolve("config.yml");
        assertTrue(Files.exists(proxyCfgFile));

        String rawText = Files.readString(proxyCfgFile);
        assertTrue(rawText.contains("#                                    STORAGE"));
        assertTrue(rawText.contains("#                           VOTE PARTY (LOCAL vs GLOBAL)"));

        YamlConfigAdapter parsed = new YamlConfigAdapter();
        parsed.load(proxyCfgFile);
        assertEquals("PROXY", parsed.getString("proxy-bridge.role", ""));
        assertTrue(parsed.getString("proxy-bridge.shared-secret", "").length() >= 48);
        assertTrue(parsed.getString("votifier.built-in.tokens.default", "").length() >= 26);

        Path backendDir = tempDir.resolve("backend");
        ConfigTemplateInstaller.ensureConfigPresent(backendDir, VotifyPlatform.EnvironmentType.BRIDGED_BACKEND, Logger.getLogger("test"));
        YamlConfigAdapter backendCfg = new YamlConfigAdapter();
        backendCfg.load(backendDir.resolve("config.yml"));
        assertEquals("BACKEND", backendCfg.getString("proxy-bridge.role", ""));
        assertFalse(backendCfg.getBoolean("votifier.built-in.enabled", true));
    }

    @Test
    void votePartyClaimCacheBlocksDoubleClaims() {
        VotePartyClaimCache cache = new VotePartyClaimCache(100, 60_000L);
        UUID player = UUID.randomUUID();
        assertTrue(cache.markIfUnclaimed("party-1", player));
        assertFalse(cache.markIfUnclaimed("party-1", player));
        assertTrue(cache.markIfUnclaimed("party-2", player));
    }
}
