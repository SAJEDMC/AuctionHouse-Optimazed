package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * Interactive GUI for selecting item quantity (partial stack, full stack, or multi-stack) and currency before listing.
 */
public final class QuantitySelectMenu {

    private final GuiManager gui;

    public QuantitySelectMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player, ItemStack handTemplate, double unitPrice, String initialCurrencyId) {
        int available = countAvailable(player, handTemplate);
        if (available <= 0) {
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("sell.no-item"), Map.of());
            return;
        }
        int initialAmount = Math.min(available, handTemplate.getAmount());
        render(player, handTemplate, initialAmount, available, unitPrice, initialCurrencyId);
    }

    private void render(Player player, ItemStack template, int selectedAmount, int available, double unitPrice, String currencyId) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("quantity-select.yml");
        int maxAllowed = Math.min(available, gui.getPlayerLimits().resolve(player).maxQuantity());
        int clamped = Math.max(1, Math.min(selectedAmount, maxAllowed));
        double totalPrice = Math.round((unitPrice * clamped) * 100.0) / 100.0;

        CurrencyDefinition currency = gui.getEconomyRegistry().getCurrency(currencyId).orElse(null);
        String currDisplay = currency != null ? currency.getDisplayName() : currencyId;

        Map<String, String> ph = Map.of(
                "amount", String.valueOf(clamped),
                "currency", currDisplay,
                "price", gui.getEconomyRegistry().format(currencyId, totalPrice)
        );

        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.QUANTITY_SELECT);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        ItemStack preview = template.clone();
        preview.setAmount(Math.min(clamped, preview.getMaxStackSize()));
        int itemSlot = cfg.getInt("item-slot", 13);
        if (itemSlot >= 0 && itemSlot < inv.getSize()) {
            inv.setItem(itemSlot, preview);
        }

        bindDelta(holder, inv, cfg, "minus-16", -16, player, template, clamped, available, unitPrice, currencyId);
        bindDelta(holder, inv, cfg, "minus-1", -1, player, template, clamped, available, unitPrice, currencyId);
        bindDelta(holder, inv, cfg, "plus-1", 1, player, template, clamped, available, unitPrice, currencyId);
        bindDelta(holder, inv, cfg, "plus-16", 16, player, template, clamped, available, unitPrice, currencyId);

        int currSlot = GuiHelper.placeConfiguredButton(inv, cfg, "cycle-currency", ph);
        if (currSlot >= 0) {
            holder.bind(currSlot, e -> {
                List<CurrencyDefinition> avail = gui.getEconomyRegistry().getAvailableCurrencies();
                if (avail.size() > 1 && gui.getConfig().getEconomyConfig().getBoolean("allow-currency-selection", true)) {
                    int idx = 0;
                    for (int i = 0; i < avail.size(); i++) {
                        if (avail.get(i).getId().equalsIgnoreCase(currencyId)) {
                            idx = (i + 1) % avail.size();
                            break;
                        }
                    }
                    String nextCurr = avail.get(idx).getId();
                    SoundUtil.play(player, gui.getConfig(), "confirm");
                    render(player, template, clamped, available, unitPrice, nextCurr);
                }
            });
        }

        int proceedSlot = GuiHelper.placeConfiguredButton(inv, cfg, "proceed", ph);
        if (proceedSlot >= 0) {
            holder.bind(proceedSlot, e -> {
                SoundUtil.play(player, gui.getConfig(), "confirm");
                gui.openConfirmSell(player, template, clamped, totalPrice, currencyId);
            });
        }

        int cancelSlot = GuiHelper.placeConfiguredButton(inv, cfg, "cancel", ph);
        if (cancelSlot >= 0) {
            holder.bind(cancelSlot, e -> {
                SoundUtil.play(player, gui.getConfig(), "cancel");
                player.closeInventory();
            });
        }

        player.openInventory(inv);
    }

    private void bindDelta(
            AuctionMenuHolder holder,
            Inventory inv,
            FileConfiguration cfg,
            String key,
            int delta,
            Player player,
            ItemStack template,
            int current,
            int available,
            double unitPrice,
            String currencyId
    ) {
        int slot = GuiHelper.placeConfiguredButton(inv, cfg, key, Map.of());
        if (slot >= 0) {
            holder.bind(slot, e -> {
                SoundUtil.play(player, gui.getConfig(), "confirm");
                render(player, template, current + delta, available, unitPrice, currencyId);
            });
        }
    }

    private int countAvailable(Player player, ItemStack template) {
        int sum = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.isSimilar(template)) {
                sum += stack.getAmount();
            }
        }
        return sum;
    }
}
