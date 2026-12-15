package com.sajedmc.auctionhouse.expiration;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.cache.AuctionCache;
import com.sajedmc.auctionhouse.cache.RedisSyncManager;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;
import com.sajedmc.auctionhouse.folia.SchedulerAdapter;
import com.sajedmc.auctionhouse.notifications.NotificationService;
import com.sajedmc.auctionhouse.recovery.RecoveryService;
import com.sajedmc.auctionhouse.transaction.TransactionLogEntry;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Periodically scans for expired active listings, transitions them safely via CAS,
 * and returns items directly (if online + enabled) or queues them in persistent recovery storage.
 */
public final class ExpirationService {

    private final ConfigManager config;
    private final AuctionRepository repository;
    private final AuctionCache cache;
    private final RedisSyncManager redis;
    private final RecoveryService recoveryService;
    private final NotificationService notifications;
    private final SchedulerAdapter scheduler;
    private final DebugLogger logger;
    private ScheduledTask scheduledTask;

    public ExpirationService(
            ConfigManager config,
            AuctionRepository repository,
            AuctionCache cache,
            RedisSyncManager redis,
            RecoveryService recoveryService,
            NotificationService notifications,
            SchedulerAdapter scheduler,
            DebugLogger logger
    ) {
        this.config = config;
        this.repository = repository;
        this.cache = cache;
        this.redis = redis;
        this.recoveryService = recoveryService;
        this.notifications = notifications;
        this.scheduler = scheduler;
        this.logger = logger;
    }

    public void start() {
        stop();
        long intervalSec = Math.max(5L, config.getConfig().getLong("expiration.check-interval-seconds", 30L));
        long intervalMs = intervalSec * 1000L;
        this.scheduledTask = scheduler.runAsyncAtFixedRate(this::processExpiredListings, intervalMs, intervalMs);
    }

    public void stop() {
        if (scheduledTask != null) {
            scheduledTask.cancel();
            scheduledTask = null;
        }
    }

    public int processExpiredListings() {
        long now = System.currentTimeMillis();
        List<AuctionListing> expired = repository.findExpiredActiveListings(now, 100);
        int processed = 0;

        for (AuctionListing listing : expired) {
            String lockToken = redis.acquireLock(listing.getListingId());
            if (lockToken == null) continue;
            try {
                boolean transitioned = repository.compareAndSetListingStatus(
                        listing.getListingId(),
                        ListingStatus.ACTIVE,
                        listing.getVersion(),
                        ListingStatus.EXPIRED,
                        null,
                        null,
                        now
                );
                if (!transitioned) {
                    continue;
                }
                processed++;
                cache.invalidateListing(listing.getListingId());
                cache.invalidatePlayer(listing.getSellerUuid());
                redis.publishEvent(RedisSyncManager.EventType.LISTING_EXPIRED, listing.getListingId());

                repository.insertTransactionLog(new TransactionLogEntry(
                        UUID.randomUUID(), null, listing.getListingId(),
                        TransactionLogEntry.ActionType.LISTING_EXPIRE,
                        listing.getSellerUuid(), listing.getSellerName(), null, null,
                        listing.getCurrencyId(), listing.getPrice(), 0.0,
                        "EXPIRED", "Listing expired naturally", now
                ));

                boolean autoReturnOnline = config.getConfig().getBoolean("expiration.auto-return-online", true);
                Player onlineSeller = autoReturnOnline ? Bukkit.getPlayer(listing.getSellerUuid()) : null;

                if (onlineSeller != null && onlineSeller.isOnline()) {
                    scheduler.runForEntity(onlineSeller, () -> {
                        boolean direct = recoveryService.deliverDirectOrQueue(
                                onlineSeller,
                                listing.deserializeItem(),
                                listing.getListingId(),
                                "EXPIRED"
                        );
                        scheduler.runAsync(() -> repository.compareAndSetListingStatus(
                                listing.getListingId(),
                                ListingStatus.EXPIRED,
                                listing.getVersion() + 1,
                                direct ? ListingStatus.RETURNED : ListingStatus.RETURN_PENDING,
                                null,
                                null,
                                System.currentTimeMillis()
                        ));
                        notifications.notifyPlayer(
                                listing.getSellerUuid(),
                                "<yellow>Your auction for <white>" + listing.getAmount() + "x " + listing.getItemDisplayName() + "</white> expired and was " + (direct ? "returned to your inventory" : "placed in /ah recover") + ".</yellow>",
                                Map.of(),
                                "expire"
                        );
                    });
                } else {
                    recoveryService.enqueueForOwner(listing, listing.getSellerUuid(), listing.getSellerName(), "EXPIRED");
                    repository.compareAndSetListingStatus(
                            listing.getListingId(),
                            ListingStatus.EXPIRED,
                            listing.getVersion() + 1,
                            ListingStatus.RETURN_PENDING,
                            null,
                            null,
                            now
                    );
                    recoveryService.notifyReturnAvailable(listing.getSellerUuid(), listing.getItemDisplayName(), listing.getAmount(), "Expired");
                }

                notifications.getDiscord().sendEvent(
                        "listing-expired",
                        "Listing **" + listing.getAmount() + "x " + listing.getItemDisplayName() + "** by **" + listing.getSellerName() + "** expired.",
                        Map.of("Listing ID", listing.getListingId().toString())
                );
            } finally {
                redis.releaseLock(listing.getListingId(), lockToken);
            }
        }
        if (processed > 0) {
            logger.debug(DebugLogger.Scope.LIFECYCLE, "Processed " + processed + " expired listing(s)");
        }
        return processed;
    }
}
