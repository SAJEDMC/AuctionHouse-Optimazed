package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.gui.PlayerMenuSession;
import com.sajedmc.auctionhouse.recovery.RecoveryItem;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * GUI for manually claiming expired, cancelled, or overflow items stored in persistent recovery storage.
 */
public final class RecoveryMenu {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final GuiManager gui;

    public RecoveryMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player) {
        PlayerMenuSession session = gui.getSession(player.getUniqueId());
        gui.getScheduler().runAsync(() -> {
            List<RecoveryItem> items = gui.getRecoveryService().listUnclaimed(player.getUniqueId());
            gui.getScheduler().runForEntity(player, () -> {
                if (player.isOnline()) {
                    render(player, session, items);
                }
            });
        });
    }

    private void render(Player player, PlayerMenuSession session, List<RecoveryItem> items) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("recovery.yml");
        List<Integer> itemSlots = cfg.getIntegerList("item-slots");
        if (itemSlots.isEmpty()) {
            itemSlots = List.of(10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43);
        }

        int perPage = itemSlots.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) items.size() / perPage));
        int page = Math.min(Math.max(1, session.getRecoveryPage()), totalPages);
        session.setRecoveryPage(page);

        Map<String, String> ph = Map.of("page", String.valueOf(page), "total_pages", String.valueOf(totalPages));
        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.RECOVERY_BOX);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        int start = (page - 1) * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= items.size()) break;
            RecoveryItem entry = items.get(idx);
            int slot = itemSlots.get(i);

            ItemStack icon = entry.deserializeItem();
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
                lore.add(Component.empty());
                lore.add(MessageUtil.parse("<gray>Reason: <yellow>" + entry.reason() + "</yellow>"));
                lore.add(MessageUtil.parse("<gray>Stored: <white>" + FMT.format(Instant.ofEpochMilli(entry.createdAt())) + "</white>"));
                lore.add(MessageUtil.parse("<green>Click to claim item</green>"));
                meta.lore(lore);
                icon.setItemMeta(meta);
            }
            inv.setItem(slot, icon);
            holder.bind(slot, e -> gui.getRecoveryService().claimSingle(player, entry).thenAccept(ok -> {
                if (ok) {
                    gui.getCache().invalidatePlayer(player.getUniqueId());
                    open(player);
                }
            }));
        }

        int claimAllSlot = GuiHelper.placeConfiguredButton(inv, cfg, "claim-all", ph);
        if (claimAllSlot >= 0) {
            holder.bind(claimAllSlot, e -> {
                if (items.isEmpty()) {
                    MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("recovery.empty"), Map.of());
                    return;
                }
                for (RecoveryItem entry : items) {
                    gui.getRecoveryService().claimSingle(player, entry);
                }
                gui.getCache().invalidatePlayer(player.getUniqueId());
                gui.getScheduler().runForEntityDelayed(player, () -> open(player), 10L);
            });
        }

        int prevSlot = GuiHelper.placeConfiguredButton(inv, cfg, "previous-page", ph);
        if (prevSlot >= 0) {
            holder.bind(prevSlot, e -> {
                if (page > 1) {
                    session.setRecoveryPage(page - 1);
                    open(player);
                }
            });
        }
        int nextSlot = GuiHelper.placeConfiguredButton(inv, cfg, "next-page", ph);
        if (nextSlot >= 0) {
            holder.bind(nextSlot, e -> {
                if (page < totalPages) {
                    session.setRecoveryPage(page + 1);
                    open(player);
                }
            });
        }
        int backSlot = GuiHelper.placeConfiguredButton(inv, cfg, "back", ph);
        if (backSlot >= 0) {
            holder.bind(backSlot, e -> gui.openPlayerListings(player));
        }

        player.openInventory(inv);
    }
}
