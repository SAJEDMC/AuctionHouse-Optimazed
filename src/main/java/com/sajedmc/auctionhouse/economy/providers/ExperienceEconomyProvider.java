package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyProvider;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Built-in Vanilla Minecraft Experience Levels provider.
 */
public final class ExperienceEconomyProvider implements EconomyProvider {

    @Override
    public String getId() {
        return "EXPERIENCE_LEVELS";
    }

    @Override
    public String getDisplayName() {
        return "Vanilla XP Levels";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public String getCurrency() {
        return "XP Levels";
    }

    @Override
    public String format(double amount, String providerCurrencyId) {
        return Math.round(amount) + " XP Lvl";
    }

    @Override
    public double getBalance(UUID playerUuid, String providerCurrencyId) {
        Player player = Bukkit.getPlayer(playerUuid);
        return player != null ? player.getLevel() : 0.0;
    }

    @Override
    public TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null) {
            return TransactionResult.fail("Player must be online to pay with XP Levels");
        }
        int levels = (int) Math.ceil(amount);
        if (levels <= 0) {
            return TransactionResult.fail("Invalid XP level amount");
        }
        if (player.getLevel() < levels) {
            return TransactionResult.fail("Insufficient XP Levels");
        }
        player.setLevel(player.getLevel() - levels);
        return TransactionResult.ok();
    }

    @Override
    public TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null) {
            return TransactionResult.fail("Player offline for XP Level payout");
        }
        int levels = (int) Math.floor(amount);
        if (levels > 0) {
            player.giveExpLevels(levels);
        }
        return TransactionResult.ok();
    }
}
