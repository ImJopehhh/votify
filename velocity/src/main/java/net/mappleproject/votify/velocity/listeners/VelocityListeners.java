package net.mappleproject.votify.velocity.listeners;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;
import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.velocity.VotifyVelocityPlugin;
import net.mappleproject.votify.velocity.platform.VelocityPlatformPlayer;

/**
 * Enforces Proxy anti-spoof for 'votify:bridge', flushes queued rewards on server enter,
 * and manages global Adventure BossBar lifecycle.
 */
public class VelocityListeners {

    private final VotifyVelocityPlugin plugin;

    public VelocityListeners(VotifyVelocityPlugin plugin) {
        this.plugin = plugin;
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!BridgeConstants.CHANNEL.equals(event.getIdentifier().getId())) {
            return;
        }
        // Always mark bridge messages handled so raw frames never traverse client <-> backend
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (event.getSource() instanceof Player player) {
            plugin.getPlatformAdapter().getLogger().warning("[Security] Dropped spoofed votify:bridge message from client "
                    + player.getUsername() + " (" + player.getRemoteAddress() + ").");
        }
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        Player player = event.getPlayer();
        player.getCurrentServer().ifPresent(conn -> {
            String serverName = conn.getServerInfo().getName();
            plugin.getCore().getVoteProcessingService().onProxyPlayerServerConnected(
                    player.getUniqueId(),
                    player.getUsername(),
                    serverName
            );
        });
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        plugin.getPlatformAdapter().addPlayerToBossBar(event.getPlayer());
        plugin.getCore().getUpdateCheckerService().notifyAdminIfOutdated(new VelocityPlatformPlayer(event.getPlayer()));
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        plugin.getPlatformAdapter().removePlayerFromBossBar(event.getPlayer());
    }
}
