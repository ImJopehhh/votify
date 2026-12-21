package net.mappleproject.votify.bukkit.commands;

import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import net.mappleproject.votify.bukkit.gui.PlayerGui;
import net.mappleproject.votify.bukkit.platform.BukkitCommandSender;
import net.mappleproject.votify.bukkit.platform.BukkitPlatformPlayer;
import net.mappleproject.votify.platform.PlatformCommandSender;
import net.mappleproject.votify.util.ChatUI;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;

public class BukkitVotifyCommand implements CommandExecutor, TabCompleter {

    private final VotifyBukkitPlugin plugin;

    public BukkitVotifyCommand(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        PlatformCommandSender wrapped = wrap(sender);
        if (args.length == 0) {
            if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "use")) {
                sender.sendMessage(plugin.getCore().getMessage("no-permission"));
                return true;
            }
            if (sender instanceof Player player) {
                new PlayerGui(plugin, player, PlayerGui.GuiType.MAIN, false).open();
            } else {
                ChatUI.sendError(wrapped, "This command can only be used by players.");
            }
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "sites", "links" -> {
                if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "sites")) {
                    sender.sendMessage(plugin.getCore().getMessage("no-permission"));
                    return true;
                }
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.SITES, false).open();
                    plugin.getCore().getVotifyCommandCore().sendSitesInChat((BukkitPlatformPlayer) wrapped);
                } else {
                    ChatUI.sendError(wrapped, "This command can only be used by players.");
                }
            }
            case "leaderboard", "topvoter", "top" -> {
                if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "leaderboard")) {
                    sender.sendMessage(plugin.getCore().getMessage("no-permission"));
                    return true;
                }
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.LEADERBOARD, false).open();
                }
                plugin.getCore().getVotifyCommandCore().sendLeaderboardInChat(wrapped);
            }
            case "info", "stats", "stat", "me" -> {
                if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "info")) {
                    sender.sendMessage(plugin.getCore().getMessage("no-permission"));
                    return true;
                }
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.STATS, false).open();
                    plugin.getCore().getVotifyCommandCore().sendPlayerStatsInChat((BukkitPlatformPlayer) wrapped);
                } else {
                    ChatUI.sendError(wrapped, "This command can only be used by players.");
                }
            }
            case "claim" -> {
                if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "claim")) {
                    sender.sendMessage(plugin.getCore().getMessage("no-permission"));
                    return true;
                }
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.CLAIM, false).open();
                } else {
                    ChatUI.sendError(wrapped, "This command can only be used by players.");
                }
            }
            case "help" -> {
                if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "help")) {
                    sender.sendMessage(plugin.getCore().getMessage("no-permission"));
                    return true;
                }
                plugin.getCore().getVotifyCommandCore().sendHelpMessage(wrapped);
            }
            default -> {
                if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "use")) {
                    sender.sendMessage(plugin.getCore().getMessage("no-permission"));
                    return true;
                }
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.MAIN, false).open();
                } else {
                    plugin.getCore().getVotifyCommandCore().sendHelpMessage(wrapped);
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return plugin.getCore().getVotifyCommandCore().tabComplete(wrap(sender), args);
    }

    private PlatformCommandSender wrap(CommandSender sender) {
        if (sender instanceof Player p) {
            return new BukkitPlatformPlayer(p, plugin.getCore().getConfig().getString("server-name", "backend"));
        }
        return new BukkitCommandSender(sender);
    }
}
