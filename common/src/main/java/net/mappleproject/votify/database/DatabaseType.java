package net.mappleproject.votify.database;

public enum DatabaseType {
    SQLITE,
    MYSQL,
    YAML;

    public static DatabaseType fromConfig(String raw) {
        if (raw == null) {
            return SQLITE;
        }
        return switch (raw.trim().toUpperCase()) {
            case "MYSQL", "MARIADB" -> MYSQL;
            case "YAML", "FLATFILE" -> YAML;
            default -> SQLITE;
        };
    }
}
