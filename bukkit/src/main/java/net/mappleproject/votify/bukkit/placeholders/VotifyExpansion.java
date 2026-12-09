package net.mappleproject.votify.bukkit.placeholders;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class VotifyExpansion extends PlaceholderExpansion {

    private final VotifyBukkitPlugin plugin;

    public VotifyExpansion(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "votify";
    }

    @Override
    public String getAuthor() {
        return "MappleProject";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String lowerParams = params.toLowerCase();

        if (lowerParams.equals("total") || lowerParams.equals("alltimetotal")) {
            return String.valueOf(plugin.getCore().getVoteDataService().getTotalServerVotes());
        }
        if (lowerParams.equals("lastmonthtotal")) {
            return String.valueOf(plugin.getCore().getVoteDataService().getLastMonthTotal());
        }
        if (lowerParams.equals("votepartyvotescurrent")) {
            return String.valueOf(plugin.getCore().getVoteDataService().getVotePartyCurrent());
        }
        if (lowerParams.equals("votepartyvotesneeded")) {
            int current = plugin.getCore().getVoteDataService().getVotePartyCurrent();
            int required = plugin.getCore().getVoteDataService().getVotePartyRequired();
            return String.valueOf(Math.max(0, required - current));
        }
        if (lowerParams.equals("votepartyvotesrequired")) {
            return String.valueOf(plugin.getCore().getVoteDataService().getVotePartyRequired());
        }
        if (lowerParams.equals("timeuntildayreset")) {
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime tomorrow = now.plusDays(1).with(LocalTime.MIDNIGHT);
            long seconds = ChronoUnit.SECONDS.between(now, tomorrow);
            return String.format("%02d:%02d", seconds / 3600, (seconds % 3600) / 60);
        }

        if (lowerParams.startsWith("top_")) {
            String[] parts = lowerParams.split("_");
            if (parts.length >= 4) {
                try {
                    String type = parts[1];
                    int number = Integer.parseInt(parts[2]);
                    String field = parts[3];

                    List<Map.Entry<UUID, Integer>> list = null;
                    if (type.equals("all")) list = plugin.getCore().getVoteDataService().getAllTimeTopVoters();
                    else if (type.equals("month")) list = plugin.getCore().getVoteDataService().getTopVoters();
                    else if (type.equals("week")) list = plugin.getCore().getVoteDataService().getWeeklyTopVoters();

                    if (list != null) {
                        if (number >= 1 && number <= list.size()) {
                            Map.Entry<UUID, Integer> entry = list.get(number - 1);
                            if (field.equals("name")) {
                                OfflinePlayer p = Bukkit.getOfflinePlayer(entry.getKey());
                                return p.getName() != null ? p.getName() : "Unknown";
                            } else if (field.equals("votes")) {
                                return String.valueOf(entry.getValue());
                            }
                        } else {
                            return field.equals("votes") ? "0" : "None";
                        }
                    }
                } catch (Exception e) {
                    return "Error";
                }
            }
        }

        if (player == null) return null;
        UUID uuid = player.getUniqueId();

        return switch (lowerParams) {
            case "total_alltime" -> String.valueOf(plugin.getCore().getVoteDataService().getPlayerStat(uuid, "total"));
            case "total_monthly" -> String.valueOf(plugin.getCore().getVoteDataService().getPlayerStat(uuid, "monthly"));
            case "total_weekly" -> String.valueOf(plugin.getCore().getVoteDataService().getPlayerStat(uuid, "weekly"));
            case "bestweeklytotal" -> String.valueOf(plugin.getCore().getVoteDataService().getPlayerStat(uuid, "best-weekly"));
            case "bestmonthlytotal" -> String.valueOf(plugin.getCore().getVoteDataService().getPlayerStat(uuid, "best-monthly"));
            case "monthvotestreak" -> String.valueOf(plugin.getCore().getVoteDataService().getPlayerStat(uuid, "streak"));
            case "bestmonthvotestreak" -> String.valueOf(plugin.getCore().getVoteDataService().getPlayerStat(uuid, "best-streak"));
            case "votepartycontributedvotes" -> String.valueOf(plugin.getCore().getVoteDataService().getPlayerStat(uuid, "voteparty-contribution"));
            case "top_all_position" -> String.valueOf(getRank(uuid, plugin.getCore().getVoteDataService().getAllTimeTopVoters()));
            case "top_month_position" -> String.valueOf(getRank(uuid, plugin.getCore().getVoteDataService().getTopVoters()));
            case "top_week_position" -> String.valueOf(getRank(uuid, plugin.getCore().getVoteDataService().getWeeklyTopVoters()));
            default -> null;
        };
    }

    private int getRank(UUID uuid, List<Map.Entry<UUID, Integer>> list) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).getKey().equals(uuid)) {
                return i + 1;
            }
        }
        return 0;
    }
}
