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
            if (sender instanceof Player player) {
                new PlayerGui(plugin, player, PlayerGui.GuiType.MAIN).open();
            } else {
                ChatUI.sendError(wrapped, "This command can only be used by players.");
            }
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "sites", "links" -> {
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.SITES).open();
                    plugin.getCore().getVotifyCommandCore().sendSitesInChat((BukkitPlatformPlayer) wrapped);
                } else {
                    ChatUI.sendError(wrapped, "This command can only be used by players.");
                }
            }
            case "leaderboard", "topvoter", "top" -> {
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.LEADERBOARD).open();
                    plugin.getCore().getVotifyCommandCore().sendLeaderboardInChat(wrapped);
                } else {
                    plugin.getCore().getVotifyCommandCore().sendLeaderboardInChat(wrapped);
                }
            }
            case "info", "stats", "stat", "me" -> {
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.STATS).open();
                    plugin.getCore().getVotifyCommandCore().sendPlayerStatsInChat((BukkitPlatformPlayer) wrapped);
                } else {
                    ChatUI.sendError(wrapped, "This command can only be used by players.");
                }
            }
            case "claim" -> {
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.CLAIM).open();
                } else {
                    ChatUI.sendError(wrapped, "This command can only be used by players.");
                }
            }
            case "help" -> plugin.getCore().getVotifyCommandCore().sendHelpMessage(wrapped);
            default -> {
                if (sender instanceof Player player) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.MAIN).open();
                } else {
                    plugin.getCore().getVotifyCommandCore().sendHelpMessage(wrapped);
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return plugin.getCore().getVotifyCommandCore().tabComplete(args);
    }

    private PlatformCommandSender wrap(CommandSender sender) {
        if (sender instanceof Player p) {
            return new BukkitPlatformPlayer(p, plugin.getCore().getConfig().getString("server-name", "backend"));
        }
        return new BukkitCommandSender(sender);
    }
}
