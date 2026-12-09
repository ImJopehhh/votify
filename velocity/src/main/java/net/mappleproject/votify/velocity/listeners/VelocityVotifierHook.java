package net.mappleproject.votify.velocity.listeners;

import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.proxy.ProxyServer;
import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.velocity.VotifyVelocityPlugin;

import java.lang.reflect.Method;

/**
 * Dynamic reflective hook for external NuVotifier Velocity plugins.
 * Avoids compile-time dependency issues across NuVotifier forks while keeping priority above built-in.
 */
public final class VelocityVotifierHook {

    private VelocityVotifierHook() {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void tryRegister(VotifyVelocityPlugin plugin, ProxyServer proxy, VotifyCore core) {
        String[] candidateClasses = {
                "com.vexsoftware.votifier.velocity.event.VotifierEvent",
                "com.vexsoftware.votifier.model.VotifierEvent"
        };
        for (String className : candidateClasses) {
            try {
                Class<?> eventClass = Class.forName(className);
                Method getVoteMethod = eventClass.getMethod("getVote");
                proxy.getEventManager().register(plugin, (Class) eventClass, (EventHandler<Object>) event -> {
                    try {
                        Object vote = getVoteMethod.invoke(event);
                        if (vote == null) return;
                        String user = (String) vote.getClass().getMethod("getUsername").invoke(vote);
                        String service = (String) vote.getClass().getMethod("getServiceName").invoke(vote);
                        String address = (String) vote.getClass().getMethod("getAddress").invoke(vote);
                        core.getVoteProcessingService().handleIncomingVote(user, service, address);
                    } catch (Throwable t) {
                        core.getPlatform().getLogger().warning("Failed to extract vote from external NuVotifier event: " + t.getMessage());
                    }
                });
                return;
            } catch (Throwable ignored) {
            }
        }
    }
}
