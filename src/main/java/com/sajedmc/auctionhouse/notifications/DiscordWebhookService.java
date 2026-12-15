package com.sajedmc.auctionhouse.notifications;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.folia.SchedulerAdapter;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import org.bukkit.configuration.ConfigurationSection;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Non-blocking Discord Webhook Embed dispatcher using Java's standard {@link HttpClient}.
 */
public final class DiscordWebhookService {

    private final ConfigManager config;
    private final SchedulerAdapter scheduler;
    private final DebugLogger logger;
    private final HttpClient httpClient;

    public DiscordWebhookService(ConfigManager config, SchedulerAdapter scheduler, DebugLogger logger) {
        this.config = config;
        this.scheduler = scheduler;
        this.logger = logger;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public void sendEvent(String eventKey, String description, Map<String, String> fields) {
        ConfigurationSection discord = config.getNotificationsConfig().getConfigurationSection("discord");
        if (discord == null || !discord.getBoolean("enabled", false)) {
            return;
        }
        String webhookUrl = discord.getString("webhook-url", "");
        if (webhookUrl.isBlank() || !webhookUrl.startsWith("https://")) {
            return;
        }
        ConfigurationSection eventCfg = discord.getConfigurationSection("events." + eventKey);
        if (eventCfg == null || !eventCfg.getBoolean("enabled", false)) {
            return;
        }

        String title = eventCfg.getString("title", "AuctionHouse Event");
        int color = eventCfg.getInt("color", 16098851);
        String username = discord.getString("username", "AuctionHouse Optimazed");
        String avatarUrl = discord.getString("avatar-url", "");
        String serverName = discord.getString("server-name", config.getServerId());
        long timeoutMs = discord.getLong("timeout-ms", 5000L);

        JsonObject embed = new JsonObject();
        embed.addProperty("title", title);
        embed.addProperty("description", description);
        embed.addProperty("color", color);
        embed.addProperty("timestamp", Instant.now().toString());

        JsonObject footer = new JsonObject();
        footer.addProperty("text", "Server: " + serverName + " • AuctionHouse Optimazed");
        embed.add("footer", footer);

        if (fields != null && !fields.isEmpty()) {
            JsonArray fieldsArr = new JsonArray();
            for (Map.Entry<String, String> entry : fields.entrySet()) {
                JsonObject f = new JsonObject();
                f.addProperty("name", entry.getKey());
                f.addProperty("value", entry.getValue() == null ? "-" : entry.getValue());
                f.addProperty("inline", true);
                fieldsArr.add(f);
            }
            embed.add("fields", fieldsArr);
        }

        JsonArray embeds = new JsonArray();
        embeds.add(embed);

        JsonObject payload = new JsonObject();
        payload.addProperty("username", username);
        if (!avatarUrl.isBlank()) {
            payload.addProperty("avatar_url", avatarUrl);
        }
        payload.add("embeds", embeds);

        String json = payload.toString();
        scheduler.runAsync(() -> {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(webhookUrl))
                        .timeout(Duration.ofMillis(Math.max(1000L, timeoutMs)))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build();
                HttpResponse<Void> resp = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
                if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                    logger.debug(DebugLogger.Scope.LIFECYCLE, "Discord webhook returned HTTP " + resp.statusCode());
                }
            } catch (Exception ex) {
                logger.debug(DebugLogger.Scope.LIFECYCLE, "Discord webhook request failed: " + ex.getClass().getSimpleName());
            }
        });
    }
}
