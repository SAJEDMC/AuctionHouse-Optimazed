package com.sajedmc.auctionhouse.database;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.history.PurchaseRecord;
import com.sajedmc.auctionhouse.notifications.OfflineNotification;
import com.sajedmc.auctionhouse.recovery.RecoveryItem;
import com.sajedmc.auctionhouse.transaction.SagaState;
import com.sajedmc.auctionhouse.transaction.TransactionLogEntry;
import com.sajedmc.auctionhouse.transaction.TransactionSaga;
import com.sajedmc.auctionhouse.utils.DebugLogger;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC implementation of {@link AuctionRepository} supporting SQLite, MySQL, and MariaDB.
 */
public final class SqlAuctionRepository implements AuctionRepository {

    private final DatabaseManager db;
    private final DebugLogger logger;

    public SqlAuctionRepository(DatabaseManager db, DebugLogger logger) {
        this.db = db;
        this.logger = logger;
    }

    private void configureStatement(PreparedStatement ps) throws SQLException {
        int timeout = db.getQueryTimeoutSeconds();
        if (timeout > 0) {
            ps.setQueryTimeout(timeout);
        }
    }

    @Override
    public void createListing(AuctionListing listing) {
        String sql = """
            INSERT INTO ah_listings (
                listing_id, seller_uuid, seller_name, buyer_uuid, buyer_name,
                currency_id, price, amount, item_encoded, item_hash,
                item_material, item_display_name, category_id, status,
                created_at, expires_at, updated_at, version
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, listing.getListingId().toString());
            ps.setString(2, listing.getSellerUuid().toString());
            ps.setString(3, listing.getSellerName());
            ps.setString(4, listing.getBuyerUuid() != null ? listing.getBuyerUuid().toString() : null);
            ps.setString(5, listing.getBuyerName());
            ps.setString(6, listing.getCurrencyId());
            ps.setDouble(7, listing.getPrice());
            ps.setInt(8, listing.getAmount());
            ps.setString(9, listing.getItemEncoded());
            ps.setString(10, listing.getItemHash());
            ps.setString(11, listing.getItemMaterial());
            ps.setString(12, listing.getItemDisplayName());
            ps.setString(13, listing.getCategoryId());
            ps.setString(14, listing.getStatus().name());
            ps.setLong(15, listing.getCreatedAt());
            ps.setLong(16, listing.getExpiresAt());
            ps.setLong(17, listing.getUpdatedAt());
            ps.setLong(18, listing.getVersion());
            ps.executeUpdate();
            logger.debug(DebugLogger.Scope.DATABASE, "Created listing " + listing.getListingId() + " (" + listing.getStatus() + ")");
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to create listing " + listing.getListingId(), ex);
        }
    }

    @Override
    public Optional<AuctionListing> findListingById(UUID listingId) {
        String sql = "SELECT * FROM ah_listings WHERE listing_id = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, listingId.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapListing(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find listing " + listingId, ex);
        }
    }

    @Override
    public List<AuctionListing> findListingsByStatus(ListingStatus status, int limit) {
        String sql = "SELECT * FROM ah_listings WHERE status = ? ORDER BY created_at DESC LIMIT ?";
        List<AuctionListing> results = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, status.name());
            ps.setInt(2, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapListing(rs));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list listings with status " + status, ex);
        }
        return results;
    }

    @Override
    public List<AuctionListing> findListingsBySeller(UUID sellerUuid, ListingStatus statusFilter, int limit) {
        String sql = statusFilter == null
                ? "SELECT * FROM ah_listings WHERE seller_uuid = ? ORDER BY created_at DESC LIMIT ?"
                : "SELECT * FROM ah_listings WHERE seller_uuid = ? AND status = ? ORDER BY created_at DESC LIMIT ?";
        List<AuctionListing> results = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, sellerUuid.toString());
            if (statusFilter == null) {
                ps.setInt(2, Math.max(1, limit));
            } else {
                ps.setString(2, statusFilter.name());
                ps.setInt(3, Math.max(1, limit));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapListing(rs));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query listings for seller " + sellerUuid, ex);
        }
        return results;
    }

    @Override
    public List<AuctionListing> findExpiredActiveListings(long nowMillis, int limit) {
        String sql = "SELECT * FROM ah_listings WHERE status = ? AND expires_at <= ? ORDER BY expires_at ASC LIMIT ?";
        List<AuctionListing> results = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, ListingStatus.ACTIVE.name());
            ps.setLong(2, nowMillis);
            ps.setInt(3, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapListing(rs));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query expired active listings", ex);
        }
        return results;
    }

    @Override
    public boolean compareAndSetListingStatus(
            UUID listingId,
            ListingStatus expectedStatus,
            long expectedVersion,
            ListingStatus targetStatus,
            UUID buyerUuid,
            String buyerName,
            long updatedAt
    ) {
        expectedStatus.requireTransition(targetStatus);
        String sql = """
            UPDATE ah_listings
            SET status = ?,
                buyer_uuid = COALESCE(?, buyer_uuid),
                buyer_name = COALESCE(?, buyer_name),
                updated_at = ?,
                version = version + 1
            WHERE listing_id = ? AND status = ? AND version = ?
        """;
        try (Connection conn = db.getConnection()) {
            boolean prevAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                configureStatement(ps);
                ps.setString(1, targetStatus.name());
                ps.setString(2, buyerUuid != null ? buyerUuid.toString() : null);
                ps.setString(3, buyerName);
                ps.setLong(4, updatedAt);
                ps.setString(5, listingId.toString());
                ps.setString(6, expectedStatus.name());
                ps.setLong(7, expectedVersion);
                int updated = ps.executeUpdate();
                conn.commit();
                logger.debug(DebugLogger.Scope.DATABASE, "CAS listing " + listingId + " " + expectedStatus + "->" + targetStatus + " (v" + expectedVersion + ") updated=" + updated);
                return updated == 1;
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(prevAutoCommit);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed CAS status transition for " + listingId, ex);
        }
    }

    @Override
    public int countActiveListingsBySeller(UUID sellerUuid) {
        String sql = "SELECT COUNT(*) FROM ah_listings WHERE seller_uuid = ? AND status = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, sellerUuid.toString());
            ps.setString(2, ListingStatus.ACTIVE.name());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to count active listings for " + sellerUuid, ex);
        }
    }

    @Override
    public double sumActiveValueBySeller(UUID sellerUuid) {
        String sql = "SELECT COALESCE(SUM(price), 0) FROM ah_listings WHERE seller_uuid = ? AND status = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, sellerUuid.toString());
            ps.setString(2, ListingStatus.ACTIVE.name());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getDouble(1) : 0.0;
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to sum active value for " + sellerUuid, ex);
        }
    }

    @Override
    public void insertRecoveryItem(RecoveryItem item) {
        String sql = """
            INSERT INTO ah_recovery_items (
                recovery_id, owner_uuid, owner_name, source_listing_id, reason,
                item_encoded, item_hash, item_material, item_display_name, amount,
                claimed, created_at, claimed_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, item.recoveryId().toString());
            ps.setString(2, item.ownerUuid().toString());
            ps.setString(3, item.ownerName());
            ps.setString(4, item.sourceListingId() != null ? item.sourceListingId().toString() : null);
            ps.setString(5, item.reason());
            ps.setString(6, item.itemEncoded());
            ps.setString(7, item.itemHash());
            ps.setString(8, item.itemMaterial());
            ps.setString(9, item.itemDisplayName());
            ps.setInt(10, item.amount());
            ps.setBoolean(11, item.claimed());
            ps.setLong(12, item.createdAt());
            ps.setLong(13, item.claimedAt());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to insert recovery item " + item.recoveryId(), ex);
        }
    }

    @Override
    public List<RecoveryItem> findUnclaimedRecoveryItems(UUID ownerUuid) {
        String sql = "SELECT * FROM ah_recovery_items WHERE owner_uuid = ? AND claimed = FALSE ORDER BY created_at ASC";
        List<RecoveryItem> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, ownerUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRecoveryItem(rs));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query unclaimed recovery items for " + ownerUuid, ex);
        }
        return list;
    }

    @Override
    public int countUnclaimedRecoveryItems(UUID ownerUuid) {
        String sql = "SELECT COUNT(*) FROM ah_recovery_items WHERE owner_uuid = ? AND claimed = FALSE";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, ownerUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to count unclaimed recovery items", ex);
        }
    }

    @Override
    public boolean claimRecoveryItem(UUID recoveryId, UUID ownerUuid, long claimedAt) {
        String sql = "UPDATE ah_recovery_items SET claimed = TRUE, claimed_at = ? WHERE recovery_id = ? AND owner_uuid = ? AND claimed = FALSE";
        try (Connection conn = db.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                configureStatement(ps);
                ps.setLong(1, claimedAt);
                ps.setString(2, recoveryId.toString());
                ps.setString(3, ownerUuid.toString());
                int updated = ps.executeUpdate();
                conn.commit();
                return updated == 1;
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(prev);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to claim recovery item " + recoveryId, ex);
        }
    }

    @Override
    public boolean insertSagaIfAbsent(TransactionSaga saga) {
        String sql = db.getDatabaseType() == DatabaseType.SQLITE
                ? """
                  INSERT OR IGNORE INTO ah_transaction_sagas (
                      tx_id, idempotency_key, listing_id, buyer_uuid, buyer_name,
                      seller_uuid, seller_name, currency_id, gross_price, buyer_tax,
                      seller_tax, total_charged, seller_payout, state, error_message,
                      created_at, updated_at
                  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                  """
                : """
                  INSERT IGNORE INTO ah_transaction_sagas (
                      tx_id, idempotency_key, listing_id, buyer_uuid, buyer_name,
                      seller_uuid, seller_name, currency_id, gross_price, buyer_tax,
                      seller_tax, total_charged, seller_payout, state, error_message,
                      created_at, updated_at
                  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                  """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, saga.getTxId().toString());
            ps.setString(2, saga.getIdempotencyKey());
            ps.setString(3, saga.getListingId().toString());
            ps.setString(4, saga.getBuyerUuid().toString());
            ps.setString(5, saga.getBuyerName());
            ps.setString(6, saga.getSellerUuid().toString());
            ps.setString(7, saga.getSellerName());
            ps.setString(8, saga.getCurrencyId());
            ps.setDouble(9, saga.getGrossPrice());
            ps.setDouble(10, saga.getBuyerTax());
            ps.setDouble(11, saga.getSellerTax());
            ps.setDouble(12, saga.getTotalCharged());
            ps.setDouble(13, saga.getSellerPayout());
            ps.setString(14, saga.getState().name());
            ps.setString(15, saga.getErrorMessage());
            ps.setLong(16, saga.getCreatedAt());
            ps.setLong(17, saga.getUpdatedAt());
            return ps.executeUpdate() == 1;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to insert saga " + saga.getTxId(), ex);
        }
    }

    @Override
    public Optional<TransactionSaga> findSagaById(UUID txId) {
        String sql = "SELECT * FROM ah_transaction_sagas WHERE tx_id = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, txId.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapSaga(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find saga " + txId, ex);
        }
    }

    @Override
    public Optional<TransactionSaga> findSagaByIdempotencyKey(String idempotencyKey) {
        String sql = "SELECT * FROM ah_transaction_sagas WHERE idempotency_key = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, idempotencyKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapSaga(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find saga by idempotency key", ex);
        }
    }

    @Override
    public List<TransactionSaga> findIncompleteSagas(int limit) {
        String sql = "SELECT * FROM ah_transaction_sagas WHERE state NOT IN ('SELLER_PAID', 'REFUNDED') ORDER BY created_at ASC LIMIT ?";
        List<TransactionSaga> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setInt(1, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapSaga(rs));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query incomplete sagas", ex);
        }
        return list;
    }

    @Override
    public boolean updateSagaState(UUID txId, SagaState expectedState, SagaState targetState, String errorMessage, long updatedAt) {
        String sql = "UPDATE ah_transaction_sagas SET state = ?, error_message = ?, updated_at = ? WHERE tx_id = ? AND state = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, targetState.name());
            ps.setString(2, errorMessage);
            ps.setLong(3, updatedAt);
            ps.setString(4, txId.toString());
            ps.setString(5, expectedState.name());
            return ps.executeUpdate() == 1;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to update saga state for " + txId, ex);
        }
    }

    @Override
    public void insertPurchaseHistory(PurchaseRecord record) {
        String sql = """
            INSERT INTO ah_purchase_history (
                history_id, listing_id, seller_uuid, seller_name, buyer_uuid, buyer_name,
                item_display_name, item_material, item_encoded, amount, price,
                buyer_tax, seller_tax, currency_id, status, timestamp
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, record.historyId().toString());
            ps.setString(2, record.listingId().toString());
            ps.setString(3, record.sellerUuid().toString());
            ps.setString(4, record.sellerName());
            ps.setString(5, record.buyerUuid().toString());
            ps.setString(6, record.buyerName());
            ps.setString(7, record.itemDisplayName());
            ps.setString(8, record.itemMaterial());
            ps.setString(9, record.itemEncoded());
            ps.setInt(10, record.amount());
            ps.setDouble(11, record.price());
            ps.setDouble(12, record.buyerTax());
            ps.setDouble(13, record.sellerTax());
            ps.setString(14, record.currencyId());
            ps.setString(15, record.status());
            ps.setLong(16, record.timestamp());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to insert purchase history", ex);
        }
    }

    @Override
    public List<PurchaseRecord> findPurchaseHistoryByBuyer(UUID buyerUuid, int offset, int limit) {
        String sql = "SELECT * FROM ah_purchase_history WHERE buyer_uuid = ? ORDER BY timestamp DESC LIMIT ? OFFSET ?";
        return queryHistory(sql, buyerUuid, offset, limit);
    }

    @Override
    public List<PurchaseRecord> findSalesHistoryBySeller(UUID sellerUuid, int offset, int limit) {
        String sql = "SELECT * FROM ah_purchase_history WHERE seller_uuid = ? ORDER BY timestamp DESC LIMIT ? OFFSET ?";
        return queryHistory(sql, sellerUuid, offset, limit);
    }

    private List<PurchaseRecord> queryHistory(String sql, UUID playerUuid, int offset, int limit) {
        List<PurchaseRecord> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, playerUuid.toString());
            ps.setInt(2, Math.max(1, limit));
            ps.setInt(3, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapPurchaseRecord(rs));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query purchase/sales history", ex);
        }
        return list;
    }

    @Override
    public int countPurchasesByBuyer(UUID buyerUuid) {
        return countByUuid("SELECT COUNT(*) FROM ah_purchase_history WHERE buyer_uuid = ?", buyerUuid);
    }

    @Override
    public int countSalesBySeller(UUID sellerUuid) {
        return countByUuid("SELECT COUNT(*) FROM ah_purchase_history WHERE seller_uuid = ?", sellerUuid);
    }

    private int countByUuid(String sql, UUID uuid) {
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed count query", ex);
        }
    }

    @Override
    public void insertTransactionLog(TransactionLogEntry entry) {
        String sql = """
            INSERT INTO ah_transaction_logs (
                log_id, tx_id, listing_id, action_type, actor_uuid, actor_name,
                target_uuid, target_name, currency_id, amount, tax, status, details, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, entry.logId().toString());
            ps.setString(2, entry.txId() != null ? entry.txId().toString() : null);
            ps.setString(3, entry.listingId() != null ? entry.listingId().toString() : null);
            ps.setString(4, entry.actionType().name());
            ps.setString(5, entry.actorUuid() != null ? entry.actorUuid().toString() : null);
            ps.setString(6, entry.actorName());
            ps.setString(7, entry.targetUuid() != null ? entry.targetUuid().toString() : null);
            ps.setString(8, entry.targetName());
            ps.setString(9, entry.currencyId());
            ps.setDouble(10, entry.amount());
            ps.setDouble(11, entry.tax());
            ps.setString(12, entry.status());
            ps.setString(13, DebugLogger.redact(entry.details()));
            ps.setLong(14, entry.createdAt());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to insert transaction log", ex);
        }
    }

    @Override
    public List<TransactionLogEntry> findRecentTransactionLogs(int offset, int limit) {
        String sql = "SELECT * FROM ah_transaction_logs ORDER BY created_at DESC LIMIT ? OFFSET ?";
        List<TransactionLogEntry> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setInt(1, Math.max(1, limit));
            ps.setInt(2, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapLogEntry(rs));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query transaction logs", ex);
        }
        return list;
    }

    @Override
    public void insertOfflineNotification(OfflineNotification notification) {
        String sql = """
            INSERT INTO ah_offline_notifications (
                notification_id, player_uuid, message, sound_key, delivered, created_at, delivered_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
        """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, notification.notificationId().toString());
            ps.setString(2, notification.playerUuid().toString());
            ps.setString(3, notification.message());
            ps.setString(4, notification.soundKey());
            ps.setBoolean(5, notification.delivered());
            ps.setLong(6, notification.createdAt());
            ps.setLong(7, notification.deliveredAt());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to insert offline notification", ex);
        }
    }

    @Override
    public List<OfflineNotification> findUndeliveredNotifications(UUID playerUuid) {
        String sql = "SELECT * FROM ah_offline_notifications WHERE player_uuid = ? AND delivered = FALSE ORDER BY created_at ASC";
        List<OfflineNotification> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setString(1, playerUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new OfflineNotification(
                            UUID.fromString(rs.getString("notification_id")),
                            UUID.fromString(rs.getString("player_uuid")),
                            rs.getString("message"),
                            rs.getString("sound_key"),
                            rs.getBoolean("delivered"),
                            rs.getLong("created_at"),
                            rs.getLong("delivered_at")
                    ));
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query offline notifications", ex);
        }
        return list;
    }

    @Override
    public boolean markNotificationDelivered(UUID notificationId, long deliveredAt) {
        String sql = "UPDATE ah_offline_notifications SET delivered = TRUE, delivered_at = ? WHERE notification_id = ? AND delivered = FALSE";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setLong(1, deliveredAt);
            ps.setString(2, notificationId.toString());
            return ps.executeUpdate() == 1;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to mark notification delivered", ex);
        }
    }

    @Override
    public int deleteOldDeliveredNotifications(long olderThanMillis) {
        String sql = "DELETE FROM ah_offline_notifications WHERE delivered = TRUE AND delivered_at < ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            configureStatement(ps);
            ps.setLong(1, olderThanMillis);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to purge delivered notifications", ex);
        }
    }

    private AuctionListing mapListing(ResultSet rs) throws SQLException {
        String buyerUuidRaw = rs.getString("buyer_uuid");
        return new AuctionListing(
                UUID.fromString(rs.getString("listing_id")),
                UUID.fromString(rs.getString("seller_uuid")),
                rs.getString("seller_name"),
                buyerUuidRaw != null ? UUID.fromString(buyerUuidRaw) : null,
                rs.getString("buyer_name"),
                rs.getString("currency_id"),
                rs.getDouble("price"),
                rs.getInt("amount"),
                rs.getString("item_encoded"),
                rs.getString("item_hash"),
                rs.getString("item_material"),
                rs.getString("item_display_name"),
                rs.getString("category_id"),
                ListingStatus.valueOf(rs.getString("status")),
                rs.getLong("created_at"),
                rs.getLong("expires_at"),
                rs.getLong("updated_at"),
                rs.getLong("version")
        );
    }

    private RecoveryItem mapRecoveryItem(ResultSet rs) throws SQLException {
        String srcListing = rs.getString("source_listing_id");
        return new RecoveryItem(
                UUID.fromString(rs.getString("recovery_id")),
                UUID.fromString(rs.getString("owner_uuid")),
                rs.getString("owner_name"),
                srcListing != null ? UUID.fromString(srcListing) : null,
                rs.getString("reason"),
                rs.getString("item_encoded"),
                rs.getString("item_hash"),
                rs.getString("item_material"),
                rs.getString("item_display_name"),
                rs.getInt("amount"),
                rs.getBoolean("claimed"),
                rs.getLong("created_at"),
                rs.getLong("claimed_at")
        );
    }

    private TransactionSaga mapSaga(ResultSet rs) throws SQLException {
        return new TransactionSaga(
                UUID.fromString(rs.getString("tx_id")),
                rs.getString("idempotency_key"),
                UUID.fromString(rs.getString("listing_id")),
                UUID.fromString(rs.getString("buyer_uuid")),
                rs.getString("buyer_name"),
                UUID.fromString(rs.getString("seller_uuid")),
                rs.getString("seller_name"),
                rs.getString("currency_id"),
                rs.getDouble("gross_price"),
                rs.getDouble("buyer_tax"),
                rs.getDouble("seller_tax"),
                rs.getDouble("total_charged"),
                rs.getDouble("seller_payout"),
                SagaState.valueOf(rs.getString("state")),
                rs.getString("error_message"),
                rs.getLong("created_at"),
                rs.getLong("updated_at")
        );
    }

    private PurchaseRecord mapPurchaseRecord(ResultSet rs) throws SQLException {
        return new PurchaseRecord(
                UUID.fromString(rs.getString("history_id")),
                UUID.fromString(rs.getString("listing_id")),
                UUID.fromString(rs.getString("seller_uuid")),
                rs.getString("seller_name"),
                UUID.fromString(rs.getString("buyer_uuid")),
                rs.getString("buyer_name"),
                rs.getString("item_display_name"),
                rs.getString("item_material"),
                rs.getString("item_encoded"),
                rs.getInt("amount"),
                rs.getDouble("price"),
                rs.getDouble("buyer_tax"),
                rs.getDouble("seller_tax"),
                rs.getString("currency_id"),
                rs.getString("status"),
                rs.getLong("timestamp")
        );
    }

    private TransactionLogEntry mapLogEntry(ResultSet rs) throws SQLException {
        String txRaw = rs.getString("tx_id");
        String listingRaw = rs.getString("listing_id");
        String actorRaw = rs.getString("actor_uuid");
        String targetRaw = rs.getString("target_uuid");
        return new TransactionLogEntry(
                UUID.fromString(rs.getString("log_id")),
                txRaw != null ? UUID.fromString(txRaw) : null,
                listingRaw != null ? UUID.fromString(listingRaw) : null,
                TransactionLogEntry.ActionType.valueOf(rs.getString("action_type")),
                actorRaw != null ? UUID.fromString(actorRaw) : null,
                rs.getString("actor_name"),
                targetRaw != null ? UUID.fromString(targetRaw) : null,
                rs.getString("target_name"),
                rs.getString("currency_id"),
                rs.getDouble("amount"),
                rs.getDouble("tax"),
                rs.getString("status"),
                rs.getString("details"),
                rs.getLong("created_at")
        );
    }
}
