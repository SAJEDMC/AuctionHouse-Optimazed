package com.sajedmc.auctionhouse.gui.menus;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.gui.AuctionMenuHolder;
import com.sajedmc.auctionhouse.gui.GuiHelper;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.gui.PlayerMenuSession;
import com.sajedmc.auctionhouse.transaction.TransactionLogEntry;
import com.sajedmc.auctionhouse.transaction.TransactionManager;
import com.sajedmc.auctionhouse.transaction.TransactionSaga;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Administration GUI for moderating listings, inspecting suspicious high-value auctions,
 * viewing audit transaction logs, and manually resolving RECOVERY_REQUIRED transaction sagas.
 */
public final class AdminMenu {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final GuiManager gui;

    public AdminMenu(GuiManager gui) {
        this.gui = gui;
    }

    public void open(Player player) {
        if (!player.hasPermission("auctionhouse.admin")) {
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("general.no-permission"), Map.of());
            return;
        }
        PlayerMenuSession session = gui.getSession(player.getUniqueId());
        gui.getScheduler().runAsync(() -> {
            switch (session.getAdminTab()) {
                case LISTINGS, SUSPICIOUS -> {
                    List<AuctionListing> all = gui.getRepository().findListingsByStatus(ListingStatus.ACTIVE, 500);
                    List<AuctionListing> filtered = new ArrayList<>();
                    String q = session.getAdminSearch().toLowerCase(Locale.ROOT);
                    for (AuctionListing l : all) {
                        if (session.getAdminTab() == PlayerMenuSession.AdminTab.SUSPICIOUS) {
                            boolean suspicious = l.getPrice() >= 1_000_000.0 || l.getAmount() > 64;
                            if (!suspicious) continue;
                        }
                        if (!q.isEmpty()
                                && !l.getItemDisplayName().toLowerCase(Locale.ROOT).contains(q)
                                && !l.getSellerName().toLowerCase(Locale.ROOT).contains(q)
                                && !l.getListingId().toString().toLowerCase(Locale.ROOT).contains(q)) {
                            continue;
                        }
                        filtered.add(l);
                    }
                    gui.getScheduler().runForEntity(player, () -> renderListings(player, session, filtered));
                }
                case TRANSACTIONS -> {
                    List<TransactionLogEntry> logs = gui.getRepository().findRecentTransactionLogs(
                            (session.getAdminPage() - 1) * 28,
                            28
                    );
                    gui.getScheduler().runForEntity(player, () -> renderLogs(player, session, logs));
                }
                case SAGAS -> {
                    List<TransactionSaga> sagas = gui.getRepository().findIncompleteSagas(100);
                    gui.getScheduler().runForEntity(player, () -> renderSagas(player, session, sagas));
                }
            }
        });
    }

    private void renderListings(Player player, PlayerMenuSession session, List<AuctionListing> listings) {
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("admin.yml");
        List<Integer> slots = getSlots(cfg);
        int perPage = slots.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) listings.size() / perPage));
        int page = Math.min(Math.max(1, session.getAdminPage()), totalPages);
        session.setAdminPage(page);

        Map<String, String> ph = Map.of("tab", session.getAdminTab().name());
        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.ADMIN);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        int start = (page - 1) * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= listings.size()) break;
            AuctionListing l = listings.get(idx);
            ItemStack icon = l.deserializeItem();
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
                lore.add(Component.empty());
                lore.add(MessageUtil.parse("<gray>ID: <white>" + l.getListingId() + "</white>"));
                lore.add(MessageUtil.parse("<gray>Seller: <white>" + l.getSellerName() + "</white> (" + l.getSellerUuid() + ")"));
                lore.add(MessageUtil.parse("<gray>Price: <gold>" + gui.getEconomyRegistry().format(l.getCurrencyId(), l.getPrice()) + "</gold>"));
                lore.add(MessageUtil.parse("<red>Shift-Click to cancel & return item</red>"));
                meta.lore(lore);
                icon.setItemMeta(meta);
            }
            int slot = slots.get(i);
            inv.setItem(slot, icon);
            holder.bind(slot, e -> {
                if (e.isShiftClick() && player.hasPermission("auctionhouse.admin.remove")) {
                    gui.getTransactionManager().cancelListing(player.getUniqueId(), player.getName(), l.getListingId(), true)
                            .thenAccept(res -> gui.getScheduler().runForEntity(player, () -> {
                                if (res.success()) {
                                    MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("admin.removed-listing"), Map.of("id", l.getListingId().toString()));
                                    SoundUtil.play(player, gui.getConfig(), "cancel");
                                    open(player);
                                } else {
                                    SoundUtil.play(player, gui.getConfig(), "fail");
                                }
                            }));
                }
            });
        }

        bindChrome(holder, inv, cfg, player, session, ph, totalPages);
        player.openInventory(inv);
    }

    private void renderLogs(Player player, PlayerMenuSession session, List<TransactionLogEntry> logs) {
        if (!player.hasPermission("auctionhouse.admin.logs")) {
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("general.no-permission"), Map.of());
            return;
        }
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("admin.yml");
        List<Integer> slots = getSlots(cfg);
        Map<String, String> ph = Map.of("tab", "LOGS");
        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.ADMIN);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        for (int i = 0; i < Math.min(logs.size(), slots.size()); i++) {
            TransactionLogEntry log = logs.get(i);
            Material mat = log.actionType() == TransactionLogEntry.ActionType.TRANSACTION_FAILURE ? Material.REDSTONE_BLOCK : Material.PAPER;
            ItemStack icon = GuiHelper.createButton(
                    mat,
                    "<aqua>" + log.actionType().name() + "</aqua> <gray>(" + log.status() + ")</gray>",
                    List.of(
                            "<gray>Actor: <white>" + (log.actorName() != null ? log.actorName() : "-") + "</white>",
                            "<gray>Target: <white>" + (log.targetName() != null ? log.targetName() : "-") + "</white>",
                            "<gray>Amount: <gold>" + log.amount() + "</gold> <gray>(Tax: " + log.tax() + ")</gray>",
                            "<gray>Details: <white>" + (log.details() != null ? log.details() : "") + "</white>",
                            "<gray>Time: <white>" + FMT.format(Instant.ofEpochMilli(log.createdAt())) + "</white>"
                    ),
                    Map.of()
            );
            inv.setItem(slots.get(i), icon);
        }

        bindChrome(holder, inv, cfg, player, session, ph, 10);
        player.openInventory(inv);
    }

    private void renderSagas(Player player, PlayerMenuSession session, List<TransactionSaga> sagas) {
        if (!player.hasPermission("auctionhouse.admin.recover")) {
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("general.no-permission"), Map.of());
            return;
        }
        FileConfiguration cfg = gui.getConfig().getInventoryConfig("admin.yml");
        List<Integer> slots = getSlots(cfg);
        Map<String, String> ph = Map.of("tab", "SAGAS");
        AuctionMenuHolder holder = new AuctionMenuHolder(player.getUniqueId(), AuctionMenuHolder.MenuType.ADMIN);
        Inventory inv = GuiHelper.createInventory(holder, cfg, ph);

        for (int i = 0; i < Math.min(sagas.size(), slots.size()); i++) {
            TransactionSaga saga = sagas.get(i);
            ItemStack icon = GuiHelper.createButton(
                    Material.ANVIL,
                    "<red>Saga " + saga.getTxId().toString().substring(0, 8) + "</red> <yellow>(" + saga.getState() + ")</yellow>",
                    List.of(
                            "<gray>Buyer: <white>" + saga.getBuyerName() + "</white>",
                            "<gray>Seller: <white>" + saga.getSellerName() + "</white>",
                            "<gray>Gross: <gold>" + saga.getGrossPrice() + "</gold> <gray>| Seller Payout: " + saga.getSellerPayout() + "</gray>",
                            "<gray>Error: <red>" + (saga.getErrorMessage() != null ? saga.getErrorMessage() : "None") + "</red>",
                            "<green>Left-Click: Retry Seller Payout</green>",
                            "<yellow>Right-Click: Refund Buyer</yellow>"
                    ),
                    Map.of()
            );
            int slot = slots.get(i);
            inv.setItem(slot, icon);
            holder.bind(slot, e -> {
                TransactionManager.SagaResolution resAction = e.getClick() == ClickType.RIGHT
                        ? TransactionManager.SagaResolution.REFUND_BUYER
                        : TransactionManager.SagaResolution.RETRY_SELLER_PAYOUT;
                gui.getTransactionManager().resolveSaga(saga.getTxId(), resAction, player.getUniqueId(), player.getName())
                        .thenAccept(ok -> gui.getScheduler().runForEntity(player, () -> {
                            if (ok) {
                                MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("admin.saga-resolved"), Map.of(
                                        "tx", saga.getTxId().toString(),
                                        "action", resAction.name()
                                ));
                                SoundUtil.play(player, gui.getConfig(), "confirm");
                                open(player);
                            } else {
                                SoundUtil.play(player, gui.getConfig(), "fail");
                            }
                        }));
            });
        }

        bindChrome(holder, inv, cfg, player, session, ph, 1);
        player.openInventory(inv);
    }

    private void bindChrome(
            AuctionMenuHolder holder,
            Inventory inv,
            FileConfiguration cfg,
            Player player,
            PlayerMenuSession session,
            Map<String, String> ph,
            int totalPages
    ) {
        bindTab(holder, inv, cfg, "tab-listings", PlayerMenuSession.AdminTab.LISTINGS, player, session);
        bindTab(holder, inv, cfg, "tab-suspicious", PlayerMenuSession.AdminTab.SUSPICIOUS, player, session);
        bindTab(holder, inv, cfg, "tab-transactions", PlayerMenuSession.AdminTab.TRANSACTIONS, player, session);
        bindTab(holder, inv, cfg, "tab-sagas", PlayerMenuSession.AdminTab.SAGAS, player, session);

        int prev = GuiHelper.placeConfiguredButton(inv, cfg, "previous-page", ph);
        if (prev >= 0) {
            holder.bind(prev, e -> {
                if (session.getAdminPage() > 1) {
                    session.setAdminPage(session.getAdminPage() - 1);
                    open(player);
                }
            });
        }
        int next = GuiHelper.placeConfiguredButton(inv, cfg, "next-page", ph);
        if (next >= 0) {
            holder.bind(next, e -> {
                if (session.getAdminPage() < totalPages) {
                    session.setAdminPage(session.getAdminPage() + 1);
                    open(player);
                }
            });
        }
        int close = GuiHelper.placeConfiguredButton(inv, cfg, "close", ph);
        if (close >= 0) {
            holder.bind(close, e -> player.closeInventory());
        }
    }

    private void bindTab(
            AuctionMenuHolder holder,
            Inventory inv,
            FileConfiguration cfg,
            String key,
            PlayerMenuSession.AdminTab tab,
            Player player,
            PlayerMenuSession session
    ) {
        int slot = GuiHelper.placeConfiguredButton(inv, cfg, key, Map.of());
        if (slot >= 0) {
            holder.bind(slot, e -> {
                session.setAdminTab(tab);
                SoundUtil.play(player, gui.getConfig(), "confirm");
                open(player);
            });
        }
    }

    private List<Integer> getSlots(FileConfiguration cfg) {
        List<Integer> slots = cfg.getIntegerList("item-slots");
        if (slots.isEmpty()) {
            return List.of(10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43);
        }
        return slots;
    }
}
