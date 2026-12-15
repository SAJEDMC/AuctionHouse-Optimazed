package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * Read-only Shulker Box contents preview GUI preserving all item metadata, enchantments, and lore safely.
 */
public final class ShulkerPreviewMenu {

    private final GuiManager gui;

    public ShulkerPreviewMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player, AuctionListing listing, Runnable backAction) {
        if (!gui.getConfig().getConfig().getBoolean("listing.allow-shulker-preview", true)) {
            return;
        }
        ItemStack shulkerItem = listing.deserializeItem();
        List<ItemStack> contents = ItemSerializer.extractShulkerContents(shulkerItem);

        FileConfiguration cfg = gui.getConfig().getInventoryConfig("shulker-preview.yml");
        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.SHULKER_PREVIEW);
        Inventory inv = GuiHelper.createInventory(holder, cfg, Map.of("item", listing.getItemDisplayName()));

        for (int i = 0; i < Math.min(27, contents.size()); i++) {
            ItemStack inner = contents.get(i);
            inv.setItem(i, inner != null ? inner.clone() : null);
            // Explicitly no mutable handler bound: top & bottom clicks are all cancelled by GuiListener
        }

        GuiHelper.placeConfiguredButton(inv, cfg, "info", Map.of());
        int backSlot = GuiHelper.placeConfiguredButton(inv, cfg, "back", Map.of());
        if (backSlot >= 0) {
            holder.bind(backSlot, e -> {
                SoundUtil.play(player, gui.getConfig(), "confirm");
                if (backAction != null) {
                    backAction.run();
                } else {
                    gui.openMainMenu(player);
                }
            });
        }

        player.openInventory(inv);
    }
}
