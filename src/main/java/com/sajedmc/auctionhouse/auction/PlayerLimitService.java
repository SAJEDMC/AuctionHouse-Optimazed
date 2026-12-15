package com.sajedmc.auctionhouse.auction;

import com.sajedmc.auctionhouse.config.ConfigManager;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

/**
 * Resolves per-player listing, quantity, total active value, and duration limits based on permissions.
 */
public final class PlayerLimitService {

    private final ConfigManager config;

    public PlayerLimitService(ConfigManager config) {
        this.config = config;
    }

    public PlayerLimits resolve(Player player) {
        if (player != null && player.hasPermission("auctionhouse.bypass.limits")) {
            return new PlayerLimits(Integer.MAX_VALUE, Integer.MAX_VALUE, Double.MAX_VALUE, getLongestDuration(player));
        }
        ConfigurationSection def = config.getPermissionsConfig().getConfigurationSection("limits.default");
        int maxListings = def != null ? def.getInt("max-listings", config.getConfig().getInt("listing.max-active-per-player", 10)) : 10;
        int maxQuantity = def != null ? def.getInt("max-quantity", config.getConfig().getInt("listing.max-quantity-per-listing", 64)) : 64;
        double maxTotalValue = def != null ? def.getDouble("max-total-value", config.getConfig().getDouble("listing.max-total-active-value", 100_000_000.0)) : 100_000_000.0;
        long duration = def != null ? def.getLong("duration-seconds", config.getConfig().getLong("listing.default-duration-seconds", 86400L)) : 86400L;

        ConfigurationSection tiers = config.getPermissionsConfig().getConfigurationSection("limits.tiers");
        if (player != null && tiers != null) {
            for (String tierKey : tiers.getKeys(false)) {
                ConfigurationSection tier = tiers.getConfigurationSection(tierKey);
                if (tier == null) continue;
                String perm = tier.getString("permission", "");
                if (!perm.isEmpty() && player.hasPermission(perm)) {
                    maxListings = Math.max(maxListings, tier.getInt("max-listings", maxListings));
                    maxQuantity = Math.max(maxQuantity, tier.getInt("max-quantity", maxQuantity));
                    maxTotalValue = Math.max(maxTotalValue, tier.getDouble("max-total-value", maxTotalValue));
                    duration = Math.max(duration, tier.getLong("duration-seconds", duration));
                }
            }
        }
        duration = Math.max(duration, getLongestDuration(player));
        return new PlayerLimits(maxListings, maxQuantity, maxTotalValue, duration);
    }

    public long resolveDurationForCategory(Player player, String categoryId) {
        long base = resolve(player).durationSeconds();
        if (categoryId != null && !categoryId.isEmpty()) {
            long catDuration = config.getConfig().getLong("expiration.category-durations." + categoryId, -1L);
            if (catDuration > 0) {
                return Math.max(base, catDuration);
            }
        }
        return base;
    }

    private long getLongestDuration(Player player) {
        long best = config.getConfig().getLong("listing.default-duration-seconds", 86400L);
        ConfigurationSection permDurations = config.getConfig().getConfigurationSection("expiration.permission-durations");
        if (player != null && permDurations != null) {
            for (String key : permDurations.getKeys(false)) {
                ConfigurationSection sec = permDurations.getConfigurationSection(key);
                if (sec == null) continue;
                String perm = sec.getString("permission", "");
                if (!perm.isEmpty() && player.hasPermission(perm)) {
                    best = Math.max(best, sec.getLong("duration-seconds", best));
                }
            }
        }
        return best;
    }

    public record PlayerLimits(int maxListings, int maxQuantity, double maxTotalValue, long durationSeconds) {
    }
}
