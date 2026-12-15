package com.sajedmc.auctionhouse.cache;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe TTL cache for active listings, per-player counters, and return counts.
 */
public final class AuctionCache {

    private final ConfigManager config;
    private final AuctionRepository repository;

    private final Map<UUID, AuctionListing> activeListings = new ConcurrentHashMap<>();
    private final AtomicLong listingsLastLoadedAt = new AtomicLong(0L);

    private final Map<UUID, CachedPlayerStats> playerStatsCache = new ConcurrentHashMap<>();

    public AuctionCache(ConfigManager config, AuctionRepository repository) {
        this.config = config;
        this.repository = repository;
    }

    public List<AuctionListing> getActiveListingsSnapshot() {
        long ttlMs = config.getConfig().getLong("cache.listings-ttl-seconds", 30L) * 1000L;
        long now = System.currentTimeMillis();
        if (now - listingsLastLoadedAt.get() > ttlMs) {
            refreshActiveListings();
        }
        List<AuctionListing> out = new ArrayList<>();
        for (AuctionListing listing : activeListings.values()) {
            if (listing.getStatus() == ListingStatus.ACTIVE && !listing.isExpired(now)) {
                out.add(listing);
            }
        }
        return out;
    }

    public synchronized void refreshActiveListings() {
        int maxCached = config.getConfig().getInt("cache.max-cached-listings", 5000);
        List<AuctionListing> loaded = repository.findListingsByStatus(ListingStatus.ACTIVE, maxCached);
        activeListings.clear();
        for (AuctionListing listing : loaded) {
            activeListings.put(listing.getListingId(), listing);
        }
        listingsLastLoadedAt.set(System.currentTimeMillis());
    }

    public void putListing(AuctionListing listing) {
        if (listing == null) return;
        if (listing.getStatus() == ListingStatus.ACTIVE) {
            activeListings.put(listing.getListingId(), listing);
        } else {
            activeListings.remove(listing.getListingId());
        }
        invalidatePlayer(listing.getSellerUuid());
        if (listing.getBuyerUuid() != null) {
            invalidatePlayer(listing.getBuyerUuid());
        }
    }

    public void invalidateListing(UUID listingId) {
        if (listingId != null) {
            AuctionListing removed = activeListings.remove(listingId);
            if (removed != null) {
                invalidatePlayer(removed.getSellerUuid());
            }
        }
    }

    public Optional<AuctionListing> getCachedListing(UUID listingId) {
        return Optional.ofNullable(activeListings.get(listingId));
    }

    public int getCachedActiveCount() {
        return getActiveListingsSnapshot().size();
    }

    public CachedPlayerStats getPlayerStats(UUID playerUuid) {
        long ttlMs = config.getConfig().getLong("cache.player-data-ttl-seconds", 60L) * 1000L;
        long now = System.currentTimeMillis();
        CachedPlayerStats cached = playerStatsCache.get(playerUuid);
        if (cached != null && (now - cached.loadedAt()) <= ttlMs) {
            return cached;
        }
        CachedPlayerStats fresh = new CachedPlayerStats(
                repository.countActiveListingsBySeller(playerUuid),
                repository.countSalesBySeller(playerUuid),
                repository.countPurchasesByBuyer(playerUuid),
                repository.countUnclaimedRecoveryItems(playerUuid),
                now
        );
        playerStatsCache.put(playerUuid, fresh);
        return fresh;
    }

    public void invalidatePlayer(UUID playerUuid) {
        if (playerUuid != null) {
            playerStatsCache.remove(playerUuid);
        }
    }

    public void invalidateAll() {
        activeListings.clear();
        listingsLastLoadedAt.set(0L);
        playerStatsCache.clear();
    }

    public record CachedPlayerStats(
            int activeListings,
            int totalSales,
            int totalPurchases,
            int pendingReturns,
            long loadedAt
    ) {
    }
}
