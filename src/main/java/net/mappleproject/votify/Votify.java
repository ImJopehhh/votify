package net.mappleproject.votify;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import net.mappleproject.votify.commands.VotifyAdminCommand;
import net.mappleproject.votify.commands.VotifyCommand;
import net.mappleproject.votify.data.VoteDataHandler;
import net.mappleproject.votify.listeners.ExternalVotifierHook;
import net.mappleproject.votify.listeners.GuiListener;
import net.mappleproject.votify.listeners.JoinListener;
import net.mappleproject.votify.listeners.VoteListener;
import net.mappleproject.votify.placeholders.VotifyExpansion;
import net.mappleproject.votify.util.DiscordWebhookManager;

import net.mappleproject.votify.database.DataMigrator;
import net.mappleproject.votify.database.DatabaseManager;
import net.mappleproject.votify.util.ChatPromptManager;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;
import net.mappleproject.votify.util.VotePartyBossBar;
import net.mappleproject.votify.votifier.BuiltInVotifierServer;
import net.mappleproject.votify.votifier.IncomingVoteRateLimiter;
import net.mappleproject.votify.votifier.VoteReplayCache;
import net.mappleproject.votify.votifier.VotifierKeyManager;
import net.mappleproject.votify.votifier.VotifierProtocolParser;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public final class Votify extends JavaPlugin {

    public enum ReceiverMode {
        EXTERNAL_VOTIFIER,
        BUILT_IN,
        DISABLED,
        BIND_FAILED
    }

    private static Votify instance;
    private FileConfiguration voteRewardsConfig;
    private File voteRewardsFile;
    private VoteDataHandler voteDataHandler;
    private VoteListener voteListener;
    private DiscordWebhookManager webhookManager;
    private DatabaseManager databaseManager;
    private ChatPromptManager chatPromptManager;
    private VotePartyBossBar bossBar;

    private ReceiverMode receiverMode = ReceiverMode.DISABLED;
    private boolean externalHookRegistered = false;
    private BuiltInVotifierServer builtInVotifierServer;
    private VotifierKeyManager votifierKeyManager;
    private IncomingVoteRateLimiter voteRateLimiter;
    private String lastVotifierBindError = "";

    @Override
    public void onEnable() {
        instance = this;

        // Configuration
        saveDefaultConfig();
        createVoteRewardsConfig();

        // Chat Prompt Manager
        this.chatPromptManager = new ChatPromptManager(this);

        // Database / Storage
        if (getConfig().getString("storage.type", "SQLITE").equalsIgnoreCase("SQLITE")) {
            try {
                this.databaseManager = new DatabaseManager(this);
                this.databaseManager.initialize();
                getLogger().info("Successfully initialized SQLite database!");
                DataMigrator.migrateIfNecessary(this, databaseManager);
            } catch (Exception e) {
                getLogger().severe("Failed to initialize SQLite database! Falling back to YAML storage: " + e.getMessage());
                this.databaseManager = null;
            }
        }

        // Data
        this.voteDataHandler = new VoteDataHandler(this);

        // Discord Webhook
        this.webhookManager = new DiscordWebhookManager(this);

        // Vote Party BossBar
        this.bossBar = new VotePartyBossBar(this);

        // Core Vote Handler & Listeners
        this.voteListener = new VoteListener(this);
        getServer().getPluginManager().registerEvents(new GuiListener(), this);
        getServer().getPluginManager().registerEvents(new JoinListener(this), this);

        // Dual-Mode Vote Receiver (External Votifier/NuVotifier priority > Built-in TCP Listener)
        initializeVoteReceiver();

        // Commands
        VotifyCommand votifyCommand = new VotifyCommand(this);
        getCommand("votify").setExecutor(votifyCommand);
        getCommand("votify").setTabCompleter(votifyCommand);

        VotifyAdminCommand votifyAdminCommand = new VotifyAdminCommand(this);
        getCommand("votifyadmin").setExecutor(votifyAdminCommand);
        getCommand("votifyadmin").setTabCompleter(votifyAdminCommand);

        // PlaceholderAPI
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new VotifyExpansion(this).register();
            getLogger().info("Successfully hooked into PlaceholderAPI!");
        }

        // Schedule periodic check for monthly and weekly resets (every 15 minutes = 18000 ticks)
        getServer().getScheduler().runTaskTimerAsynchronously(this, () -> {
            if (voteDataHandler != null) {
                voteDataHandler.checkMonthlyReset();
                voteDataHandler.checkWeeklyReset();
            }
        }, 18000L, 18000L);

        getLogger().info("Votify has been enabled!");
    }

    @Override
    public void onDisable() {
        stopBuiltInVotifierServer();
        if (bossBar != null) {
            bossBar.cleanup();
        }
        if (voteDataHandler != null) {
            voteDataHandler.saveVoteDataSync();
        }
        if (databaseManager != null) {
            databaseManager.close();
        }
        getLogger().info("Votify has been disabled!");
    }

    public void reloadVoteReceiver() {
        initializeVoteReceiver();
    }

    private void initializeVoteReceiver() {
        stopBuiltInVotifierServer();
        this.lastVotifierBindError = "";

        boolean hasExternal = getServer().getPluginManager().getPlugin("Votifier") != null
                || getServer().getPluginManager().getPlugin("NuVotifier") != null;

        if (hasExternal) {
            if (!externalHookRegistered) {
                getServer().getPluginManager().registerEvents(new ExternalVotifierHook(this), this);
                externalHookRegistered = true;
            }
            this.receiverMode = ReceiverMode.EXTERNAL_VOTIFIER;
            getLogger().info("External Votifier/NuVotifier detected. Using external listener (priority above built-in listener).");
            return;
        }

        if (!getConfig().getBoolean("votifier.built-in.enabled", true)) {
            this.receiverMode = ReceiverMode.DISABLED;
            getLogger().warning("No Votifier/NuVotifier plugin found and votifier.built-in.enabled is false. Incoming votes will not be received.");
            return;
        }

        String host = getConfig().getString("votifier.built-in.host", "0.0.0.0");
        int port = getConfig().getInt("votifier.built-in.port", 8192);
        boolean allowV1 = !getConfig().getBoolean("votifier.built-in.disable-v1", false);
        int maxConnections = getConfig().getInt("votifier.built-in.max-connections", 32);
        int rateLimitPerMinute = getConfig().getInt("votifier.built-in.rate-limit-per-minute", 30);
        long maxSkewSeconds = getConfig().getLong("votifier.built-in.max-timestamp-skew-seconds", 300L);

        Map<String, String> tokens = new HashMap<>();
        ConfigurationSection tokenSection = getConfig().getConfigurationSection("votifier.built-in.tokens");
        if (tokenSection != null) {
            for (String key : tokenSection.getKeys(false)) {
                tokens.put(key, tokenSection.getString(key, ""));
            }
        }

        try {
            File rsaDir = new File(getDataFolder(), "rsa");
            this.votifierKeyManager = new VotifierKeyManager(rsaDir.toPath(), tokens);
            this.votifierKeyManager.loadOrGenerateKeys();

            String configuredDefault = getConfig().getString("votifier.built-in.tokens.default", "").trim();
            String activeDefault = this.votifierKeyManager.getOrGenerateDefaultToken();
            if (configuredDefault.length() < 16) {
                getConfig().set("votifier.built-in.tokens.default", activeDefault);
                saveConfig();
                getLogger().info("Generated a secure default Votifier v2 token in config.yml.");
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
                    packet -> voteListener.handleIncomingVote(packet.username(), packet.serviceName(), packet.address()),
                    msg -> getLogger().info(msg),
                    msg -> getLogger().warning(msg)
            );
            this.builtInVotifierServer.start();
            this.receiverMode = ReceiverMode.BUILT_IN;
        } catch (Exception e) {
            this.receiverMode = ReceiverMode.BIND_FAILED;
            this.lastVotifierBindError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            getLogger().severe("Failed to start built-in Votifier listener on " + host + ":" + port + ": " + this.lastVotifierBindError);
        }
    }

    private void stopBuiltInVotifierServer() {
        if (builtInVotifierServer != null) {
            builtInVotifierServer.stop();
            builtInVotifierServer = null;
        }
    }

    private void createVoteRewardsConfig() {
        voteRewardsFile = new File(getDataFolder(), "voterewards.yml");
        if (!voteRewardsFile.exists()) {
            saveResource("voterewards.yml", false);
        }
        voteRewardsConfig = YamlConfiguration.loadConfiguration(voteRewardsFile);
    }

    public FileConfiguration getVoteRewardsConfig() {
        return voteRewardsConfig;
    }

    public void reloadVoteRewardsConfig() {
        if (voteRewardsFile == null) {
            voteRewardsFile = new File(getDataFolder(), "voterewards.yml");
        }
        voteRewardsConfig = YamlConfiguration.loadConfiguration(voteRewardsFile);
        reloadConfig();
    }

    public void saveVoteRewardsConfig() {
        try {
            voteRewardsConfig.save(voteRewardsFile);
        } catch (IOException e) {
            getLogger().severe("Could not save voterewards.yml!");
            e.printStackTrace();
        }
    }

    public VoteDataHandler getVoteDataHandler() {
        return voteDataHandler;
    }

    public VoteListener getVoteListener() {
        return voteListener;
    }

    public DiscordWebhookManager getWebhookManager() {
        return webhookManager;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public ChatPromptManager getChatPromptManager() {
        return chatPromptManager;
    }

    public VotePartyBossBar getBossBar() {
        return bossBar;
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

    public String getMessage(String key) {
        String raw = getConfig().getString("messages." + key, "");
        if (raw == null || raw.isEmpty()) return "";
        String prefix = getConfig().getString("messages.prefix", ChatUI.BRAND_PREFIX);
        return ColorUtil.colorize(raw.replace("%prefix%", prefix));
    }

    public static Votify getInstance() {
        return instance;
    }
}
