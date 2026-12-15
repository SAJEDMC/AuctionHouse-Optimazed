package com.sajedmc.auctionhouse.gui;

import com.sajedmc.auctionhouse.utils.MessageUtil;
import net.kyori.adventure.text.Component;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Shared GUI construction helpers for YAML-backed inventories, buttons, fillers, and MiniMessage lore.
 */
public final class GuiHelper {

    private GuiHelper() {
    }

    public static Inventory createInventory(AuctionMenuHolder holder, FileConfiguration cfg, Map<String, String> titlePlaceholders) {
        int size = normalizeSize(cfg.getInt("size", 54));
        String titleRaw = cfg.getString("title", "AuctionHouse");
        Inventory inv = Bukkit.createInventory(holder, size, MessageUtil.parse(titleRaw, titlePlaceholders));
        holder.setInventory(inv);
        applyFiller(inv, cfg);
        return inv;
    }

    public static int normalizeSize(int raw) {
        int clamped = Math.max(9, Math.min(54, raw));
        return ((clamped + 8) / 9) * 9;
    }

    public static void applyFiller(Inventory inv, FileConfiguration cfg) {
        if (!cfg.getBoolean("filler.enabled", true)) {
            return;
        }
        Material mat = Material.matchMaterial(cfg.getString("filler.material", "GRAY_STAINED_GLASS_PANE"));
        if (mat == null || mat.isAir()) {
            mat = Material.GRAY_STAINED_GLASS_PANE;
        }
        ItemStack pane = new ItemStack(mat);
        ItemMeta meta = pane.getItemMeta();
        if (meta != null) {
            meta.displayName(MessageUtil.parse(cfg.getString("filler.name", " ")));
            pane.setItemMeta(meta);
        }
        for (int i = 0; i < inv.getSize(); i++) {
            inv.setItem(i, pane);
        }
    }

    public static int placeConfiguredButton(
            Inventory inv,
            FileConfiguration cfg,
            String buttonKey,
            Map<String, String> placeholders
    ) {
        ConfigurationSection sec = cfg.getConfigurationSection("buttons." + buttonKey);
        if (sec == null) {
            return -1;
        }
        int slot = sec.getInt("slot", -1);
        if (slot < 0 || slot >= inv.getSize()) {
            return -1;
        }
        Material mat = Material.matchMaterial(sec.getString("material", "STONE"));
        if (mat == null || mat.isAir()) {
            mat = Material.STONE;
        }
        ItemStack icon = new ItemStack(mat);
        ItemMeta meta = icon.getItemMeta();
        if (meta != null) {
            meta.displayName(MessageUtil.parse(sec.getString("name", buttonKey), placeholders));
            List<String> loreRaw = sec.getStringList("lore");
            if (!loreRaw.isEmpty()) {
                List<Component> lore = new ArrayList<>(loreRaw.size());
                for (String line : loreRaw) {
                    lore.add(MessageUtil.parse(line, placeholders));
                }
                meta.lore(lore);
            }
            applyConfiguredHeadTexture(meta, sec.getString("texture"));
            icon.setItemMeta(meta);
        }
        inv.setItem(slot, icon);
        return slot;
    }

    /**
     * Applies a Base64-encoded Mojang textures property to a configured PLAYER_HEAD.
     * The texture value is taken directly from the corresponding inventory YAML file.
     */
    private static void applyConfiguredHeadTexture(ItemMeta meta, String textureValue) {
        if (!(meta instanceof SkullMeta skullMeta) || textureValue == null || textureValue.isBlank()) {
            return;
        }

        String texture = textureValue.trim();
        UUID profileId = UUID.nameUUIDFromBytes(texture.getBytes(StandardCharsets.UTF_8));
        PlayerProfile profile = Bukkit.createProfile(profileId, "AuctionHouse");
        profile.setProperty(new ProfileProperty("textures", texture));
        skullMeta.setPlayerProfile(profile);
    }

    public static ItemStack createButton(Material material, String name, List<String> loreLines, Map<String, String> placeholders) {
        ItemStack icon = new ItemStack(material == null || material.isAir() ? Material.STONE : material);
        ItemMeta meta = icon.getItemMeta();
        if (meta != null) {
            meta.displayName(MessageUtil.parse(name, placeholders));
            if (loreLines != null && !loreLines.isEmpty()) {
                List<Component> lore = new ArrayList<>(loreLines.size());
                for (String line : loreLines) {
                    lore.add(MessageUtil.parse(line, placeholders));
                }
                meta.lore(lore);
            }
            icon.setItemMeta(meta);
        }
        return icon;
    }
}
