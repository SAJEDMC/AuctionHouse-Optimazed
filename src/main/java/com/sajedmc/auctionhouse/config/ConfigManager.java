package com.sajedmc.auctionhouse.config;

import com.sajedmc.auctionhouse.utils.DebugLogger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.*;

/**
 * Loads, validates, and manages all modular YAML configuration files for AuctionHouse Optimazed.
 */
public final class ConfigManager {

    private static final List<String> ROOT_CONFIG_FILES = List.of(
            "config.yml",
            "messages.yml",
            "categories.yml",
            "database.yml",
            "economy.yml",
            "taxes.yml",
            "blacklist.yml",
            "whitelist.yml",
            "permissions.yml",
            "sounds.yml",
            "notifications.yml",
            "aliases.yml",
            "storage.yml",
            "logging.yml"
    );

    private static final List<String> INVENTORY_CONFIG_FILES = List.of(
            "inventories/auction.yml",
            "inventories/confirm-buy.yml",
            "inventories/confirm-sell.yml",
            "inventories/player-listings.yml",
            "inventories/history.yml",
            "inventories/admin.yml",
            "inventories/categories.yml",
            "inventories/search.yml",
            "inventories/shulker-preview.yml",
            "inventories/bulk-sell.yml",
            "inventories/quantity-select.yml",
            "inventories/recovery.yml"
    );

    private final Plugin plugin;
    private final Map<String, FileConfiguration> configs = new HashMap<>();

    public ConfigManager(Plugin plugin) {
        this.plugin = plugin;
    }

    public void loadAll() {
        configs.clear();
        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdirs();
        }
        for (String name : ROOT_CONFIG_FILES) {
            configs.put(name, loadYaml(name));
        }
        for (String name : INVENTORY_CONFIG_FILES) {
            configs.put(name, loadYaml(name));
        }
        validateInventoryLayouts();
    }

    private FileConfiguration loadYaml(String relativePath) {
        File file = new File(plugin.getDataFolder(), relativePath);
        if (!file.exists()) {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            if (plugin.getResource(relativePath) != null) {
                plugin.saveResource(relativePath, false);
            }
        }
        return YamlConfiguration.loadConfiguration(file);
    }

    private void validateInventoryLayouts() {
        for (String invName : INVENTORY_CONFIG_FILES) {
            FileConfiguration cfg = configs.get(invName);
            if (cfg == null) continue;
            int size = cfg.getInt("size", 54);
            if (size <= 0 || size % 9 != 0 || size > 54) {
                plugin.getLogger().warning("Invalid inventory size " + size + " in " + invName + "; expected multiple of 9 (9..54).");
            }
            Set<Integer> usedSlots = new HashSet<>();
            List<Integer> itemSlots = cfg.getIntegerList("item-slots");
            for (int slot : itemSlots) {
                if (slot < 0 || slot >= size) {
                    plugin.getLogger().warning("Out-of-bounds item slot " + slot + " in " + invName);
                } else if (!usedSlots.add(slot)) {
                    plugin.getLogger().warning("Duplicate item slot " + slot + " in " + invName);
                }
            }
            ConfigurationSection buttons = cfg.getConfigurationSection("buttons");
            if (buttons != null) {
                for (String key : buttons.getKeys(false)) {
                    int slot = buttons.getInt(key + ".slot", -1);
                    if (slot < 0 || slot >= size) {
                        plugin.getLogger().warning("Out-of-bounds button slot " + slot + " (" + key + ") in " + invName);
                    } else if (!usedSlots.add(slot)) {
                        plugin.getLogger().warning("Slot conflict detected at slot " + slot + " (" + key + ") in " + invName);
                    }
                }
            }
        }
    }

    public FileConfiguration getConfig() {
        return get("config.yml");
    }

    public FileConfiguration getMessagesConfig() {
        return get("messages.yml");
    }

    public FileConfiguration getCategoriesConfig() {
        return get("categories.yml");
    }

    public FileConfiguration getDatabaseConfig() {
        return get("database.yml");
    }

    public FileConfiguration getEconomyConfig() {
        return get("economy.yml");
    }

    public FileConfiguration getTaxesConfig() {
        return get("taxes.yml");
    }

    public FileConfiguration getBlacklistConfig() {
        return get("blacklist.yml");
    }

    public FileConfiguration getWhitelistConfig() {
        return get("whitelist.yml");
    }

    public FileConfiguration getPermissionsConfig() {
        return get("permissions.yml");
    }

    public FileConfiguration getSoundsConfig() {
        return get("sounds.yml");
    }

    public FileConfiguration getNotificationsConfig() {
        return get("notifications.yml");
    }

    public FileConfiguration getAliasesConfig() {
        return get("aliases.yml");
    }

    public FileConfiguration getStorageConfig() {
        return get("storage.yml");
    }

    public FileConfiguration getLoggingConfig() {
        return get("logging.yml");
    }

    public FileConfiguration getInventoryConfig(String fileName) {
        return get("inventories/" + fileName);
    }

    public FileConfiguration get(String relativePath) {
        return configs.getOrDefault(relativePath, new YamlConfiguration());
    }

    // Convenience typed accessors
    public String getPrefix() {
        return getMessagesConfig().getString("prefix", "<gold>[AH]</gold> ");
    }

    public String getMessage(String path) {
        return getMessagesConfig().getString(path, "<red>Missing message: " + path + "</red>");
    }

    public boolean isDebugEnabled() {
        return getConfig().getBoolean("general.debug", false);
    }

    public void setDebugEnabled(boolean enabled) {
        getConfig().set("general.debug", enabled);
    }

    public boolean isDebugScopeEnabled(DebugLogger.Scope scope) {
        return getLoggingConfig().getBoolean("logging.debug." + scope.name().toLowerCase(Locale.ROOT), true);
    }

    public boolean isFileLoggingEnabled() {
        return getLoggingConfig().getBoolean("logging.log-to-file", true);
    }

    public boolean isDatabaseLoggingEnabled() {
        return getLoggingConfig().getBoolean("logging.log-to-database", true);
    }

    public String getLogFileName() {
        return getLoggingConfig().getString("logging.file-name", "transactions.log");
    }

    public boolean isSoundsEnabled() {
        return getSoundsConfig().getBoolean("enabled", true);
    }

    public String getServerId() {
        return getConfig().getString("general.server-id", "default");
    }

    public FilterMode getFilterMode() {
        String raw = getConfig().getString("general.filter-mode", "BLACKLIST");
        try {
            return FilterMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return FilterMode.BLACKLIST;
        }
    }

    public enum FilterMode {
        BLACKLIST,
        WHITELIST
    }
}
