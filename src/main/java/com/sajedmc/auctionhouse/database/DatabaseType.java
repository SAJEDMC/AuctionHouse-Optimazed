package com.sajedmc.auctionhouse.database;

public enum DatabaseType {
    SQLITE,
    MYSQL,
    MARIADB;

    public static DatabaseType fromString(String raw) {
        if (raw == null) return SQLITE;
        return switch (raw.trim().toUpperCase()) {
            case "MYSQL" -> MYSQL;
            case "MARIADB" -> MARIADB;
            default -> SQLITE;
        };
    }
}
