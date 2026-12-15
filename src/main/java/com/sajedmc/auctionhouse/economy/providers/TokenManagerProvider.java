package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyProvider;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * Documented API adapter for Realizedd's TokenManager ({@code me.realized.tokenmanager.api.TokenManager}).
 * Uses reflection against the official documented signatures so it compiles cleanly without requiring JitPack at build time.
 */
public final class TokenManagerProvider implements EconomyProvider {

    @Override
    public String getId() {
        return "TOKEN_MANAGER";
    }

    @Override
    public String getDisplayName() {
        return "TokenManager";
    }

    @Override
    public boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("TokenManager");
    }

    @Override
    public String getCurrency() {
        return "Tokens";
    }

    @Override
    public String format(double amount, String providerCurrencyId) {
        return Math.round(amount) + " Tokens";
    }

    private Plugin getTokenManagerPlugin() {
        return Bukkit.getPluginManager().getPlugin("TokenManager");
    }

    @Override
    @SuppressWarnings("unchecked")
    public double getBalance(UUID playerUuid, String providerCurrencyId) {
        Plugin tm = getTokenManagerPlugin();
        if (tm == null || !tm.isEnabled()) return 0.0;
        try {
            Player online = Bukkit.getPlayer(playerUuid);
            if (online != null) {
                Method m = tm.getClass().getMethod("getTokens", Player.class);
                Object res = m.invoke(tm, online);
                if (res instanceof OptionalLong opt) {
                    return opt.orElse(0L);
                }
            }
            OfflinePlayer offline = Bukkit.getOfflinePlayer(playerUuid);
            String key = offline.getName() != null ? offline.getName() : playerUuid.toString();
            Method m = tm.getClass().getMethod("getTokens", String.class);
            Object res = m.invoke(tm, key);
            if (res instanceof OptionalLong opt) {
                return opt.orElse(0L);
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return 0.0;
    }

    @Override
    public TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
        long tokens = (long) Math.ceil(amount);
        if (tokens <= 0) return TransactionResult.fail("Invalid token amount");
        Plugin tm = getTokenManagerPlugin();
        if (tm == null || !tm.isEnabled()) return TransactionResult.fail("TokenManager unavailable");
        if (getBalance(playerUuid, providerCurrencyId) < tokens) {
            return TransactionResult.fail("Insufficient tokens");
        }
        try {
            Player online = Bukkit.getPlayer(playerUuid);
            if (online != null) {
                Method m = tm.getClass().getMethod("removeTokens", Player.class, long.class);
                Object res = m.invoke(tm, online, tokens);
                if (res instanceof Boolean b && !b) {
                    return TransactionResult.fail("TokenManager rejected withdrawal");
                }
                return TransactionResult.ok();
            }
            OfflinePlayer offline = Bukkit.getOfflinePlayer(playerUuid);
            String key = offline.getName() != null ? offline.getName() : playerUuid.toString();
            Method m = tm.getClass().getMethod("removeTokens", String.class, long.class);
            Object res = m.invoke(tm, key, tokens);
            if (res instanceof Boolean b && !b) {
                return TransactionResult.fail("TokenManager rejected withdrawal");
            }
            return TransactionResult.ok();
        } catch (ReflectiveOperationException ex) {
            return TransactionResult.fail("TokenManager API invocation error: " + ex.getMessage());
        }
    }

    @Override
    public TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
        long tokens = (long) Math.floor(amount);
        if (tokens < 0) return TransactionResult.fail("Invalid token deposit");
        if (tokens == 0) return TransactionResult.ok();
        Plugin tm = getTokenManagerPlugin();
        if (tm == null || !tm.isEnabled()) return TransactionResult.fail("TokenManager unavailable");
        try {
            Player online = Bukkit.getPlayer(playerUuid);
            if (online != null) {
                Method m = tm.getClass().getMethod("addTokens", Player.class, long.class);
                m.invoke(tm, online, tokens);
                return TransactionResult.ok();
            }
            OfflinePlayer offline = Bukkit.getOfflinePlayer(playerUuid);
            String key = offline.getName() != null ? offline.getName() : playerUuid.toString();
            Method m = tm.getClass().getMethod("addTokens", String.class, long.class);
            m.invoke(tm, key, tokens);
            return TransactionResult.ok();
        } catch (ReflectiveOperationException ex) {
            return TransactionResult.fail("TokenManager API invocation error: " + ex.getMessage());
        }
    }
}
