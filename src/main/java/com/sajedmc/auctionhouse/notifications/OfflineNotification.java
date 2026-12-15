package com.sajedmc.auctionhouse.notifications;

import java.util.UUID;

/**
 * Persistent offline notification delivered once on player login and acknowledged.
 */
public record OfflineNotification(
        UUID notificationId,
        UUID playerUuid,
        String message,
        String soundKey,
        boolean delivered,
        long createdAt,
        long deliveredAt
) {
}
