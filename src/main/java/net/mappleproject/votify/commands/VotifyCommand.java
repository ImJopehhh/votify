package net.mappleproject.votify.commands;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import net.mappleproject.votify.Votify;
import net.mappleproject.votify.gui.PlayerGui;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class VotifyCommand implements CommandExecutor, TabCompleter {

    private final Votify plugin;

    public VotifyCommand(Votify plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player) {
                new PlayerGui(plugin, (Player) sender, PlayerGui.GuiType.MAIN).open();
            } else {
                ChatUI.sendError(sender, "This command can only be used by players.");
            }
            return true;
        }

        String subCommand = args[0].toLowerCase();

        if (subCommand.equals("help")) {
            sendHelpMessage(sender);
            return true;
        } else if (subCommand.equals("sites") || subCommand.equals("links")) {
            if (sender instanceof Player) {
                Player player = (Player) sender;
                new PlayerGui(plugin, player, PlayerGui.GuiType.SITES).open();
                sendSitesInChat(player);
            } else {
                ChatUI.sendError(sender, "This command can only be used by players.");
            }
            return true;
        } else if (subCommand.equals("leaderboard") || subCommand.equals("topvoter") || subCommand.equals("top")) {
            if (sender instanceof Player) {
                Player player = (Player) sender;
                new PlayerGui(plugin, player, PlayerGui.GuiType.LEADERBOARD).open();
                sendLeaderboardInChat(player);
            } else {
                ChatUI.sendError(sender, "This command can only be used by players.");
            }
            return true;
        } else if (subCommand.equals("info") || subCommand.equals("stats") || subCommand.equals("stat") || subCommand.equals("me")) {
            if (sender instanceof Player) {
                Player player = (Player) sender;
                new PlayerGui(plugin, player, PlayerGui.GuiType.STATS).open();
                sendPlayerStatsInChat(player);
            } else {
                ChatUI.sendError(sender, "This command can only be used by players.");
            }
            return true;
        } else if (subCommand.equals("claim")) {
            if (sender instanceof Player) {
                new PlayerGui(plugin, (Player) sender, PlayerGui.GuiType.CLAIM).open();
            } else {
                ChatUI.sendError(sender, "This command can only be used by players.");
            }
            return true;
        }

        // Default to opening GUI if argument is unknown but sender is player
        if (sender instanceof Player) {
            new PlayerGui(plugin, (Player) sender, PlayerGui.GuiType.MAIN).open();
        } else {
            sendHelpMessage(sender);
        }
        return true;
    }

    public void sendLeaderboardInChat(Player player) {
        List<Map.Entry<UUID, Integer>> topVoters = plugin.getVoteDataHandler().getTopVoters();
        ChatUI.sendHeader(player, "VOTIFY", "MONTHLY LEADERBOARD");
        if (topVoters == null || topVoters.isEmpty()) {
            ChatUI.sendLine(player, "&7No votes registered yet this month.");
        } else {
            int max = Math.min(topVoters.size(), 5);
            for (int i = 0; i < max; i++) {
                Map.Entry<UUID, Integer> entry = topVoters.get(i);
                OfflinePlayer op = Bukkit.getOfflinePlayer(entry.getKey());
                String name = op.getName() != null ? op.getName() : "Unknown";
                ChatUI.sendItem(player, "#" + (i + 1) + " " + name, "&#00c6ff&l" + entry.getValue() + " &7votes");
            }
        }
        ChatUI.sendFooter(player);
    }

    public void sendPlayerStatsInChat(Player player) {
        int total = plugin.getVoteDataHandler().getPlayerStat(player.getUniqueId(), "total");
        int monthly = plugin.getVoteDataHandler().getPlayerStat(player.getUniqueId(), "monthly");
        int streak = plugin.getVoteDataHandler().getPlayerStat(player.getUniqueId(), "streak");

        ChatUI.sendHeader(player, "VOTIFY", "YOUR STATISTICS");
        ChatUI.sendItem(player, "Player", "&f" + player.getName());
        ChatUI.sendItem(player, "Total Votes", "&#00c6ff&l" + total);
        ChatUI.sendItem(player, "Monthly Votes", "&#2ed573&l" + monthly);
        ChatUI.sendItem(player, "Current Streak", "&#ffa502&l" + streak + " days");
        ChatUI.sendFooter(player);
    }

    public void sendSitesInChat(Player player) {
        ConfigurationSection sitesSec = plugin.getConfig().getConfigurationSection("vote-sites");
        if (sitesSec == null || sitesSec.getKeys(false).isEmpty()) {
            ChatUI.sendError(player, "No vote sites configured yet.");
            return;
        }

        ChatUI.sendHeader(player, "VOTIFY", "VOTE SITES");
        ChatUI.sendLine(player, "&7Click a site below to open the voting link:");

        int num = 1;
        for (String key : sitesSec.getKeys(false)) {
            String name = sitesSec.getString(key + ".name", key);
            String url = sitesSec.getString(key + ".url", "");

            TextComponent message = new TextComponent(TextComponent.fromLegacyText(
                    ChatUI.formatSiteEntryPrefix(num, name)));

            TextComponent linkBtn = new TextComponent(TextComponent.fromLegacyText(
                    ColorUtil.colorize("&#2ed573&l[CLICK TO VOTE]")));
            linkBtn.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
            linkBtn.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    new ComponentBuilder(ColorUtil.colorize("&#ffa502» &bClick to open:\n&f" + url)).create()));

            message.addExtra(linkBtn);
            player.spigot().sendMessage(message);
            num++;
        }
        ChatUI.sendFooter(player);
    }

    private void sendHelpMessage(CommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "COMMAND GUIDE");
        ChatUI.sendCommand(sender, "/votify", "Open the interactive Vote Menu.");
        ChatUI.sendCommand(sender, "/votify sites", "View voting websites & links.");
        ChatUI.sendCommand(sender, "/votify top", "View Top Voter Leaderboard.");
        ChatUI.sendCommand(sender, "/votify stats", "View your vote statistics.");
        ChatUI.sendCommand(sender, "/votify claim", "Claim Top Voter Rewards.");
        ChatUI.sendFooter(sender);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> completions = new ArrayList<>();
            completions.add("help");
            completions.add("sites");
            completions.add("links");
            completions.add("leaderboard");
            completions.add("top");
            completions.add("info");
            completions.add("stats");
            completions.add("claim");
            return completions;
        }
        return Collections.emptyList();
    }
}
