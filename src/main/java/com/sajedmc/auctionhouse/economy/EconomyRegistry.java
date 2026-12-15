package com.sajedmc.auctionhouse.economy;

import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import org.bukkit.configuration.ConfigurationSection;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dynamic registry for economy providers and configured multi-currency definitions.
 */
public final class EconomyRegistry {

    private final ConfigManager config;
    private final DebugLogger logger;
    private final Map<String, EconomyProvider> providers = new ConcurrentHashMap<>();
    private final Map<String, CurrencyDefinition> currencies = new LinkedHashMap<>();
    private String defaultCurrencyId = "money";

    public EconomyRegistry(ConfigManager config, DebugLogger logger) {
        this.config = config;
        this.logger = logger;
    }

    public void registerProvider(EconomyProvider provider) {
        if (provider == null || provider.getId() == null) {
            return;
        }
        String key = provider.getId().toUpperCase(Locale.ROOT);
        providers.put(key, provider);
        logger.debug(DebugLogger.Scope.ECONOMY, "Registered economy provider: " + key + " (available=" + provider.isAvailable() + ")");
    }

    public Optional<EconomyProvider> getProvider(String providerId) {
        if (providerId == null) return Optional.empty();
        return Optional.ofNullable(providers.get(providerId.toUpperCase(Locale.ROOT)));
    }

    public Map<String, EconomyProvider> getRegisteredProviders() {
        return Collections.unmodifiableMap(providers);
    }

    public void reloadCurrencies() {
        currencies.clear();
        this.defaultCurrencyId = config.getEconomyConfig().getString("default-currency", "money").toLowerCase(Locale.ROOT);
        ConfigurationSection section = config.getEconomyConfig().getConfigurationSection("currencies");
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection c = section.getConfigurationSection(id);
            if (c == null) continue;
            CurrencyDefinition def = new CurrencyDefinition(
                    id.toLowerCase(Locale.ROOT),
                    c.getBoolean("enabled", true),
                    c.getString("provider", "VAULT").toUpperCase(Locale.ROOT),
                    c.getString("provider-currency-id", id),
                    c.getString("item-material", "EMERALD"),
                    c.getString("display-name", id),
                    c.getString("symbol", "$"),
                    c.getString("format", "{amount}"),
                    c.getInt("decimals", 2),
                    c.getDouble("min-price", 1.0),
                    c.getDouble("max-price", 100_000_000.0),
                    c.getBoolean("tax-enabled", true),
                    c.getDouble("seller-tax-override", -1.0),
                    c.getDouble("buyer-tax-override", -1.0)
            );
            currencies.put(def.getId(), def);
        }
    }

    public Optional<CurrencyDefinition> getCurrency(String currencyId) {
        if (currencyId == null || currencyId.isEmpty()) {
            return getDefaultCurrency();
        }
        return Optional.ofNullable(currencies.get(currencyId.toLowerCase(Locale.ROOT)));
    }

    public Optional<CurrencyDefinition> getDefaultCurrency() {
        CurrencyDefinition def = currencies.get(defaultCurrencyId);
        if (def != null) return Optional.of(def);
        return currencies.values().stream().filter(CurrencyDefinition::isEnabled).findFirst();
    }

    public List<CurrencyDefinition> getAvailableCurrencies() {
        List<CurrencyDefinition> list = new ArrayList<>();
        for (CurrencyDefinition def : currencies.values()) {
            if (!def.isEnabled()) continue;
            EconomyProvider provider = providers.get(def.getProviderId());
            if (provider != null && provider.isAvailable()) {
                list.add(def);
            }
        }
        return list;
    }

    public Optional<EconomyProvider> resolveAvailableProvider(String currencyId) {
        return getCurrency(currencyId)
                .filter(CurrencyDefinition::isEnabled)
                .flatMap(def -> getProvider(def.getProviderId()))
                .filter(EconomyProvider::isAvailable);
    }

    public String format(String currencyId, double amount) {
        return getCurrency(currencyId)
                .map(def -> def.formatAmount(amount))
                .orElse(String.format(Locale.US, "%.2f", amount));
    }
}
