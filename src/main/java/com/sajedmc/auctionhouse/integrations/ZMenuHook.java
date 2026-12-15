package com.sajedmc.auctionhouse.integrations;

import com.sajedmc.auctionhouse.config.ConfigManager;
import fr.maxlego08.menu.api.Inventory;
import fr.maxlego08.menu.api.InventoryManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.Optional;

/**
 * Optional integration with zMenu using its official Bukkit ServicesManager {@link InventoryManager} API.
 */
public final class ZMenuHook {

    private final ConfigManager config;

    public ZMenuHook(ConfigManager config) {
        this.config = config;
    }

    public boolean isAvailable() {
        if (!config.getConfig().getBoolean("integrations.zmenu.enabled", true)) {
            return false;
        }
        return Bukkit.getPluginManager().isPluginEnabled("zMenu") && resolveInventoryManager() != null;
    }

    public boolean shouldPreferZMenuMain() {
        return isAvailable() && config.getConfig().getBoolean("integrations.zmenu.prefer-zmenu-main-gui", false);
    }

    public boolean openConfiguredMainMenu(Player player) {
        String menuName = config.getConfig().getString("integrations.zmenu.main-menu-name", "auctionhouse_main");
        return openMenu(player, menuName);
    }

    public boolean openMenu(Player player, String inventoryName) {
        if (!isAvailable() || player == null || inventoryName == null || inventoryName.isBlank()) {
            return false;
        }
        InventoryManager manager = resolveInventoryManager();
        if (manager == null) {
            return false;
        }
        Optional<Inventory> inv = manager.getInventory(inventoryName);
        if (inv.isPresent()) {
            manager.openInventory(player, inv.get());
            return true;
        }
        return false;
    }

    private InventoryManager resolveInventoryManager() {
        RegisteredServiceProvider<InventoryManager> rsp = Bukkit.getServicesManager().getRegistration(InventoryManager.class);
        return rsp != null ? rsp.getProvider() : null;
    }
}
