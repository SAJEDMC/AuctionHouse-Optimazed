package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.gui.PlayerMenuSession;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;
import java.util.Map;

/**
 * Search GUI offering Anvil-style input / chat input, quick filters, and filter clearing.
 */
public final class SearchMenu {

    private final GuiManager gui;

    public SearchMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("search.yml");
        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.SEARCH);
        Inventory inv = GuiHelper.createInventory(holder, cfg, Map.of());
        PlayerMenuSession session = gui.getSession(player.getUniqueId());

        int anvilSlot = GuiHelper.placeConfiguredButton(inv, cfg, "anvil-search", Map.of());
        if (anvilSlot >= 0) {
            holder.bind(anvilSlot, e -> openSearchPrompt(player, session));
        }

        int clearSlot = GuiHelper.placeConfiguredButton(inv, cfg, "clear-search", Map.of());
        if (clearSlot >= 0) {
            holder.bind(clearSlot, e -> {
                session.setSearchQuery("");
                MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("search.cleared"), Map.of());
                SoundUtil.play(player, gui.getConfig(), "cancel");
                gui.openMainMenu(player);
            });
        }

        int presetSlot = GuiHelper.placeConfiguredButton(inv, cfg, "quick-presets", Map.of());
        if (presetSlot >= 0) {
            holder.bind(presetSlot, e -> {
                session.setSelectedCategory("enchantments");
                SoundUtil.play(player, gui.getConfig(), "confirm");
                gui.openMainMenu(player);
            });
        }

        int backSlot = GuiHelper.placeConfiguredButton(inv, cfg, "back", Map.of());
        if (backSlot >= 0) {
            holder.bind(backSlot, e -> gui.openMainMenu(player));
        }

        player.openInventory(inv);
    }

    private void openSearchPrompt(Player player, PlayerMenuSession session) {
        // Also prepare Anvil GUI view or clean chat input fallback depending on security setting
        if (!gui.getConfig().getConfig().getBoolean("security.prevent-damaged-anvils", false)) {
            try {
                AuctionMenuHolder anvilHolder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.SEARCH);
                Inventory anvil = Bukkit.createInventory(anvilHolder, InventoryType.ANVIL, MessageUtil.parse("<aqua>Enter Search Query</aqua>"));
                anvilHolder.setInventory(anvil);

                ItemStack paper = new ItemStack(Material.PAPER);
                ItemMeta meta = paper.getItemMeta();
                if (meta != null) {
                    meta.displayName(MessageUtil.parse(session.getSearchQuery().isEmpty() ? "Type item name..." : session.getSearchQuery()));
                    paper.setItemMeta(meta);
                }
                anvil.setItem(0, paper);

                anvilHolder.bind(2, click -> {
                    ItemStack result = click.getCurrentItem();
                    String text = "";
                    if (result != null && result.hasItemMeta() && result.getItemMeta().displayName() != null) {
                        text = MessageUtil.toPlainText(result.getItemMeta().displayName());
                    } else if (anvil instanceof AnvilInventory) {
                        ItemStack slot0 = anvil.getItem(0);
                        if (slot0 != null && slot0.hasItemMeta() && slot0.getItemMeta().displayName() != null) {
                            text = MessageUtil.toPlainText(slot0.getItemMeta().displayName());
                        }
                    }
                    if (text.equalsIgnoreCase("Type item name...")) {
                        text = "";
                    }
                    session.setSearchQuery(text);
                    SoundUtil.play(player, gui.getConfig(), "confirm");
                    gui.openMainMenu(player);
                });
                player.openInventory(anvil);
                return;
            } catch (Exception ignored) {
                // Fall through to chat search if Anvil inventory unavailable (e.g. headless MockBukkit)
            }
        }
        session.setAwaitingChatSearch(true);
        player.closeInventory();
        MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("search.prompt"), Map.of());
    }
}
