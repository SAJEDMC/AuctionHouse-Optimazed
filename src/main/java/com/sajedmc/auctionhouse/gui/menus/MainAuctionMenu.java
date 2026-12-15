package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.cache.AuctionCache;
import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.gui.PlayerMenuSession;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import com.sajedmc.auctionhouse.utils.TimeUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Main AuctionHouse marketplace GUI with async search/sort, pagination, and Shulker preview support.
 */
public final class MainAuctionMenu {

    private final GuiManager gui;

    public MainAuctionMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player) {
        PlayerMenuSession session = gui.getSession(player.getUniqueId());
        gui.getScheduler().runAsync(() -> {
            List<AuctionListing> active = gui.getCache().getActiveListingsSnapshot();
            List<AuctionListing> filtered = gui.getSearchService().filterAndSort(
                    active,
                    session.getSelectedCategory(),
                    session.getSearchQuery(),
                    session.getSortMode()
            );
            AuctionCache.CachedPlayerStats stats = gui.getCache().getPlayerStats(player.getUniqueId());

            gui.getScheduler().runForEntity(player, () -> {
                if (!player.isOnline()) return;
                render(player, session, filtered, stats);
            });
        });
    }

    private void render(
            Player player,
            PlayerMenuSession session,
            List<AuctionListing> listings,
            AuctionCache.CachedPlayerStats stats
    ) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("auction.yml");
        List<Integer> itemSlots = cfg.getIntegerList("item-slots");
        if (itemSlots.isEmpty()) {
            itemSlots = List.of(10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43);
        }

        int perPage = itemSlots.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) listings.size() / perPage));
        int page = Math.min(Math.max(1, session.getMainPage()), totalPages);
        session.setMainPage(page);

        Map<String, String> commonPlaceholders = Map.ofEntries(
                Map.entry("page", String.valueOf(page)),
                Map.entry("total_pages", String.valueOf(totalPages)),
                Map.entry("prev_page", String.valueOf(Math.max(1, page - 1))),
                Map.entry("next_page", String.valueOf(Math.min(totalPages, page + 1))),
                Map.entry("search_query", session.getSearchQuery().isEmpty() ? "None" : session.getSearchQuery()),
                Map.entry("category", session.getSelectedCategory()),
                Map.entry("sort_mode", session.getSortMode().getDisplayName()),
                Map.entry("active_count", String.valueOf(listings.size())),
                Map.entry("pending_returns", String.valueOf(stats.pendingReturns()))
        );

        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.MAIN_AUCTION);
        Inventory inv = GuiHelper.createInventory(holder, cfg, commonPlaceholders);

        int startIdx = (page - 1) * perPage;
        long now = System.currentTimeMillis();
        List<String> loreTemplate = cfg.getStringList("listing-lore");

        for (int i = 0; i < perPage; i++) {
            int dataIdx = startIdx + i;
            if (dataIdx >= listings.size()) break;
            AuctionListing listing = listings.get(dataIdx);
            int slot = itemSlots.get(i);

            ItemStack display = buildListingIcon(player, listing, loreTemplate, now);
            inv.setItem(slot, display);

            holder.bind(slot, event -> {
                if (event.getClick() == ClickType.RIGHT && ItemSerializer.isShulkerBox(display)) {
                    SoundUtil.play(player, gui.getConfig(), "confirm");
                    gui.openShulkerPreview(player, listing, () -> open(player));
                    return;
                }
                if (!player.hasPermission("auctionhouse.buy")) {
                    MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("general.no-permission"), Map.of());
                    SoundUtil.play(player, gui.getConfig(), "fail");
                    return;
                }
                if (gui.getConfig().getConfig().getBoolean("listing.require-buy-confirmation", true)) {
                    gui.openConfirmBuy(player, listing);
                } else {
                    executeImmediateBuy(player, listing);
                }
            });
        }

        // Bind toolbar buttons
        int prevSlot = GuiHelper.placeConfiguredButton(inv, cfg, "previous-page", commonPlaceholders);
        if (prevSlot >= 0) {
            holder.bind(prevSlot, e -> {
                if (page > 1) {
                    session.setMainPage(page - 1);
                    SoundUtil.play(player, gui.getConfig(), "confirm");
                    open(player);
                }
            });
        }

        int nextSlot = GuiHelper.placeConfiguredButton(inv, cfg, "next-page", commonPlaceholders);
        if (nextSlot >= 0) {
            holder.bind(nextSlot, e -> {
                if (page < totalPages) {
                    session.setMainPage(page + 1);
                    SoundUtil.play(player, gui.getConfig(), "confirm");
                    open(player);
                }
            });
        }

        int searchSlot = GuiHelper.placeConfiguredButton(inv, cfg, "search", commonPlaceholders);
        if (searchSlot >= 0) {
            holder.bind(searchSlot, e -> {
                if (e.getClick() == ClickType.RIGHT) {
                    session.setSearchQuery("");
                    SoundUtil.play(player, gui.getConfig(), "cancel");
                    open(player);
                } else {
                    SoundUtil.play(player, gui.getConfig(), "confirm");
                    gui.openSearch(player);
                }
            });
        }

        int catSlot = GuiHelper.placeConfiguredButton(inv, cfg, "categories", commonPlaceholders);
        if (catSlot >= 0) {
            holder.bind(catSlot, e -> {
                SoundUtil.play(player, gui.getConfig(), "confirm");
                gui.openCategories(player);
            });
        }

        int sortSlot = GuiHelper.placeConfiguredButton(inv, cfg, "sort", commonPlaceholders);
        if (sortSlot >= 0) {
            holder.bind(sortSlot, e -> {
                session.setSortMode(session.getSortMode().next());
                SoundUtil.play(player, gui.getConfig(), "confirm");
                open(player);
            });
        }

        int refreshSlot = GuiHelper.placeConfiguredButton(inv, cfg, "refresh", commonPlaceholders);
        if (refreshSlot >= 0) {
            holder.bind(refreshSlot, e -> {
                gui.getCache().refreshActiveListings();
                SoundUtil.play(player, gui.getConfig(), "confirm");
                open(player);
            });
        }

        int mySlot = GuiHelper.placeConfiguredButton(inv, cfg, "player-listings", commonPlaceholders);
        if (mySlot >= 0) {
            holder.bind(mySlot, e -> {
                SoundUtil.play(player, gui.getConfig(), "confirm");
                gui.openPlayerListings(player);
            });
        }

        int histSlot = GuiHelper.placeConfiguredButton(inv, cfg, "history", commonPlaceholders);
        if (histSlot >= 0) {
            holder.bind(histSlot, e -> {
                SoundUtil.play(player, gui.getConfig(), "confirm");
                gui.openHistory(player);
            });
        }

        int closeSlot = GuiHelper.placeConfiguredButton(inv, cfg, "close", commonPlaceholders);
        if (closeSlot >= 0) {
            holder.bind(closeSlot, e -> player.closeInventory());
        }

        int sellSlot = GuiHelper.placeConfiguredButton(inv, cfg, "sell-hand", commonPlaceholders);
        if (sellSlot >= 0) {
            holder.bind(sellSlot, e -> {
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) {
                    MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("sell.no-item"), Map.of());
                    SoundUtil.play(player, gui.getConfig(), "fail");
                    return;
                }
                String defCurrency = gui.getEconomyRegistry().getDefaultCurrency().map(CurrencyDefinition::getId).orElse("money");
                double minPrice = gui.getPriceLimits().getEffectiveMin(hand.getType(), gui.getEconomyRegistry().getDefaultCurrency().orElse(null));
                if (e.isShiftClick()) {
                    gui.openBulkSell(player, hand.clone(), minPrice, defCurrency);
                } else {
                    gui.openQuantitySelect(player, hand.clone(), minPrice, defCurrency);
                }
            });
        }

        player.openInventory(inv);
        SoundUtil.play(player, gui.getConfig(), "open-auction");
    }

    private ItemStack buildListingIcon(Player viewer, AuctionListing listing, List<String> loreTemplate, long now) {
        ItemStack item = listing.deserializeItem();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        CurrencyDefinition currency = gui.getEconomyRegistry().getCurrency(listing.getCurrencyId()).orElse(null);
        double buyerTax = gui.getTaxCalculator().calculateBuyerTax(viewer, listing.getPrice(), currency, listing.getCategoryId());
        double total = listing.getPrice() + buyerTax;

        String priceStr = gui.getEconomyRegistry().format(listing.getCurrencyId(), listing.getPrice());
        String taxStr = gui.getEconomyRegistry().format(listing.getCurrencyId(), buyerTax);
        String totalStr = gui.getEconomyRegistry().format(listing.getCurrencyId(), total);
        String currencyName = currency != null ? currency.getDisplayName() : listing.getCurrencyId();
        String shulkerHint = ItemSerializer.isShulkerBox(item) ? "<light_purple>Right-Click to preview Shulker contents</light_purple>" : "";

        Map<String, String> ph = Map.of(
                "seller", listing.getSellerName(),
                "amount", String.valueOf(listing.getAmount()),
                "price", priceStr,
                "currency", currencyName,
                "buyer_tax", taxStr,
                "total_price", totalStr,
                "time_left", TimeUtil.formatRemaining(listing.getExpiresAt(), now),
                "shulker_hint", shulkerHint
        );

        List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        for (String rawLine : loreTemplate) {
            String expanded = MessageUtil.applyPlaceholders(rawLine, ph);
            if (expanded.isEmpty() && rawLine.contains("{shulker_hint}")) {
                continue;
            }
            lore.add(MessageUtil.parse(expanded));
        }
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private void executeImmediateBuy(Player buyer, AuctionListing listing) {
        gui.getTransactionManager().purchaseListing(buyer, listing.getListingId(), listing.getCurrencyId(), null)
                .thenAccept(res -> gui.getScheduler().runForEntity(buyer, () -> {
                    if (res.success()) {
                        MessageUtil.sendPrefixed(buyer, gui.getConfig().getPrefix(), gui.getConfig().getMessage("buy.purchase-success"), Map.of(
                                "amount", String.valueOf(listing.getAmount()),
                                "item", listing.getItemDisplayName(),
                                "total", res.currency().formatAmount(res.totalCharged()),
                                "tax", res.currency().formatAmount(res.buyerTax())
                        ));
                        SoundUtil.play(buyer, gui.getConfig(), "buy-item");
                        open(buyer);
                    } else {
                        MessageUtil.sendPrefixed(buyer, gui.getConfig().getPrefix(), gui.getConfig().getMessage(res.messageKey()), res.placeholders());
                        SoundUtil.play(buyer, gui.getConfig(), "fail");
                    }
                }));
    }
}
