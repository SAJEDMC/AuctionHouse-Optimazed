package com.sajedmc.auctionhouse.cache;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import org.bukkit.configuration.ConfigurationSection;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.JedisPubSub;
import redis.clients.jedis.params.SetParams;

import java.util.Collections;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Optional Redis synchronization & distributed locking using Jedis with versioned JSON Event Schema.
 */
public final class RedisSyncManager {

    public static final int SCHEMA_VERSION = 1;

    private static final String UNLOCK_LUA =
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end";

    private final ConfigManager config;
    private final DebugLogger logger;
    private final Gson gson = new Gson();

    private JedisPool pool;
    private volatile boolean enabled;
    private volatile boolean running;
    private Thread subscriberThread;
    private JedisPubSub activeSub;

    public RedisSyncManager(ConfigManager config, DebugLogger logger) {
        this.config = config;
        this.logger = logger;
    }

    public void initialize(Consumer<SyncEvent> eventHandler) {
        ConfigurationSection redisCfg = config.getDatabaseConfig().getConfigurationSection("redis");
        if (redisCfg == null || !redisCfg.getBoolean("enabled", false)) {
            this.enabled = false;
            return;
        }
        String host = redisCfg.getString("host", "127.0.0.1");
        int port = redisCfg.getInt("port", 6379);
        String password = redisCfg.getString("password", "");
        int database = redisCfg.getInt("database", 0);
        boolean ssl = redisCfg.getBoolean("ssl", false);
        int timeoutMs = redisCfg.getInt("timeout-ms", 3000);
        String channel = redisCfg.getString("channel", "auctionhouse:optimazed:events:v1");

        JedisPoolConfig poolConfig = new JedisPoolConfig();
        poolConfig.setMaxTotal(16);
        poolConfig.setMaxIdle(8);
        poolConfig.setMinIdle(1);

        DefaultJedisClientConfig.Builder clientCfg = DefaultJedisClientConfig.builder()
                .connectionTimeoutMillis(timeoutMs)
                .socketTimeoutMillis(timeoutMs)
                .database(database)
                .ssl(ssl);
        if (password != null && !password.isEmpty()) {
            clientCfg.password(password);
        }

        this.pool = new JedisPool(poolConfig, new HostAndPort(host, port), clientCfg.build());
        this.enabled = true;
        this.running = true;

        // Test connection
        try (Jedis jedis = pool.getResource()) {
            jedis.ping();
        }

        startSubscriber(channel, eventHandler);
        logger.debug(DebugLogger.Scope.REDIS, "Connected to Redis at " + host + ":" + port + " (channel=" + channel + ")");
    }

    private void startSubscriber(String channel, Consumer<SyncEvent> eventHandler) {
        this.activeSub = new JedisPubSub() {
            @Override
            public void onMessage(String ch, String message) {
                try {
                    JsonObject obj = gson.fromJson(message, JsonObject.class);
                    if (obj == null || obj.get("schemaVersion").getAsInt() != SCHEMA_VERSION) {
                        return;
                    }
                    String originServer = obj.get("serverId").getAsString();
                    if (originServer.equals(config.getServerId())) {
                        return; // Ignore our own echo
                    }
                    SyncEvent event = new SyncEvent(
                            obj.get("schemaVersion").getAsInt(),
                            EventType.valueOf(obj.get("eventType").getAsString()),
                            originServer,
                            UUID.fromString(obj.get("listingId").getAsString()),
                            obj.get("timestamp").getAsLong()
                    );
                    eventHandler.accept(event);
                } catch (Exception ex) {
                    logger.debug(DebugLogger.Scope.REDIS, "Ignored malformed Redis sync message: " + ex.getMessage());
                }
            }
        };
        this.subscriberThread = new Thread(() -> {
            while (running && pool != null && !pool.isClosed()) {
                try (Jedis jedis = pool.getResource()) {
                    jedis.subscribe(activeSub, channel);
                } catch (Exception ex) {
                    if (running) {
                        logger.debug(DebugLogger.Scope.REDIS, "Redis subscriber disconnected, retrying in 3s: " + ex.getMessage());
                        try {
                            Thread.sleep(3000L);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
            }
        }, "AH-Redis-Subscriber");
        this.subscriberThread.setDaemon(true);
        this.subscriberThread.start();
    }

    public boolean isEnabled() {
        return enabled && pool != null && !pool.isClosed();
    }

    public String acquireLock(UUID listingId) {
        if (!isEnabled()) {
            return "LOCAL-" + UUID.randomUUID();
        }
        String prefix = config.getDatabaseConfig().getString("redis.lock-prefix", "ah:opt:lock:");
        long ttlMs = config.getDatabaseConfig().getLong("redis.lock-ttl-ms", 5000L);
        String key = prefix + listingId;
        String token = UUID.randomUUID().toString();
        try (Jedis jedis = pool.getResource()) {
            String reply = jedis.set(key, token, SetParams.setParams().nx().px(ttlMs));
            if ("OK".equalsIgnoreCase(reply)) {
                logger.debug(DebugLogger.Scope.REDIS, "Acquired distributed lock " + key);
                return token;
            }
            return null;
        } catch (Exception ex) {
            logger.debug(DebugLogger.Scope.REDIS, "Redis lock failure for " + listingId + ": " + ex.getMessage());
            return null;
        }
    }

    public void releaseLock(UUID listingId, String token) {
        if (!isEnabled() || token == null || token.startsWith("LOCAL-")) {
            return;
        }
        String prefix = config.getDatabaseConfig().getString("redis.lock-prefix", "ah:opt:lock:");
        String key = prefix + listingId;
        try (Jedis jedis = pool.getResource()) {
            jedis.eval(UNLOCK_LUA, Collections.singletonList(key), Collections.singletonList(token));
            logger.debug(DebugLogger.Scope.REDIS, "Released distributed lock " + key);
        } catch (Exception ex) {
            logger.debug(DebugLogger.Scope.REDIS, "Redis unlock warning for " + listingId + ": " + ex.getMessage());
        }
    }

    public void publishEvent(EventType type, UUID listingId) {
        if (!isEnabled()) {
            return;
        }
        String channel = config.getDatabaseConfig().getString("redis.channel", "auctionhouse:optimazed:events:v1");
        JsonObject payload = new JsonObject();
        payload.addProperty("schemaVersion", SCHEMA_VERSION);
        payload.addProperty("eventType", type.name());
        payload.addProperty("serverId", config.getServerId());
        payload.addProperty("listingId", listingId.toString());
        payload.addProperty("timestamp", System.currentTimeMillis());
        try (Jedis jedis = pool.getResource()) {
            jedis.publish(channel, gson.toJson(payload));
            logger.debug(DebugLogger.Scope.REDIS, "Published " + type + " for " + listingId);
        } catch (Exception ex) {
            logger.debug(DebugLogger.Scope.REDIS, "Redis publish failure: " + ex.getMessage());
        }
    }

    public void shutdown() {
        running = false;
        enabled = false;
        if (activeSub != null && activeSub.isSubscribed()) {
            try {
                activeSub.unsubscribe();
            } catch (Exception ignored) {
            }
        }
        if (pool != null && !pool.isClosed()) {
            pool.close();
        }
    }

    public enum EventType {
        LISTING_CREATED,
        LISTING_SOLD,
        LISTING_CANCELLED,
        LISTING_EXPIRED,
        CACHE_INVALIDATE
    }

    public record SyncEvent(int schemaVersion, EventType eventType, String serverId, UUID listingId, long timestamp) {
    }
}
