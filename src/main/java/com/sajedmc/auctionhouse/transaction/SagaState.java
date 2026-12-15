package com.sajedmc.auctionhouse.transaction;

/**
 * Saga states for crash-safe multi-resource transactions spanning inventory, economy, and database.
 */
public enum SagaState {
    ITEM_RESERVED,
    ITEM_ESCROWED,
    PAYMENT_PENDING,
    PAYMENT_COMPLETED,
    SALE_COMMITTED,
    SELLER_PAYOUT_PENDING,
    SELLER_PAID,
    REFUND_PENDING,
    REFUNDED,
    RECOVERY_REQUIRED;

    public boolean isTerminal() {
        return this == SELLER_PAID || this == REFUNDED;
    }

    public boolean requiresAttention() {
        return !isTerminal();
    }
}
