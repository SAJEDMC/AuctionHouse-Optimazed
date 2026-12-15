package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.gui.PlayerMenuSession;
import com.sajedmc.auctionhouse.history.PurchaseRecord;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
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
 * Multi-page Purchase History & Sales History GUI.
 */
public final class HistoryMenu {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final GuiManager gui;

    public HistoryMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player) {
        if (!player.hasPermission("auctionhouse.history")) {
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("general.no-permission"), Map.of());
            return;
        }
        PlayerMenuSession session = gui.getSession(player.getUniqueId());
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("history.yml");
        List<Integer> itemSlots = cfg.getIntegerList("item-slots");
        int perPage = itemSlots.isEmpty() ? 28 : itemSlots.size();

        gui.getScheduler().runAsync(() -> {
            boolean sales = session.isHistorySalesMode();
            int total = sales
                    ? gui.getRepository().countSalesBySeller(player.getUniqueId())
                    : gui.getRepository().countPurchasesByBuyer(player.getUniqueId());
            int totalPages = Math.max(1, (int) Math.ceil((double) total / perPage));
            int page = Math.min(Math.max(1, session.getHistoryPage()), totalPages);
            session.setHistoryPage(page);
            int offset = (page - 1) * perPage;
            List<PurchaseRecord> records = sales
                    ? gui.getRepository().findSalesHistoryBySeller(player.getUniqueId(), offset, perPage)
                    : gui.getRepository().findPurchaseHistoryByBuyer(player.getUniqueId(), offset, perPage);

            gui.getScheduler().runForEntity(player, () -> {
                if (player.isOnline()) {
                    render(player, session, cfg, records, page, totalPages);
                }
            });
        });
    }

    private void render(
            Player player,
            PlayerMenuSession session,
            FileConfiguration cfg,
            List<PurchaseRecord> records,
            int page,
            int totalPages
    ) {
        List<Integer> itemSlots = cfg.getIntegerList("item-slots");
        if (itemSlots.isEmpty()) {
            itemSlots = List.of(10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43);
        }

        String modeLabel = session.isHistorySalesMode() ? "Sales" : "Purchases";
        Map<String, String> ph = Map.of(
                "mode", modeLabel,
                "page", String.valueOf(page),
                "total_pages", String.valueOf(totalPages)
        );
        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.HISTORY);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        for (int i = 0; i < Math.min(records.size(), itemSlots.size()); i++) {
            PurchaseRecord rec = records.get(i);
            ItemStack icon;
            try {
                icon = ItemSerializer.deserialize(rec.itemEncoded());
            } catch (Exception ex) {
                Material m = Material.matchMaterial(rec.itemMaterial());
                icon = new ItemStack(m != null ? m : Material.PAPER, Math.max(1, rec.amount()));
            }
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
                lore.add(Component.empty());
                lore.add(MessageUtil.parse("<gray>Seller: <white>" + rec.sellerName() + "</white>"));
                lore.add(MessageUtil.parse("<gray>Buyer: <white>" + rec.buyerName() + "</white>"));
                lore.add(MessageUtil.parse("<gray>Quantity: <white>" + rec.amount() + "</white>"));
                lore.add(MessageUtil.parse("<gray>Price: <gold>" + gui.getEconomyRegistry().format(rec.currencyId(), rec.price()) + "</gold>"));
                double taxShown = session.isHistorySalesMode() ? rec.sellerTax() : rec.buyerTax();
                lore.add(MessageUtil.parse("<gray>Tax: <yellow>" + gui.getEconomyRegistry().format(rec.currencyId(), taxShown) + "</yellow>"));
                lore.add(MessageUtil.parse("<gray>Status: <green>" + rec.status() + "</green>"));
                lore.add(MessageUtil.parse("<gray>Date: <white>" + FMT.format(Instant.ofEpochMilli(rec.timestamp())) + "</white>"));
                meta.lore(lore);
                icon.setItemMeta(meta);
            }
            inv.setItem(itemSlots.get(i), icon);
        }

        int purSlot = GuiHelper.placeConfiguredButton(inv, cfg, "mode-purchases", ph);
        if (purSlot >= 0) {
            holder.bind(purSlot, e -> {
                session.setHistorySalesMode(false);
                SoundUtil.play(player, gui.getConfig(), "confirm");
                open(player);
            });
        }
        int salesSlot = GuiHelper.placeConfiguredButton(inv, cfg, "mode-sales", ph);
        if (salesSlot >= 0) {
            holder.bind(salesSlot, e -> {
                session.setHistorySalesMode(true);
                SoundUtil.play(player, gui.getConfig(), "confirm");
                open(player);
            });
        }
        int prevSlot = GuiHelper.placeConfiguredButton(inv, cfg, "previous-page", ph);
        if (prevSlot >= 0) {
            holder.bind(prevSlot, e -> {
                if (page > 1) {
                    session.setHistoryPage(page - 1);
                    open(player);
                }
            });
        }
        int nextSlot = GuiHelper.placeConfiguredButton(inv, cfg, "next-page", ph);
        if (nextSlot >= 0) {
            holder.bind(nextSlot, e -> {
                if (page < totalPages) {
                    session.setHistoryPage(page + 1);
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
}
