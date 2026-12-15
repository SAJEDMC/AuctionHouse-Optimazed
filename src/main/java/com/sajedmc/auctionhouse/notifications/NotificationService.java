package com.sajedmc.auctionhouse.notifications;

import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;
import com.sajedmc.auctionhouse.folia.SchedulerAdapter;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Unified notification service supporting Chat, Title, Subtitle, ActionBar, Sound,
 * Discord Webhooks, and persistent Offline Notifications delivered once on login.
 */
public final class NotificationService {

    private final ConfigManager config;
    private final AuctionRepository repository;
    private final SchedulerAdapter scheduler;
    private final DiscordWebhookService discord;

    public NotificationService(
            ConfigManager config,
            AuctionRepository repository,
            SchedulerAdapter scheduler,
            DiscordWebhookService discord
    ) {
        this.config = config;
        this.repository = repository;
        this.scheduler = scheduler;
        this.discord = discord;
    }

    public void notifyPlayer(UUID playerUuid, String rawMessage, Map<String, String> placeholders, String soundKey) {
        String rendered = MessageUtil.applyPlaceholders(rawMessage, placeholders);
        Player online = Bukkit.getPlayer(playerUuid);
        if (online != null && online.isOnline()) {
            scheduler.runForEntity(online, () -> deliverOnline(online, rendered, soundKey));
            return;
        }
        if (!config.getNotificationsConfig().getBoolean("offline-notifications.enabled", true)) {
            return;
        }
        OfflineNotification offline = new OfflineNotification(
                UUID.randomUUID(),
                playerUuid,
                rendered,
                soundKey,
                false,
                System.currentTimeMillis(),
                0L
        );
        scheduler.runAsync(() -> repository.insertOfflineNotification(offline));
    }

    public void deliverOnline(Player player, String renderedMessage, String soundKey) {
        var channels = config.getNotificationsConfig().getConfigurationSection("channels");
        boolean chat = channels == null || channels.getBoolean("chat", true);
        boolean actionBar = channels != null && channels.getBoolean("actionbar", true);
        boolean title = channels != null && channels.getBoolean("title", false);
        boolean subtitle = channels != null && channels.getBoolean("subtitle", false);
        boolean sound = channels == null || channels.getBoolean("sound", true);

        if (chat) {
            MessageUtil.sendPrefixed(player, config.getPrefix(), renderedMessage, Map.of());
        }
        if (actionBar) {
            MessageUtil.sendActionBar(player, renderedMessage, Map.of());
        }
        if (title || subtitle) {
            MessageUtil.sendTitle(
                    player,
                    title ? renderedMessage : "",
                    subtitle ? renderedMessage : "",
                    Map.of()
            );
        }
        if (sound && soundKey != null && !soundKey.isEmpty()) {
            SoundUtil.play(player, config, soundKey);
        }
    }

    public void flushOfflineNotifications(Player player) {
        UUID playerUuid = player.getUniqueId();
        long delayTicks = config.getNotificationsConfig().getLong("offline-notifications.deliver-delay-ticks", 40L);
        scheduler.runAsync(() -> {
            List<OfflineNotification> pending = repository.findUndeliveredNotifications(playerUuid);
            int unclaimedReturns = repository.countUnclaimedRecoveryItems(playerUuid);
            if (pending.isEmpty() && unclaimedReturns <= 0) {
                return;
            }
            scheduler.runForEntityDelayed(player, () -> {
                if (!player.isOnline()) return;
                for (OfflineNotification notif : pending) {
                    // Mark delivered atomically off-thread before/around delivery to prevent duplicate send
                    scheduler.runAsync(() -> {
                        if (repository.markNotificationDelivered(notif.notificationId(), System.currentTimeMillis())) {
                            scheduler.runForEntity(player, () -> deliverOnline(player, notif.message(), notif.soundKey()));
                        }
                    });
                }
                if (unclaimedReturns > 0 && config.getConfig().getBoolean("expiration.notify-on-join", true)) {
                    MessageUtil.sendPrefixed(
                            player,
                            config.getPrefix(),
                            config.getMessage("recovery.pending-join-reminder"),
                            Map.of("count", String.valueOf(unclaimedReturns))
                    );
                }
            }, delayTicks);
        });
    }

    public DiscordWebhookService getDiscord() {
        return discord;
    }
}
