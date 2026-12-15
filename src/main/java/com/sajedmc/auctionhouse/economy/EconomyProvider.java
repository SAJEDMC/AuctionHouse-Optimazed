package com.sajedmc.auctionhouse.economy;

import java.util.UUID;

/**
 * Pluggable economy abstraction decoupling AuctionHouse from any single economy library.
 */
public interface EconomyProvider {

    /**
     * Unique provider identifier (e.g. "VAULT", "PLAYER_POINTS", "COINS_ENGINE", "EXPERIENCE_LEVELS").
     */
    String getId();

    /**
     * Human-readable provider name.
     */
    String getDisplayName();

    /**
     * Returns true if the underlying plugin/service is currently available and ready.
     */
    boolean isAvailable();

    /**
     * Default currency name or symbol exposed by this provider.
     */
    String getCurrency();

    /**
     * Formats an amount using provider or currency formatting rules.
     */
    String format(double amount, String providerCurrencyId);

    /**
     * Retrieves player's current balance for the given currency sub-id (may be null for single-currency providers).
     */
    double getBalance(UUID playerUuid, String providerCurrencyId);

    /**
     * Atomically checks and withdraws amount. Must return false without mutating balance if funds are insufficient or error occurs.
     */
    TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId);

    /**
     * Deposits amount into player's account.
     */
    TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId);

    record TransactionResult(boolean success, String errorMessage) {
        public static TransactionResult ok() {
            return new TransactionResult(true, "");
        }

        public static TransactionResult fail(String message) {
            return new TransactionResult(false, message != null ? message : "Unknown economy failure");
        }
    }
}
