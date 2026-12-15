package com.sajedmc.auctionhouse.gui;

import com.sajedmc.auctionhouse.notifications.NotificationService;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;

import java.util.Map;

/**
 * Security-hardened GUI, chat search, and login notification listener.
 */
public final class GuiListener implements Listener {

    private final GuiManager gui;
    private final NotificationService notifications;

    public GuiListener(GuiManager gui, NotificationService notifications) {
        this.gui = gui;
        this.notifications = notifications;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof AuctionMenuHolder holder)) {
            return;
        }
        // Always cancel EVERY click in plugin-owned views (including bottom inventory & shift-clicks)
        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        // Verify inventory ownership
        if (!holder.getOwnerUuid().equals(player.getUniqueId())) {
            player.closeInventory();
            return;
        }
        if (event.getClick() == ClickType.DOUBLE_CLICK) {
            return;
        }
        if (!gui.getAntiDupe().tryAcquireClick(player.getUniqueId())) {
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("general.cooldown"), Map.of());
            return;
        }
        if (event.getClickedInventory() == null || !event.getClickedInventory().equals(top)) {
            return;
        }
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= top.getSize()) {
            return;
        }
        gui.getLogger().debug(DebugLogger.Scope.GUI, player.getName() + " clicked slot " + rawSlot + " in " + holder.getMenuType());
        holder.handleClick(rawSlot, event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof AuctionMenuHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAsyncChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        PlayerMenuSession session = gui.getSession(player.getUniqueId());
        if (!session.isAwaitingChatSearch()) {
            return;
        }
        event.setCancelled(true);
        session.setAwaitingChatSearch(false);
        String text = MessageUtil.toPlainText(event.message()).trim();
        gui.getScheduler().runForEntity(player, () -> {
            if (text.equalsIgnoreCase("cancel")) {
                MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("search.cleared"), Map.of());
                gui.openMainMenu(player);
                return;
            }
            session.setSearchQuery(text);
            MessageUtil.sendPrefixed(player, gui.getConfig().getPrefix(), gui.getConfig().getMessage("search.applied"), Map.of("query", text));
            gui.openMainMenu(player);
        });
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        notifications.flushOfflineNotifications(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        gui.clearSession(event.getPlayer().getUniqueId());
        gui.getAntiDupe().clearPlayer(event.getPlayer().getUniqueId());
    }
}
