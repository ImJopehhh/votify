package net.mappleproject.votify.bungee.listeners;

import com.vexsoftware.votifier.bungee.events.VotifierEvent;
import com.vexsoftware.votifier.model.Vote;
import net.mappleproject.votify.bungee.VotifyBungeePlugin;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;

/**
 * Isolated BungeeCord listener for external NuVotifier/Votifier plugins.
 */
public class BungeeVotifierHook implements Listener {

    private final VotifyBungeePlugin plugin;

    public BungeeVotifierHook(VotifyBungeePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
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
