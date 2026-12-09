package net.mappleproject.votify.bukkit.listeners;

import com.vexsoftware.votifier.model.Vote;
import com.vexsoftware.votifier.model.VotifierEvent;
import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Isolated Bukkit listener for external Votifier / NuVotifier plugins.
 */
public class ExternalVotifierHook implements Listener {

    private final VotifyBukkitPlugin plugin;

    public ExternalVotifierHook(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onVotifierEvent(VotifierEvent event) {
        Vote vote = event.getVote();
        if (vote == null) {
            return;
        }
        plugin.getCore().getVoteProcessingService().handleIncomingVote(
                vote.getUsername(),
                vote.getServiceName(),
                vote.getAddress()
        );
    }
}
