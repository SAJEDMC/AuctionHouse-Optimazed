package com.sajedmc.auctionhouse.utils;

import com.sajedmc.auctionhouse.config.ConfigManager;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Plays configured GUI and auction sounds safely on the player's entity scheduler.
 */
public final class SoundUtil {

    private SoundUtil() {
    }

    public static void play(Player player, ConfigManager config, String key) {
        if (player == null || !config.isSoundsEnabled()) {
            return;
        }
        ConfigurationSection section = config.getSoundsConfig().getConfigurationSection("sounds." + key);
        if (section == null) {
            return;
        }
        String soundName = section.getString("sound", "");
        if (soundName.isEmpty()) {
            return;
        }
        float volume = (float) section.getDouble("volume", 0.8);
        float pitch = (float) section.getDouble("pitch", 1.0);

        Sound sound = resolveSound(soundName);
        if (sound != null) {
            player.playSound(player.getLocation(), sound, volume, pitch);
        }
    }

    private static Sound resolveSound(String raw) {
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace('_', '.');
        try {
            Sound byKey = Registry.SOUNDS.get(org.bukkit.NamespacedKey.minecraft(normalized));
            if (byKey != null) {
                return byKey;
            }
        } catch (IllegalArgumentException ignored) {
        }
        // Fallback: try direct match ignoring case on Registry keys
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        for (Sound s : Registry.SOUNDS) {
            org.bukkit.NamespacedKey nsKey = Registry.SOUNDS.getKey(s);
            if (nsKey != null) {
                String keyName = nsKey.getKey().toUpperCase(Locale.ROOT).replace('.', '_');
                if (keyName.equals(upper)) {
                    return s;
                }
            }
        }
        return null;
    }
}
