package net.mappleproject.votify;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import net.mappleproject.votify.commands.VotifyAdminCommand;
import net.mappleproject.votify.commands.VotifyCommand;
import net.mappleproject.votify.data.VoteDataHandler;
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

import java.io.File;
import java.io.IOException;

public final class Votify extends JavaPlugin {

    private static Votify instance;
    private FileConfiguration voteRewardsConfig;
    private File voteRewardsFile;
    private VoteDataHandler voteDataHandler;
    private VoteListener voteListener;
    private DiscordWebhookManager webhookManager;
    private DatabaseManager databaseManager;
    private ChatPromptManager chatPromptManager;
    private VotePartyBossBar bossBar;

    @Override
    public void onEnable() {
        instance = this;

        // Check for Votifier/NuVotifier
        if (getServer().getPluginManager().getPlugin("Votifier") == null && 
            getServer().getPluginManager().getPlugin("NuVotifier") == null) {
            getLogger().severe("Votifier or NuVotifier not found! Votify requires one of them to function.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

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

        // Listeners
        this.voteListener = new VoteListener(this);
        getServer().getPluginManager().registerEvents(voteListener, this);
        getServer().getPluginManager().registerEvents(new GuiListener(), this);
        getServer().getPluginManager().registerEvents(new JoinListener(this), this);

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
