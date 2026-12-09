package net.mappleproject.votify.commands;

import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.platform.PlatformCommandSender;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shared /votify command logic across Bukkit, Velocity, and BungeeCord.
 */
public class VotifyCommandCore {

    private final VotifyCore core;

    public VotifyCommandCore(VotifyCore core) {
        this.core = core;
    }

    public void execute(PlatformCommandSender sender, String[] args) {
        if (args.length == 0) {
            if (sender instanceof PlatformPlayer player) {
                sendSitesInChat(player);
                sendHelpMessage(sender);
            } else {
                sendHelpMessage(sender);
            }
            return;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "help" -> sendHelpMessage(sender);
            case "sites", "links" -> {
                if (sender instanceof PlatformPlayer player) {
                    sendSitesInChat(player);
                } else {
                    ChatUI.sendError(sender, "This command can only be used by players.");
                }
            }
            case "leaderboard", "topvoter", "top" -> {
                if (sender instanceof PlatformPlayer player) {
                    sendLeaderboardInChat(player);
                } else {
                    sendLeaderboardInChat(sender);
                }
            }
            case "info", "stats", "stat", "me" -> {
                if (sender instanceof PlatformPlayer player) {
                    sendPlayerStatsInChat(player);
                } else {
                    ChatUI.sendError(sender, "This command can only be used by players.");
                }
            }
            case "claim" -> {
                if (sender instanceof PlatformPlayer player) {
                    boolean ok = core.getVoteDataService().claimReward(player.getUniqueId());
                    if (ok) {
                        ChatUI.sendSuccess(player, "Top Voter reward claimed successfully!");
                    } else {
                        ChatUI.sendWarning(player, "You have no unclaimed Top Voter rewards or your inventory is full.");
                    }
                } else {
                    ChatUI.sendError(sender, "This command can only be used by players.");
                }
            }
            default -> sendHelpMessage(sender);
        }
    }

    public void sendLeaderboardInChat(PlatformCommandSender sender) {
        List<Map.Entry<UUID, Integer>> topVoters = core.getVoteDataService().getTopVoters();
        ChatUI.sendHeader(sender, "VOTIFY", "MONTHLY LEADERBOARD");
        if (topVoters == null || topVoters.isEmpty()) {
            ChatUI.sendLine(sender, "&7No votes registered yet this month.");
        } else {
            int max = Math.min(topVoters.size(), 5);
            for (int i = 0; i < max; i++) {
                Map.Entry<UUID, Integer> entry = topVoters.get(i);
                String name = core.getPlatform().resolveKnownPlayerName(entry.getKey());
                if (name == null || name.isBlank()) name = "Unknown";
                ChatUI.sendItem(sender, "#" + (i + 1) + " " + name, "&#00c6ff&l" + entry.getValue() + " &7votes");
            }
        }
        ChatUI.sendFooter(sender);
    }

    public void sendPlayerStatsInChat(PlatformPlayer player) {
        int total = core.getVoteDataService().getPlayerStat(player.getUniqueId(), "total");
        int monthly = core.getVoteDataService().getPlayerStat(player.getUniqueId(), "monthly");
        int streak = core.getVoteDataService().getPlayerStat(player.getUniqueId(), "streak");

        ChatUI.sendHeader(player, "VOTIFY", "YOUR STATISTICS");
        ChatUI.sendItem(player, "Player", "&f" + player.getName());
        ChatUI.sendItem(player, "Total Votes", "&#00c6ff&l" + total);
        ChatUI.sendItem(player, "Monthly Votes", "&#2ed573&l" + monthly);
        ChatUI.sendItem(player, "Current Streak", "&#ffa502&l" + streak + " days");
        ChatUI.sendFooter(player);
    }

    public void sendSitesInChat(PlatformPlayer player) {
        Set<String> keys = core.getConfig().getKeys("vote-sites");
        if (keys.isEmpty()) {
            ChatUI.sendError(player, "No vote sites configured yet.");
            return;
        }

        ChatUI.sendHeader(player, "VOTIFY", "VOTE SITES");
        ChatUI.sendLine(player, "&7Click a site below to open the voting link:");

        int num = 1;
        for (String key : keys) {
            String name = core.getConfig().getString("vote-sites." + key + ".name", key);
            String url = core.getConfig().getString("vote-sites." + key + ".url", "");
            String prefix = ChatUI.formatSiteEntryPrefix(num, name);
            String button = ColorUtil.colorize("&#2ed573&l[CLICK TO VOTE]");
            String hover = ColorUtil.colorize("&#ffa502» &bClick to open:\n&f" + url);
            player.sendClickableUrl(prefix, button, hover, url, num + ". " + ColorUtil.stripColor(ColorUtil.colorize(name)));
            num++;
        }
        ChatUI.sendFooter(player);
    }

    public void sendHelpMessage(PlatformCommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "COMMAND GUIDE");
        ChatUI.sendCommand(sender, "/votify", "Open the interactive Vote Menu.");
        ChatUI.sendCommand(sender, "/votify sites", "View voting websites & links.");
        ChatUI.sendCommand(sender, "/votify top", "View Top Voter Leaderboard.");
        ChatUI.sendCommand(sender, "/votify stats", "View your vote statistics.");
        ChatUI.sendCommand(sender, "/votify claim", "Claim Top Voter Rewards.");
        ChatUI.sendFooter(sender);
    }

    public List<String> tabComplete(String[] args) {
        if (args.length == 1) {
            return Arrays.asList("help", "sites", "links", "leaderboard", "top", "info", "stats", "claim");
        }
        return Collections.emptyList();
    }
}
