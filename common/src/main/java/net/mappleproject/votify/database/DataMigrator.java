package net.mappleproject.votify.database;

import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.platform.YamlConfigAdapter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Migrates legacy flatfile votedata.yml records into SQLite/MySQL without data loss.
 */
public final class DataMigrator {

    private DataMigrator() {
    }

    public static boolean migrateIfNecessary(VotifyPlatform platform, DatabaseManager dbManager) {
        if (dbManager == null || !dbManager.isEmpty()) {
            return false;
        }

        Path yamlFile = platform.getDataDirectory().resolve("votedata.yml");
        if (!Files.exists(yamlFile)) {
            return false;
        }

        YamlConfigAdapter yaml = new YamlConfigAdapter();
        try {
            yaml.load(yamlFile);
        } catch (Exception e) {
            platform.getLogger().warning("Failed to read votedata.yml during migration: " + e.getMessage());
            return false;
        }

        Set<String> playerUuids = yaml.getKeys("players");
        if (playerUuids.isEmpty()) {
            return false;
        }

        platform.getLogger().info("Found legacy votedata.yml with existing player data. Starting automatic database migration...");

        int migratedCount = 0;
        for (String uuidStr : playerUuids) {
            try {
                UUID uuid = UUID.fromString(uuidStr);
                String path = "players." + uuidStr;
                int total = yaml.getInt(path + ".total", 0);
                int monthly = yaml.getInt(path + ".monthly", 0);
                int weekly = yaml.getInt(path + ".weekly", 0);
                int streak = yaml.getInt(path + ".streak", 0);
                int bestStreak = yaml.getInt(path + ".best-streak", 0);
                int bestMonthly = yaml.getInt(path + ".best-monthly", 0);
                int bestWeekly = yaml.getInt(path + ".best-weekly", 0);
                int wins = yaml.getInt(path + ".wins", 0);
                int contribution = yaml.getInt(path + ".voteparty-contribution", 0);
                String lastService = yaml.getString(path + ".last-vote-service", "Unknown");
                long lastTime = yaml.getLong(path + ".last-vote-time", 0);

                String playerName = platform.resolveKnownPlayerName(uuid);
                if (playerName == null || playerName.isBlank()) {
                    playerName = "Unknown";
                }

                dbManager.insertMigratedPlayer(uuid, playerName, total, monthly, weekly,
                        streak, bestStreak, bestMonthly, bestWeekly, wins, contribution, lastService, lastTime);
                migratedCount++;
            } catch (IllegalArgumentException ignored) {
            }
        }

        for (String uuidStr : yaml.getKeys("queue")) {
            try {
                UUID uuid = UUID.fromString(uuidStr);
                List<String> rewards = yaml.getStringList("queue." + uuidStr);
                if (!rewards.isEmpty()) {
                    dbManager.addPendingRewards(uuid, rewards);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }

        for (String monthKey : yaml.getKeys("unclaimed_rewards")) {
            for (String uuidStr : yaml.getKeys("unclaimed_rewards." + monthKey)) {
                try {
                    UUID uuid = UUID.fromString(uuidStr);
                    int rank = yaml.getInt("unclaimed_rewards." + monthKey + "." + uuidStr + ".rank", 1);
                    dbManager.storeUnclaimedReward(monthKey, uuid, rank);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }

        int partyCurrent = yaml.getInt("voteparty.current", 0);
        dbManager.setMetaInt("voteparty_current", partyCurrent);
        dbManager.setMeta("migrated_from_yaml", "true");

        platform.getLogger().info("Database auto-migration completed successfully! Migrated " + migratedCount + " players.");
        return true;
    }
}
