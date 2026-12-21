package net.mappleproject.votify.commands;

import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.bridge.HmacSigner;
import net.mappleproject.votify.platform.PlatformCommandSender;
import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.votifier.BuiltInVotifierServer;
import net.mappleproject.votify.votifier.IncomingVoteRateLimiter;
import net.mappleproject.votify.votifier.VotifierKeyManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shared admin command logic across Bukkit (/votifyadmin, votify.admin.*)
 * and Proxy (/votifyproxyadmin, votifyproxy.admin.*).
 */
public class VotifyAdminCommandCore {

    private final VotifyCore core;

    public VotifyAdminCommandCore(VotifyCore core) {
        this.core = core;
    }

    public boolean isProxyEnvironment() {
        VotifyPlatform.EnvironmentType env = core.getPlatform().getEnvironmentType();
        return env == VotifyPlatform.EnvironmentType.PROXY_VELOCITY
                || env == VotifyPlatform.EnvironmentType.PROXY_BUNGEECORD;
    }

    public String getPermissionPrefix() {
        return isProxyEnvironment() ? "votifyproxy.admin" : "votify.admin";
    }

    public String getCommandLabel() {
        return isProxyEnvironment() ? "/votifyproxyadmin" : "/votifyadmin";
    }

    public boolean hasAdminPerm(PlatformCommandSender sender, String subNode) {
        if (sender == null) {
            return false;
        }
        String prefix = getPermissionPrefix();
        if (sender.hasPermission(prefix + ".*")) {
            return true;
        }
        return subNode != null && !subNode.isEmpty() && sender.hasPermission(prefix + "." + subNode);
    }

    public boolean hasAnyAdminPerm(PlatformCommandSender sender) {
        if (sender == null) {
            return false;
        }
        String prefix = getPermissionPrefix();
        if (sender.hasPermission(prefix + ".*")) {
            return true;
        }
        List<String> nodes = new ArrayList<>(List.of(
                "help", "testvote", "party", "setvotes", "resetplayer",
                "topvoter", "webhook", "votifier", "bridge", "update", "reload"
        ));
        if (!isProxyEnvironment()) {
            nodes.add("editor");
        }
        for (String node : nodes) {
            if (sender.hasPermission(prefix + "." + node)) {
                return true;
            }
        }
        return false;
    }

    public void execute(PlatformCommandSender sender, String[] args) {
        if (args.length == 0) {
            if (!hasAdminPerm(sender, "help") && !hasAnyAdminPerm(sender)) {
                sender.sendMessage(core.getMessage("no-permission"));
                return;
            }
            sendHelpMessage(sender);
            return;
        }

        String sub = args[0].toLowerCase();
        String permNode = resolvePermNode(sub);
        if (permNode != null && !hasAdminPerm(sender, permNode)) {
            sender.sendMessage(core.getMessage("no-permission"));
            return;
        }

        String cmd = getCommandLabel();
        switch (sub) {
            case "help" -> sendHelpMessage(sender);
            case "testvote" -> {
                if (args.length < 3) {
                    ChatUI.sendError(sender, "Usage: " + cmd + " testvote <player> <servicename>");
                    return;
                }
                String playerName = args[1];
                String serviceName = args[2];
                core.getVoteProcessingService().handleIncomingVote(playerName, serviceName, "127.0.0.1");
                ChatUI.sendSuccess(sender, "Dispatched simulated vote for &e" + playerName + " &ffrom &e" + serviceName + "&f.");
            }
            case "topvoter" -> {
                if (args.length < 2) {
                    ChatUI.sendError(sender, "Usage: " + cmd + " topvoter <leaderboard|givereward|rewards>");
                    return;
                }
                handleTopVoter(sender, args[1].toLowerCase());
            }
            case "party" -> handleParty(sender, args);
            case "setvotes" -> handleSetVotes(sender, args);
            case "resetplayer" -> {
                if (args.length < 2) {
                    ChatUI.sendError(sender, "Usage: " + cmd + " resetplayer <player>");
                    return;
                }
                VotifyPlatform.PlayerIdentity target = core.getPlatform().resolveKnownPlayer(args[1]);
                if (target == null || target.uuid() == null) {
                    ChatUI.sendError(sender, "Player &e" + args[1] + " &fnot found.");
                    return;
                }
                core.getVoteDataService().resetPlayerData(target.uuid());
                ChatUI.sendSuccess(sender, "Successfully reset all voting stats for player: &e" + args[1]);
            }
            case "reload" -> {
                core.reload();
                sender.sendMessage(core.getMessage("reload"));
            }
            case "webhook" -> {
                if (args.length < 2 || !args[1].equalsIgnoreCase("test")) {
                    ChatUI.sendError(sender, "Usage: " + cmd + " webhook test");
                    return;
                }
                core.getWebhookManager().sendTestWebhook(sender);
            }
            case "votifier" -> {
                if (args.length < 2 || !args[1].equalsIgnoreCase("status")) {
                    ChatUI.sendError(sender, "Usage: " + cmd + " votifier status");
                    return;
                }
                showVotifierStatus(sender);
            }
            case "bridge" -> {
                if (args.length < 2 || !args[1].equalsIgnoreCase("status")) {
                    ChatUI.sendError(sender, "Usage: " + cmd + " bridge status");
                    return;
                }
                showBridgeStatus(sender);
            }
            case "update" -> core.getUpdateCheckerService().checkForUpdatesForSender(sender);
            default -> {
                if (!hasAdminPerm(sender, "help") && !hasAnyAdminPerm(sender)) {
                    sender.sendMessage(core.getMessage("no-permission"));
                    return;
                }
                sendHelpMessage(sender);
            }
        }
    }

    private String resolvePermNode(String sub) {
        return switch (sub) {
            case "help" -> "help";
            case "testvote" -> "testvote";
            case "topvoter" -> "topvoter";
            case "party" -> "party";
            case "setvotes" -> "setvotes";
            case "resetplayer" -> "resetplayer";
            case "reload" -> "reload";
            case "webhook" -> "webhook";
            case "votifier" -> "votifier";
            case "bridge" -> "bridge";
            case "update" -> "update";
            case "editor", "rewardsettings" -> "editor";
            default -> null;
        };
    }

    private void handleParty(PlatformCommandSender sender, String[] args) {
        String cmd = getCommandLabel();
        if (args.length < 2) {
            ChatUI.sendError(sender, "Usage: " + cmd + " party <force|add|reset> [amount]");
            return;
        }
        String action = args[1].toLowerCase();
        switch (action) {
            case "force" -> {
                core.getVoteDataService().triggerVoteParty();
                ChatUI.sendSuccess(sender, "Forced Vote Party triggered successfully!");
            }
            case "add" -> {
                if (args.length < 3) {
                    ChatUI.sendError(sender, "Usage: " + cmd + " party add <amount>");
                    return;
                }
                try {
                    int amount = Integer.parseInt(args[2]);
                    core.getVoteDataService().addVotePartyVotes(amount);
                    ChatUI.sendSuccess(sender, "Added &e" + amount + " &fvotes to Vote Party progress. Current: &#00c6ff"
                            + core.getVoteDataService().getVotePartyCurrent() + "/" + core.getVoteDataService().getVotePartyRequired());
                } catch (NumberFormatException e) {
                    ChatUI.sendError(sender, "Amount must be an integer number!");
                }
            }
            case "reset" -> {
                core.getVoteDataService().resetVoteParty();
                ChatUI.sendSuccess(sender, "Vote Party progress has been reset to 0.");
            }
            default -> ChatUI.sendError(sender, "Unknown action. Use: " + cmd + " party <force|add|reset>");
        }
    }

    private void handleSetVotes(PlatformCommandSender sender, String[] args) {
        if (args.length < 3) {
            ChatUI.sendError(sender, "Usage: " + getCommandLabel() + " setvotes <player> <amount> [monthly|weekly|total]");
            return;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            ChatUI.sendError(sender, "Amount must be a valid integer!");
            return;
        }
        String stat = (args.length >= 4) ? args[3].toLowerCase() : "total";
        if (!stat.equals("monthly") && !stat.equals("weekly") && !stat.equals("total")) {
            ChatUI.sendError(sender, "Stat must be: monthly, weekly, or total");
            return;
        }
        VotifyPlatform.PlayerIdentity target = core.getPlatform().resolveKnownPlayer(args[1]);
        if (target == null || target.uuid() == null) {
            ChatUI.sendError(sender, "Player &e" + args[1] + " &fnot found.");
            return;
        }
        core.getVoteDataService().setPlayerVotes(target.uuid(), stat, amount);
        ChatUI.sendSuccess(sender, "Set &e" + stat + " &fvotes of &e" + args[1] + " &fto &e" + amount + "&f.");
    }

    private void handleTopVoter(PlatformCommandSender sender, String arg) {
        switch (arg) {
            case "leaderboard" -> showLeaderboard(sender);
            case "givereward" -> {
                ChatUI.sendWarning(sender, "Making top voter rewards available for manual claim (normally automated at month end).");
                List<Map.Entry<UUID, Integer>> top = core.getVoteDataService().getTopVoters();
                if (top.isEmpty()) {
                    ChatUI.sendError(sender, "No top voters found to reward.");
                    return;
                }
                int count = core.getVoteDataService().distributeTopVoterRewards(top);
                ChatUI.sendSuccess(sender, "Rewards are now available for claim by &#00c6ff" + count + " &fplayers.");
            }
            case "rewards" -> showRewards(sender);
            default -> ChatUI.sendError(sender, "Unknown argument. Use: leaderboard, givereward, rewards");
        }
    }

    private void showLeaderboard(PlatformCommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "MONTHLY TOP VOTERS");
        List<Map.Entry<UUID, Integer>> topVoters = core.getVoteDataService().getTopVoters();
        if (topVoters.isEmpty()) {
            ChatUI.sendLine(sender, "&7No votes recorded this month.");
        } else {
            for (int i = 0; i < Math.min(topVoters.size(), 10); i++) {
                Map.Entry<UUID, Integer> entry = topVoters.get(i);
                String name = core.getPlatform().resolveKnownPlayerName(entry.getKey());
                if (name == null || name.isBlank()) name = "Unknown";
                ChatUI.sendItem(sender, "#" + (i + 1) + " " + name, "&#00c6ff&l" + entry.getValue() + " &7votes");
            }
        }
        ChatUI.sendFooter(sender);
    }

    private void showRewards(PlatformCommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "TOP VOTER REWARDS");
        Set<String> keys = core.getVoteRewardsConfig().getKeys("topvoterrewards");
        if (keys.isEmpty()) {
            ChatUI.sendLine(sender, "&cNo rewards configured.");
        } else {
            for (String key : keys) {
                List<String> rewards = core.getVoteRewardsConfig().getStringList("topvoterrewards." + key);
                ChatUI.sendItem(sender, "Rank(s) [" + key + "]", rewards.size() + " reward(s)");
                for (String reward : rewards) {
                    ChatUI.sendLine(sender, "  &7- &f" + reward);
                }
            }
        }
        ChatUI.sendFooter(sender);
    }

    public void showVotifierStatus(PlatformCommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "VOTIFIER STATUS");
        VotifyCore.ReceiverMode mode = core.getReceiverMode();
        String modeLabel = switch (mode) {
            case EXTERNAL_VOTIFIER -> "&#2ed573&lExternal NuVotifier/Votifier &7(Priority)";
            case BUILT_IN -> "&#2ed573&lBuilt-in Listener &7(Active)";
            case BRIDGED_BACKEND -> "&#00c6ff&lProxy Bridge Backend &7(Port Disabled)";
            case BIND_FAILED -> "&#ff4757&lBuilt-in Listener &7(Bind Failed)";
            case DISABLED -> "&#ffa502&lDisabled";
        };
        ChatUI.sendItem(sender, "Platform", "&f" + core.getPlatform().getPlatformLabel());
        ChatUI.sendItem(sender, "Receiver Mode", modeLabel);

        if (mode == VotifyCore.ReceiverMode.BUILT_IN && core.getBuiltInVotifierServer() != null) {
            BuiltInVotifierServer server = core.getBuiltInVotifierServer();
            VotifierKeyManager km = core.getVotifierKeyManager();
            IncomingVoteRateLimiter limiter = core.getVoteRateLimiter();
            boolean disableV1 = core.getConfig().getBoolean("votifier.built-in.disable-v1", false);
            String protocols = disableV1 ? "Votifier v2 only" : "Votifier v2 + Votifier v1";

            ChatUI.sendItem(sender, "Bind Address", "&f" + server.getHost() + ":" + server.getBoundPort());
            ChatUI.sendItem(sender, "Max Connections", "&#00c6ff" + server.getMaxConnections());
            ChatUI.sendItem(sender, "Protocols", "&#00c6ff" + protocols);
            ChatUI.sendItem(sender, "Default Token", "&e" + (km != null ? km.getMaskedDefaultToken() : "Not configured"));
            ChatUI.sendItem(sender, "RSA Public Key", "&7plugins/Votify/rsa/public.key");
            if (limiter != null) {
                ChatUI.sendItem(sender, "Blocked Requests",
                        "&#ffa502" + limiter.getBlockedRateLimitCount() + " &7(Rate Limit) / &#ff4757"
                                + limiter.getBlockedReplayCount() + " &7(Replay)");
            }
        } else if (mode == VotifyCore.ReceiverMode.BIND_FAILED) {
            ChatUI.sendItem(sender, "Error", "&#ff4757" + core.getLastVotifierBindError());
        } else if (mode == VotifyCore.ReceiverMode.EXTERNAL_VOTIFIER) {
            ChatUI.sendItem(sender, "Details", "&7Votes are handled by the external Votifier/NuVotifier plugin.");
        } else if (mode == VotifyCore.ReceiverMode.BRIDGED_BACKEND) {
            ChatUI.sendItem(sender, "Details", "&7Port 8192 is closed on this backend; votes arrive via signed votify:bridge.");
        }
        ChatUI.sendFooter(sender);
    }

    public void showBridgeStatus(PlatformCommandSender sender) {
        ChatUI.sendHeader(sender, "VOTIFY", "BRIDGE STATUS");
        boolean enabled = core.getConfig().getBoolean("proxy-bridge.enabled", false);
        String secret = core.getConfig().getString("proxy-bridge.shared-secret", "");
        boolean validSecret = HmacSigner.isValidSecret(secret);
        ChatUI.sendItem(sender, "Environment", "&f" + core.getPlatform().getEnvironmentType());
        ChatUI.sendItem(sender, "Bridge Enabled", enabled ? "&#2ed573true" : "&#ffa502false");
        ChatUI.sendItem(sender, "Shared Secret", validSecret ? "&#2ed573Configured (>= 32 chars)" : "&#ff4757Invalid / Missing (Lockdown)");
        ChatUI.sendItem(sender, "VoteParty Scope", "&#00c6ff" + core.getConfig().getString("voteparty.scope", "LOCAL").toUpperCase());
        ChatUI.sendItem(sender, "Storage Engine", "&#00c6ff" + core.getStorageTypeName());
        ChatUI.sendFooter(sender);
    }

    public void sendHelpMessage(PlatformCommandSender sender) {
        String cmd = getCommandLabel();
        ChatUI.sendHeader(sender, "VOTIFY", isProxyEnvironment() ? "PROXY ADMIN PANEL" : "ADMIN PANEL");
        ChatUI.sendCommand(sender, cmd + " testvote <player> <service>", "Simulate a vote.");
        ChatUI.sendCommand(sender, cmd + " party <force|add|reset>", "Manage vote party event.");
        ChatUI.sendCommand(sender, cmd + " setvotes <player> <amount> [type]", "Set player votes.");
        ChatUI.sendCommand(sender, cmd + " resetplayer <player>", "Reset player votes.");
        ChatUI.sendCommand(sender, cmd + " topvoter <leaderboard|givereward|rewards>", "Manage top voters.");
        if (!isProxyEnvironment()) {
            ChatUI.sendCommand(sender, cmd + " editor", "Open in-game reward editor GUI.");
        }
        ChatUI.sendCommand(sender, cmd + " webhook test", "Send a test Discord webhook.");
        ChatUI.sendCommand(sender, cmd + " votifier status", "View Votifier listener status.");
        ChatUI.sendCommand(sender, cmd + " bridge status", "View Proxy-Backend bridge status.");
        ChatUI.sendCommand(sender, cmd + " update", "Check for Votify updates.");
        ChatUI.sendCommand(sender, cmd + " reload", "Reload configuration.");
        ChatUI.sendFooter(sender);
    }

    public List<String> tabComplete(PlatformCommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> allowed = new ArrayList<>();
            for (String sub : List.of(
                    "help", "testvote", "party", "setvotes", "resetplayer", "topvoter",
                    "webhook", "votifier", "bridge", "update", "reload"
            )) {
                if (hasAdminPerm(sender, sub)) {
                    allowed.add(sub);
                }
            }
            if (!isProxyEnvironment() && hasAdminPerm(sender, "editor")) {
                allowed.add("editor");
                allowed.add("rewardsettings");
            }
            return TabCompleteUtil.filterClosest(allowed, args[0]);
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            String permNode = resolvePermNode(sub);
            if (permNode != null && !hasAdminPerm(sender, permNode)) {
                return Collections.emptyList();
            }
            List<String> subOptions = switch (sub) {
                case "party" -> Arrays.asList("force", "add", "reset");
                case "topvoter" -> Arrays.asList("leaderboard", "givereward", "rewards");
                case "webhook" -> Collections.singletonList("test");
                case "votifier", "bridge" -> Collections.singletonList("status");
                default -> Collections.emptyList();
            };
            return TabCompleteUtil.filterClosest(subOptions, args[1]);
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("setvotes") && hasAdminPerm(sender, "setvotes")) {
            return TabCompleteUtil.filterClosest(Arrays.asList("total", "monthly", "weekly"), args[3]);
        }
        return Collections.emptyList();
    }

    public List<String> tabComplete(String[] args) {
        if (args.length == 1) {
            List<String> list = new ArrayList<>(Arrays.asList(
                    "help", "testvote", "party", "setvotes", "resetplayer", "topvoter",
                    "webhook", "votifier", "bridge", "update", "reload"
            ));
            if (!isProxyEnvironment()) {
                list.add("editor");
                list.add("rewardsettings");
            }
            return TabCompleteUtil.filterClosest(list, args[0]);
        }
        if (args.length == 2) {
            List<String> subOptions = switch (args[0].toLowerCase()) {
                case "party" -> Arrays.asList("force", "add", "reset");
                case "topvoter" -> Arrays.asList("leaderboard", "givereward", "rewards");
                case "webhook" -> Collections.singletonList("test");
                case "votifier", "bridge" -> Collections.singletonList("status");
                default -> Collections.emptyList();
            };
            return TabCompleteUtil.filterClosest(subOptions, args[1]);
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("setvotes")) {
            return TabCompleteUtil.filterClosest(Arrays.asList("total", "monthly", "weekly"), args[3]);
        }
        return Collections.emptyList();
    }
}
