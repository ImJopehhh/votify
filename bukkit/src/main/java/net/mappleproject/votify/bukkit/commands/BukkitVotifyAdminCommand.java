package net.mappleproject.votify.bukkit.commands;

import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import net.mappleproject.votify.bukkit.gui.RewardEditor;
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

public class BukkitVotifyAdminCommand implements CommandExecutor, TabCompleter {

    private final VotifyBukkitPlugin plugin;

    public BukkitVotifyAdminCommand(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        PlatformCommandSender wrapped = wrap(sender);

        if (args.length > 0 && (args[0].equalsIgnoreCase("editor") || args[0].equalsIgnoreCase("rewardsettings"))) {
            if (!plugin.getCore().getVotifyAdminCommandCore().hasAdminPerm(wrapped, "editor")) {
                sender.sendMessage(plugin.getCore().getMessage("no-permission"));
                return true;
            }
            if (!(sender instanceof Player player)) {
                ChatUI.sendError(wrapped, "This command can only be executed by a player.");
                return true;
            }
            new RewardEditor(plugin).openInventory(player);
            return true;
        }

        plugin.getCore().getVotifyAdminCommandCore().execute(wrapped, args);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        PlatformCommandSender wrapped = wrap(sender);
        if (args.length == 2 && (
                (args[0].equalsIgnoreCase("testvote") && plugin.getCore().getVotifyAdminCommandCore().hasAdminPerm(wrapped, "testvote"))
                        || (args[0].equalsIgnoreCase("setvotes") && plugin.getCore().getVotifyAdminCommandCore().hasAdminPerm(wrapped, "setvotes"))
                        || (args[0].equalsIgnoreCase("resetplayer") && plugin.getCore().getVotifyAdminCommandCore().hasAdminPerm(wrapped, "resetplayer"))
        )) {
            return null;
        }
        return plugin.getCore().getVotifyAdminCommandCore().tabComplete(wrapped, args);
    }

    private PlatformCommandSender wrap(CommandSender sender) {
        return (sender instanceof Player p)
                ? new BukkitPlatformPlayer(p, plugin.getCore().getConfig().getString("server-name", "backend"))
                : new BukkitCommandSender(sender);
    }
}
