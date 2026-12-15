package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyProvider;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.UUID;

/**
 * Official Vault Economy provider supporting all Vault-compliant economy plugins
 * (EssentialsX, CMI, XConomy, LiteEco, UltraEconomy, TheNewEconomy, CraftConomy3, Gringotts, etc.).
 */
public class VaultEconomyProvider implements EconomyProvider {

    private final String id;
    private final String displayName;
    private volatile Economy economy;

    public VaultEconomyProvider() {
        this("VAULT", "Vault");
    }

    protected VaultEconomyProvider(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
        refreshHook();
    }

    public final void refreshHook() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            this.economy = null;
            return;
        }
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        this.economy = rsp != null ? rsp.getProvider() : null;
    }

    protected Economy getEconomy() {
        if (economy == null) {
            refreshHook();
        }
        return economy;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public String getDisplayName() {
        Economy econ = getEconomy();
        return econ != null ? displayName + " (" + econ.getName() + ")" : displayName;
    }

    @Override
    public boolean isAvailable() {
        Economy econ = getEconomy();
        return econ != null && econ.isEnabled();
    }

    @Override
    public String getCurrency() {
        Economy econ = getEconomy();
        return econ != null ? econ.currencyNamePlural() : "Dollars";
    }

    @Override
    public String format(double amount, String providerCurrencyId) {
        Economy econ = getEconomy();
        return econ != null ? econ.format(amount) : String.format("$%.2f", amount);
    }

    @Override
    public double getBalance(UUID playerUuid, String providerCurrencyId) {
        Economy econ = getEconomy();
        if (econ == null) return 0.0;
        OfflinePlayer player = Bukkit.getOfflinePlayer(playerUuid);
        return econ.getBalance(player);
    }

    @Override
    public TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
        if (amount < 0 || Double.isNaN(amount) || Double.isInfinite(amount)) {
            return TransactionResult.fail("Invalid withdraw amount");
        }
        Economy econ = getEconomy();
        if (econ == null) {
            return TransactionResult.fail("Vault economy provider unavailable");
        }
        OfflinePlayer player = Bukkit.getOfflinePlayer(playerUuid);
        if (!econ.has(player, amount)) {
            return TransactionResult.fail("Insufficient funds");
        }
        EconomyResponse response = econ.withdrawPlayer(player, amount);
        return response.transactionSuccess()
                ? TransactionResult.ok()
                : TransactionResult.fail(response.errorMessage);
    }

    @Override
    public TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
        if (amount < 0 || Double.isNaN(amount) || Double.isInfinite(amount)) {
            return TransactionResult.fail("Invalid deposit amount");
        }
        Economy econ = getEconomy();
        if (econ == null) {
            return TransactionResult.fail("Vault economy provider unavailable");
        }
        OfflinePlayer player = Bukkit.getOfflinePlayer(playerUuid);
        EconomyResponse response = econ.depositPlayer(player, amount);
        return response.transactionSuccess()
                ? TransactionResult.ok()
                : TransactionResult.fail(response.errorMessage);
    }
}
