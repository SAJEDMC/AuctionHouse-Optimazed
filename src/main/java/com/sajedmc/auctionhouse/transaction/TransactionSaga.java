package com.sajedmc.auctionhouse.transaction;

import java.util.UUID;

/**
 * Persistent Transaction Saga record used for crash recovery and idempotency.
 */
public final class TransactionSaga {

    private final UUID txId;
    private final String idempotencyKey;
    private final UUID listingId;
    private final UUID buyerUuid;
    private final String buyerName;
    private final UUID sellerUuid;
    private final String sellerName;
    private final String currencyId;
    private final double grossPrice;
    private final double buyerTax;
    private final double sellerTax;
    private final double totalCharged;
    private final double sellerPayout;
    private final SagaState state;
    private final String errorMessage;
    private final long createdAt;
    private final long updatedAt;

    public TransactionSaga(
            UUID txId,
            String idempotencyKey,
            UUID listingId,
            UUID buyerUuid,
            String buyerName,
            UUID sellerUuid,
            String sellerName,
            String currencyId,
            double grossPrice,
            double buyerTax,
            double sellerTax,
            double totalCharged,
            double sellerPayout,
            SagaState state,
            String errorMessage,
            long createdAt,
            long updatedAt
    ) {
        this.txId = txId;
        this.idempotencyKey = idempotencyKey;
        this.listingId = listingId;
        this.buyerUuid = buyerUuid;
        this.buyerName = buyerName;
        this.sellerUuid = sellerUuid;
        this.sellerName = sellerName;
        this.currencyId = currencyId;
        this.grossPrice = grossPrice;
        this.buyerTax = buyerTax;
        this.sellerTax = sellerTax;
        this.totalCharged = totalCharged;
        this.sellerPayout = sellerPayout;
        this.state = state;
        this.errorMessage = errorMessage;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getTxId() { return txId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getListingId() { return listingId; }
    public UUID getBuyerUuid() { return buyerUuid; }
    public String getBuyerName() { return buyerName; }
    public UUID getSellerUuid() { return sellerUuid; }
    public String getSellerName() { return sellerName; }
    public String getCurrencyId() { return currencyId; }
    public double getGrossPrice() { return grossPrice; }
    public double getBuyerTax() { return buyerTax; }
    public double getSellerTax() { return sellerTax; }
    public double getTotalCharged() { return totalCharged; }
    public double getSellerPayout() { return sellerPayout; }
    public SagaState getState() { return state; }
    public String getErrorMessage() { return errorMessage; }
    public long getCreatedAt() { return createdAt; }
    public long getUpdatedAt() { return updatedAt; }

    public TransactionSaga withState(SagaState nextState, String error, long now) {
        return new TransactionSaga(
                txId, idempotencyKey, listingId, buyerUuid, buyerName, sellerUuid, sellerName,
                currencyId, grossPrice, buyerTax, sellerTax, totalCharged, sellerPayout,
                nextState, error, createdAt, now
        );
    }
}
