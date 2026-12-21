package net.mappleproject.votify.velocity.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import net.mappleproject.votify.platform.PlatformCommandSender;
import net.mappleproject.votify.velocity.VotifyVelocityPlugin;
import net.mappleproject.votify.velocity.platform.VelocityCommandSender;
import net.mappleproject.votify.velocity.platform.VelocityPlatformPlayer;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public class VelocityCommands {

    private VelocityCommands() {
    }

    public static SimpleCommand createPlayerCommand(VotifyVelocityPlugin plugin) {
        return new SimpleCommand() {
            @Override
            public void execute(Invocation invocation) {
                plugin.getCore().getVotifyCommandCore().sendProxyInfoMessage(wrap(invocation.source()));
            }

            @Override
            public CompletableFuture<List<String>> suggestAsync(Invocation invocation) {
                return CompletableFuture.completedFuture(List.of());
            }
        };
    }

    public static SimpleCommand createAdminCommand(VotifyVelocityPlugin plugin) {
        return new SimpleCommand() {
            @Override
            public void execute(Invocation invocation) {
                PlatformCommandSender sender = wrap(invocation.source());
                plugin.getCore().getVotifyAdminCommandCore().execute(sender, invocation.arguments());
            }

            @Override
            public boolean hasPermission(Invocation invocation) {
                return plugin.getCore().getVotifyAdminCommandCore().hasAnyAdminPerm(wrap(invocation.source()));
            }

            @Override
            public CompletableFuture<List<String>> suggestAsync(Invocation invocation) {
                PlatformCommandSender sender = wrap(invocation.source());
                return CompletableFuture.completedFuture(
                        plugin.getCore().getVotifyAdminCommandCore().tabComplete(sender, invocation.arguments()));
            }
        };
    }

    private static PlatformCommandSender wrap(CommandSource source) {
        if (source instanceof Player p) {
            return new VelocityPlatformPlayer(p);
        }
        return new VelocityCommandSender(source);
    }
}
