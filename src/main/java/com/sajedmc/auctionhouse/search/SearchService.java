package com.sajedmc.auctionhouse.search;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.categories.CategoryManager;
import com.sajedmc.auctionhouse.sorting.SortMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Performs case-insensitive partial matching across display name, Material name, and seller name,
 * designed to execute off the main thread over cached snapshots.
 */
public final class SearchService {

    private final CategoryManager categoryManager;

    public SearchService(CategoryManager categoryManager) {
        this.categoryManager = categoryManager;
    }

    public List<AuctionListing> filterAndSort(
            List<AuctionListing> source,
            String categoryId,
            String query,
            SortMode sortMode
    ) {
        String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<AuctionListing> filtered = new ArrayList<>();

        for (AuctionListing listing : source) {
            if (!categoryManager.matchesFilter(listing.getCategoryId(), categoryId)) {
                continue;
            }
            if (!normalizedQuery.isEmpty() && !matchesQuery(listing, normalizedQuery)) {
                continue;
            }
            filtered.add(listing);
        }

        SortMode mode = sortMode != null ? sortMode : SortMode.NEWEST;
        filtered.sort(mode.getComparator());
        return filtered;
    }

    public boolean matchesQuery(AuctionListing listing, String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) {
            return true;
        }
        String displayName = listing.getItemDisplayName().toLowerCase(Locale.ROOT);
        String material = listing.getItemMaterial().toLowerCase(Locale.ROOT);
        String materialReadable = material.replace('_', ' ');
        String seller = listing.getSellerName().toLowerCase(Locale.ROOT);

        return displayName.contains(normalizedQuery)
                || material.contains(normalizedQuery)
                || materialReadable.contains(normalizedQuery)
                || seller.contains(normalizedQuery);
    }
}
