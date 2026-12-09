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
        PlatformCommandSender wrapped = (sender instanceof Player p)
                ? new BukkitPlatformPlayer(p, plugin.getCore().getConfig().getString("server-name", "backend"))
                : new BukkitCommandSender(sender);

        if (!sender.hasPermission("votify.admin")) {
            sender.sendMessage(plugin.getCore().getMessage("no-permission"));
            return true;
        }

        if (args.length > 0 && (args[0].equalsIgnoreCase("editor") || args[0].equalsIgnoreCase("rewardsettings"))) {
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
        if (!sender.hasPermission("votify.admin")) {
            return List.of();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("testvote")
                || args[0].equalsIgnoreCase("setvotes")
                || args[0].equalsIgnoreCase("resetplayer"))) {
            return null;
        }
        return plugin.getCore().getVotifyAdminCommandCore().tabComplete(args);
    }
}
