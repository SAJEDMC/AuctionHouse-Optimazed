package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.Map;
import java.util.UUID;

/**
 * Purchase confirmation GUI showing item, quantity, price, buyer tax, total cost, and optional Shulker preview.
 */
public final class ConfirmBuyMenu {

    private final GuiManager gui;

    public ConfirmBuyMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player, AuctionListing listing) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("confirm-buy.yml");
        CurrencyDefinition currency = gui.getEconomyRegistry().getCurrency(listing.getCurrencyId()).orElse(null);
        double buyerTax = gui.getTaxCalculator().calculateBuyerTax(player, listing.getPrice(), currency, listing.getCategoryId());
        double total = listing.getPrice() + buyerTax;

        Map<String, String> ph = Map.of(
                "amount", String.valueOf(listing.getAmount()),
                "item", listing.getItemDisplayName(),
                "price", gui.getEconomyRegistry().format(listing.getCurrencyId(), listing.getPrice()),
                "buyer_tax", gui.getEconomyRegistry().format(listing.getCurrencyId(), buyerTax),
                "total", gui.getEconomyRegistry().format(listing.getCurrencyId(), total)
        );

        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.CONFIRM_BUY);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        int itemSlot = cfg.getInt("item-slot", 13);
        var itemStack = listing.deserializeItem();
        if (itemSlot >= 0 && itemSlot < inv.getSize()) {
            inv.setItem(itemSlot, itemStack);
        }

        if (ItemSerializer.isShulkerBox(itemStack)) {
            int shulkerSlot = GuiHelper.placeConfiguredButton(inv, cfg, "shulker-preview", ph);
            if (shulkerSlot >= 0) {
                holder.bind(shulkerSlot, e -> {
                    SoundUtil.play(player, gui.getConfig(), "confirm");
                    gui.openShulkerPreview(player, listing, () -> open(player, listing));
                });
            }
        }

        String idempotencyKey = player.getUniqueId() + ":" + listing.getListingId() + ":" + UUID.randomUUID();
        int confirmSlot = GuiHelper.placeConfiguredButton(inv, cfg, "confirm", ph);
        if (confirmSlot >= 0) {
            holder.bind(confirmSlot, e -> {
                player.closeInventory();
                gui.getTransactionManager().purchaseListing(player, listing.getListingId(), listing.getCurrencyId(), idempotencyKey)
                        .thenAccept(res -> gui.getScheduler().runForEntity(player, () -> {
                            if (res.success()) {
                                MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("buy.purchase-success"), Map.of(
                                        "amount", String.valueOf(listing.getAmount()),
                                        "item", listing.getItemDisplayName(),
                                        "total", res.currency().formatAmount(res.totalCharged()),
                                        "tax", res.currency().formatAmount(res.buyerTax())
                                ));
                                SoundUtil.play(player, gui.getConfig(), "buy-item");
                            } else {
                                MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage(res.messageKey()), res.placeholders());
                                SoundUtil.play(player, gui.getConfig(), "fail");
                            }
                        }));
            });
        }

        int cancelSlot = GuiHelper.placeConfiguredButton(inv, cfg, "cancel", ph);
        if (cancelSlot >= 0) {
            holder.bind(cancelSlot, e -> {
                SoundUtil.play(player, gui.getConfig(), "cancel");
                gui.openMainMenu(player);
            });
        }

        player.openInventory(inv);
    }
}
