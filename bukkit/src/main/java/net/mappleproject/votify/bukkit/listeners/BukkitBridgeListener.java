package net.mappleproject.votify.bukkit.listeners;

import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * Receives HMAC-SHA256 signed proxy-to-backend frames on 'votify:bridge'.
 */
public class BukkitBridgeListener implements PluginMessageListener {

    private final VotifyBukkitPlugin plugin;

    public BukkitBridgeListener(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!BridgeConstants.CHANNEL.equals(channel) || message == null) {
            return;
        }
        plugin.getCore().getVoteProcessingService().handleBackendBridgeFrame(message);
    }
}
