package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyProvider;
import org.bukkit.Bukkit;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Documented API adapter for GemsEconomy ({@code me.xanium.gemseconomy.api.GemsEconomyAPI}).
 */
public final class GemsEconomyProvider implements EconomyProvider {

    private Object apiInstance;
    private Class<?> currencyClass;

    @Override
    public String getId() {
        return "GEMS_ECONOMY";
    }

    @Override
    public String getDisplayName() {
        return "GemsEconomy";
    }

    @Override
    public boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("GemsEconomy") && resolveApi() != null;
    }

    @Override
    public String getCurrency() {
        return "Gems";
    }

    @Override
    public String format(double amount, String providerCurrencyId) {
        return String.format("%.2f Gems", amount);
    }

    private synchronized Object resolveApi() {
        if (apiInstance != null) return apiInstance;
        try {
            Class<?> apiClass = Class.forName("me.xanium.gemseconomy.api.GemsEconomyAPI");
            currencyClass = Class.forName("me.xanium.gemseconomy.currency.Currency");
            apiInstance = apiClass.getDeclaredConstructor().newInstance();
            return apiInstance;
        } catch (ReflectiveOperationException ex) {
            return null;
        }
    }

    private Object resolveCurrency(Object api, String currencyName) throws ReflectiveOperationException {
        if (currencyName == null || currencyName.isEmpty()) {
            return null;
        }
        Method getCurrency = api.getClass().getMethod("getCurrency", String.class);
        return getCurrency.invoke(api, currencyName);
    }

    @Override
    public double getBalance(UUID playerUuid, String providerCurrencyId) {
        Object api = resolveApi();
        if (api == null) return 0.0;
        try {
            Object currency = resolveCurrency(api, providerCurrencyId);
            if (currency != null) {
                Method m = api.getClass().getMethod("getBalance", UUID.class, currencyClass);
                return ((Number) m.invoke(api, playerUuid, currency)).doubleValue();
            }
            Method m = api.getClass().getMethod("getBalance", UUID.class);
            return ((Number) m.invoke(api, playerUuid)).doubleValue();
        } catch (ReflectiveOperationException ex) {
            return 0.0;
        }
    }

    @Override
    public TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
        Object api = resolveApi();
        if (api == null) return TransactionResult.fail("GemsEconomy unavailable");
        if (getBalance(playerUuid, providerCurrencyId) < amount) {
            return TransactionResult.fail("Insufficient GemsEconomy balance");
        }
        try {
            Object currency = resolveCurrency(api, providerCurrencyId);
            if (currency != null) {
                Method m = api.getClass().getMethod("withdraw", UUID.class, double.class, currencyClass);
                m.invoke(api, playerUuid, amount, currency);
            } else {
                Method m = api.getClass().getMethod("withdraw", UUID.class, double.class);
                m.invoke(api, playerUuid, amount);
            }
            return TransactionResult.ok();
        } catch (ReflectiveOperationException ex) {
            return TransactionResult.fail("GemsEconomy withdraw failed: " + ex.getMessage());
        }
    }

    @Override
    public TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
        Object api = resolveApi();
        if (api == null) return TransactionResult.fail("GemsEconomy unavailable");
        try {
            Object currency = resolveCurrency(api, providerCurrencyId);
            if (currency != null) {
                Method m = api.getClass().getMethod("deposit", UUID.class, double.class, currencyClass);
                m.invoke(api, playerUuid, amount, currency);
            } else {
                Method m = api.getClass().getMethod("deposit", UUID.class, double.class);
                m.invoke(api, playerUuid, amount);
            }
            return TransactionResult.ok();
        } catch (ReflectiveOperationException ex) {
            return TransactionResult.fail("GemsEconomy deposit failed: " + ex.getMessage());
        }
    }
}
