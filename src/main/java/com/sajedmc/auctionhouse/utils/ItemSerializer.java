package com.sajedmc.auctionhouse.utils;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.block.ShulkerBox;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Lossless Paper ItemStack serialization using {@link ItemStack#serializeAsBytes()}
 * with optional GZIP compression, SHA-256 integrity hashing, and safe Shulker Box inspection.
 */
public final class ItemSerializer {

    private ItemSerializer() {
    }

    public static String serialize(ItemStack item, boolean compress) {
        if (item == null || item.getType().isAir()) {
            throw new IllegalArgumentException("Cannot serialize null or AIR item");
        }
        byte[] raw = item.serializeAsBytes();
        if (!compress) {
            return "RAW:" + Base64.getEncoder().encodeToString(raw);
        }
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
            gzip.write(raw);
            gzip.finish();
            return "GZ:" + Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to compress serialized ItemStack", ex);
        }
    }

    public static ItemStack deserialize(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            throw new IllegalArgumentException("Encoded item string is empty");
        }
        byte[] rawBytes;
        if (encoded.startsWith("GZ:")) {
            byte[] compressed = Base64.getDecoder().decode(encoded.substring(3));
            try (ByteArrayInputStream bais = new ByteArrayInputStream(compressed);
                 GZIPInputStream gzip = new GZIPInputStream(bais);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int read;
                while ((read = gzip.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                rawBytes = out.toByteArray();
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to decompress serialized ItemStack", ex);
            }
        } else if (encoded.startsWith("RAW:")) {
            rawBytes = Base64.getDecoder().decode(encoded.substring(4));
        } else {
            rawBytes = Base64.getDecoder().decode(encoded);
        }
        return ItemStack.deserializeBytes(rawBytes);
    }

    public static String computeIntegrityHash(ItemStack item) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = item.serializeAsBytes();
            byte[] hash = digest.digest(bytes);
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String computeHashFromEncoded(String encoded) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(encoded.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String extractDisplayName(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return "Air";
        }
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            Component comp = meta.displayName();
            if (comp != null) {
                String plain = MessageUtil.toPlainText(comp);
                if (!plain.isBlank()) {
                    return plain;
                }
            }
        }
        return prettifyMaterial(item.getType());
    }

    public static String prettifyMaterial(Material material) {
        String[] parts = material.name().toLowerCase().split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    public static boolean isShulkerBox(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        return item.getType().name().endsWith("SHULKER_BOX") && item.getItemMeta() instanceof BlockStateMeta;
    }

    /**
     * Returns defensive clones of all 27 slots inside a Shulker Box without mutating the source item.
     */
    public static List<ItemStack> extractShulkerContents(ItemStack item) {
        if (!isShulkerBox(item)) {
            return Collections.emptyList();
        }
        ItemMeta meta = item.getItemMeta();
        if (!(meta instanceof BlockStateMeta blockStateMeta)) {
            return Collections.emptyList();
        }
        BlockState state = blockStateMeta.getBlockState();
        if (!(state instanceof ShulkerBox shulkerBox)) {
            return Collections.emptyList();
        }
        ItemStack[] contents = shulkerBox.getInventory().getContents();
        ItemStack[] cloned = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            cloned[i] = contents[i] != null ? contents[i].clone() : null;
        }
        return java.util.Arrays.asList(cloned);
    }
}
