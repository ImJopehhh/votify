package net.mappleproject.votify.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import net.mappleproject.votify.platform.YamlConfigAdapter;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Dual-engine HikariCP database manager supporting SQLite (WAL) and MySQL 8.x
 * with adaptive pool sizing for 1-2 core proxies, atomic reward popping, and cluster CAS reset locking.
 */
public class DatabaseManager {

    private final Path dataDir;
    private final YamlConfigAdapter config;
    private final Logger logger;
    private final DatabaseType databaseType;
    private final Object lock = new Object();
    private HikariDataSource dataSource;
    private AutoCloseable driverResource;

    public DatabaseManager(Path dataDir, YamlConfigAdapter config, Logger logger, DatabaseType databaseType) {
        this.dataDir = dataDir;
        this.config = config;
        this.logger = logger;
        this.databaseType = databaseType;
    }

    public static int resolveAdaptiveMysqlPoolSize(String configured) {
        if (configured != null && !configured.isBlank() && !configured.trim().equalsIgnoreCase("auto")) {
            try {
                return Math.max(1, Math.min(16, Integer.parseInt(configured.trim())));
            } catch (NumberFormatException ignored) {
            }
        }
        int cores = Runtime.getRuntime().availableProcessors();
        return Math.min(8, Math.max(2, cores * 2));
    }

    public void initialize() throws Exception {
        synchronized (lock) {
            Files.createDirectories(dataDir);
            Path libsDir = dataDir.resolve("libs");
            boolean allowDownload = config.getBoolean("storage.auto-download-drivers", true);

            HikariConfig hikari = new HikariConfig();
            hikari.setPoolName("Votify-" + databaseType.name());
            hikari.setConnectionTimeout(5000L);

            if (databaseType == DatabaseType.MYSQL) {
                String host = config.getString("storage.mysql.host", "127.0.0.1");
                int port = config.getInt("storage.mysql.port", 3306);
                String database = config.getString("storage.mysql.database", "votify");
                String user = config.getString("storage.mysql.username", "votify");
                String password = config.getString("storage.mysql.password", "");
                boolean useSsl = config.getBoolean("storage.mysql.use-ssl", false);
                int poolSize = resolveAdaptiveMysqlPoolSize(config.getString("storage.mysql.pool-size", "auto"));

                String jdbcUrl = "jdbc:mysql://" + host + ":" + port + "/" + database
                        + "?useSSL=" + useSsl
                        + "&allowPublicKeyRetrieval=true"
                        + "&characterEncoding=utf8"
                        + "&serverTimezone=UTC";
                Properties props = new Properties();
                props.setProperty("user", user);
                props.setProperty("password", password);

                DataSource ds = DatabaseDriverResolver.resolveDataSource(DatabaseType.MYSQL, jdbcUrl, props, libsDir, allowDownload, logger);
                this.driverResource = (ds instanceof AutoCloseable closeable) ? closeable : null;
                hikari.setDataSource(ds);
                hikari.setMaximumPoolSize(poolSize);
                hikari.setMinimumIdle(Math.min(2, poolSize));
                hikari.addDataSourceProperty("cachePrepStmts", "true");
                hikari.addDataSourceProperty("prepStmtCacheSize", "250");
                hikari.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
            } else {
                Path dbFile = dataDir.resolve("votify.db");
                String jdbcUrl = "jdbc:sqlite:" + dbFile.toAbsolutePath();
                DataSource ds = DatabaseDriverResolver.resolveDataSource(DatabaseType.SQLITE, jdbcUrl, new Properties(), libsDir, allowDownload, logger);
                this.driverResource = (ds instanceof AutoCloseable closeable) ? closeable : null;
                hikari.setDataSource(ds);
                hikari.setMaximumPoolSize(1);
                hikari.setMinimumIdle(1);
                hikari.setConnectionInitSql("PRAGMA journal_mode = WAL; PRAGMA synchronous = NORMAL; PRAGMA busy_timeout = 5000;");
            }

            try {
                this.dataSource = new HikariDataSource(hikari);
                createSchema();
            } catch (Exception ex) {
                close();
                throw ex;
            }
        }
    }

    private void createSchema() throws SQLException {
        String autoIdCol = (databaseType == DatabaseType.MYSQL)
                ? "id INT AUTO_INCREMENT PRIMARY KEY"
                : "id INTEGER PRIMARY KEY AUTOINCREMENT";
        String milestonesCol = (databaseType == DatabaseType.MYSQL)
                ? "claimed_milestones VARCHAR(512) DEFAULT ''"
                : "claimed_milestones TEXT DEFAULT ''";

        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS votify_players (" +
                    "uuid VARCHAR(36) PRIMARY KEY, " +
                    "name VARCHAR(32), " +
                    "total_votes INT DEFAULT 0, " +
                    "monthly_votes INT DEFAULT 0, " +
                    "weekly_votes INT DEFAULT 0, " +
                    "streak INT DEFAULT 0, " +
                    "best_streak INT DEFAULT 0, " +
                    "best_monthly INT DEFAULT 0, " +
                    "best_weekly INT DEFAULT 0, " +
                    "wins INT DEFAULT 0, " +
                    "voteparty_contribution INT DEFAULT 0, " +
                    milestonesCol + ", " +
                    "last_vote_service VARCHAR(64), " +
                    "last_vote_time BIGINT DEFAULT 0" +
                    ");");

            // Ensure claimed_milestones exists on older schemas
            try {
                stmt.execute("ALTER TABLE votify_players ADD COLUMN " + milestonesCol + ";");
            } catch (SQLException ignored) {
            }

            createIndexIfMissing(stmt, "idx_monthly", "CREATE INDEX idx_monthly ON votify_players(monthly_votes DESC);");
            createIndexIfMissing(stmt, "idx_weekly", "CREATE INDEX idx_weekly ON votify_players(weekly_votes DESC);");
            createIndexIfMissing(stmt, "idx_total", "CREATE INDEX idx_total ON votify_players(total_votes DESC);");

            stmt.execute("CREATE TABLE IF NOT EXISTS votify_queue (" +
                    autoIdCol + ", " +
                    "uuid VARCHAR(36) NOT NULL, " +
                    "reward_string TEXT NOT NULL" +
                    ");");

            stmt.execute("CREATE TABLE IF NOT EXISTS votify_unclaimed (" +
                    autoIdCol + ", " +
                    "month_key VARCHAR(10) NOT NULL, " +
                    "uuid VARCHAR(36) NOT NULL, " +
                    "`rank` INT NOT NULL, " +
                    "timestamp BIGINT NOT NULL" +
                    ");");

            stmt.execute("CREATE TABLE IF NOT EXISTS votify_history (" +
                    autoIdCol + ", " +
                    "month_key VARCHAR(10) NOT NULL, " +
                    "`rank` INT NOT NULL, " +
                    "uuid VARCHAR(36) NOT NULL, " +
                    "votes INT NOT NULL" +
                    ");");

            stmt.execute("CREATE TABLE IF NOT EXISTS votify_metadata (" +
                    "meta_key VARCHAR(64) PRIMARY KEY, " +
                    "meta_value TEXT NOT NULL" +
                    ");");
        }
    }

    private void createIndexIfMissing(Statement stmt, String indexName, String mysqlCreateSql) {
        try {
            if (databaseType == DatabaseType.SQLITE) {
                stmt.execute(mysqlCreateSql.replace("CREATE INDEX ", "CREATE INDEX IF NOT EXISTS "));
            } else {
                stmt.execute(mysqlCreateSql);
            }
        } catch (SQLException ignored) {
        }
    }

    public void close() {
        synchronized (lock) {
            if (dataSource != null && !dataSource.isClosed()) {
                dataSource.close();
            }
            dataSource = null;
            if (driverResource != null) {
                try {
                    driverResource.close();
                } catch (Exception ignored) {
                }
                driverResource = null;
            }
        }
    }

    public DatabaseType getDatabaseType() {
        return databaseType;
    }

    public boolean isEmpty() {
        synchronized (lock) {
            try (Connection conn = dataSource.getConnection();
                 Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM votify_players;")) {
                if (rs.next()) {
                    return rs.getInt(1) == 0;
                }
            } catch (SQLException e) {
                logger.severe("Error checking if database is empty: " + e.getMessage());
            }
            return true;
        }
    }

    public void addVote(UUID uuid, String playerName, String serviceName) {
        synchronized (lock) {
            String sql = (databaseType == DatabaseType.MYSQL)
                    ? "INSERT INTO votify_players (uuid, name, total_votes, monthly_votes, weekly_votes, streak, best_streak, best_monthly, best_weekly, wins, voteparty_contribution, last_vote_service, last_vote_time) " +
                    "VALUES (?, ?, 1, 1, 1, 0, 0, 1, 1, 0, 1, ?, ?) " +
                    "ON DUPLICATE KEY UPDATE " +
                    "name = VALUES(name), " +
                    "total_votes = total_votes + 1, " +
                    "monthly_votes = monthly_votes + 1, " +
                    "weekly_votes = weekly_votes + 1, " +
                    "best_monthly = GREATEST(best_monthly, monthly_votes), " +
                    "best_weekly = GREATEST(best_weekly, weekly_votes), " +
                    "voteparty_contribution = voteparty_contribution + 1, " +
                    "last_vote_service = VALUES(last_vote_service), " +
                    "last_vote_time = VALUES(last_vote_time);"
                    : "INSERT INTO votify_players (uuid, name, total_votes, monthly_votes, weekly_votes, streak, best_streak, best_monthly, best_weekly, wins, voteparty_contribution, last_vote_service, last_vote_time) " +
                    "VALUES (?, ?, 1, 1, 1, 0, 0, 1, 1, 0, 1, ?, ?) " +
                    "ON CONFLICT(uuid) DO UPDATE SET " +
                    "name = excluded.name, " +
                    "total_votes = total_votes + 1, " +
                    "monthly_votes = monthly_votes + 1, " +
                    "weekly_votes = weekly_votes + 1, " +
                    "best_monthly = MAX(best_monthly, monthly_votes + 1), " +
                    "best_weekly = MAX(best_weekly, weekly_votes + 1), " +
                    "voteparty_contribution = voteparty_contribution + 1, " +
                    "last_vote_service = excluded.last_vote_service, " +
                    "last_vote_time = excluded.last_vote_time;";

            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, playerName);
                ps.setString(3, serviceName);
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.severe("Error adding vote in database: " + e.getMessage());
            }
        }
    }

    public Map<String, Object> getPlayerStats(UUID uuid) {
        synchronized (lock) {
            Map<String, Object> stats = new HashMap<>();
            String sql = "SELECT * FROM votify_players WHERE uuid = ?;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.put("total", rs.getInt("total_votes"));
                        stats.put("monthly", rs.getInt("monthly_votes"));
                        stats.put("weekly", rs.getInt("weekly_votes"));
                        stats.put("streak", rs.getInt("streak"));
                        stats.put("best-streak", rs.getInt("best_streak"));
                        stats.put("best-monthly", rs.getInt("best_monthly"));
                        stats.put("best-weekly", rs.getInt("best_weekly"));
                        stats.put("wins", rs.getInt("wins"));
                        stats.put("voteparty-contribution", rs.getInt("voteparty_contribution"));
                        stats.put("last-vote-service", rs.getString("last_vote_service"));
                        stats.put("last-vote-time", rs.getLong("last_vote_time"));
                    }
                }
            } catch (SQLException e) {
                logger.severe("Error fetching player stats: " + e.getMessage());
            }
            return stats;
        }
    }

    public List<Map.Entry<UUID, Integer>> getTopVoters(int limit) {
        return getLeaderboardQuery("SELECT uuid, monthly_votes FROM votify_players WHERE monthly_votes > 0 ORDER BY monthly_votes DESC LIMIT ?;", limit);
    }

    public List<Map.Entry<UUID, Integer>> getWeeklyTopVoters(int limit) {
        return getLeaderboardQuery("SELECT uuid, weekly_votes FROM votify_players WHERE weekly_votes > 0 ORDER BY weekly_votes DESC LIMIT ?;", limit);
    }

    public List<Map.Entry<UUID, Integer>> getAllTimeTopVoters(int limit) {
        return getLeaderboardQuery("SELECT uuid, total_votes FROM votify_players WHERE total_votes > 0 ORDER BY total_votes DESC LIMIT ?;", limit);
    }

    private List<Map.Entry<UUID, Integer>> getLeaderboardQuery(String sql, int limit) {
        synchronized (lock) {
            List<Map.Entry<UUID, Integer>> list = new ArrayList<>();
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        try {
                            UUID u = UUID.fromString(rs.getString(1));
                            int votes = rs.getInt(2);
                            list.add(new AbstractMap.SimpleEntry<>(u, votes));
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                }
            } catch (SQLException e) {
                logger.severe("Error querying leaderboard: " + e.getMessage());
            }
            return list;
        }
    }

    public int getTotalServerVotes() {
        synchronized (lock) {
            String sql = "SELECT COALESCE(SUM(total_votes), 0) FROM votify_players;";
            try (Connection conn = dataSource.getConnection();
                 Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(sql)) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            } catch (SQLException e) {
                logger.severe("Error querying total votes: " + e.getMessage());
            }
            return 0;
        }
    }

    public void addPendingReward(UUID uuid, String rewardString) {
        synchronized (lock) {
            String sql = "INSERT INTO votify_queue (uuid, reward_string) VALUES (?, ?);";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, rewardString);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.severe("Error adding pending reward: " + e.getMessage());
            }
        }
    }

    public void addPendingRewards(UUID uuid, List<String> rewardStrings) {
        if (rewardStrings == null || rewardStrings.isEmpty()) {
            return;
        }
        synchronized (lock) {
            String sql = "INSERT INTO votify_queue (uuid, reward_string) VALUES (?, ?);";
            try (Connection conn = dataSource.getConnection()) {
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    for (String r : rewardStrings) {
                        ps.setString(1, uuid.toString());
                        ps.setString(2, r);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                    conn.commit();
                } catch (SQLException ex) {
                    conn.rollback();
                    throw ex;
                } finally {
                    conn.setAutoCommit(true);
                }
            } catch (SQLException e) {
                logger.severe("Error batch adding pending rewards: " + e.getMessage());
            }
        }
    }

    public List<String> getPendingRewards(UUID uuid) {
        synchronized (lock) {
            List<String> list = new ArrayList<>();
            String sql = "SELECT reward_string FROM votify_queue WHERE uuid = ? ORDER BY id ASC;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        list.add(rs.getString("reward_string"));
                    }
                }
            } catch (SQLException e) {
                logger.severe("Error querying pending rewards: " + e.getMessage());
            }
            return list;
        }
    }

    public void clearPendingRewards(UUID uuid) {
        synchronized (lock) {
            String sql = "DELETE FROM votify_queue WHERE uuid = ?;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.severe("Error clearing pending rewards: " + e.getMessage());
            }
        }
    }

    /**
     * Atomically reads and clears queued rewards inside one transaction.
     */
    public List<String> popPendingRewards(UUID uuid) {
        synchronized (lock) {
            List<String> list = new ArrayList<>();
            String selectSql = "SELECT reward_string FROM votify_queue WHERE uuid = ? ORDER BY id ASC;";
            String deleteSql = "DELETE FROM votify_queue WHERE uuid = ?;";
            try (Connection conn = dataSource.getConnection()) {
                conn.setAutoCommit(false);
                try {
                    try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
                        ps.setString(1, uuid.toString());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                list.add(rs.getString("reward_string"));
                            }
                        }
                    }
                    if (!list.isEmpty()) {
                        try (PreparedStatement del = conn.prepareStatement(deleteSql)) {
                            del.setString(1, uuid.toString());
                            del.executeUpdate();
                        }
                    }
                    conn.commit();
                } catch (SQLException ex) {
                    conn.rollback();
                    throw ex;
                } finally {
                    conn.setAutoCommit(true);
                }
            } catch (SQLException e) {
                logger.severe("Error popping pending rewards: " + e.getMessage());
            }
            return list;
        }
    }

    public void storeUnclaimedReward(String monthKey, UUID uuid, int rank) {
        synchronized (lock) {
            String sql = "INSERT INTO votify_unclaimed (month_key, uuid, `rank`, timestamp) VALUES (?, ?, ?, ?);";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, monthKey);
                ps.setString(2, uuid.toString());
                ps.setInt(3, rank);
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.severe("Error storing unclaimed reward: " + e.getMessage());
            }
        }
    }

    public int getUnclaimedRewardRank(UUID uuid) {
        synchronized (lock) {
            String sql = "SELECT id, month_key, `rank`, timestamp FROM votify_unclaimed WHERE uuid = ? ORDER BY id DESC LIMIT 1;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        int id = rs.getInt("id");
                        int rank = rs.getInt("rank");
                        long ts = rs.getLong("timestamp");
                        if (System.currentTimeMillis() - ts > 2419200000L) {
                            try (PreparedStatement del = conn.prepareStatement("DELETE FROM votify_unclaimed WHERE id = ?;")) {
                                del.setInt(1, id);
                                del.executeUpdate();
                            }
                            return -1;
                        }
                        return rank;
                    }
                }
            } catch (SQLException e) {
                logger.severe("Error fetching unclaimed reward: " + e.getMessage());
            }
            return -1;
        }
    }

    public void removeUnclaimedReward(UUID uuid) {
        synchronized (lock) {
            String sql = "DELETE FROM votify_unclaimed WHERE uuid = ?;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.severe("Error removing unclaimed reward: " + e.getMessage());
            }
        }
    }

    /**
     * Atomic Compare-And-Swap reset lock preventing split-brain monthly/weekly resets across MySQL clusters.
     */
    public boolean tryAcquireResetLock(String lockKey, String periodValue) {
        synchronized (lock) {
            String insertIgnoreSql = (databaseType == DatabaseType.MYSQL)
                    ? "INSERT IGNORE INTO votify_metadata (meta_key, meta_value) VALUES (?, ?);"
                    : "INSERT OR IGNORE INTO votify_metadata (meta_key, meta_value) VALUES (?, ?);";
            String updateIfChangedSql = "UPDATE votify_metadata SET meta_value = ? WHERE meta_key = ? AND meta_value <> ?;";

            try (Connection conn = dataSource.getConnection()) {
                try (PreparedStatement ins = conn.prepareStatement(insertIgnoreSql)) {
                    ins.setString(1, lockKey);
                    ins.setString(2, periodValue);
                    if (ins.executeUpdate() > 0) {
                        return true;
                    }
                }
                try (PreparedStatement upd = conn.prepareStatement(updateIfChangedSql)) {
                    upd.setString(1, periodValue);
                    upd.setString(2, lockKey);
                    upd.setString(3, periodValue);
                    return upd.executeUpdate() > 0;
                }
            } catch (SQLException e) {
                logger.severe("Error acquiring cluster reset lock: " + e.getMessage());
                return false;
            }
        }
    }

    public void processMonthlyReset(String monthKey, List<Map.Entry<UUID, Integer>> topVoters) {
        synchronized (lock) {
            try (Connection conn = dataSource.getConnection()) {
                conn.setAutoCommit(false);
                try {
                    int monthlyTotal = 0;
                    try (Statement stmt = conn.createStatement();
                         ResultSet rs = stmt.executeQuery("SELECT COALESCE(SUM(monthly_votes), 0) FROM votify_players;")) {
                        if (rs.next()) {
                            monthlyTotal = rs.getInt(1);
                        }
                    }
                    setMetaInternal(conn, "history_total_" + monthKey, String.valueOf(monthlyTotal));

                    String histSql = "INSERT INTO votify_history (month_key, `rank`, uuid, votes) VALUES (?, ?, ?, ?);";
                    try (PreparedStatement ps = conn.prepareStatement(histSql)) {
                        for (int i = 0; i < Math.min(topVoters.size(), 10); i++) {
                            Map.Entry<UUID, Integer> entry = topVoters.get(i);
                            ps.setString(1, monthKey);
                            ps.setInt(2, i + 1);
                            ps.setString(3, entry.getKey().toString());
                            ps.setInt(4, entry.getValue());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }

                    if (!topVoters.isEmpty()) {
                        String winSql = "UPDATE votify_players SET wins = wins + 1 WHERE uuid = ?;";
                        try (PreparedStatement ps = conn.prepareStatement(winSql)) {
                            ps.setString(1, topVoters.get(0).getKey().toString());
                            ps.executeUpdate();
                        }
                    }

                    String streakSql = "UPDATE votify_players SET " +
                            "streak = CASE WHEN monthly_votes > 0 THEN streak + 1 ELSE 0 END, " +
                            "best_streak = CASE WHEN monthly_votes > 0 AND (streak + 1) > best_streak THEN streak + 1 ELSE best_streak END, " +
                            "monthly_votes = 0;";
                    try (Statement stmt = conn.createStatement()) {
                        stmt.executeUpdate(streakSql);
                    }
                    conn.commit();
                } catch (SQLException ex) {
                    conn.rollback();
                    throw ex;
                } finally {
                    conn.setAutoCommit(true);
                }
            } catch (SQLException e) {
                logger.severe("Error processing monthly reset in database: " + e.getMessage());
            }
        }
    }

    public void processWeeklyReset() {
        synchronized (lock) {
            try (Connection conn = dataSource.getConnection();
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("UPDATE votify_players SET weekly_votes = 0;");
            } catch (SQLException e) {
                logger.severe("Error resetting weekly votes in database: " + e.getMessage());
            }
        }
    }

    public int getLastMonthTotal(String monthKey) {
        synchronized (lock) {
            String val = getMeta("history_total_" + monthKey, null);
            if (val != null) {
                try {
                    return Integer.parseInt(val);
                } catch (NumberFormatException ignored) {
                }
            }
            String sql = "SELECT COALESCE(SUM(votes), 0) FROM votify_history WHERE month_key = ?;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, monthKey);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return rs.getInt(1);
                    }
                }
            } catch (SQLException e) {
                logger.severe("Error fetching last month total from database: " + e.getMessage());
            }
            return 0;
        }
    }

    public void setMeta(String key, String value) {
        synchronized (lock) {
            try (Connection conn = dataSource.getConnection()) {
                setMetaInternal(conn, key, value);
            } catch (SQLException e) {
                logger.severe("Error setting metadata in database: " + e.getMessage());
            }
        }
    }

    private void setMetaInternal(Connection conn, String key, String value) throws SQLException {
        String sql = (databaseType == DatabaseType.MYSQL)
                ? "INSERT INTO votify_metadata (meta_key, meta_value) VALUES (?, ?) ON DUPLICATE KEY UPDATE meta_value = VALUES(meta_value);"
                : "INSERT INTO votify_metadata (meta_key, meta_value) VALUES (?, ?) ON CONFLICT(meta_key) DO UPDATE SET meta_value = excluded.meta_value;";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    public String getMeta(String key, String def) {
        synchronized (lock) {
            String sql = "SELECT meta_value FROM votify_metadata WHERE meta_key = ?;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return rs.getString("meta_value");
                    }
                }
            } catch (SQLException e) {
                logger.severe("Error getting metadata from database: " + e.getMessage());
            }
            return def;
        }
    }

    public int getMetaInt(String key, int def) {
        String val = getMeta(key, null);
        if (val != null) {
            try {
                return Integer.parseInt(val);
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    public void setMetaInt(String key, int val) {
        setMeta(key, String.valueOf(val));
    }

    public void insertMigratedPlayer(UUID uuid, String name, int total, int monthly, int weekly,
                                     int streak, int bestStreak, int bestMonthly, int bestWeekly,
                                     int wins, int contribution, String lastService, long lastTime) {
        synchronized (lock) {
            String sql = "REPLACE INTO votify_players " +
                    "(uuid, name, total_votes, monthly_votes, weekly_votes, streak, best_streak, best_monthly, best_weekly, wins, voteparty_contribution, last_vote_service, last_vote_time) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, name);
                ps.setInt(3, total);
                ps.setInt(4, monthly);
                ps.setInt(5, weekly);
                ps.setInt(6, streak);
                ps.setInt(7, bestStreak);
                ps.setInt(8, bestMonthly);
                ps.setInt(9, bestWeekly);
                ps.setInt(10, wins);
                ps.setInt(11, contribution);
                ps.setString(12, lastService);
                ps.setLong(13, lastTime);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.severe("Error migrating player to database: " + e.getMessage());
            }
        }
    }

    public boolean hasClaimedMilestone(UUID uuid, int milestone) {
        synchronized (lock) {
            String sql = "SELECT claimed_milestones FROM votify_players WHERE uuid = ?;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String milestones = rs.getString("claimed_milestones");
                        if (milestones != null && !milestones.isEmpty()) {
                            for (String s : milestones.split(",")) {
                                if (s.trim().equals(String.valueOf(milestone))) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            } catch (SQLException e) {
                logger.severe("Error checking claimed milestone: " + e.getMessage());
            }
            return false;
        }
    }

    public void addClaimedMilestone(UUID uuid, int milestone) {
        synchronized (lock) {
            String current = "";
            String sqlSelect = "SELECT claimed_milestones FROM votify_players WHERE uuid = ?;";
            try (Connection conn = dataSource.getConnection()) {
                try (PreparedStatement ps = conn.prepareStatement(sqlSelect)) {
                    ps.setString(1, uuid.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            current = rs.getString("claimed_milestones");
                            if (current == null) current = "";
                        }
                    }
                }
                String updated = current.isEmpty() ? String.valueOf(milestone) : current + "," + milestone;
                String sqlUpdate = "UPDATE votify_players SET claimed_milestones = ? WHERE uuid = ?;";
                try (PreparedStatement ps = conn.prepareStatement(sqlUpdate)) {
                    ps.setString(1, updated);
                    ps.setString(2, uuid.toString());
                    ps.executeUpdate();
                }
            } catch (SQLException e) {
                logger.severe("Error updating claimed milestones: " + e.getMessage());
            }
        }
    }

    public void setPlayerStat(UUID uuid, String stat, int value) {
        synchronized (lock) {
            String column;
            switch (stat.toLowerCase()) {
                case "monthly" -> column = "monthly_votes";
                case "weekly" -> column = "weekly_votes";
                case "total" -> column = "total_votes";
                case "streak" -> column = "streak";
                case "wins" -> column = "wins";
                case "voteparty-contribution" -> column = "voteparty_contribution";
                default -> {
                    logger.warning("Invalid stat name to set: " + stat);
                    return;
                }
            }

            String sql = (databaseType == DatabaseType.MYSQL)
                    ? "INSERT INTO votify_players (uuid, " + column + ") VALUES (?, ?) ON DUPLICATE KEY UPDATE " + column + " = ?;"
                    : "INSERT INTO votify_players (uuid, " + column + ") VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET " + column + " = ?;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, value);
                ps.setInt(3, value);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.severe("Error setting player stat: " + e.getMessage());
            }
        }
    }

    public void resetPlayerStats(UUID uuid) {
        synchronized (lock) {
            String sql = "UPDATE votify_players SET total_votes = 0, monthly_votes = 0, weekly_votes = 0, streak = 0, claimed_milestones = '' WHERE uuid = ?;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.severe("Error resetting player stats: " + e.getMessage());
            }
        }
    }

    public net.mappleproject.votify.platform.VotifyPlatform.PlayerIdentity findPlayerByUsername(String username) {
        if (username == null || username.isBlank()) return null;
        synchronized (lock) {
            String sql = "SELECT uuid, name FROM votify_players WHERE LOWER(name) = LOWER(?) LIMIT 1;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, username.trim());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        UUID u = UUID.fromString(rs.getString("uuid"));
                        String n = rs.getString("name");
                        return new net.mappleproject.votify.platform.VotifyPlatform.PlayerIdentity(
                                u, (n != null && !n.isBlank()) ? n : username, false);
                    }
                }
            } catch (Exception e) {
                logger.warning("Error looking up player by username: " + e.getMessage());
            }
            return null;
        }
    }

    public String findUsernameByUuid(UUID uuid) {
        if (uuid == null) return null;
        synchronized (lock) {
            String sql = "SELECT name FROM votify_players WHERE uuid = ? LIMIT 1;";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return rs.getString("name");
                    }
                }
            } catch (SQLException e) {
                logger.warning("Error looking up username by UUID: " + e.getMessage());
            }
            return null;
        }
    }
}
