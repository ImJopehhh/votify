package net.mappleproject.votify;

import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.bridge.HmacSigner;
import net.mappleproject.votify.bridge.NonceReplayCache;
import net.mappleproject.votify.commands.VotifyAdminCommandCore;
import net.mappleproject.votify.commands.VotifyCommandCore;
import net.mappleproject.votify.database.DataMigrator;
import net.mappleproject.votify.database.DatabaseManager;
import net.mappleproject.votify.database.DatabaseType;
import net.mappleproject.votify.platform.CancellableTask;
import net.mappleproject.votify.platform.ConfigTemplateInstaller;
import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.platform.YamlConfigAdapter;
import net.mappleproject.votify.service.UpdateCheckerService;
import net.mappleproject.votify.service.VoteDataService;
import net.mappleproject.votify.service.VotePartyClaimCache;
import net.mappleproject.votify.service.VoteProcessingService;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;
import net.mappleproject.votify.util.DiscordWebhookManager;
import net.mappleproject.votify.votifier.BuiltInVotifierServer;
import net.mappleproject.votify.votifier.IncomingVoteRateLimiter;
import net.mappleproject.votify.votifier.VoteReplayCache;
import net.mappleproject.votify.votifier.VotifierKeyManager;
import net.mappleproject.votify.votifier.VotifierProtocolParser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Platform-neutral Votify lifecycle orchestrator shared by Bukkit (Paper/Folia/Purpur/Spigot/CraftBukkit),
 * Velocity, and BungeeCord.
 */
public class VotifyCore {

    public enum ReceiverMode {
        EXTERNAL_VOTIFIER,
        BUILT_IN,
        BRIDGED_BACKEND,
        DISABLED,
        BIND_FAILED
    }

    private final VotifyPlatform platform;
    private final YamlConfigAdapter config = new YamlConfigAdapter();
    private final YamlConfigAdapter voteRewardsConfig = new YamlConfigAdapter();
    private final Path configPath;
    private final Path voteRewardsPath;

    private DatabaseManager databaseManager;
    private VoteDataService voteDataService;
    private VoteProcessingService voteProcessingService;
    private UpdateCheckerService updateCheckerService;
    private DiscordWebhookManager webhookManager;
    private VotifyCommandCore votifyCommandCore;
    private VotifyAdminCommandCore votifyAdminCommandCore;

    private final NonceReplayCache nonceReplayCache = new NonceReplayCache(10_000, 60_000L);
    private final VotePartyClaimCache votePartyClaimCache = new VotePartyClaimCache(10_000, 300_000L);

    private ReceiverMode receiverMode = ReceiverMode.DISABLED;
    private BuiltInVotifierServer builtInVotifierServer;
    private VotifierKeyManager votifierKeyManager;
    private IncomingVoteRateLimiter voteRateLimiter;
    private String lastVotifierBindError = "";
    private CancellableTask resetTask;

    public VotifyCore(VotifyPlatform platform) {
        this.platform = platform;
        this.configPath = platform.getDataDirectory().resolve("config.yml");
        this.voteRewardsPath = platform.getDataDirectory().resolve("voterewards.yml");
    }

    public void enable() {
        try {
            ConfigTemplateInstaller.ensureConfigPresent(platform.getDataDirectory(), platform.getEnvironmentType(), platform.getLogger());
            ConfigTemplateInstaller.ensureResourcePresent(platform.getDataDirectory(), "voterewards.yml");
            config.load(configPath);
            voteRewardsConfig.load(voteRewardsPath);
        } catch (IOException e) {
            platform.getLogger().severe("Failed to load Votify configuration: " + e.getMessage());
        }

        initializeDatabase();

        this.voteDataService = new VoteDataService(this);
        this.webhookManager = new DiscordWebhookManager(this);
        this.voteProcessingService = new VoteProcessingService(this);
        this.updateCheckerService = new UpdateCheckerService(this);
        this.votifyCommandCore = new VotifyCommandCore(this);
        this.votifyAdminCommandCore = new VotifyAdminCommandCore(this);

        if (isBridgeActive() && !HmacSigner.isValidSecret(config.getString("proxy-bridge.shared-secret", ""))) {
            platform.getLogger().severe("==================================================================");
            platform.getLogger().severe("[Bridge Lockdown] proxy-bridge.enabled is true, but shared-secret");
            platform.getLogger().severe("is empty or shorter than 32 chars. All bridge frames will be rejected!");
            platform.getLogger().severe("==================================================================");
        }

        initializeVoteReceiver();

        this.resetTask = platform.getScheduler().runAsyncRepeating(() -> {
            if (voteDataService != null) {
                voteDataService.checkMonthlyReset();
                voteDataService.checkWeeklyReset();
            }
        }, 18000L, 18000L);

        platform.getLogger().info("Votify v" + platform.getPluginVersion() + " enabled on " + platform.getPlatformLabel() + ".");
        this.updateCheckerService.checkForUpdatesAsync(true);
    }

    public void disable() {
        if (resetTask != null) {
            resetTask.cancel();
            resetTask = null;
        }
        stopBuiltInVotifierServer();
        if (voteDataService != null) {
            voteDataService.saveVoteDataSync();
        }
        if (databaseManager != null) {
            databaseManager.close();
            databaseManager = null;
        }
        platform.getLogger().info("Votify has been disabled.");
    }

    public void reload() {
        try {
            config.load(configPath);
            voteRewardsConfig.load(voteRewardsPath);
        } catch (IOException e) {
            platform.getLogger().warning("Failed to reload configs: " + e.getMessage());
        }
        if (voteDataService != null) {
            voteDataService.reloadVoteData();
        }
        initializeVoteReceiver();
        platform.reloadBossBar();
    }

    private void initializeDatabase() {
        DatabaseType type = DatabaseType.fromConfig(config.getString("storage.type", "SQLITE"));
        if (type == DatabaseType.YAML) {
            this.databaseManager = null;
            return;
        }
        try {
            this.databaseManager = new DatabaseManager(platform.getDataDirectory(), config, platform.getLogger(), type);
            this.databaseManager.initialize();
            platform.getLogger().info("Successfully initialized " + type + " storage engine!");
            DataMigrator.migrateIfNecessary(platform, this.databaseManager);
        } catch (Exception e) {
            platform.getLogger().severe("Failed to initialize " + type + " database! Falling back to YAML storage: " + e.getMessage());
            if (this.databaseManager != null) {
                this.databaseManager.close();
                this.databaseManager = null;
            }
        }
    }

    public void initializeVoteReceiver() {
        stopBuiltInVotifierServer();
        this.lastVotifierBindError = "";

        if (platform.getEnvironmentType() == VotifyPlatform.EnvironmentType.BRIDGED_BACKEND && isBridgeActive()) {
            this.receiverMode = ReceiverMode.BRIDGED_BACKEND;
            platform.getLogger().info("Running in Proxy Bridge Backend mode. Built-in Votifier port stays closed.");
            return;
        }

        if (platform.isExternalVotifierPresent()) {
            this.receiverMode = ReceiverMode.EXTERNAL_VOTIFIER;
            platform.getLogger().info("External Votifier/NuVotifier detected. Using external listener (priority above built-in listener).");
            return;
        }

        if (!config.getBoolean("votifier.built-in.enabled", true)) {
            this.receiverMode = ReceiverMode.DISABLED;
            platform.getLogger().warning("No external Votifier found and votifier.built-in.enabled is false. Incoming votes will not be received.");
            return;
        }

        String host = config.getString("votifier.built-in.host", "0.0.0.0");
        int port = config.getInt("votifier.built-in.port", 8192);
        boolean allowV1 = !config.getBoolean("votifier.built-in.disable-v1", false);
        int maxConnections = BuiltInVotifierServer.resolveAdaptiveMaxConnections(
                config.getString("votifier.built-in.max-connections", "auto"));
        int rateLimitPerMinute = config.getInt("votifier.built-in.rate-limit-per-minute", 30);
        long maxSkewSeconds = config.getLong("votifier.built-in.max-timestamp-skew-seconds", 300L);

        Map<String, String> tokens = new HashMap<>();
        for (String key : config.getKeys("votifier.built-in.tokens")) {
            tokens.put(key, config.getString("votifier.built-in.tokens." + key, ""));
        }

        try {
            Path rsaDir = platform.getDataDirectory().resolve("rsa");
            this.votifierKeyManager = new VotifierKeyManager(rsaDir, tokens);
            this.votifierKeyManager.loadOrGenerateKeys();

            String configuredDefault = config.getString("votifier.built-in.tokens.default", "").trim();
            String activeDefault = this.votifierKeyManager.getOrGenerateDefaultToken();
            if (configuredDefault.length() < 16) {
                config.set("votifier.built-in.tokens.default", activeDefault);
                saveConfig();
                platform.getLogger().info("Generated a secure default Votifier v2 token in config.yml.");
            }

            VoteReplayCache replayCache = new VoteReplayCache(10_000, 600_000L);
            this.voteRateLimiter = new IncomingVoteRateLimiter(rateLimitPerMinute, 60_000L);
            VotifierProtocolParser parser = new VotifierProtocolParser(
                    this.votifierKeyManager,
                    replayCache,
                    allowV1,
                    Math.max(0L, maxSkewSeconds) * 1000L
            );

            this.builtInVotifierServer = new BuiltInVotifierServer(
                    host,
                    port,
                    maxConnections,
                    3000,
                    5000,
                    parser,
                    this.voteRateLimiter,
                    packet -> voteProcessingService.handleIncomingVote(packet.username(), packet.serviceName(), packet.address()),
                    msg -> platform.getLogger().info(msg),
                    msg -> platform.getLogger().warning(msg)
            );
            this.builtInVotifierServer.start();
            this.receiverMode = ReceiverMode.BUILT_IN;
        } catch (Exception e) {
            this.receiverMode = ReceiverMode.BIND_FAILED;
            this.lastVotifierBindError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            platform.getLogger().severe("Failed to start built-in Votifier listener on " + host + ":" + port + ": " + this.lastVotifierBindError);
        }
    }

    private void stopBuiltInVotifierServer() {
        if (builtInVotifierServer != null) {
            builtInVotifierServer.stop();
            builtInVotifierServer = null;
        }
    }

    public void saveConfig() {
        try {
            config.save(configPath);
        } catch (IOException e) {
            platform.getLogger().warning("Could not save config.yml: " + e.getMessage());
        }
    }

    public void saveVoteRewardsConfig() {
        try {
            voteRewardsConfig.save(voteRewardsPath);
        } catch (IOException e) {
            platform.getLogger().warning("Could not save voterewards.yml: " + e.getMessage());
        }
    }

    public boolean isBridgeActive() {
        return config.getBoolean("proxy-bridge.enabled", false);
    }

    public String getMessage(String key) {
        String raw = config.getString("messages." + key, "");
        if (raw == null || raw.isEmpty()) return "";
        String prefix = config.getString("messages.prefix", ChatUI.BRAND_PREFIX);
        return ColorUtil.colorize(raw.replace("%prefix%", prefix));
    }

    public String getStorageTypeName() {
        if (databaseManager == null) {
            return "YAML";
        }
        return databaseManager.getDatabaseType().name();
    }

    public String getReceiverModeChartLabel() {
        return switch (receiverMode) {
            case EXTERNAL_VOTIFIER -> "External Votifier";
            case BUILT_IN -> "Built-in Listener";
            case BRIDGED_BACKEND -> "Proxy Bridge";
            case BIND_FAILED, DISABLED -> "Disabled";
        };
    }

    public String getVoteSitesCountBucket() {
        int count = config.getKeys("vote-sites").size();
        if (count == 0) return "0";
        if (count <= 2) return "1-2";
        if (count <= 5) return "3-5";
        return "6+";
    }

    public VotifyPlatform getPlatform() {
        return platform;
    }

    public YamlConfigAdapter getConfig() {
        return config;
    }

    public YamlConfigAdapter getVoteRewardsConfig() {
        return voteRewardsConfig;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public VoteDataService getVoteDataService() {
        return voteDataService;
    }

    public VoteProcessingService getVoteProcessingService() {
        return voteProcessingService;
    }

    public UpdateCheckerService getUpdateCheckerService() {
        return updateCheckerService;
    }

    public DiscordWebhookManager getWebhookManager() {
        return webhookManager;
    }

    public VotifyCommandCore getVotifyCommandCore() {
        return votifyCommandCore;
    }

    public VotifyAdminCommandCore getVotifyAdminCommandCore() {
        return votifyAdminCommandCore;
    }

    public NonceReplayCache getNonceReplayCache() {
        return nonceReplayCache;
    }

    public VotePartyClaimCache getVotePartyClaimCache() {
        return votePartyClaimCache;
    }

    public ReceiverMode getReceiverMode() {
        return receiverMode;
    }

    public BuiltInVotifierServer getBuiltInVotifierServer() {
        return builtInVotifierServer;
    }

    public VotifierKeyManager getVotifierKeyManager() {
        return votifierKeyManager;
    }

    public IncomingVoteRateLimiter getVoteRateLimiter() {
        return voteRateLimiter;
    }

    public String getLastVotifierBindError() {
        return lastVotifierBindError;
    }
}
