package com.sajedmc.auctionhouse.database;

import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/**
 * Manages JDBC connections via HikariCP, automatic schema migrations, and index creation
 * for SQLite, MySQL, and MariaDB.
 */
public final class DatabaseManager {

    private final Plugin plugin;
    private final ConfigManager config;
    private final DebugLogger logger;
    private DatabaseType databaseType;
    private HikariDataSource dataSource;

    public DatabaseManager(Plugin plugin, ConfigManager config, DebugLogger logger) {
        this.plugin = plugin;
        this.config = config;
        this.logger = logger;
    }

    /**
     * Constructor for standalone unit/integration tests with direct JDBC URL (e.g. temp SQLite file).
     */
    public DatabaseManager(Plugin plugin, ConfigManager config, DebugLogger logger, DatabaseType type, String jdbcUrl) {
        this.plugin = plugin;
        this.config = config;
        this.logger = logger;
        this.databaseType = type;
        initFromUrl(type, jdbcUrl, "", "", 4, 1, 5000);
    }

    public void initialize() throws SQLException {
        ConfigurationSection dbCfg = config.getDatabaseConfig().getConfigurationSection("database");
        if (dbCfg == null) {
            throw new IllegalStateException("Missing 'database' section in database.yml");
        }
        this.databaseType = DatabaseType.fromString(dbCfg.getString("type", "SQLITE"));
        int maxPool = dbCfg.getInt("pool.maximum-pool-size", 10);
        int minIdle = dbCfg.getInt("pool.minimum-idle", 2);
        long connTimeout = dbCfg.getLong("pool.connection-timeout-ms", 10000L);

        if (databaseType == DatabaseType.SQLITE) {
            String fileName = dbCfg.getString("sqlite.file", "auctionhouse.db");
            File dbFile = new File(plugin.getDataFolder(), fileName);
            if (dbFile.getParentFile() != null && !dbFile.getParentFile().exists()) {
                dbFile.getParentFile().mkdirs();
            }
            String jdbcUrl = "jdbc:sqlite:" + dbFile.getAbsolutePath();
            initFromUrl(DatabaseType.SQLITE, jdbcUrl, "", "", 1, 1, connTimeout);
        } else {
            String host = dbCfg.getString("mysql.host", "127.0.0.1");
            int port = dbCfg.getInt("mysql.port", 3306);
            String database = dbCfg.getString("mysql.database", "auctionhouse");
            String username = dbCfg.getString("mysql.username", "root");
            String password = dbCfg.getString("mysql.password", "");
            boolean useSsl = dbCfg.getBoolean("mysql.use-ssl", false);
            // MariaDB Connector/J supports both MariaDB and MySQL servers.
            // Use its native URL scheme for either configured database type.
            String jdbcUrl = "jdbc:mariadb://" + host + ":" + port + "/" + database
                    + "?useSSL=" + useSsl + "&useUnicode=true&characterEncoding=utf8";
            initFromUrl(databaseType, jdbcUrl, username, password, maxPool, minIdle, connTimeout);
        }
        runMigrations();
    }

    private void initFromUrl(DatabaseType type, String jdbcUrl, String user, String pass, int maxPool, int minIdle, long connTimeoutMs) {
        HikariConfig hc = new HikariConfig();
        hc.setPoolName("AuctionHouseOptimazedPool");
        hc.setJdbcUrl(jdbcUrl);
        if (type != DatabaseType.SQLITE) {
            hc.setUsername(user);
            hc.setPassword(pass);
            hc.addDataSourceProperty("cachePrepStmts", "true");
            hc.addDataSourceProperty("prepStmtCacheSize", "250");
            hc.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        } else {
            hc.setConnectionInitSql("PRAGMA journal_mode=WAL; PRAGMA synchronous=NORMAL; PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000;");
        }
        hc.setMaximumPoolSize(Math.max(1, maxPool));
        hc.setMinimumIdle(Math.max(1, Math.min(minIdle, maxPool)));
        hc.setConnectionTimeout(connTimeoutMs);
        hc.setIdleTimeout(600000L);
        hc.setMaxLifetime(1800000L);
        hc.setConnectionTestQuery("SELECT 1");

        this.dataSource = new HikariDataSource(hc);
        logger.debug(DebugLogger.Scope.DATABASE, "Initialized HikariCP pool for " + type + " (" + Objects.toString(jdbcUrl) + ")");
    }

    public void runMigrations() throws SQLException {
        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ah_schema_migrations (
                    version INT PRIMARY KEY,
                    description VARCHAR(255) NOT NULL,
                    applied_at BIGINT NOT NULL
                )
            """);

            // V1: Core tables
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ah_listings (
                    listing_id VARCHAR(36) PRIMARY KEY,
                    seller_uuid VARCHAR(36) NOT NULL,
                    seller_name VARCHAR(32) NOT NULL,
                    buyer_uuid VARCHAR(36) NULL,
                    buyer_name VARCHAR(32) NULL,
                    currency_id VARCHAR(64) NOT NULL,
                    price DOUBLE NOT NULL,
                    amount INT NOT NULL,
                    item_encoded TEXT NOT NULL,
                    item_hash VARCHAR(64) NOT NULL,
                    item_material VARCHAR(64) NOT NULL,
                    item_display_name VARCHAR(255) NOT NULL,
                    category_id VARCHAR(64) NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    created_at BIGINT NOT NULL,
                    expires_at BIGINT NOT NULL,
                    updated_at BIGINT NOT NULL,
                    version BIGINT NOT NULL DEFAULT 1
                )
            """);

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ah_recovery_items (
                    recovery_id VARCHAR(36) PRIMARY KEY,
                    owner_uuid VARCHAR(36) NOT NULL,
                    owner_name VARCHAR(32) NOT NULL,
                    source_listing_id VARCHAR(36) NULL,
                    reason VARCHAR(64) NOT NULL,
                    item_encoded TEXT NOT NULL,
                    item_hash VARCHAR(64) NOT NULL,
                    item_material VARCHAR(64) NOT NULL,
                    item_display_name VARCHAR(255) NOT NULL,
                    amount INT NOT NULL,
                    claimed BOOLEAN NOT NULL DEFAULT FALSE,
                    created_at BIGINT NOT NULL,
                    claimed_at BIGINT NOT NULL DEFAULT 0
                )
            """);

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ah_transaction_sagas (
                    tx_id VARCHAR(36) PRIMARY KEY,
                    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
                    listing_id VARCHAR(36) NOT NULL,
                    buyer_uuid VARCHAR(36) NOT NULL,
                    buyer_name VARCHAR(32) NOT NULL,
                    seller_uuid VARCHAR(36) NOT NULL,
                    seller_name VARCHAR(32) NOT NULL,
                    currency_id VARCHAR(64) NOT NULL,
                    gross_price DOUBLE NOT NULL,
                    buyer_tax DOUBLE NOT NULL,
                    seller_tax DOUBLE NOT NULL,
                    total_charged DOUBLE NOT NULL,
                    seller_payout DOUBLE NOT NULL,
                    state VARCHAR(32) NOT NULL,
                    error_message TEXT NULL,
                    created_at BIGINT NOT NULL,
                    updated_at BIGINT NOT NULL
                )
            """);

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ah_purchase_history (
                    history_id VARCHAR(36) PRIMARY KEY,
                    listing_id VARCHAR(36) NOT NULL,
                    seller_uuid VARCHAR(36) NOT NULL,
                    seller_name VARCHAR(32) NOT NULL,
                    buyer_uuid VARCHAR(36) NOT NULL,
                    buyer_name VARCHAR(32) NOT NULL,
                    item_display_name VARCHAR(255) NOT NULL,
                    item_material VARCHAR(64) NOT NULL,
                    item_encoded TEXT NOT NULL,
                    amount INT NOT NULL,
                    price DOUBLE NOT NULL,
                    buyer_tax DOUBLE NOT NULL,
                    seller_tax DOUBLE NOT NULL,
                    currency_id VARCHAR(64) NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    timestamp BIGINT NOT NULL
                )
            """);

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ah_transaction_logs (
                    log_id VARCHAR(36) PRIMARY KEY,
                    tx_id VARCHAR(36) NULL,
                    listing_id VARCHAR(36) NULL,
                    action_type VARCHAR(32) NOT NULL,
                    actor_uuid VARCHAR(36) NULL,
                    actor_name VARCHAR(32) NULL,
                    target_uuid VARCHAR(36) NULL,
                    target_name VARCHAR(32) NULL,
                    currency_id VARCHAR(64) NULL,
                    amount DOUBLE NOT NULL,
                    tax DOUBLE NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    details TEXT NULL,
                    created_at BIGINT NOT NULL
                )
            """);

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ah_offline_notifications (
                    notification_id VARCHAR(36) PRIMARY KEY,
                    player_uuid VARCHAR(36) NOT NULL,
                    message TEXT NOT NULL,
                    sound_key VARCHAR(64) NULL,
                    delivered BOOLEAN NOT NULL DEFAULT FALSE,
                    created_at BIGINT NOT NULL,
                    delivered_at BIGINT NOT NULL DEFAULT 0
                )
            """);

            // Indexes (compatible across SQLite, MySQL 8+, MariaDB)
            createIndexSafe(stmt, "idx_listings_status_expires", "ah_listings (status, expires_at)");
            createIndexSafe(stmt, "idx_listings_seller_status", "ah_listings (seller_uuid, status)");
            createIndexSafe(stmt, "idx_listings_category", "ah_listings (category_id, status)");
            createIndexSafe(stmt, "idx_recovery_owner_claimed", "ah_recovery_items (owner_uuid, claimed)");
            createIndexSafe(stmt, "idx_saga_state", "ah_transaction_sagas (state)");
            createIndexSafe(stmt, "idx_history_buyer", "ah_purchase_history (buyer_uuid, timestamp)");
            createIndexSafe(stmt, "idx_history_seller", "ah_purchase_history (seller_uuid, timestamp)");
            createIndexSafe(stmt, "idx_logs_created", "ah_transaction_logs (created_at)");
            createIndexSafe(stmt, "idx_notif_player_delivered", "ah_offline_notifications (player_uuid, delivered)");

            if (databaseType == DatabaseType.SQLITE) {
                stmt.execute("INSERT OR IGNORE INTO ah_schema_migrations (version, description, applied_at) VALUES (1, 'Initial schema & indexes', " + System.currentTimeMillis() + ")");
            } else {
                stmt.execute("INSERT IGNORE INTO ah_schema_migrations (version, description, applied_at) VALUES (1, 'Initial schema & indexes', " + System.currentTimeMillis() + ")");
            }
        }
    }

    private void createIndexSafe(Statement stmt, String indexName, String target) {
        try {
            stmt.execute("CREATE INDEX IF NOT EXISTS " + indexName + " ON " + target);
        } catch (SQLException ex) {
            // MySQL < 8.0 or MariaDB syntax fallback if index already exists
            try {
                stmt.execute("CREATE INDEX " + indexName + " ON " + target);
            } catch (SQLException ignored) {
                // Index already exists
            }
        }
    }

    public Connection getConnection() throws SQLException {
        if (dataSource == null || dataSource.isClosed()) {
            throw new SQLException("Database pool is not initialized or has been closed");
        }
        return dataSource.getConnection();
    }

    public DatabaseType getDatabaseType() {
        return databaseType;
    }

    public int getQueryTimeoutSeconds() {
        return config.getDatabaseConfig().getInt("database.pool.query-timeout-seconds", 10);
    }

    public void shutdown() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }
}
