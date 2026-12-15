package com.sajedmc.auctionhouse.gui;

import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Custom {@link InventoryHolder} identifying plugin-owned GUIs and binding verified server-side click handlers per slot.
 */
public final class AuctionMenuHolder implements InventoryHolder {

    private final UUID ownerUuid;
    private final MenuType menuType;
    private final Map<Integer, Consumer<InventoryClickEvent>> clickActions = new HashMap<>();
    private Inventory inventory;

    public AuctionMenuHolder(UUID ownerUuid, MenuType menuType) {
        this.ownerUuid = ownerUuid;
        this.menuType = menuType;
    }

    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public MenuType getMenuType() {
        return menuType;
    }

    public void bind(int slot, Consumer<InventoryClickEvent> handler) {
        clickActions.put(slot, handler);
    }

    public void handleClick(int slot, InventoryClickEvent event) {
        Consumer<InventoryClickEvent> handler = clickActions.get(slot);
        if (handler != null) {
            handler.accept(event);
        }
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    public enum MenuType {
        MAIN_AUCTION,
        CATEGORIES,
        SEARCH,
        CONFIRM_BUY,
        CONFIRM_SELL,
        QUANTITY_SELECT,
        BULK_SELL,
        SHULKER_PREVIEW,
        PLAYER_LISTINGS,
        RECOVERY_BOX,
        HISTORY,
        ADMIN
    }
}
