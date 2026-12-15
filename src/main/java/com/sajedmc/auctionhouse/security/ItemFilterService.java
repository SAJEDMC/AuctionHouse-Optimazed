package com.sajedmc.auctionhouse.security;

import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;

import java.util.List;
import java.util.Locale;

/**
 * Evaluates items against BLACKLIST or WHITELIST mode rules covering Material, Display Name,
 * Lore, Enchantments, CustomModelData, ItemFlags, and PersistentDataContainer keys.
 */
public final class ItemFilterService {

    private final ConfigManager config;

    public ItemFilterService(ConfigManager config) {
        this.config = config;
    }

    public FilterResult evaluate(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return FilterResult.deny("Cannot auction AIR");
        }
        ConfigManager.FilterMode mode = config.getFilterMode();
        if (mode == ConfigManager.FilterMode.WHITELIST) {
            return evaluateWhitelist(item);
        }
        return evaluateBlacklist(item);
    }

    private FilterResult evaluateBlacklist(ItemStack item) {
        FileConfiguration bl = config.getBlacklistConfig();
        String matName = item.getType().name();

        for (String blockedMat : bl.getStringList("materials")) {
            if (matName.equalsIgnoreCase(blockedMat)) {
                return FilterResult.deny("Material blacklisted: " + matName);
            }
        }

        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (meta.hasDisplayName() && meta.displayName() != null) {
                String plainName = MessageUtil.toPlainText(meta.displayName()).toLowerCase(Locale.ROOT);
                for (String banned : bl.getStringList("name-contains")) {
                    if (!banned.isEmpty() && plainName.contains(banned.toLowerCase(Locale.ROOT))) {
                        return FilterResult.deny("Display name blacklisted");
                    }
                }
            }

            List<Component> lore = meta.lore();
            if (lore != null && !lore.isEmpty()) {
                List<String> bannedLore = bl.getStringList("lore-contains");
                for (Component line : lore) {
                    String plainLine = MessageUtil.toPlainText(line).toLowerCase(Locale.ROOT);
                    for (String banned : bannedLore) {
                        if (!banned.isEmpty() && plainLine.contains(banned.toLowerCase(Locale.ROOT))) {
                            return FilterResult.deny("Lore blacklisted");
                        }
                    }
                }
            }

            for (Enchantment ench : meta.getEnchants().keySet()) {
                String keyStr = ench.getKey().toString();
                for (String blockedEnch : bl.getStringList("enchantments.blocked")) {
                    if (keyStr.equalsIgnoreCase(blockedEnch)) {
                        return FilterResult.deny("Enchantment blacklisted: " + keyStr);
                    }
                }
            }

            if (meta.hasCustomModelData()) {
                int cmd = meta.getCustomModelData();
                if (bl.getIntegerList("custom-model-data.blocked").contains(cmd)) {
                    return FilterResult.deny("CustomModelData blacklisted: " + cmd);
                }
            }

            for (ItemFlag flag : meta.getItemFlags()) {
                for (String blockedFlag : bl.getStringList("item-flags.blocked")) {
                    if (flag.name().equalsIgnoreCase(blockedFlag)) {
                        return FilterResult.deny("ItemFlag blacklisted: " + flag.name());
                    }
                }
            }

            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            for (String blockedKey : bl.getStringList("persistent-data-keys.blocked")) {
                NamespacedKey nsKey = NamespacedKey.fromString(blockedKey);
                if (nsKey != null && pdc.has(nsKey)) {
                    return FilterResult.deny("PDC key blacklisted: " + blockedKey);
                }
            }
        }
        return FilterResult.allow();
    }

    private FilterResult evaluateWhitelist(ItemStack item) {
        FileConfiguration wl = config.getWhitelistConfig();
        String matName = item.getType().name();

        boolean materialAllowed = false;
        for (String allowedMat : wl.getStringList("materials")) {
            if (matName.equalsIgnoreCase(allowedMat)) {
                materialAllowed = true;
                break;
            }
        }
        if (!materialAllowed) {
            return FilterResult.deny("Material not in whitelist: " + matName);
        }

        List<String> requiredPdc = wl.getStringList("required-persistent-data-keys");
        if (!requiredPdc.isEmpty()) {
            ItemMeta meta = item.getItemMeta();
            if (meta == null) {
                return FilterResult.deny("Missing required PDC metadata");
            }
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            boolean hasAny = false;
            for (String keyStr : requiredPdc) {
                NamespacedKey nsKey = NamespacedKey.fromString(keyStr);
                if (nsKey != null && pdc.has(nsKey)) {
                    hasAny = true;
                    break;
                }
            }
            if (!hasAny) {
                return FilterResult.deny("Item lacks required whitelist PDC tag");
            }
        }

        return FilterResult.allow();
    }

    public record FilterResult(boolean allowed, String reason) {
        public static FilterResult allow() {
            return new FilterResult(true, "");
        }

        public static FilterResult deny(String reason) {
            return new FilterResult(false, reason);
        }
    }
}
