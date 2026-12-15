package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.gui.PlayerMenuSession;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import com.sajedmc.auctionhouse.utils.TimeUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Displays the player's own Active, Sold, Expired, and Cancelled listings with click-to-cancel on active items.
 */
public final class PlayerListingsMenu {

    private final GuiManager gui;

    public PlayerListingsMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player) {
        PlayerMenuSession session = gui.getSession(player.getUniqueId());
        gui.getScheduler().runAsync(() -> {
            List<AuctionListing> listings = gui.getRepository().findListingsBySeller(
                    player.getUniqueId(),
                    session.getPlayerListingsFilter(),
                    200
            );
            int pendingReturns = gui.getRepository().countUnclaimedRecoveryItems(player.getUniqueId());
            gui.getScheduler().runForEntity(player, () -> {
                if (player.isOnline()) {
                    render(player, session, listings, pendingReturns);
                }
            });
        });
    }

    private void render(Player player, PlayerMenuSession session, List<AuctionListing> listings, int pendingReturns) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("player-listings.yml");
        List<Integer> itemSlots = cfg.getIntegerList("item-slots");
        if (itemSlots.isEmpty()) {
            itemSlots = List.of(10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43);
        }

        int perPage = itemSlots.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) listings.size() / perPage));
        int page = Math.min(Math.max(1, session.getPlayerListingsPage()), totalPages);
        session.setPlayerListingsPage(page);

        Map<String, String> ph = Map.of(
                "filter", session.getPlayerListingsFilter().name(),
                "pending_returns", String.valueOf(pendingReturns)
        );

        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.PLAYER_LISTINGS);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        long now = System.currentTimeMillis();
        int start = (page - 1) * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= listings.size()) break;
            AuctionListing listing = listings.get(idx);
            int slot = itemSlots.get(i);

            ItemStack icon = listing.deserializeItem();
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
                lore.add(Component.empty());
                lore.add(MessageUtil.parse("<gray>Status: <white>" + listing.getStatus().name() + "</white>"));
                lore.add(MessageUtil.parse("<gray>Price: <gold>" + gui.getEconomyRegistry().format(listing.getCurrencyId(), listing.getPrice()) + "</gold>"));
                if (listing.getStatus() == ListingStatus.ACTIVE) {
                    lore.add(MessageUtil.parse("<gray>Time Left: <aqua>" + TimeUtil.formatRemaining(listing.getExpiresAt(), now) + "</aqua>"));
                    lore.add(MessageUtil.parse("<red>Click to cancel listing</red>"));
                }
                meta.lore(lore);
                icon.setItemMeta(meta);
            }
            inv.setItem(slot, icon);

            if (listing.getStatus() == ListingStatus.ACTIVE) {
                holder.bind(slot, e -> {
                    if (!player.hasPermission("auctionhouse.cancel")) {
                        MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("general.no-permission"), Map.of());
                        return;
                    }
                    gui.getTransactionManager().cancelListing(player.getUniqueId(), player.getName(), listing.getListingId(), false)
                            .thenAccept(res -> gui.getScheduler().runForEntity(player, () -> {
                                if (res.success()) {
                                    MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage(res.messageKey()), Map.of(
                                            "amount", String.valueOf(listing.getAmount()),
                                            "item", listing.getItemDisplayName()
                                    ));
                                    SoundUtil.play(player, gui.getConfig(), "cancel");
                                    open(player);
                                } else {
                                    MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage(res.messageKey()), Map.of());
                                    SoundUtil.play(player, gui.getConfig(), "fail");
                                }
                            }));
                });
            }
        }

        bindFilter(holder, inv, cfg, "filter-active", ListingStatus.ACTIVE, player, session);
        bindFilter(holder, inv, cfg, "filter-sold", ListingStatus.SOLD, player, session);
        bindFilter(holder, inv, cfg, "filter-expired", ListingStatus.EXPIRED, player, session);
        bindFilter(holder, inv, cfg, "filter-cancelled", ListingStatus.CANCELLED, player, session);

        int recSlot = GuiHelper.placeConfiguredButton(inv, cfg, "recovery-box", ph);
        if (recSlot >= 0) {
            holder.bind(recSlot, e -> gui.openRecoveryBox(player));
        }

        int prevSlot = GuiHelper.placeConfiguredButton(inv, cfg, "previous-page", ph);
        if (prevSlot >= 0) {
            holder.bind(prevSlot, e -> {
                if (page > 1) {
                    session.setPlayerListingsPage(page - 1);
                    open(player);
                }
            });
        }
        int nextSlot = GuiHelper.placeConfiguredButton(inv, cfg, "next-page", ph);
        if (nextSlot >= 0) {
            holder.bind(nextSlot, e -> {
                if (page < totalPages) {
                    session.setPlayerListingsPage(page + 1);
                    open(player);
                }
            });
        }
        int backSlot = GuiHelper.placeConfiguredButton(inv, cfg, "back", ph);
        if (backSlot >= 0) {
            holder.bind(backSlot, e -> gui.openMainMenu(player));
        }

        player.openInventory(inv);
    }

    private void bindFilter(
            AuctionMenuHolder holder,
            Inventory inv,
            FileConfiguration cfg,
            String key,
            ListingStatus status,
            Player player,
            PlayerMenuSession session
    ) {
        int slot = GuiHelper.placeConfiguredButton(inv, cfg, key, Map.of());
        if (slot >= 0) {
            holder.bind(slot, e -> {
                session.setPlayerListingsFilter(status);
                SoundUtil.play(player, gui.getConfig(), "confirm");
                open(player);
            });
        }
    }
}
