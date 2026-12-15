package com.sajedmc.auctionhouse;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.auction.PriceLimitService;
import com.sajedmc.auctionhouse.categories.CategoryManager;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import com.sajedmc.auctionhouse.search.SearchService;
import com.sajedmc.auctionhouse.sorting.SortMode;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ListingLifecycleAndPriceLimitTest {

    private ServerMock server;
    private AuctionHouseOptimazed plugin;

    @BeforeEach
    void setUp() {
        // Defensive cleanup: a MockBukkit API assumption can abort plugin loading;
        // never let a stale singleton poison the following test.
        if (MockBukkit.isMocked()) {
            MockBukkit.unmock();
        }
        server = MockBukkit.mock();
        plugin = MockBukkit.load(AuctionHouseOptimazed.class);
    }

    @AfterEach
    void tearDown() {
        try {
            if (MockBukkit.isMocked()) {
                MockBukkit.unmock();
            }
        } finally {
            server = null;
            plugin = null;
        }
    }

    @Test
    void listingStatusStateMachinePreventsIllegalTransitions() {
        assertTrue(ListingStatus.PREPARING.canTransitionTo(ListingStatus.ACTIVE));
        assertTrue(ListingStatus.ACTIVE.canTransitionTo(ListingStatus.RESERVED));
        assertTrue(ListingStatus.RESERVED.canTransitionTo(ListingStatus.SOLD));
        assertFalse(ListingStatus.ACTIVE.canTransitionTo(ListingStatus.SOLD));
        assertFalse(ListingStatus.SOLD.canTransitionTo(ListingStatus.ACTIVE));
        assertFalse(ListingStatus.RETURNED.canTransitionTo(ListingStatus.ACTIVE));
        assertThrows(IllegalStateException.class, () -> ListingStatus.SOLD.requireTransition(ListingStatus.CANCELLED));
    }

    @Test
    void priceLimitsRejectInvalidNegativeZeroAndOutOfBoundsValues() {
        PriceLimitService limits = plugin.getPriceLimits();
        CurrencyDefinition money = plugin.getEconomyRegistry().getDefaultCurrency().orElseThrow();

        assertFalse(limits.validatePrice(Material.DIAMOND, money, 0.0, 1).valid());
        assertFalse(limits.validatePrice(Material.DIAMOND, money, -50.0, 1).valid());
        assertFalse(limits.validatePrice(Material.DIAMOND, money, Double.NaN, 1).valid());
        assertFalse(limits.validatePrice(Material.DIAMOND, money, Double.POSITIVE_INFINITY, 1).valid());
        // DIAMOND min is 10.0 in config.yml
        assertFalse(limits.validatePrice(Material.DIAMOND, money, 5.0, 1).valid());
        assertTrue(limits.validatePrice(Material.DIAMOND, money, 100.0, 4).valid());
        assertEquals(250.0, limits.computeBulkTotalPrice(25.0, 10), 0.001);
    }

    @Test
    void searchAndSortingFilterAndOrderCorrectly() {
        CategoryManager catMgr = plugin.getCategoryManager();
        SearchService search = plugin.getSearchService();

        long now = System.currentTimeMillis();
        AuctionListing a = dummyListing("Diamond Sword", Material.DIAMOND_SWORD, "weapons", 500.0, now - 2000);
        AuctionListing b = dummyListing("Apple", Material.APPLE, "food", 25.0, now - 1000);
        AuctionListing c = dummyListing("Diamond Pickaxe", Material.DIAMOND_PICKAXE, "tools", 250.0, now);

        List<AuctionListing> diamondFiltered = search.filterAndSort(List.of(a, b, c), "all", "diamond", SortMode.LOWEST_PRICE);
        assertEquals(2, diamondFiltered.size());
        assertEquals("Diamond Pickaxe", diamondFiltered.get(0).getItemDisplayName());
        assertEquals("Diamond Sword", diamondFiltered.get(1).getItemDisplayName());

        List<AuctionListing> toolsOnly = search.filterAndSort(List.of(a, b, c), "tools", "", SortMode.NEWEST);
        assertEquals(1, toolsOnly.size());
        assertEquals("Diamond Pickaxe", toolsOnly.get(0).getItemDisplayName());
        assertEquals("weapons", catMgr.classify(new ItemStack(Material.DIAMOND_SWORD)));
    }

    @Test
    void debugLoggerRedactsPasswordsAndWebhookUrls() {
        String raw = "password=SuperSecret123 webhook_url=https://discord.com/api/webhooks/123456/abcdefg";
        String redacted = DebugLogger.redact(raw);
        assertFalse(redacted.contains("SuperSecret123"));
        assertFalse(redacted.contains("abcdefg"));
        assertTrue(redacted.contains("[REDACTED]"));
    }

    private AuctionListing dummyListing(String name, Material mat, String category, double price, long createdAt) {
        return new AuctionListing(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Seller",
                null,
                null,
                "money",
                price,
                1,
                "RAW:AA==",
                "hash",
                mat.name(),
                name,
                category,
                ListingStatus.ACTIVE,
                createdAt,
                createdAt + 60000L,
                createdAt,
                1L
        );
    }
}
