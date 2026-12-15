package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyProvider;

import java.util.UUID;

/**
 * Placeholder provider used when an optional economy bridge (such as Vault) is not installed.
 * It keeps the plugin loadable while correctly marking currencies that depend on the bridge
 * as unavailable.
 */
public final class UnavailableEconomyProvider implements EconomyProvider {

    private final String id;
    private final String displayName;

    public UnavailableEconomyProvider(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    @Override public String getId() { return id; }
    @Override public String getDisplayName() { return displayName; }
    @Override public boolean isAvailable() { return false; }
    @Override public String getCurrency() { return displayName; }
    @Override public String format(double amount, String providerCurrencyId) { return String.format(java.util.Locale.US, "%.2f", amount); }
    @Override public double getBalance(UUID playerUuid, String providerCurrencyId) { return 0.0; }

    @Override
    public TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
        return TransactionResult.fail(displayName + " is not installed or has no active economy service");
    }

    @Override
    public TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
        return TransactionResult.fail(displayName + " is not installed or has no active economy service");
    }
}
