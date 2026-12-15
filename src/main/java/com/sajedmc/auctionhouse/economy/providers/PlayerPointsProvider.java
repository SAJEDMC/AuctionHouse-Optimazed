package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyProvider;
import org.black_ixx.playerpoints.PlayerPoints;
import org.black_ixx.playerpoints.PlayerPointsAPI;
import org.bukkit.Bukkit;

import java.util.UUID;

/**
 * Direct integration with PlayerPoints ({@link PlayerPointsAPI}).
 */
public final class PlayerPointsProvider implements EconomyProvider {

    private PlayerPointsAPI resolveApi() {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlayerPoints")) {
            return null;
        }
        PlayerPoints instance = PlayerPoints.getInstance();
        return instance != null ? instance.getAPI() : null;
    }

    @Override
    public String getId() {
        return "PLAYER_POINTS";
    }

    @Override
    public String getDisplayName() {
        return "PlayerPoints";
    }

    @Override
    public boolean isAvailable() {
        return resolveApi() != null;
    }

    @Override
    public String getCurrency() {
        return "Points";
    }

    @Override
    public String format(double amount, String providerCurrencyId) {
        return Math.round(amount) + " pts";
    }

    @Override
    public double getBalance(UUID playerUuid, String providerCurrencyId) {
        PlayerPointsAPI api = resolveApi();
        return api != null ? api.look(playerUuid) : 0.0;
    }

    @Override
    public TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
        int points = (int) Math.ceil(amount);
        if (points <= 0) {
            return TransactionResult.fail("Invalid points amount");
        }
        PlayerPointsAPI api = resolveApi();
        if (api == null) {
            return TransactionResult.fail("PlayerPoints unavailable");
        }
        boolean ok = api.take(playerUuid, points);
        return ok ? TransactionResult.ok() : TransactionResult.fail("Insufficient PlayerPoints balance");
    }

    @Override
    public TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
        int points = (int) Math.floor(amount);
        if (points < 0) {
            return TransactionResult.fail("Invalid points deposit amount");
        }
        if (points == 0) {
            return TransactionResult.ok();
        }
        PlayerPointsAPI api = resolveApi();
        if (api == null) {
            return TransactionResult.fail("PlayerPoints unavailable");
        }
        boolean ok = api.give(playerUuid, points);
        return ok ? TransactionResult.ok() : TransactionResult.fail("Failed to credit PlayerPoints");
    }
}
