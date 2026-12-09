package net.mappleproject.votify.commands;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import net.mappleproject.votify.Votify;
import net.mappleproject.votify.gui.RewardEditor;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.votifier.BuiltInVotifierServer;
import net.mappleproject.votify.votifier.IncomingVoteRateLimiter;
import net.mappleproject.votify.votifier.VotifierKeyManager;

import java.util.*;

public class VotifyAdminCommand implements CommandExecutor, TabCompleter {

    private final Votify plugin;

    public VotifyAdminCommand(Votify plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("votify.admin")) {
            sender.sendMessage(plugin.getMessage("no-permission"));
            return true;
        }

        if (args.length == 0) {
            sendHelpMessage(sender);
            return true;
        }

        String subCommand = args[0].toLowerCase();

        switch (subCommand) {
            case "testvote":
                if (args.length < 3) {
                    ChatUI.sendError(sender, "Usage: /votifyadmin testvote <player> <servicename>");
                    return true;
                }
                String playerName = args[1];
                String serviceName = args[2];
                OfflinePlayer target = Bukkit.getOfflinePlayer(playerName);
                plugin.getVoteListener().processVote(target, serviceName, playerName);
                ChatUI.sendSuccess(sender, "Simulated vote for &e" + playerName + " &ffrom &e" + serviceName + "&f.");
                break;

            case "topvoter":
                if (args.length < 2) {
                    ChatUI.sendError(sender, "Usage: /votifyadmin topvoter <leaderboard|givereward|rewards>");
                    return true;
                }
                handleTopVoterCommand(sender, args[1].toLowerCase());
                break;

            case "party":
                if (args.length < 2) {
                    ChatUI.sendError(sender, "Usage: /votifyadmin party <force|add|reset> [amount]");
                    return true;
                }
                String action = args[1].toLowerCase();
                if (action.equals("force")) {
                    plugin.getVoteDataHandler().triggerVoteParty();
                    ChatUI.sendSuccess(sender, "Forced Vote Party triggered successfully!");
                } else if (action.equals("add")) {
                    if (args.length < 3) {
                        ChatUI.sendError(sender, "Usage: /votifyadmin party add <amount>");
                        return true;
                    }
                    try {
                        int amount = Integer.parseInt(args[2]);
                        plugin.getVoteDataHandler().addVotePartyVotes(amount);
                        ChatUI.sendSuccess(sender, "Added &e" + amount + " &fvotes to Vote Party progress. Current: &#00c6ff" +
                                plugin.getVoteDataHandler().getVotePartyCurrent() + "/" + plugin.getVoteDataHandler().getVotePartyRequired());
                    } catch (NumberFormatException e) {
                        ChatUI.sendError(sender, "Amount must be an integer number!");
                    }
                } else if (action.equals("reset")) {
                    plugin.getVoteDataHandler().resetVoteParty();
                    ChatUI.sendSuccess(sender, "Vote Party progress has been reset to 0.");
                } else {
                    ChatUI.sendError(sender, "Unknown action. Use: /votifyadmin party <force|add|reset>");
                }
                break;

            case "setvotes":
                if (args.length < 3) {
                    ChatUI.sendError(sender, "Usage: /votifyadmin setvotes <player> <amount> [monthly|weekly|total]");
                    return true;
                }
                String targetName = args[1];
                int amount;
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException e) {
                    ChatUI.sendError(sender, "Amount must be a valid integer!");
                    return true;
                }
                String stat = (args.length >= 4) ? args[3].toLowerCase() : "total";
                if (!stat.equals("monthly") && !stat.equals("weekly") && !stat.equals("total")) {
                    ChatUI.sendError(sender, "Stat must be: monthly, weekly, or total");
                    return true;
                }
                OfflinePlayer targetPlayer = Bukkit.getOfflinePlayer(targetName);
                plugin.getVoteDataHandler().setPlayerVotes(targetPlayer.getUniqueId(), stat, amount);
                ChatUI.sendSuccess(sender, "Set &e" + stat + " &fvotes of &e" + targetName + " &fto &e" + amount + "&f.");
                break;

            case "resetplayer":
                if (args.length < 2) {
                    ChatUI.sendError(sender, "Usage: /votifyadmin resetplayer <player>");
                    return true;
                }
                OfflinePlayer pToReset = Bukkit.getOfflinePlayer(args[1]);
                plugin.getVoteDataHandler().resetPlayerData(pToReset.getUniqueId());
                ChatUI.sendSuccess(sender, "Successfully reset all voting stats for player: &e" + args[1]);
                break;

            case "reload":
                plugin.reloadConfig();
                plugin.reloadVoteRewardsConfig();
                plugin.reloadVoteReceiver();
                if (plugin.getBossBar() != null) {
                    plugin.getBossBar().init();
                }
                sender.sendMessage(plugin.getMessage("reload"));
                break;

            case "rewardsettings":
            case "editor":
                if (!(sender instanceof Player)) {
                    ChatUI.sendError(sender, "This command can only be executed by a player.");
                    return true;
                }
                new RewardEditor(plugin).openInventory((Player) sender);
                break;

            case "webhook":
                if (args.length < 2 || !args[1].equalsIgnoreCase("test")) {
                    ChatUI.sendError(sender, "Usage: /votifyadmin webhook test");
                    return true;
                }
                plugin.getWebhookManager().sendTestWebhook(sender);
                break;

            case "votifier":
                if (args.length < 2 || !args[1].equalsIgnoreCase("status")) {
                    ChatUI.sendError(sender, "Usage: /votifyadmin votifier status");
                    return true;
                }
                showVotifierStatus(sender);
                break;

            default:
                sendHelpMessage(sender);
                break;
        }

        return true;
    }

    private void handleTopVoterCommand(CommandSender sender, String arg) {
        switch (arg) {
            case "leaderboard":
                showLeaderboard(sender);
                break;
            case "givereward":
                giveTopVoterRewards(sender);
                break;
            case "rewards":
                showRewards(sender);
                break;
            default:
                ChatUI.sendError(sender, "Unknown argument. Use: leaderboard, givereward, rewards");
        }
    }

    private void showLeaderboard(CommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "MONTHLY TOP VOTERS");
        List<Map.Entry<UUID, Integer>> topVoters = plugin.getVoteDataHandler().getTopVoters();

        if (topVoters.isEmpty()) {
            ChatUI.sendLine(sender, "&7No votes recorded this month.");
        } else {
            for (int i = 0; i < Math.min(topVoters.size(), 10); i++) {
                Map.Entry<UUID, Integer> entry = topVoters.get(i);
                OfflinePlayer p = Bukkit.getOfflinePlayer(entry.getKey());
                String name = p.getName() != null ? p.getName() : "Unknown";
                ChatUI.sendItem(sender, "#" + (i + 1) + " " + name, "&#00c6ff&l" + entry.getValue() + " &7votes");
            }
        }
        ChatUI.sendFooter(sender);
    }

    private void giveTopVoterRewards(CommandSender sender) {
        ChatUI.sendWarning(sender, "Making top voter rewards available for manual claim (normally automated at month end).");

        List<Map.Entry<UUID, Integer>> topVoters = plugin.getVoteDataHandler().getTopVoters();
        if (topVoters.isEmpty()) {
            ChatUI.sendError(sender, "No top voters found to reward.");
            return;
        }

        int count = plugin.getVoteDataHandler().distributeTopVoterRewards(topVoters);
        ChatUI.sendSuccess(sender, "Rewards are now available for claim by &#00c6ff" + count + " &fplayers.");
    }

    private void showRewards(CommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "TOP VOTER REWARDS");
        ConfigurationSection topRewards = plugin.getVoteRewardsConfig().getConfigurationSection("topvoterrewards");
        if (topRewards == null || topRewards.getKeys(false).isEmpty()) {
            ChatUI.sendLine(sender, "&cNo rewards configured.");
        } else {
            for (String key : topRewards.getKeys(false)) {
                List<String> rewards = topRewards.getStringList(key);
                ChatUI.sendItem(sender, "Rank(s) [" + key + "]", rewards.size() + " reward(s)");
                for (String reward : rewards) {
                    ChatUI.sendLine(sender, "  &7- &f" + reward);
                }
            }
        }
        ChatUI.sendFooter(sender);
    }

    private void sendHelpMessage(CommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "ADMIN PANEL");
        ChatUI.sendCommand(sender, "/votifyadmin testvote <player> <service>", "Simulate a vote.");
        ChatUI.sendCommand(sender, "/votifyadmin party <force|add|reset>", "Manage vote party event.");
        ChatUI.sendCommand(sender, "/votifyadmin setvotes <player> <amount> [type]", "Set player votes.");
        ChatUI.sendCommand(sender, "/votifyadmin resetplayer <player>", "Reset player votes.");
        ChatUI.sendCommand(sender, "/votifyadmin topvoter <leaderboard|givereward|rewards>", "Manage top voters.");
        ChatUI.sendCommand(sender, "/votifyadmin editor", "Open in-game reward editor GUI.");
        ChatUI.sendCommand(sender, "/votifyadmin webhook test", "Send a test Discord webhook.");
        ChatUI.sendCommand(sender, "/votifyadmin votifier status", "View Votifier listener status.");
        ChatUI.sendCommand(sender, "/votifyadmin reload", "Reload configuration.");
        ChatUI.sendFooter(sender);
    }

    private void showVotifierStatus(CommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "VOTIFIER STATUS");
        Votify.ReceiverMode mode = plugin.getReceiverMode();
        String modeLabel;
        switch (mode) {
            case EXTERNAL_VOTIFIER:
                modeLabel = "&#2ed573&lExternal NuVotifier/Votifier &7(Priority)";
                break;
            case BUILT_IN:
                modeLabel = "&#2ed573&lBuilt-in Listener &7(Active)";
                break;
            case BIND_FAILED:
                modeLabel = "&#ff4757&lBuilt-in Listener &7(Bind Failed)";
                break;
            default:
                modeLabel = "&#ffa502&lDisabled";
                break;
        }
        ChatUI.sendItem(sender, "Receiver Mode", modeLabel);

        if (mode == Votify.ReceiverMode.BUILT_IN && plugin.getBuiltInVotifierServer() != null) {
            BuiltInVotifierServer server = plugin.getBuiltInVotifierServer();
            VotifierKeyManager keyManager = plugin.getVotifierKeyManager();
            IncomingVoteRateLimiter limiter = plugin.getVoteRateLimiter();
            boolean disableV1 = plugin.getConfig().getBoolean("votifier.built-in.disable-v1", false);
            String protocols = disableV1 ? "Votifier v2 only" : "Votifier v2 + Votifier v1";

            ChatUI.sendItem(sender, "Bind Address", "&f" + server.getHost() + ":" + server.getBoundPort());
            ChatUI.sendItem(sender, "Protocols", "&#00c6ff" + protocols);
            ChatUI.sendItem(sender, "Default Token", "&e" + (keyManager != null ? keyManager.getMaskedDefaultToken() : "Not configured"));
            ChatUI.sendItem(sender, "RSA Public Key", "&7plugins/Votify/rsa/public.key");
            if (limiter != null) {
                ChatUI.sendItem(sender, "Blocked Requests",
                        "&#ffa502" + limiter.getBlockedRateLimitCount() + " &7(Rate Limit) / &#ff4757"
                                + limiter.getBlockedReplayCount() + " &7(Replay)");
            }
        } else if (mode == Votify.ReceiverMode.BIND_FAILED) {
            ChatUI.sendItem(sender, "Error", "&#ff4757" + plugin.getLastVotifierBindError());
        } else if (mode == Votify.ReceiverMode.EXTERNAL_VOTIFIER) {
            ChatUI.sendItem(sender, "Details", "&7Votes are handled by the external Votifier/NuVotifier plugin.");
        } else {
            ChatUI.sendItem(sender, "Details", "&7Enable votifier.built-in.enabled or install NuVotifier.");
        }
        ChatUI.sendFooter(sender);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("votify.admin")) return Collections.emptyList();

        if (args.length == 1) {
            List<String> completions = new ArrayList<>();
            completions.add("testvote");
            completions.add("party");
            completions.add("setvotes");
            completions.add("resetplayer");
            completions.add("topvoter");
            completions.add("editor");
            completions.add("rewardsettings");
            completions.add("reload");
            completions.add("webhook");
            completions.add("votifier");
            return completions;
        } else if (args.length == 2) {
            if (args[0].equalsIgnoreCase("party")) {
                List<String> completions = new ArrayList<>();
                completions.add("force");
                completions.add("add");
                completions.add("reset");
                return completions;
            } else if (args[0].equalsIgnoreCase("topvoter")) {
                List<String> completions = new ArrayList<>();
                completions.add("leaderboard");
                completions.add("givereward");
                completions.add("rewards");
                return completions;
            } else if (args[0].equalsIgnoreCase("testvote") || args[0].equalsIgnoreCase("setvotes") || args[0].equalsIgnoreCase("resetplayer")) {
                return null; // Return null to use default player list
            } else if (args[0].equalsIgnoreCase("webhook")) {
                List<String> completions = new ArrayList<>();
                completions.add("test");
                return completions;
            } else if (args[0].equalsIgnoreCase("votifier")) {
                List<String> completions = new ArrayList<>();
                completions.add("status");
                return completions;
            }
        } else if (args.length == 4 && args[0].equalsIgnoreCase("setvotes")) {
            List<String> completions = new ArrayList<>();
            completions.add("total");
            completions.add("monthly");
            completions.add("weekly");
            return completions;
        }
        return Collections.emptyList();
    }
}
