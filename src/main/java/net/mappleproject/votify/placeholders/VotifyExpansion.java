package net.mappleproject.votify.placeholders;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import net.mappleproject.votify.Votify;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class VotifyExpansion extends PlaceholderExpansion {

    private final Votify plugin;

    public VotifyExpansion(Votify plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "votify";
    }

    @Override
    public String getAuthor() {
        return "MappleStudio";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String lowerParams = params.toLowerCase();

        // --- Global Placeholders (No Player Required) ---

        if (lowerParams.equals("total")) {
            return String.valueOf(plugin.getVoteDataHandler().getTotalServerVotes());
        }
        
        if (lowerParams.equals("alltimetotal")) {
             // Assuming "6 months total" as requested, or just all time tracked
             // For now, returning total server votes as "all time"
             return String.valueOf(plugin.getVoteDataHandler().getTotalServerVotes());
        }
        
        if (lowerParams.equals("lastmonthtotal")) {
            return String.valueOf(plugin.getVoteDataHandler().getLastMonthTotal());
        }

        if (lowerParams.equals("votepartyvotescurrent")) {
            int current = plugin.getVoteDataHandler().isSqlite() 
                    ? plugin.getDatabaseManager().getMetaInt("voteparty_current", 0) 
                    : plugin.getVoteDataHandler().getVoteData().getInt("voteparty.current", 0);
            return String.valueOf(current);
        }
        
        if (lowerParams.equals("votepartyvotesneeded")) {
            int current = plugin.getVoteDataHandler().isSqlite() 
                    ? plugin.getDatabaseManager().getMetaInt("voteparty_current", 0) 
                    : plugin.getVoteDataHandler().getVoteData().getInt("voteparty.current", 0);
            int required = plugin.getVoteRewardsConfig().getInt("voteparty.votes-required", 50);
            return String.valueOf(Math.max(0, required - current));
        }
        
        if (lowerParams.equals("votepartyvotesrequired")) {
            return String.valueOf(plugin.getVoteRewardsConfig().getInt("voteparty.votes-required", 50));
        }
        
        if (lowerParams.equals("timeuntildayreset")) {
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime tomorrow = now.plusDays(1).with(LocalTime.MIDNIGHT);
            long seconds = ChronoUnit.SECONDS.between(now, tomorrow);
            long hours = seconds / 3600;
            long minutes = (seconds % 3600) / 60;
            return String.format("%02d:%02d", hours, minutes);
        }

        // Top Voter Placeholders
        if (lowerParams.startsWith("top_")) {
            String[] parts = lowerParams.split("_");
            // Format: top_<type>_<number>_<field>
            // Types: all, month, week
            
            if (parts.length >= 4) {
                try {
                    String type = parts[1];
                    int number = Integer.parseInt(parts[2]);
                    String field = parts[3]; // name or votes
                    
                    List<Map.Entry<UUID, Integer>> list = null;
                    if (type.equals("all")) list = plugin.getVoteDataHandler().getAllTimeTopVoters();
                    else if (type.equals("month")) list = plugin.getVoteDataHandler().getTopVoters();
                    else if (type.equals("week")) list = plugin.getVoteDataHandler().getWeeklyTopVoters();
                    
                    if (list != null) {
                        if (number <= list.size()) {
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

        // --- Player Specific Placeholders ---
        if (player == null) return null;

        UUID uuid = player.getUniqueId();

        switch (lowerParams) {
            case "total_alltime":
                return String.valueOf(plugin.getVoteDataHandler().getPlayerStat(uuid, "total"));
            case "total_monthly":
                return String.valueOf(plugin.getVoteDataHandler().getPlayerStat(uuid, "monthly"));
            case "total_weekly":
                return String.valueOf(plugin.getVoteDataHandler().getPlayerStat(uuid, "weekly"));
            case "bestweeklytotal":
                return String.valueOf(plugin.getVoteDataHandler().getPlayerStat(uuid, "best-weekly"));
            case "bestmonthlytotal":
                return String.valueOf(plugin.getVoteDataHandler().getPlayerStat(uuid, "best-monthly"));
            case "monthvotestreak":
                return String.valueOf(plugin.getVoteDataHandler().getPlayerStat(uuid, "streak"));
            case "bestmonthvotestreak":
                return String.valueOf(plugin.getVoteDataHandler().getPlayerStat(uuid, "best-streak"));
            case "votepartycontributedvotes":
                return String.valueOf(plugin.getVoteDataHandler().getPlayerStat(uuid, "voteparty-contribution"));
            case "top_all_position":
                return String.valueOf(getRank(player.getUniqueId(), plugin.getVoteDataHandler().getAllTimeTopVoters()));
            case "top_month_position":
                return String.valueOf(getRank(player.getUniqueId(), plugin.getVoteDataHandler().getTopVoters()));
            case "top_week_position":
                return String.valueOf(getRank(player.getUniqueId(), plugin.getVoteDataHandler().getWeeklyTopVoters()));
            default:
                return null;
        }
    }
    
    private int getRank(UUID uuid, List<Map.Entry<UUID, Integer>> list) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).getKey().equals(uuid)) {
                return i + 1;
            }
        }
        return 0; // Unranked
    }
}
