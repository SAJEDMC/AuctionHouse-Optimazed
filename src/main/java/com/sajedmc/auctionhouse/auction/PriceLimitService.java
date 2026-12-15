package com.sajedmc.auctionhouse.auction;

import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/**
 * Validates listing and unit prices against global, currency, and per-material limits.
 */
public final class PriceLimitService {

    private final ConfigManager config;

    public PriceLimitService(ConfigManager config) {
        this.config = config;
    }

    public ValidationResult validatePrice(Material material, CurrencyDefinition currency, double totalPrice, int amount) {
        if (amount <= 0) {
            return ValidationResult.fail(0.0, 0.0, "Quantity must be positive");
        }
        if (Double.isNaN(totalPrice) || Double.isInfinite(totalPrice) || totalPrice <= 0.0) {
            return ValidationResult.fail(getEffectiveMin(material, currency), getEffectiveMax(material, currency), "Price must be a finite positive number");
        }
        double min = getEffectiveMin(material, currency);
        double max = getEffectiveMax(material, currency);

        if (totalPrice < min || totalPrice > max) {
            return ValidationResult.fail(min, max, "Price outside allowed bounds");
        }
        double unitPrice = totalPrice / amount;
        if (Double.isNaN(unitPrice) || Double.isInfinite(unitPrice) || unitPrice <= 0.0) {
            return ValidationResult.fail(min, max, "Unit price is invalid");
        }
        return ValidationResult.ok(min, max);
    }

    public double computeBulkTotalPrice(double unitPrice, int totalItems) {
        if (Double.isNaN(unitPrice) || Double.isInfinite(unitPrice) || unitPrice <= 0.0 || totalItems <= 0) {
            return -1.0;
        }
        double total = unitPrice * totalItems;
        if (Double.isNaN(total) || Double.isInfinite(total) || total <= 0.0) {
            return -1.0;
        }
        return Math.round(total * 100.0) / 100.0;
    }

    public double getEffectiveMin(Material material, CurrencyDefinition currency) {
        double min = config.getConfig().getDouble("price-limits.global-min", 1.0);
        if (currency != null && currency.getMinPrice() > 0) {
            min = Math.max(min, currency.getMinPrice());
        }
        if (material != null) {
            ConfigurationSection sec = config.getConfig().getConfigurationSection("price-limits.materials." + material.name());
            if (sec != null && sec.contains("min")) {
                min = Math.max(min, sec.getDouble("min"));
            }
        }
        return min;
    }

    public double getEffectiveMax(Material material, CurrencyDefinition currency) {
        double max = config.getConfig().getDouble("price-limits.global-max", 100_000_000.0);
        if (currency != null && currency.getMaxPrice() > 0) {
            max = Math.min(max, currency.getMaxPrice());
        }
        if (material != null) {
            ConfigurationSection sec = config.getConfig().getConfigurationSection("price-limits.materials." + material.name());
            if (sec != null && sec.contains("max")) {
                max = Math.min(max, sec.getDouble("max"));
            }
        }
        return max;
    }

    public record ValidationResult(boolean valid, double minAllowed, double maxAllowed, String reason) {
        public static ValidationResult ok(double min, double max) {
            return new ValidationResult(true, min, max, "");
        }

        public static ValidationResult fail(double min, double max, String reason) {
            return new ValidationResult(false, min, max, reason);
        }
    }
}
