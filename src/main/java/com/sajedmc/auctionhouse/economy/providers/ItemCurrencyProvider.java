package com.sajedmc.auctionhouse.economy.providers;

import com.sajedmc.auctionhouse.economy.EconomyProvider;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Map;
import java.util.UUID;

/**
 * Built-in physical Material item currency provider (e.g. EMERALD or DIAMOND).
 */
public final class ItemCurrencyProvider implements EconomyProvider {

    @Override
    public String getId() {
        return "ITEM_CURRENCY";
    }

    @Override
    public String getDisplayName() {
        return "Item Currency";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public String getCurrency() {
        return "Items";
    }

    @Override
    public String format(double amount, String providerCurrencyId) {
        return Math.round(amount) + "x " + resolveMaterial(providerCurrencyId).name();
    }

    private Material resolveMaterial(String providerCurrencyId) {
        if (providerCurrencyId == null || providerCurrencyId.isEmpty()) {
            return Material.EMERALD;
        }
        Material mat = Material.matchMaterial(providerCurrencyId);
        return mat != null ? mat : Material.EMERALD;
    }

    @Override
    public double getBalance(UUID playerUuid, String providerCurrencyId) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null) return 0.0;
        Material mat = resolveMaterial(providerCurrencyId);
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == mat && !item.hasItemMeta()) {
                count += item.getAmount();
            }
        }
        return count;
    }

    @Override
    public TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null) return TransactionResult.fail("Player must be online to pay with physical items");
        int needed = (int) Math.ceil(amount);
        if (needed <= 0) return TransactionResult.fail("Invalid item currency amount");
        Material mat = resolveMaterial(providerCurrencyId);
        if (getBalance(playerUuid, providerCurrencyId) < needed) {
            return TransactionResult.fail("Not enough " + mat.name() + " in inventory");
        }
        PlayerInventory inv = player.getInventory();
        int remaining = needed;
        for (int slot = 0; slot < inv.getSize() && remaining > 0; slot++) {
            ItemStack item = inv.getItem(slot);
            if (item != null && item.getType() == mat && !item.hasItemMeta()) {
                int take = Math.min(remaining, item.getAmount());
                item.setAmount(item.getAmount() - take);
                if (item.getAmount() <= 0) {
                    inv.setItem(slot, null);
                }
                remaining -= take;
            }
        }
        return remaining == 0 ? TransactionResult.ok() : TransactionResult.fail("Failed to deduct full item currency amount");
    }

    @Override
    public TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null) return TransactionResult.fail("Player offline for item currency payout");
        int count = (int) Math.floor(amount);
        if (count <= 0) return TransactionResult.ok();
        Material mat = resolveMaterial(providerCurrencyId);
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(new ItemStack(mat, count));
        if (!leftover.isEmpty()) {
            for (ItemStack drop : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }
        return TransactionResult.ok();
    }
}
