package net.mappleproject.votify.commands;

import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.platform.PlatformCommandSender;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;
import net.mappleproject.votify.util.FloodgateHook;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shared /votify command logic and permission checks across platforms.
 */
public class VotifyCommandCore {

    private final VotifyCore core;

    public VotifyCommandCore(VotifyCore core) {
        this.core = core;
    }

    public boolean hasPlayerPerm(PlatformCommandSender sender, String node) {
        if (sender == null) {
            return false;
        }
        if (sender.hasPermission("votify.*")) {
            return true;
        }
        return node != null && !node.isEmpty() && sender.hasPermission("votify." + node);
    }

    public void execute(PlatformCommandSender sender, String[] args) {
        if (args.length == 0) {
            if (!hasPlayerPerm(sender, "use")) {
                sender.sendMessage(core.getMessage("no-permission"));
                return;
            }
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
            case "help" -> {
                if (!hasPlayerPerm(sender, "help")) {
                    sender.sendMessage(core.getMessage("no-permission"));
                    return;
                }
                sendHelpMessage(sender);
            }
            case "sites", "links" -> {
                if (!hasPlayerPerm(sender, "sites")) {
                    sender.sendMessage(core.getMessage("no-permission"));
                    return;
                }
                if (sender instanceof PlatformPlayer player) {
                    sendSitesInChat(player);
                } else {
                    ChatUI.sendError(sender, "This command can only be used by players.");
                }
            }
            case "leaderboard", "topvoter", "top" -> {
                if (!hasPlayerPerm(sender, "leaderboard")) {
                    sender.sendMessage(core.getMessage("no-permission"));
                    return;
                }
                sendLeaderboardInChat(sender);
            }
            case "info", "stats", "stat", "me" -> {
                if (!hasPlayerPerm(sender, "info")) {
                    sender.sendMessage(core.getMessage("no-permission"));
                    return;
                }
                if (sender instanceof PlatformPlayer player) {
                    sendPlayerStatsInChat(player);
                } else {
                    ChatUI.sendError(sender, "This command can only be used by players.");
                }
            }
            case "claim" -> {
                if (!hasPlayerPerm(sender, "claim")) {
                    sender.sendMessage(core.getMessage("no-permission"));
                    return;
                }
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
            default -> {
                if (!hasPlayerPerm(sender, "help")) {
                    sender.sendMessage(core.getMessage("no-permission"));
                    return;
                }
                sendHelpMessage(sender);
            }
        }
    }

    public void sendProxyInfoMessage(PlatformCommandSender sender) {
        String version = core.getPlatform().getPluginVersion();
        sender.sendMessage(ColorUtil.colorize("&#ffa502» &fVotify &e" + version + " &7made by &#f5af19MappleProject"));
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

        boolean isBedrock = FloodgateHook.isBedrockPlayer(player.getUniqueId());
        ChatUI.sendHeader(player, "VOTIFY", "VOTE SITES");
        ChatUI.sendLine(player, isBedrock
                ? "&7Copy or open a voting link below:"
                : "&7Click a site below to open the voting link:");

        int num = 1;
        for (String key : keys) {
            String name = core.getConfig().getString("vote-sites." + key + ".name", key);
            String url = core.getConfig().getString("vote-sites." + key + ".url", "").trim();
            if (isBedrock) {
                String plainName = ColorUtil.stripColor(ColorUtil.colorize(name));
                ChatUI.sendItem(player, num + ". " + plainName, "&b" + url);
            } else {
                String prefix = ChatUI.formatSiteEntryPrefix(num, name);
                String button = ColorUtil.colorize("&#2ed573&l[Click Me]");
                String hover = ColorUtil.colorize("&#ffa502» &bClick to open:\n&f" + url);
                player.sendClickableUrl(prefix, button, hover, url, num + ". " + ColorUtil.stripColor(ColorUtil.colorize(name)));
            }
            num++;
        }
        ChatUI.sendFooter(player);
    }

    public void sendHelpMessage(PlatformCommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "COMMAND GUIDE");
        ChatUI.sendCommand(sender, "/votify", "Open the interactive Vote Menu.");
        ChatUI.sendCommand(sender, "/votify sites", "View voting websites & links.");
        ChatUI.sendCommand(sender, "/votify top", "View Top Voter Leaderboard.");
        ChatUI.sendCommand(sender, "/votify info", "View your vote statistics.");
        ChatUI.sendCommand(sender, "/votify claim", "Claim Top Voter Rewards.");
        ChatUI.sendFooter(sender);
    }

    public List<String> tabComplete(PlatformCommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> allowed = new ArrayList<>();
            if (hasPlayerPerm(sender, "help")) allowed.add("help");
            if (hasPlayerPerm(sender, "sites")) {
                allowed.add("sites");
                allowed.add("links");
            }
            if (hasPlayerPerm(sender, "leaderboard")) {
                allowed.add("leaderboard");
                allowed.add("top");
            }
            if (hasPlayerPerm(sender, "info")) {
                allowed.add("info");
                allowed.add("stats");
            }
            if (hasPlayerPerm(sender, "claim")) allowed.add("claim");
            return TabCompleteUtil.filterClosest(allowed, args[0]);
        }
        return List.of();
    }

    public List<String> tabComplete(String[] args) {
        if (args.length == 1) {
            return TabCompleteUtil.filterClosest(
                    List.of("help", "sites", "links", "leaderboard", "top", "info", "stats", "claim"),
                    args[0]
            );
        }
        return List.of();
    }
}
