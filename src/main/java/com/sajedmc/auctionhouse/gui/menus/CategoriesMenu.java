package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.categories.CategoryDefinition;
import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.gui.PlayerMenuSession;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * Category selection GUI backed dynamically by categories.yml.
 */
public final class CategoriesMenu {

    private final GuiManager gui;

    public CategoriesMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("categories.yml");
        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.CATEGORIES);
        Inventory inv = GuiHelper.createInventory(holder, cfg, Map.of());
        PlayerMenuSession session = gui.getSession(player.getUniqueId());

        for (CategoryDefinition cat : gui.getCategoryManager().getAllCategories()) {
            int slot = cat.slot();
            if (slot < 0 || slot >= inv.getSize()) continue;
            boolean selected = cat.id().equalsIgnoreCase(session.getSelectedCategory());
            ItemStack icon = GuiHelper.createButton(
                    cat.icon(),
                    cat.displayName(),
                    List.of(
                            selected ? "<green>✔ Currently Selected</green>" : "<yellow>Click to filter by this category</yellow>"
                    ),
                    Map.of()
            );
            inv.setItem(slot, icon);
            holder.bind(slot, e -> {
                session.setSelectedCategory(cat.id());
                SoundUtil.play(player, gui.getConfig(), "confirm");
                gui.openMainMenu(player);
            });
        }

        int backSlot = GuiHelper.placeConfiguredButton(inv, cfg, "back", Map.of());
        if (backSlot >= 0) {
            holder.bind(backSlot, e -> {
                SoundUtil.play(player, gui.getConfig(), "cancel");
                gui.openMainMenu(player);
            });
        }

        player.openInventory(inv);
    }
}
