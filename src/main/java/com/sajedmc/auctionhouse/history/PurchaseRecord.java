package com.sajedmc.auctionhouse.history;

import java.util.UUID;

/**
 * Immutable purchase/sales history record.
 */
public record PurchaseRecord(
        UUID historyId,
        UUID listingId,
        UUID sellerUuid,
        String sellerName,
        UUID buyerUuid,
        String buyerName,
        String itemDisplayName,
        String itemMaterial,
        String itemEncoded,
        int amount,
        double price,
        double buyerTax,
        double sellerTax,
        String currencyId,
        String status,
        long timestamp
) {
}
