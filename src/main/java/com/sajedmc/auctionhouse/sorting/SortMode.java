package com.sajedmc.auctionhouse.sorting;

import com.sajedmc.auctionhouse.auction.AuctionListing;

import java.util.Comparator;

/**
 * Available AuctionHouse listing sort modes.
 */
public enum SortMode {
    NEWEST("Newest First", Comparator.comparingLong(AuctionListing::getCreatedAt).reversed()),
    OLDEST("Oldest First", Comparator.comparingLong(AuctionListing::getCreatedAt)),
    LOWEST_PRICE("Lowest Price", Comparator.comparingDouble(AuctionListing::getPrice)),
    HIGHEST_PRICE("Highest Price", Comparator.comparingDouble(AuctionListing::getPrice).reversed()),
    NAME_ASC("Item Name A-Z", Comparator.comparing(l -> l.getItemDisplayName().toLowerCase())),
    NAME_DESC("Item Name Z-A", Comparator.comparing((AuctionListing l) -> l.getItemDisplayName().toLowerCase()).reversed());

    private final String displayName;
    private final Comparator<AuctionListing> comparator;

    SortMode(String displayName, Comparator<AuctionListing> comparator) {
        this.displayName = displayName;
        this.comparator = comparator;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Comparator<AuctionListing> getComparator() {
        return comparator;
    }

    public SortMode next() {
        SortMode[] vals = values();
        return vals[(ordinal() + 1) % vals.length];
    }
}
