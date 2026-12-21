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
        return new ProxyInfoCmd(plugin);
    }

    public static Command createAdminCommand(VotifyBungeePlugin plugin) {
        return new ProxyAdminCmd(plugin);
    }

    private static PlatformCommandSender wrap(CommandSender sender) {
        return (sender instanceof ProxiedPlayer p) ? new BungeePlatformPlayer(p) : new BungeeCommandSender(sender);
    }

    private static final class ProxyInfoCmd extends Command implements TabExecutor {
        private final VotifyBungeePlugin plugin;

        private ProxyInfoCmd(VotifyBungeePlugin plugin) {
            super("votifyproxy", null, "vp", "vproxy");
            this.plugin = plugin;
        }

        @Override
        public void execute(CommandSender sender, String[] args) {
            plugin.getCore().getVotifyCommandCore().sendProxyInfoMessage(wrap(sender));
        }

        @Override
        public Iterable<String> onTabComplete(CommandSender sender, String[] args) {
            return Collections.emptyList();
        }
    }

    private static final class ProxyAdminCmd extends Command implements TabExecutor {
        private final VotifyBungeePlugin plugin;

        private ProxyAdminCmd(VotifyBungeePlugin plugin) {
            super("votifyproxyadmin", null, "vpa", "vpadmin");
            this.plugin = plugin;
        }

        @Override
        public void execute(CommandSender sender, String[] args) {
            plugin.getCore().getVotifyAdminCommandCore().execute(wrap(sender), args);
        }

        @Override
        public Iterable<String> onTabComplete(CommandSender sender, String[] args) {
            return plugin.getCore().getVotifyAdminCommandCore().tabComplete(wrap(sender), args);
        }
    }
}
