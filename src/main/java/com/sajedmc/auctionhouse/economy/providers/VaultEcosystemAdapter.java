package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyRegistry;
import org.bukkit.Bukkit;

import java.util.List;

/**
 * Registers named Vault-backed adapters for documented Vault-compatible economy plugins
 * whenever Vault and the corresponding plugin are present on the server.
 */
public final class VaultEcosystemAdapter {

    private static final List<KnownVaultPlugin> KNOWN_VAULT_PLUGINS = List.of(
            new KnownVaultPlugin("ESSENTIALS", "Essentials", "EssentialsX Economy"),
            new KnownVaultPlugin("CMI", "CMI", "CMI Economy"),
            new KnownVaultPlugin("XCONOMY", "XConomy", "XConomy"),
            new KnownVaultPlugin("LITEECO", "LiteEco", "LiteEco"),
            new KnownVaultPlugin("ULTRAECONOMY", "UltraEconomy", "UltraEconomy"),
            new KnownVaultPlugin("THENEWECONOMY", "TheNewEconomy", "TheNewEconomy"),
            new KnownVaultPlugin("CRAFTCONOMY3", "CraftConomy3", "CraftConomy3"),
            new KnownVaultPlugin("GRINGOTTS", "Gringotts", "Gringotts"),
            new KnownVaultPlugin("ROYALEECONOMY", "RoyaleEconomy", "RoyaleEconomy"),
            new KnownVaultPlugin("ECOBITS", "EcoBits", "EcoBits")
    );

    private VaultEcosystemAdapter() {
    }

    public static void registerKnownVaultBackends(EconomyRegistry registry) {
        for (KnownVaultPlugin entry : KNOWN_VAULT_PLUGINS) {
            registry.registerProvider(new NamedVaultProvider(entry.providerId(), entry.pluginName(), entry.displayName()));
        }
    }

    private record KnownVaultPlugin(String providerId, String pluginName, String displayName) {
    }

    private static final class NamedVaultProvider extends VaultEconomyProvider {
        private final String requiredPlugin;

        NamedVaultProvider(String id, String requiredPlugin, String displayName) {
            super(id, displayName);
            this.requiredPlugin = requiredPlugin;
        }

        @Override
        public boolean isAvailable() {
            return Bukkit.getPluginManager().isPluginEnabled(requiredPlugin) && super.isAvailable();
        }
    }
}
