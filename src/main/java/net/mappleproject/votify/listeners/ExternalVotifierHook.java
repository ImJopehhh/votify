package net.mappleproject.votify.listeners;

import com.vexsoftware.votifier.model.Vote;
import com.vexsoftware.votifier.model.VotifierEvent;
import net.mappleproject.votify.Votify;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Isolated Bukkit listener for external Votifier / NuVotifier plugins.
 * Only loaded when Votifier or NuVotifier is present to prevent ClassNotFoundError.
 */
public class ExternalVotifierHook implements Listener {

    private final Votify plugin;

    public ExternalVotifierHook(Votify plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onVotifierEvent(VotifierEvent event) {
        Vote vote = event.getVote();
        if (vote == null) {
            return;
        }
        plugin.getVoteListener().handleIncomingVote(
                vote.getUsername(),
                vote.getServiceName(),
                vote.getAddress()
        );
    }
}
