package net.mappleproject.votify.listeners;

import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import net.mappleproject.votify.Votify;
import net.mappleproject.votify.util.ChatUI;

public class JoinListener implements Listener {

    private final Votify plugin;

    public JoinListener(Votify plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        // Add to BossBar
        if (plugin.getBossBar() != null) {
            plugin.getBossBar().addPlayer(event.getPlayer());
        }

        int delay = plugin.getConfig().getInt("login-delay", 5);

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (event.getPlayer().isOnline()) {
                // Process pending vote rewards
                plugin.getVoteListener().processPendingRewards(event.getPlayer());

                // Check for unclaimed top voter rewards
                int rank = plugin.getVoteDataHandler().getUnclaimedRewardRank(event.getPlayer().getUniqueId());
                if (rank != -1) {
                    ChatUI.sendHeader(event.getPlayer(), "VOTIFY", "TOP VOTER REWARD");
                    ChatUI.sendItem(event.getPlayer(), "Status", "&#2ed573&lUnclaimed Reward Available");
                    ChatUI.sendItem(event.getPlayer(), "Last Month Rank", "&#ffa502&l#" + rank);
                    ChatUI.sendItem(event.getPlayer(), "Claim Command", "&b/votify claim");
                    ChatUI.sendFooter(event.getPlayer());
                }
            }
        }, delay * 20L); // Convert seconds to ticks
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (plugin.getBossBar() != null) {
            plugin.getBossBar().removePlayer(event.getPlayer());
        }
    }
}
