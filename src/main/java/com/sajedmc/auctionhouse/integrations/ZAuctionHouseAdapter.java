package com.sajedmc.auctionhouse.integrations;

import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/**
 * Explicit boundary adapter for zAuctionHouse.
 * Per architecture rules, this adapter never assumes undocumented internal Redis keys
 * or private database schemas; it only detects whether zAuctionHouse is loaded and exposes
 * verified public plugin metadata for explicit migration/bridge hooks.
 */
public final class ZAuctionHouseAdapter {

    private final ConfigManager config;
    private final DebugLogger logger;

    public ZAuctionHouseAdapter(ConfigManager config, DebugLogger logger) {
        this.config = config;
        this.logger = logger;
    }

    public boolean isEnabled() {
        return config.getConfig().getBoolean("integrations.zauctionhouse.adapter-enabled", false);
    }

    public boolean isPluginPresent() {
        return Bukkit.getPluginManager().isPluginEnabled("zAuctionHouse");
    }

    public String getStatusSummary() {
        if (!isEnabled()) {
            return "Disabled in config.yml (integrations.zauctionhouse.adapter-enabled=false)";
        }
        Plugin plugin = Bukkit.getPluginManager().getPlugin("zAuctionHouse");
        if (plugin == null || !plugin.isEnabled()) {
            return "Enabled in config, but zAuctionHouse plugin is not installed/enabled on this server";
        }
        logger.debug(DebugLogger.Scope.LIFECYCLE, "Detected zAuctionHouse v" + plugin.getPluginMeta().getVersion());
        return "Detected zAuctionHouse v" + plugin.getPluginMeta().getVersion() + " (public plugin boundary verified; internal Redis/SQL bridge requires documented API)";
    }
}
