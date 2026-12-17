package net.mappleproject.votify.bukkit.listeners;

import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import net.mappleproject.votify.bukkit.platform.BukkitPlatformPlayer;
import net.mappleproject.votify.util.ChatUI;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class JoinListener implements Listener {

    private final VotifyBukkitPlugin plugin;

    public JoinListener(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (plugin.getBossBar() != null) {
            plugin.getBossBar().addPlayer(event.getPlayer());
        }

        int delay = plugin.getCore().getConfig().getInt("login-delay", 5);
        plugin.getPlatformAdapter().getScheduler().runForPlayerDelayed(event.getPlayer().getUniqueId(), () -> {
            if (!event.getPlayer().isOnline()) {
                return;
            }
            BukkitPlatformPlayer sender = new BukkitPlatformPlayer(
                    event.getPlayer(),
                    plugin.getCore().getConfig().getString("server-name", "backend"));
            plugin.getCore().getVoteProcessingService().flushPendingRewards(sender);

            int rank = plugin.getCore().getVoteDataService().getUnclaimedRewardRank(event.getPlayer().getUniqueId());
            if (rank != -1) {
                ChatUI.sendHeader(sender, "VOTIFY", "TOP VOTER REWARD");
                ChatUI.sendItem(sender, "Status", "&#2ed573&lUnclaimed Reward Available");
                ChatUI.sendItem(sender, "Last Month Rank", "&#ffa502&l#" + rank);
                ChatUI.sendItem(sender, "Claim Command", "&b/votify claim");
                ChatUI.sendFooter(sender);
            }

            plugin.getCore().getUpdateCheckerService().notifyAdminIfOutdated(sender);
        }, Math.max(1L, delay * 20L));
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (plugin.getBossBar() != null) {
            plugin.getBossBar().removePlayer(event.getPlayer());
        }
    }
}
