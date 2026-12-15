package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyRegistry;

/**
 * Loaded reflectively only when Vault is enabled. Keeping all Vault API references
 * behind this class prevents NoClassDefFoundError on servers where Vault is absent.
 */
public final class VaultBootstrap {

    private VaultBootstrap() {
    }

    public static void register(EconomyRegistry registry) {
        VaultEconomyProvider vaultProvider = new VaultEconomyProvider();
        registry.registerProvider(vaultProvider);
        VaultEcosystemAdapter.registerKnownVaultBackends(registry);
    }
}
