package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/**
 * Bulk Selling GUI showing all matching items in player's inventory with click-to-exclude toggles.
 */
public final class BulkSellMenu {

    private final GuiManager gui;

    public BulkSellMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player, ItemStack template, double unitPrice, String currencyId) {
        if (!gui.getConfig().getConfig().getBoolean("listing.allow-bulk-sell", true)) {
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("general.feature-disabled"), Map.of());
            return;
        }
        List<BulkEntry> entries = collectMatchingStacks(player, template);
        if (entries.isEmpty()) {
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("sell.bulk-no-matches"), Map.of());
            SoundUtil.play(player, gui.getConfig(), "fail");
            return;
        }
        render(player, entries, new HashSet<>(), unitPrice, currencyId);
    }

    private void render(Player player, List<BulkEntry> entries, Set<Integer> excludedIndices, double unitPrice, String currencyId) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("bulk-sell.yml");
        List<Integer> rawSlots = cfg.getIntegerList("item-slots");
        List<Integer> itemSlots = rawSlots.isEmpty()
                ? List.of(10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34)
                : rawSlots;

        int includedStacks = 0;
        int includedItems = 0;
        for (int i = 0; i < Math.min(entries.size(), itemSlots.size()); i++) {
            if (!excludedIndices.contains(i)) {
                includedStacks++;
                includedItems += entries.get(i).item().getAmount();
            }
        }
        double totalPrice = gui.getPriceLimits().computeBulkTotalPrice(unitPrice, includedItems);
        if (totalPrice < 0) totalPrice = 0.0;

        Map<String, String> ph = Map.of(
                "item_count", String.valueOf(includedItems),
                "stack_count", String.valueOf(includedStacks),
                "total_price", gui.getEconomyRegistry().format(currencyId, totalPrice)
        );

        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.BULK_SELL);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        for (int i = 0; i < Math.min(entries.size(), itemSlots.size()); i++) {
            int idx = i;
            BulkEntry entry = entries.get(i);
            boolean excluded = excludedIndices.contains(i);
            ItemStack icon = entry.item().clone();
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
                lore.add(Component.empty());
                lore.add(MessageUtil.parse(excluded
                        ? "<red>✘ EXCLUDED (Click to include)</red>"
                        : "<green>✔ INCLUDED (" + gui.getEconomyRegistry().format(currencyId, unitPrice * entry.item().getAmount()) + ")</green>"));
                lore.add(MessageUtil.parse("<gray>Click to toggle inclusion</gray>"));
                meta.lore(lore);
                icon.setItemMeta(meta);
            }
            int slot = itemSlots.get(i);
            inv.setItem(slot, icon);
            holder.bind(slot, e -> {
                if (excludedIndices.contains(idx)) {
                    excludedIndices.remove(idx);
                } else {
                    excludedIndices.add(idx);
                }
                SoundUtil.play(player, gui.getConfig(), "confirm");
                render(player, entries, excludedIndices, unitPrice, currencyId);
            });
        }

        final int finalStacks = includedStacks;
        final int finalItems = includedItems;
        final double finalTotal = totalPrice;

        int confirmSlot = GuiHelper.placeConfiguredButton(inv, cfg, "confirm", ph);
        if (confirmSlot >= 0) {
            holder.bind(confirmSlot, e -> {
                if (finalStacks == 0) {
                    MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("sell.bulk-no-matches"), Map.of());
                    SoundUtil.play(player, gui.getConfig(), "fail");
                    return;
                }
                player.closeInventory();
                for (int i = 0; i < Math.min(entries.size(), itemSlots.size()); i++) {
                    if (excludedIndices.contains(i)) continue;
                    ItemStack stack = entries.get(i).item();
                    double stackPrice = Math.round((unitPrice * stack.getAmount()) * 100.0) / 100.0;
                    gui.getTransactionManager().createListing(player, stack, stack.getAmount(), stackPrice, currencyId);
                }
                MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("sell.bulk-listed-success"), Map.of(
                        "count", String.valueOf(finalStacks),
                        "total_items", String.valueOf(finalItems),
                        "total_price", gui.getEconomyRegistry().format(currencyId, finalTotal)
                ));
                SoundUtil.play(player, gui.getConfig(), "sell-item");
            });
        }

        int cancelSlot = GuiHelper.placeConfiguredButton(inv, cfg, "cancel", ph);
        if (cancelSlot >= 0) {
            holder.bind(cancelSlot, e -> {
                player.closeInventory();
                SoundUtil.play(player, gui.getConfig(), "cancel");
            });
        }

        player.openInventory(inv);
    }

    private List<BulkEntry> collectMatchingStacks(Player player, ItemStack template) {
        List<BulkEntry> list = new ArrayList<>();
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item != null && !item.getType().isAir() && item.isSimilar(template)) {
                list.add(new BulkEntry(i, item.clone()));
            }
        }
        return list;
    }

    private record BulkEntry(int inventorySlot, ItemStack item) {
    }
}
