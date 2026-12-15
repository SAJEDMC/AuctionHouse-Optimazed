package com.sajedmc.auctionhouse.categories;

import com.sajedmc.auctionhouse.config.ConfigManager;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/**
 * Loads YAML-configurable auction categories and resolves item category classification.
 */
public final class CategoryManager {

    private final ConfigManager config;
    private final Map<String, CategoryDefinition> categories = new LinkedHashMap<>();

    public CategoryManager(ConfigManager config) {
        this.config = config;
    }

    public void reload() {
        categories.clear();
        ConfigurationSection section = config.getCategoriesConfig().getConfigurationSection("categories");
        if (section == null) {
            return;
        }
        List<CategoryDefinition> loaded = new ArrayList<>();
        for (String id : section.getKeys(false)) {
            ConfigurationSection c = section.getConfigurationSection(id);
            if (c == null) continue;
            Material icon = Material.matchMaterial(c.getString("icon", "CHEST"));
            if (icon == null) icon = Material.CHEST;

            Set<Material> mats = EnumSet.noneOf(Material.class);
            for (String mName : c.getStringList("materials")) {
                Material m = Material.matchMaterial(mName);
                if (m != null) mats.add(m);
            }

            loaded.add(new CategoryDefinition(
                    id.toLowerCase(Locale.ROOT),
                    c.getString("display-name", id),
                    icon,
                    c.getInt("slot", 0),
                    c.getInt("order", 0),
                    c.getBoolean("include-all", false),
                    c.getBoolean("fallback", false),
                    c.getBoolean("match-blocks", false),
                    c.getBoolean("match-edible", false),
                    c.getBoolean("match-enchanted", false),
                    mats,
                    c.getStringList("material-suffixes")
            ));
        }
        loaded.sort(Comparator.comparingInt(CategoryDefinition::order));
        for (CategoryDefinition def : loaded) {
            categories.put(def.id(), def);
        }
    }

    public Collection<CategoryDefinition> getAllCategories() {
        return Collections.unmodifiableCollection(categories.values());
    }

    public Optional<CategoryDefinition> getCategory(String id) {
        if (id == null) return Optional.empty();
        return Optional.ofNullable(categories.get(id.toLowerCase(Locale.ROOT)));
    }

    public String classify(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return "miscellaneous";
        }
        Material mat = item.getType();
        String matName = mat.name();
        ItemMeta meta = item.getItemMeta();
        boolean enchanted = meta != null && meta.hasEnchants();

        String fallbackId = "miscellaneous";
        for (CategoryDefinition def : categories.values()) {
            if (def.includeAll()) continue;
            if (def.fallback()) {
                fallbackId = def.id();
                continue;
            }
            if (def.materials().contains(mat)) {
                return def.id();
            }
            for (String suffix : def.materialSuffixes()) {
                if (matName.endsWith(suffix.toUpperCase(Locale.ROOT))) {
                    return def.id();
                }
            }
            if (def.matchEnchanted() && (enchanted || mat == Material.ENCHANTED_BOOK)) {
                return def.id();
            }
            if (def.matchEdible() && mat.isEdible()) {
                return def.id();
            }
            if (def.matchBlocks() && mat.isBlock()) {
                return def.id();
            }
        }
        return fallbackId;
    }

    public boolean matchesFilter(String listingCategoryId, String selectedCategoryId) {
        if (selectedCategoryId == null || selectedCategoryId.equalsIgnoreCase("all")) {
            return true;
        }
        return selectedCategoryId.equalsIgnoreCase(listingCategoryId);
    }
}
