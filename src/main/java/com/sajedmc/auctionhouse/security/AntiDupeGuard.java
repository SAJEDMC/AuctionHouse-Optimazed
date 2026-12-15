package com.sajedmc.auctionhouse.security;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enforces anti-dupe click throttling, item byte-integrity verification, and player action locks.
 */
public final class AntiDupeGuard {

    private final ConfigManager config;
    private final Map<UUID, Long> lastClickTimes = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> activePurchases = new ConcurrentHashMap<>();

    public AntiDupeGuard(ConfigManager config) {
        this.config = config;
    }

    public boolean tryAcquireClick(UUID playerUuid) {
        long cooldownMs = config.getConfig().getLong("security.click-cooldown-ms", 250L);
        long now = System.currentTimeMillis();
        Long prev = lastClickTimes.get(playerUuid);
        if (prev != null && (now - prev) < cooldownMs) {
            return false;
        }
        lastClickTimes.put(playerUuid, now);
        return true;
    }

    public boolean tryBeginPlayerAction(UUID playerUuid) {
        return activePurchases.putIfAbsent(playerUuid, Boolean.TRUE) == null;
    }

    public void endPlayerAction(UUID playerUuid) {
        activePurchases.remove(playerUuid);
    }

    public void clearPlayer(UUID playerUuid) {
        lastClickTimes.remove(playerUuid);
        activePurchases.remove(playerUuid);
    }

    public boolean verifyListingIntegrity(AuctionListing listing) {
        if (!config.getConfig().getBoolean("security.reverify-item-integrity", true)) {
            return true;
        }
        try {
            ItemStack item = listing.deserializeItem();
            if (item == null || item.getType().isAir() || item.getAmount() != listing.getAmount()) {
                return false;
            }
            String actualHash = ItemSerializer.computeIntegrityHash(item);
            return actualHash.equals(listing.getItemHash());
        } catch (Exception ex) {
            return false;
        }
    }

    public boolean playerHasExactAmount(Player player, ItemStack template, int requiredAmount) {
        if (player == null || template == null || requiredAmount <= 0) {
            return false;
        }
        int found = 0;
        for (ItemStack slotItem : player.getInventory().getStorageContents()) {
            if (slotItem != null && slotItem.isSimilar(template)) {
                found += slotItem.getAmount();
                if (found >= requiredAmount) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean removeExactAmount(Player player, ItemStack template, int amountToRemove) {
        if (!playerHasExactAmount(player, template, amountToRemove)) {
            return false;
        }
        int remaining = amountToRemove;
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack slotItem = contents[i];
            if (slotItem != null && slotItem.isSimilar(template)) {
                int take = Math.min(remaining, slotItem.getAmount());
                slotItem.setAmount(slotItem.getAmount() - take);
                if (slotItem.getAmount() <= 0) {
                    contents[i] = null;
                }
                remaining -= take;
            }
        }
        player.getInventory().setStorageContents(contents);
        return remaining == 0;
    }
}
