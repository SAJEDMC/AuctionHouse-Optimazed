package com.sajedmc.auctionhouse.integrations;

import com.sajedmc.auctionhouse.cache.AuctionCache;
import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import com.sajedmc.auctionhouse.economy.EconomyProvider;
import com.sajedmc.auctionhouse.economy.EconomyRegistry;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/**
 * PlaceholderAPI expansion exposing %ah_*% placeholders.
 */
public final class PlaceholderApiHook extends PlaceholderExpansion {

    private final Plugin plugin;
    private final AuctionCache cache;
    private final EconomyRegistry economyRegistry;

    public PlaceholderApiHook(Plugin plugin, AuctionCache cache, EconomyRegistry economyRegistry) {
        this.plugin = plugin;
        this.cache = cache;
        this.economyRegistry = economyRegistry;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "ah";
    }

    @Override
    public @NotNull String getAuthor() {
        return "sajedmc";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        switch (params.toLowerCase()) {
            case "active_listings":
                return String.valueOf(cache.getCachedActiveCount());
            case "currency":
                return economyRegistry.getDefaultCurrency().map(CurrencyDefinition::getDisplayName).orElse("Money");
            case "version":
                return getVersion();
            default:
                break;
        }

        if (player == null) {
            return "0";
        }

        AuctionCache.CachedPlayerStats stats = cache.getPlayerStats(player.getUniqueId());
        return switch (params.toLowerCase()) {
            case "player_listings" -> String.valueOf(stats.activeListings());
            case "player_sales" -> String.valueOf(stats.totalSales());
            case "player_purchases" -> String.valueOf(stats.totalPurchases());
            case "pending_returns" -> String.valueOf(stats.pendingReturns());
            case "balance" -> {
                Optional<CurrencyDefinition> def = economyRegistry.getDefaultCurrency();
                if (def.isEmpty()) yield "0";
                Optional<EconomyProvider> prov = economyRegistry.resolveAvailableProvider(def.get().getId());
                if (prov.isEmpty()) yield "0";
                double bal = prov.get().getBalance(player.getUniqueId(), def.get().getProviderCurrencyId());
                yield def.get().formatAmount(bal);
            }
            default -> null;
        };
    }
}
