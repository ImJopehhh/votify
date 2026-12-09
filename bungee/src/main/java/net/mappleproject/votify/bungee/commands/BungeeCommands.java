package net.mappleproject.votify.bungee.commands;

import net.mappleproject.votify.bungee.VotifyBungeePlugin;
import net.mappleproject.votify.bungee.platform.BungeeCommandSender;
import net.mappleproject.votify.bungee.platform.BungeePlatformPlayer;
import net.mappleproject.votify.platform.PlatformCommandSender;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.TabExecutor;

import java.util.Collections;

public final class BungeeCommands {

    private BungeeCommands() {
    }

    public static Command createPlayerCommand(VotifyBungeePlugin plugin) {
        return new PlayerCmd(plugin);
    }

    public static Command createAdminCommand(VotifyBungeePlugin plugin) {
        return new AdminCmd(plugin);
    }

    private static PlatformCommandSender wrap(CommandSender sender) {
        return (sender instanceof ProxiedPlayer p) ? new BungeePlatformPlayer(p) : new BungeeCommandSender(sender);
    }

    private static final class PlayerCmd extends Command implements TabExecutor {
        private final VotifyBungeePlugin plugin;

        private PlayerCmd(VotifyBungeePlugin plugin) {
            super("votify", null, "vote", "v");
            this.plugin = plugin;
        }

        @Override
        public void execute(CommandSender sender, String[] args) {
            plugin.getCore().getVotifyCommandCore().execute(wrap(sender), args);
        }

        @Override
        public Iterable<String> onTabComplete(CommandSender sender, String[] args) {
            return plugin.getCore().getVotifyCommandCore().tabComplete(args);
        }
    }

    private static final class AdminCmd extends Command implements TabExecutor {
        private final VotifyBungeePlugin plugin;

        private AdminCmd(VotifyBungeePlugin plugin) {
            super("votifyadmin", "votify.admin", "vadmin", "va");
            this.plugin = plugin;
        }

        @Override
        public void execute(CommandSender sender, String[] args) {
            plugin.getCore().getVotifyAdminCommandCore().execute(wrap(sender), args);
        }

        @Override
        public Iterable<String> onTabComplete(CommandSender sender, String[] args) {
            if (!sender.hasPermission("votify.admin")) {
                return Collections.emptyList();
            }
            return plugin.getCore().getVotifyAdminCommandCore().tabComplete(args);
        }
    }
}
