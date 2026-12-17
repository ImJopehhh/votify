package net.mappleproject.votify.bungee;

import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.bungee.commands.BungeeCommands;
import net.mappleproject.votify.bungee.listeners.BungeeListeners;
import net.mappleproject.votify.bungee.listeners.BungeeVotifierHook;
import net.mappleproject.votify.bungee.platform.BungeePlatformAdapter;
import net.md_5.bungee.api.plugin.Plugin;
import org.bstats.bungeecord.Metrics;
import org.bstats.charts.SimplePie;
import org.bstats.charts.SingleLineChart;

/**
 * BungeeCord (1.21+) entrypoint for Votify.
 */
public final class VotifyBungeePlugin extends Plugin {

    private static final int BSTATS_PLUGIN_ID = 35953;

    private BungeePlatformAdapter platformAdapter;
    private VotifyCore core;

    @Override
    public void onEnable() {
        getProxy().registerChannel(BridgeConstants.CHANNEL);

        this.platformAdapter = new BungeePlatformAdapter(this);
        this.core = new VotifyCore(platformAdapter);
        this.core.enable();

        if (platformAdapter.isExternalVotifierPresent()
                && core.getReceiverMode() == VotifyCore.ReceiverMode.EXTERNAL_VOTIFIER) {
            getProxy().getPluginManager().registerListener(this, new BungeeVotifierHook(this));
        }

        getProxy().getPluginManager().registerListener(this, new BungeeListeners(this));
        getProxy().getPluginManager().registerCommand(this, BungeeCommands.createPlayerCommand(this));
        getProxy().getPluginManager().registerCommand(this, BungeeCommands.createAdminCommand(this));

        registerMetrics();
        core.getUpdateCheckerService().markStartupCompleted();
    }

    @Override
    public void onDisable() {
        getProxy().unregisterChannel(BridgeConstants.CHANNEL);
        if (core != null) {
            core.disable();
        }
        if (platformAdapter != null) {
            platformAdapter.shutdown();
        }
    }

    private void registerMetrics() {
        try {
            Metrics metrics = new Metrics(this, BSTATS_PLUGIN_ID);
            metrics.addCustomChart(new SimplePie("storage_type", () -> core.getStorageTypeName()));
            metrics.addCustomChart(new SimplePie("votifier_mode", () -> core.getReceiverModeChartLabel()));
            metrics.addCustomChart(new SimplePie("proxy_bridge", () -> core.isBridgeActive() ? "Enabled" : "Disabled"));
            metrics.addCustomChart(new SimplePie("voteparty_scope", () -> core.getConfig().getString("voteparty.scope", "LOCAL").toUpperCase()));
            metrics.addCustomChart(new SingleLineChart("votes_processed", () -> core.getVoteProcessingService().consumeMetricsVoteCount()));
            metrics.addCustomChart(new SimplePie("vote_sites_count", () -> core.getVoteSitesCountBucket()));
        } catch (Throwable t) {
            getLogger().warning("Failed to initialize bStats metrics for BungeeCord: " + t.getMessage());
        }
    }

    public VotifyCore getCore() {
        return core;
    }

    public BungeePlatformAdapter getPlatformAdapter() {
        return platformAdapter;
    }
}
