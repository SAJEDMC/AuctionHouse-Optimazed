package com.sajedmc.auctionhouse.economy;

import java.text.DecimalFormat;

/**
 * Configuration model for a single auction currency bound to an {@link EconomyProvider}.
 */
public final class CurrencyDefinition {

    private final String id;
    private final boolean enabled;
    private final String providerId;
    private final String providerCurrencyId;
    private final String itemMaterial;
    private final String displayName;
    private final String symbol;
    private final String format;
    private final int decimals;
    private final double minPrice;
    private final double maxPrice;
    private final boolean taxEnabled;
    private final double sellerTaxOverride;
    private final double buyerTaxOverride;

    public CurrencyDefinition(
            String id,
            boolean enabled,
            String providerId,
            String providerCurrencyId,
            String itemMaterial,
            String displayName,
            String symbol,
            String format,
            int decimals,
            double minPrice,
            double maxPrice,
            boolean taxEnabled,
            double sellerTaxOverride,
            double buyerTaxOverride
    ) {
        this.id = id;
        this.enabled = enabled;
        this.providerId = providerId;
        this.providerCurrencyId = providerCurrencyId;
        this.itemMaterial = itemMaterial;
        this.displayName = displayName;
        this.symbol = symbol;
        this.format = format;
        this.decimals = decimals;
        this.minPrice = minPrice;
        this.maxPrice = maxPrice;
        this.taxEnabled = taxEnabled;
        this.sellerTaxOverride = sellerTaxOverride;
        this.buyerTaxOverride = buyerTaxOverride;
    }

    public String getId() { return id; }
    public boolean isEnabled() { return enabled; }
    public String getProviderId() { return providerId; }
    public String getProviderCurrencyId() { return providerCurrencyId; }
    public String getItemMaterial() { return itemMaterial; }
    public String getDisplayName() { return displayName; }
    public String getSymbol() { return symbol; }
    public String getFormat() { return format; }
    public int getDecimals() { return decimals; }
    public double getMinPrice() { return minPrice; }
    public double getMaxPrice() { return maxPrice; }
    public boolean isTaxEnabled() { return taxEnabled; }
    public double getSellerTaxOverride() { return sellerTaxOverride; }
    public double getBuyerTaxOverride() { return buyerTaxOverride; }

    public String formatAmount(double amount) {
        String pattern = decimals <= 0 ? "#,##0" : "#,##0." + "0".repeat(decimals);
        String formattedNum = new DecimalFormat(pattern).format(amount);
        return format.replace("{amount}", formattedNum);
    }
}
