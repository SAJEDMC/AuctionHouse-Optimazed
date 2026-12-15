package com.sajedmc.auctionhouse.recovery;

import com.sajedmc.auctionhouse.utils.ItemSerializer;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Persistent return-mailbox item entry preventing duplicate delivery via atomic claimed flag.
 */
public record RecoveryItem(
        UUID recoveryId,
        UUID ownerUuid,
        String ownerName,
        UUID sourceListingId,
        String reason,
        String itemEncoded,
        String itemHash,
        String itemMaterial,
        String itemDisplayName,
        int amount,
        boolean claimed,
        long createdAt,
        long claimedAt
) {
    public ItemStack deserializeItem() {
        return ItemSerializer.deserialize(itemEncoded);
    }
}
