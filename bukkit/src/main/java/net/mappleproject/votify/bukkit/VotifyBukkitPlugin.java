package net.mappleproject.votify.bukkit;

import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.bukkit.commands.BukkitVotifyAdminCommand;
import net.mappleproject.votify.bukkit.commands.BukkitVotifyCommand;
import net.mappleproject.votify.bukkit.listeners.BukkitBridgeListener;
import net.mappleproject.votify.bukkit.listeners.ExternalVotifierHook;
import net.mappleproject.votify.bukkit.listeners.GuiListener;
import net.mappleproject.votify.bukkit.listeners.JoinListener;
import net.mappleproject.votify.bukkit.placeholders.VotifyExpansion;
import net.mappleproject.votify.bukkit.platform.BukkitPlatformAdapter;
import net.mappleproject.votify.bukkit.util.ChatPromptManager;
import net.mappleproject.votify.bukkit.util.VotePartyBossBar;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bstats.charts.SingleLineChart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Bukkit / Spigot / PaperMC / Purpur / Folia entrypoint for Votify.
 */
public final class VotifyBukkitPlugin extends JavaPlugin {

    private static final int BSTATS_PLUGIN_ID = 35951;

    private BukkitPlatformAdapter platformAdapter;
    private VotifyCore core;
    private VotePartyBossBar bossBar;
    private ChatPromptManager chatPromptManager;

    @Override
    public void onEnable() {
        this.platformAdapter = new BukkitPlatformAdapter(this);
        this.core = new VotifyCore(platformAdapter);
        this.core.enable();
        this.platformAdapter.initRewardExecutor();

        this.bossBar = new VotePartyBossBar(this);
        this.chatPromptManager = new ChatPromptManager(this);

        getServer().getPluginManager().registerEvents(new GuiListener(this), this);
        getServer().getPluginManager().registerEvents(new JoinListener(this), this);

        if (platformAdapter.isExternalVotifierPresent()
                && core.getReceiverMode() == VotifyCore.ReceiverMode.EXTERNAL_VOTIFIER) {
            getServer().getPluginManager().registerEvents(new ExternalVotifierHook(this), this);
        }

        if (core.isBridgeActive()) {
            getServer().getMessenger().registerIncomingPluginChannel(this, BridgeConstants.CHANNEL, new BukkitBridgeListener(this));
            getServer().getMessenger().registerOutgoingPluginChannel(this, BridgeConstants.CHANNEL);
        }

        BukkitVotifyCommand votifyCommand = new BukkitVotifyCommand(this);
        if (getCommand("votify") != null) {
            getCommand("votify").setExecutor(votifyCommand);
            getCommand("votify").setTabCompleter(votifyCommand);
        }

        BukkitVotifyAdminCommand adminCommand = new BukkitVotifyAdminCommand(this);
        if (getCommand("votifyadmin") != null) {
            getCommand("votifyadmin").setExecutor(adminCommand);
            getCommand("votifyadmin").setTabCompleter(adminCommand);
        }

        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new VotifyExpansion(this).register();
            getLogger().info("Successfully hooked into PlaceholderAPI!");
        }

        registerMetrics();

        getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onServerLoad(ServerLoadEvent event) {
                core.getUpdateCheckerService().markStartupCompleted();
            }
        }, this);
    }

    @Override
    public void onDisable() {
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
        if (bossBar != null) {
            bossBar.cleanup();
        }
        if (core != null) {
            core.disable();
        }
    }

    private void registerMetrics() {
        try {
            Metrics metrics = new Metrics(this, BSTATS_PLUGIN_ID);
            metrics.addCustomChart(new SimplePie("storage_type", () -> core.getStorageTypeName()));
            metrics.addCustomChart(new SimplePie("votifier_mode", () -> core.getReceiverModeChartLabel()));
            metrics.addCustomChart(new SimplePie("server_platform", () -> platformAdapter.getServerPlatformName()));
            metrics.addCustomChart(new SimplePie("proxy_bridge", () -> core.isBridgeActive() ? "Enabled" : "Disabled"));
            metrics.addCustomChart(new SingleLineChart("votes_processed", () -> core.getVoteProcessingService().consumeMetricsVoteCount()));
            metrics.addCustomChart(new SimplePie("vote_sites_count", () -> core.getVoteSitesCountBucket()));
        } catch (Throwable t) {
            getLogger().warning("Failed to initialize bStats metrics: " + t.getMessage());
        }
    }

    public VotifyCore getCore() {
        return core;
    }

    public BukkitPlatformAdapter getPlatformAdapter() {
        return platformAdapter;
    }

    public VotePartyBossBar getBossBar() {
        return bossBar;
    }

    public ChatPromptManager getChatPromptManager() {
        return chatPromptManager;
    }
}
