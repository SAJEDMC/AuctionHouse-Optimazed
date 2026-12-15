package com.sajedmc.auctionhouse.economy;

import com.sajedmc.auctionhouse.config.ConfigManager;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/**
 * Computes seller and buyer taxes factoring global rates, per-currency overrides,
 * exempt categories/currencies, permission tiers, and min/max clamping.
 */
public final class TaxCalculator {

    private final ConfigManager config;

    public TaxCalculator(ConfigManager config) {
        this.config = config;
    }

    public double calculateSellerTax(Player seller, double price, CurrencyDefinition currency, String categoryId) {
        if (!isTaxApplicable(seller, currency, categoryId)) {
            return 0.0;
        }
        double globalRate = config.getTaxesConfig().getDouble("taxes.global-rate-percent", 0.0);
        double rate = config.getTaxesConfig().getDouble("taxes.seller-rate-percent", 5.0);
        if (currency != null && currency.getSellerTaxOverride() >= 0.0) {
            rate = currency.getSellerTaxOverride();
        }
        if (seller != null) {
            rate = resolveTierRate(seller, "seller-rate-percent", rate);
        }
        return clampAndRound(price * Math.max(0.0, rate + globalRate) / 100.0);
    }

    public double calculateBuyerTax(Player buyer, double price, CurrencyDefinition currency, String categoryId) {
        if (!isTaxApplicable(buyer, currency, categoryId)) {
            return 0.0;
        }
        double globalRate = config.getTaxesConfig().getDouble("taxes.global-rate-percent", 0.0);
        double rate = config.getTaxesConfig().getDouble("taxes.buyer-rate-percent", 2.0);
        if (currency != null && currency.getBuyerTaxOverride() >= 0.0) {
            rate = currency.getBuyerTaxOverride();
        }
        if (buyer != null) {
            rate = resolveTierRate(buyer, "buyer-rate-percent", rate);
        }
        return clampAndRound(price * Math.max(0.0, rate + globalRate) / 100.0);
    }

    private boolean isTaxApplicable(Player player, CurrencyDefinition currency, String categoryId) {
        if (!config.getTaxesConfig().getBoolean("taxes.enabled", true)) {
            return false;
        }
        if (player != null && player.hasPermission("auctionhouse.bypass.taxes")) {
            return false;
        }
        if (currency != null && !currency.isTaxEnabled()) {
            return false;
        }
        if (currency != null) {
            List<String> exemptCurrencies = config.getTaxesConfig().getStringList("taxes.exempt-currencies");
            for (String ex : exemptCurrencies) {
                if (ex.equalsIgnoreCase(currency.getId())) {
                    return false;
                }
            }
        }
        if (categoryId != null) {
            List<String> exemptCats = config.getTaxesConfig().getStringList("taxes.exempt-categories");
            for (String ex : exemptCats) {
                if (ex.equalsIgnoreCase(categoryId.toLowerCase(Locale.ROOT))) {
                    return false;
                }
            }
        }
        return true;
    }

    private double resolveTierRate(Player player, String key, double currentBest) {
        ConfigurationSection tiers = config.getTaxesConfig().getConfigurationSection("taxes.permission-tiers");
        if (tiers == null) {
            return currentBest;
        }
        double best = currentBest;
        for (String tierKey : tiers.getKeys(false)) {
            ConfigurationSection tier = tiers.getConfigurationSection(tierKey);
            if (tier == null) continue;
            String perm = tier.getString("permission", "");
            if (!perm.isEmpty() && player.hasPermission(perm) && tier.contains(key)) {
                best = Math.min(best, tier.getDouble(key));
            }
        }
        return best;
    }

    private double clampAndRound(double rawTax) {
        if (rawTax <= 0.0) return 0.0;
        double min = config.getTaxesConfig().getDouble("taxes.min-tax", 0.0);
        double max = config.getTaxesConfig().getDouble("taxes.max-tax", 50000.0);
        double clamped = Math.max(min, Math.min(max, rawTax));
        return Math.round(clamped * 100.0) / 100.0;
    }
}
