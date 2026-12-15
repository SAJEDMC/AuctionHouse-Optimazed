package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import com.sajedmc.auctionhouse.utils.TimeUtil;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/**
 * Sell confirmation GUI displaying item, quantity, price, duration, seller tax, and net payout.
 */
public final class ConfirmSellMenu {

    private final GuiManager gui;

    public ConfirmSellMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player, ItemStack itemTemplate, int amount, double price, String currencyId) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("confirm-sell.yml");
        CurrencyDefinition currency = gui.getEconomyRegistry().getCurrency(currencyId).orElse(null);
        String categoryId = gui.getCategoryManager().classify(itemTemplate);
        long durationSec = gui.getPlayerLimits().resolveDurationForCategory(player, categoryId);
        double sellerTax = gui.getTaxCalculator().calculateSellerTax(player, price, currency, categoryId);
        double netPayout = Math.max(0.0, price - sellerTax);

        Map<String, String> ph = Map.of(
                "amount", String.valueOf(amount),
                "item", ItemSerializer.extractDisplayName(itemTemplate),
                "price", gui.getEconomyRegistry().format(currencyId, price),
                "currency", currency != null ? currency.getDisplayName() : currencyId,
                "duration", TimeUtil.formatDurationSeconds(durationSec),
                "seller_tax", gui.getEconomyRegistry().format(currencyId, sellerTax),
                "net_payout", gui.getEconomyRegistry().format(currencyId, netPayout)
        );

        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.CONFIRM_SELL);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        ItemStack preview = itemTemplate.clone();
        preview.setAmount(Math.min(amount, preview.getMaxStackSize()));
        int itemSlot = cfg.getInt("item-slot", 13);
        if (itemSlot >= 0 && itemSlot < inv.getSize()) {
            inv.setItem(itemSlot, preview);
        }

        int confirmSlot = GuiHelper.placeConfiguredButton(inv, cfg, "confirm", ph);
        if (confirmSlot >= 0) {
            holder.bind(confirmSlot, e -> {
                player.closeInventory();
                gui.getTransactionManager().createListing(player, itemTemplate, amount, price, currencyId)
                        .thenAccept(res -> gui.getScheduler().runForEntity(player, () -> {
                            if (res.success()) {
                                MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("sell.listed-success"), Map.of(
                                        "amount", String.valueOf(amount),
                                        "item", res.listing().getItemDisplayName(),
                                        "price", gui.getEconomyRegistry().format(currencyId, price),
                                        "tax", gui.getEconomyRegistry().format(currencyId, res.sellerTax()),
                                        "net", gui.getEconomyRegistry().format(currencyId, res.netPayout())
                                ));
                                SoundUtil.play(player, gui.getConfig(), "sell-item");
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
                player.closeInventory();
                MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("sell.cancelled-prepare"), Map.of());
                SoundUtil.play(player, gui.getConfig(), "cancel");
            });
        }

        player.openInventory(inv);
    }
}
