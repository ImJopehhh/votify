package net.mappleproject.votify.bungee.listeners;

import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.bungee.VotifyBungeePlugin;
import net.mappleproject.votify.bungee.platform.BungeePlatformPlayer;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.ServerConnectedEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;

/**
 * Enforces anti-spoof dropping for client-origin 'votify:bridge' packets
 * and triggers delayed queue flush when players join a gameplay backend.
 */
public class BungeeListeners implements Listener {

    private final VotifyBungeePlugin plugin;

    public BungeeListeners(VotifyBungeePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPluginMessage(PluginMessageEvent event) {
        if (!BridgeConstants.CHANNEL.equals(event.getTag())) {
            return;
        }
        event.setCancelled(true);
        if (event.getSender() instanceof ProxiedPlayer player) {
            plugin.getLogger().warning("[Security] Dropped spoofed votify:bridge message from client "
                    + player.getName() + " (" + player.getSocketAddress() + ").");
        }
    }

    @EventHandler
    public void onServerConnected(ServerConnectedEvent event) {
        ProxiedPlayer player = event.getPlayer();
        if (event.getServer() == null || event.getServer().getInfo() == null) {
            return;
        }
        plugin.getCore().getVoteProcessingService().onProxyPlayerServerConnected(
                player.getUniqueId(),
                player.getName(),
                event.getServer().getInfo().getName()
        );
        plugin.getCore().getUpdateCheckerService().notifyAdminIfOutdated(new BungeePlatformPlayer(player));
    }
}
