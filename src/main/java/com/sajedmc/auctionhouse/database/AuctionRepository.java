package com.sajedmc.auctionhouse.database;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.history.PurchaseRecord;
import com.sajedmc.auctionhouse.notifications.OfflineNotification;
import com.sajedmc.auctionhouse.recovery.RecoveryItem;
import com.sajedmc.auctionhouse.transaction.SagaState;
import com.sajedmc.auctionhouse.transaction.TransactionLogEntry;
import com.sajedmc.auctionhouse.transaction.TransactionSaga;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence contract decoupling storage from GUI and Bukkit commands.
 */
public interface AuctionRepository {

    void createListing(AuctionListing listing);

    Optional<AuctionListing> findListingById(UUID listingId);

    List<AuctionListing> findListingsByStatus(ListingStatus status, int limit);

    List<AuctionListing> findListingsBySeller(UUID sellerUuid, ListingStatus statusFilter, int limit);

    List<AuctionListing> findExpiredActiveListings(long nowMillis, int limit);

    /**
     * Atomically transitions listing status and increments optimistic version.
     * Returns true iff exactly 1 row matched (listing_id, expectedStatus, expectedVersion).
     */
    boolean compareAndSetListingStatus(
            UUID listingId,
            ListingStatus expectedStatus,
            long expectedVersion,
            ListingStatus targetStatus,
            UUID buyerUuid,
            String buyerName,
            long updatedAt
    );

    int countActiveListingsBySeller(UUID sellerUuid);

    double sumActiveValueBySeller(UUID sellerUuid);

    // Recovery Mailbox
    void insertRecoveryItem(RecoveryItem item);

    List<RecoveryItem> findUnclaimedRecoveryItems(UUID ownerUuid);

    int countUnclaimedRecoveryItems(UUID ownerUuid);

    /**
     * Atomically claims a recovery item so it can never be delivered twice.
     */
    boolean claimRecoveryItem(UUID recoveryId, UUID ownerUuid, long claimedAt);

    // Transaction Sagas
    boolean insertSagaIfAbsent(TransactionSaga saga);

    Optional<TransactionSaga> findSagaById(UUID txId);

    Optional<TransactionSaga> findSagaByIdempotencyKey(String idempotencyKey);

    List<TransactionSaga> findIncompleteSagas(int limit);

    boolean updateSagaState(UUID txId, SagaState expectedState, SagaState targetState, String errorMessage, long updatedAt);

    // Purchase History
    void insertPurchaseHistory(PurchaseRecord record);

    List<PurchaseRecord> findPurchaseHistoryByBuyer(UUID buyerUuid, int offset, int limit);

    List<PurchaseRecord> findSalesHistoryBySeller(UUID sellerUuid, int offset, int limit);

    int countPurchasesByBuyer(UUID buyerUuid);

    int countSalesBySeller(UUID sellerUuid);

    // Audit Logs
    void insertTransactionLog(TransactionLogEntry entry);

    List<TransactionLogEntry> findRecentTransactionLogs(int offset, int limit);

    // Offline Notifications
    void insertOfflineNotification(OfflineNotification notification);

    List<OfflineNotification> findUndeliveredNotifications(UUID playerUuid);

    boolean markNotificationDelivered(UUID notificationId, long deliveredAt);

    int deleteOldDeliveredNotifications(long olderThanMillis);
}
