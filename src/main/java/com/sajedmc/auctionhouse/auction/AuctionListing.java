package com.sajedmc.auctionhouse.auction;

import com.sajedmc.auctionhouse.utils.ItemSerializer;
import org.bukkit.inventory.ItemStack;

import java.util.Objects;
import java.util.UUID;

/**
 * Core immutable-snapshot domain model for an auction listing with optimistic locking version.
 */
public final class AuctionListing {

    private final UUID listingId;
    private final UUID sellerUuid;
    private final String sellerName;
    private final UUID buyerUuid;
    private final String buyerName;
    private final String currencyId;
    private final double price;
    private final int amount;
    private final String itemEncoded;
    private final String itemHash;
    private final String itemMaterial;
    private final String itemDisplayName;
    private final String categoryId;
    private final ListingStatus status;
    private final long createdAt;
    private final long expiresAt;
    private final long updatedAt;
    private final long version;

    public AuctionListing(
            UUID listingId,
            UUID sellerUuid,
            String sellerName,
            UUID buyerUuid,
            String buyerName,
            String currencyId,
            double price,
            int amount,
            String itemEncoded,
            String itemHash,
            String itemMaterial,
            String itemDisplayName,
            String categoryId,
            ListingStatus status,
            long createdAt,
            long expiresAt,
            long updatedAt,
            long version
    ) {
        this.listingId = Objects.requireNonNull(listingId, "listingId");
        this.sellerUuid = Objects.requireNonNull(sellerUuid, "sellerUuid");
        this.sellerName = Objects.requireNonNull(sellerName, "sellerName");
        this.buyerUuid = buyerUuid;
        this.buyerName = buyerName;
        this.currencyId = Objects.requireNonNull(currencyId, "currencyId");
        this.price = price;
        this.amount = amount;
        this.itemEncoded = Objects.requireNonNull(itemEncoded, "itemEncoded");
        this.itemHash = Objects.requireNonNull(itemHash, "itemHash");
        this.itemMaterial = Objects.requireNonNull(itemMaterial, "itemMaterial");
        this.itemDisplayName = Objects.requireNonNull(itemDisplayName, "itemDisplayName");
        this.categoryId = Objects.requireNonNull(categoryId, "categoryId");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.updatedAt = updatedAt;
        this.version = version;
    }

    public UUID getListingId() {
        return listingId;
    }

    public UUID getSellerUuid() {
        return sellerUuid;
    }

    public String getSellerName() {
        return sellerName;
    }

    public UUID getBuyerUuid() {
        return buyerUuid;
    }

    public String getBuyerName() {
        return buyerName;
    }

    public String getCurrencyId() {
        return currencyId;
    }

    public double getPrice() {
        return price;
    }

    public int getAmount() {
        return amount;
    }

    public String getItemEncoded() {
        return itemEncoded;
    }

    public String getItemHash() {
        return itemHash;
    }

    public String getItemMaterial() {
        return itemMaterial;
    }

    public String getItemDisplayName() {
        return itemDisplayName;
    }

    public String getCategoryId() {
        return categoryId;
    }

    public ListingStatus getStatus() {
        return status;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getExpiresAt() {
        return expiresAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public boolean isExpired(long nowMillis) {
        return nowMillis >= expiresAt;
    }

    public ItemStack deserializeItem() {
        return ItemSerializer.deserialize(itemEncoded);
    }

    public AuctionListing withTransition(ListingStatus newStatus, UUID newBuyerUuid, String newBuyerName, long nowMillis) {
        status.requireTransition(newStatus);
        return new AuctionListing(
                listingId,
                sellerUuid,
                sellerName,
                newBuyerUuid != null ? newBuyerUuid : buyerUuid,
                newBuyerName != null ? newBuyerName : buyerName,
                currencyId,
                price,
                amount,
                itemEncoded,
                itemHash,
                itemMaterial,
                itemDisplayName,
                categoryId,
                newStatus,
                createdAt,
                expiresAt,
                nowMillis,
                version + 1
        );
    }
}
