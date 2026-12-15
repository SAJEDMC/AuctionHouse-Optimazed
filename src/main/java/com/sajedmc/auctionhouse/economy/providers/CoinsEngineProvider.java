package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyProvider;
import org.bukkit.Bukkit;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Documented API adapter for CoinsEngine ({@code su.nightexpress.coinsengine.api.CoinsEngineAPI})
 * and its successor ExcellentEconomy ({@code su.nightexpress.excellenteconomy.api.ExcellentEconomyAPI}).
 */
public final class CoinsEngineProvider implements EconomyProvider {

    private static final String LEGACY_API = "su.nightexpress.coinsengine.api.CoinsEngineAPI";
    private static final String LEGACY_CURRENCY = "su.nightexpress.coinsengine.api.currency.Currency";

    private static final String MODERN_API = "su.nightexpress.excellenteconomy.api.ExcellentEconomyAPI";
    private static final String MODERN_CURRENCY = "su.nightexpress.excellenteconomy.api.currency.ExcellentCurrency";

    @Override
    public String getId() {
        return "COINS_ENGINE";
    }

    @Override
    public String getDisplayName() {
        return Bukkit.getPluginManager().isPluginEnabled("ExcellentEconomy") ? "ExcellentEconomy" : "CoinsEngine";
    }

    @Override
    public boolean isAvailable() {
        return (Bukkit.getPluginManager().isPluginEnabled("CoinsEngine")
                || Bukkit.getPluginManager().isPluginEnabled("ExcellentEconomy"))
                && resolveApiClass() != null;
    }

    @Override
    public String getCurrency() {
        return "Coins";
    }

    private Class<?> resolveApiClass() {
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("ExcellentEconomy")) {
                return Class.forName(MODERN_API);
            }
        } catch (ClassNotFoundException ignored) {
        }
        try {
            return Class.forName(LEGACY_API);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    private Class<?> resolveCurrencyClass(Class<?> apiClass) throws ClassNotFoundException {
        if (apiClass.getName().equals(MODERN_API)) {
            return Class.forName(MODERN_CURRENCY);
        }
        return Class.forName(LEGACY_CURRENCY);
    }

    private Object resolveCurrency(Class<?> apiClass, String providerCurrencyId) throws ReflectiveOperationException {
        String id = (providerCurrencyId == null || providerCurrencyId.isEmpty()) ? "coins" : providerCurrencyId;
        Method getCurrency = apiClass.getMethod("getCurrency", String.class);
        return getCurrency.invoke(null, id);
    }

    @Override
    public String format(double amount, String providerCurrencyId) {
        Class<?> apiClass = resolveApiClass();
        if (apiClass != null) {
            try {
                Object currency = resolveCurrency(apiClass, providerCurrencyId);
                if (currency != null) {
                    Method format = currency.getClass().getMethod("format", double.class);
                    return String.valueOf(format.invoke(currency, amount));
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return String.format("%.2f", amount);
    }

    @Override
    public double getBalance(UUID playerUuid, String providerCurrencyId) {
        Class<?> apiClass = resolveApiClass();
        if (apiClass == null) return 0.0;
        try {
            Class<?> currClass = resolveCurrencyClass(apiClass);
            Object currency = resolveCurrency(apiClass, providerCurrencyId);
            if (currency == null) return 0.0;
            Method getBalance = apiClass.getMethod("getBalance", UUID.class, currClass);
            return ((Number) getBalance.invoke(null, playerUuid, currency)).doubleValue();
        } catch (ReflectiveOperationException ex) {
            return 0.0;
        }
    }

    @Override
    public TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
        Class<?> apiClass = resolveApiClass();
        if (apiClass == null) return TransactionResult.fail("CoinsEngine/ExcellentEconomy unavailable");
        try {
            Class<?> currClass = resolveCurrencyClass(apiClass);
            Object currency = resolveCurrency(apiClass, providerCurrencyId);
            if (currency == null) {
                return TransactionResult.fail("Currency unavailable: " + providerCurrencyId);
            }
            if (getBalance(playerUuid, providerCurrencyId) < amount) {
                return TransactionResult.fail("Insufficient CoinsEngine balance");
            }
            Method remove = apiClass.getMethod("removeBalance", UUID.class, currClass, double.class);
            remove.invoke(null, playerUuid, currency, amount);
            return TransactionResult.ok();
        } catch (ReflectiveOperationException ex) {
            return TransactionResult.fail("CoinsEngine withdraw failed: " + ex.getMessage());
        }
    }

    @Override
    public TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
        Class<?> apiClass = resolveApiClass();
        if (apiClass == null) return TransactionResult.fail("CoinsEngine/ExcellentEconomy unavailable");
        try {
            Class<?> currClass = resolveCurrencyClass(apiClass);
            Object currency = resolveCurrency(apiClass, providerCurrencyId);
            if (currency == null) {
                return TransactionResult.fail("Currency unavailable: " + providerCurrencyId);
            }
            Method add = apiClass.getMethod("addBalance", UUID.class, currClass, double.class);
            add.invoke(null, playerUuid, currency, amount);
            return TransactionResult.ok();
        } catch (ReflectiveOperationException ex) {
            return TransactionResult.fail("CoinsEngine deposit failed: " + ex.getMessage());
        }
    }
}
