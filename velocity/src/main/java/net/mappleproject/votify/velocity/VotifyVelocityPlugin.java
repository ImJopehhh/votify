package net.mappleproject.votify.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.velocity.commands.VelocityCommands;
import net.mappleproject.votify.velocity.listeners.VelocityListeners;
import net.mappleproject.votify.velocity.listeners.VelocityVotifierHook;
import net.mappleproject.votify.velocity.platform.VelocityPlatformAdapter;
import org.bstats.charts.SimplePie;
import org.bstats.charts.SingleLineChart;
import org.bstats.velocity.Metrics;
import org.slf4j.Logger;

import java.nio.file.Path;

@Plugin(
        id = "votify",
        name = "Votify",
        version = "1.2.1",
        description = "High-performance multi-platform voter reward plugin.",
        authors = {"ImJopeh"},
        dependencies = {
                @Dependency(id = "nuvotifier", optional = true),
                @Dependency(id = "votifier", optional = true),
                @Dependency(id = "floodgate", optional = true)
        }
)
public class VotifyVelocityPlugin {

    private static final int BSTATS_PLUGIN_ID = 35954;

    private final ProxyServer server;
    private final Logger logger;
    private final Path dataDir;
    private final Metrics.Factory metricsFactory;

    private VelocityPlatformAdapter platformAdapter;
    private VotifyCore core;

    @Inject
    public VotifyVelocityPlugin(
            ProxyServer server,
            Logger logger,
            @DataDirectory Path dataDir,
            Metrics.Factory metricsFactory
    ) {
        this.server = server;
        this.logger = logger;
        this.dataDir = dataDir;
        this.metricsFactory = metricsFactory;
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        server.getChannelRegistrar().register(MinecraftChannelIdentifier.from(BridgeConstants.CHANNEL));

        this.platformAdapter = new VelocityPlatformAdapter(this, server, logger, dataDir);
        this.core = new VotifyCore(platformAdapter);
        this.core.enable();

        if (platformAdapter.isExternalVotifierPresent()
                && core.getReceiverMode() == VotifyCore.ReceiverMode.EXTERNAL_VOTIFIER) {
            VelocityVotifierHook.tryRegister(this, server, core);
        }

        server.getEventManager().register(this, new VelocityListeners(this));

        CommandManager cm = server.getCommandManager();
        cm.register(cm.metaBuilder("votifyproxy").aliases("vp", "vproxy").plugin(this).build(),
                VelocityCommands.createPlayerCommand(this));
        cm.register(cm.metaBuilder("votifyproxyadmin").aliases("vpa", "vpadmin").plugin(this).build(),
                VelocityCommands.createAdminCommand(this));

        registerMetrics();
        core.getUpdateCheckerService().markStartupCompleted();
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (core != null) {
            core.disable();
        }
        if (platformAdapter != null) {
            platformAdapter.shutdown();
        }
    }

    private void registerMetrics() {
        try {
            Metrics metrics = metricsFactory.make(this, BSTATS_PLUGIN_ID);
            metrics.addCustomChart(new SimplePie("storage_type", () -> core.getStorageTypeName()));
            metrics.addCustomChart(new SimplePie("votifier_mode", () -> core.getReceiverModeChartLabel()));
            metrics.addCustomChart(new SimplePie("proxy_bridge", () -> core.isBridgeActive() ? "Enabled" : "Disabled"));
            metrics.addCustomChart(new SimplePie("voteparty_scope", () -> core.getConfig().getString("voteparty.scope", "LOCAL").toUpperCase()));
            metrics.addCustomChart(new SingleLineChart("votes_processed", () -> core.getVoteProcessingService().consumeMetricsVoteCount()));
            metrics.addCustomChart(new SimplePie("vote_sites_count", () -> core.getVoteSitesCountBucket()));
        } catch (Throwable t) {
            logger.warn("Failed to initialize bStats metrics for Velocity: {}", t.getMessage());
        }
    }

    public VotifyCore getCore() {
        return core;
    }

    public VelocityPlatformAdapter getPlatformAdapter() {
        return platformAdapter;
    }
}
