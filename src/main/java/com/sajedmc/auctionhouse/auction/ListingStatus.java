package com.sajedmc.auctionhouse.auction;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Strict finite state machine for an auction listing lifecycle.
 */
public enum ListingStatus {
    PREPARING,
    ACTIVE,
    RESERVED,
    SOLD,
    CANCELLED,
    EXPIRED,
    RETURN_PENDING,
    RETURNED,
    FAILED;

    private static final Map<ListingStatus, Set<ListingStatus>> ALLOWED_TRANSITIONS = new EnumMap<>(ListingStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(PREPARING, EnumSet.of(ACTIVE, CANCELLED, FAILED));
        ALLOWED_TRANSITIONS.put(ACTIVE, EnumSet.of(RESERVED, CANCELLED, EXPIRED, FAILED));
        ALLOWED_TRANSITIONS.put(RESERVED, EnumSet.of(SOLD, ACTIVE, RETURN_PENDING, FAILED));
        ALLOWED_TRANSITIONS.put(SOLD, EnumSet.noneOf(ListingStatus.class));
        ALLOWED_TRANSITIONS.put(CANCELLED, EnumSet.of(RETURN_PENDING, RETURNED));
        ALLOWED_TRANSITIONS.put(EXPIRED, EnumSet.of(RETURN_PENDING, RETURNED));
        ALLOWED_TRANSITIONS.put(RETURN_PENDING, EnumSet.of(RETURNED, FAILED));
        ALLOWED_TRANSITIONS.put(RETURNED, EnumSet.noneOf(ListingStatus.class));
        ALLOWED_TRANSITIONS.put(FAILED, EnumSet.of(RETURN_PENDING, RETURNED));
    }

    public boolean canTransitionTo(ListingStatus target) {
        if (target == null) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(this, EnumSet.noneOf(ListingStatus.class)).contains(target);
    }

    public void requireTransition(ListingStatus target) {
        if (!canTransitionTo(target)) {
            throw new IllegalStateException("Illegal listing state transition: " + this + " -> " + target);
        }
    }

    public boolean isTerminal() {
        return this == SOLD || this == RETURNED;
    }
}
