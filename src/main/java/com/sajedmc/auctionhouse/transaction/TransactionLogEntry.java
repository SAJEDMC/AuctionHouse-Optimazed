package com.sajedmc.auctionhouse.transaction;

import java.util.UUID;

/**
 * Audit log entry persisted for all critical auction, economy, recovery, and admin actions.
 */
public record TransactionLogEntry(
        UUID logId,
        UUID txId,
        UUID listingId,
        ActionType actionType,
        UUID actorUuid,
        String actorName,
        UUID targetUuid,
        String targetName,
        String currencyId,
        double amount,
        double tax,
        String status,
        String details,
        long createdAt
) {
    public enum ActionType {
        LISTING_CREATE,
        LISTING_CANCEL,
        LISTING_BUY,
        LISTING_EXPIRE,
        ECONOMY_WITHDRAW,
        ECONOMY_DEPOSIT,
        ECONOMY_REFUND,
        ITEM_RETURN,
        ADMIN_ACTION,
        TRANSACTION_FAILURE
    }
}
