package com.sajedmc.auctionhouse.gui;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.PlayerLimitService;
import com.sajedmc.auctionhouse.auction.PriceLimitService;
import com.sajedmc.auctionhouse.cache.AuctionCache;
import com.sajedmc.auctionhouse.categories.CategoryManager;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;
import com.sajedmc.auctionhouse.economy.EconomyRegistry;
import com.sajedmc.auctionhouse.economy.TaxCalculator;
import com.sajedmc.auctionhouse.folia.SchedulerAdapter;
import com.sajedmc.auctionhouse.gui.menus.*;
import com.sajedmc.auctionhouse.integrations.ZMenuHook;
import com.sajedmc.auctionhouse.recovery.RecoveryService;
import com.sajedmc.auctionhouse.search.SearchService;
import com.sajedmc.auctionhouse.security.AntiDupeGuard;
import com.sajedmc.auctionhouse.transaction.TransactionManager;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central GUI coordinator routing between internal Paper GUIs and optional zMenu integration.
 */
public final class GuiManager {

    private final Plugin plugin;
    private final ConfigManager config;
    private final AuctionRepository repository;
    private final AuctionCache cache;
    private final CategoryManager categoryManager;
    private final SearchService searchService;
    private final EconomyRegistry economyRegistry;
    private final TaxCalculator taxCalculator;
    private final PriceLimitService priceLimits;
    private final PlayerLimitService playerLimits;
    private final TransactionManager transactionManager;
    private final RecoveryService recoveryService;
    private final AntiDupeGuard antiDupe;
    private final ZMenuHook zMenuHook;
    private final SchedulerAdapter scheduler;
    private final DebugLogger logger;

    private final Map<UUID, PlayerMenuSession> sessions = new ConcurrentHashMap<>();

    private final MainAuctionMenu mainAuctionMenu;
    private final CategoriesMenu categoriesMenu;
    private final SearchMenu searchMenu;
    private final ConfirmBuyMenu confirmBuyMenu;
    private final ConfirmSellMenu confirmSellMenu;
    private final QuantitySelectMenu quantitySelectMenu;
    private final BulkSellMenu bulkSellMenu;
    private final ShulkerPreviewMenu shulkerPreviewMenu;
    private final PlayerListingsMenu playerListingsMenu;
    private final RecoveryMenu recoveryMenu;
    private final HistoryMenu historyMenu;
    private final AdminMenu adminMenu;

    public GuiManager(
            Plugin plugin,
            ConfigManager config,
            AuctionRepository repository,
            AuctionCache cache,
            CategoryManager categoryManager,
            SearchService searchService,
            EconomyRegistry economyRegistry,
            TaxCalculator taxCalculator,
            PriceLimitService priceLimits,
            PlayerLimitService playerLimits,
            TransactionManager transactionManager,
            RecoveryService recoveryService,
            AntiDupeGuard antiDupe,
            ZMenuHook zMenuHook,
            SchedulerAdapter scheduler,
            DebugLogger logger
    ) {
        this.plugin = plugin;
        this.config = config;
        this.repository = repository;
        this.cache = cache;
        this.categoryManager = categoryManager;
        this.searchService = searchService;
        this.economyRegistry = economyRegistry;
        this.taxCalculator = taxCalculator;
        this.priceLimits = priceLimits;
        this.playerLimits = playerLimits;
        this.transactionManager = transactionManager;
        this.recoveryService = recoveryService;
        this.antiDupe = antiDupe;
        this.zMenuHook = zMenuHook;
        this.scheduler = scheduler;
        this.logger = logger;

        this.mainAuctionMenu = new MainAuctionMenu(this);
        this.categoriesMenu = new CategoriesMenu(this);
        this.searchMenu = new SearchMenu(this);
        this.confirmBuyMenu = new ConfirmBuyMenu(this);
        this.confirmSellMenu = new ConfirmSellMenu(this);
        this.quantitySelectMenu = new QuantitySelectMenu(this);
        this.bulkSellMenu = new BulkSellMenu(this);
        this.shulkerPreviewMenu = new ShulkerPreviewMenu(this);
        this.playerListingsMenu = new PlayerListingsMenu(this);
        this.recoveryMenu = new RecoveryMenu(this);
        this.historyMenu = new HistoryMenu(this);
        this.adminMenu = new AdminMenu(this);
    }

    public PlayerMenuSession getSession(UUID playerUuid) {
        return sessions.computeIfAbsent(playerUuid, ignored -> new PlayerMenuSession());
    }

    public void clearSession(UUID playerUuid) {
        sessions.remove(playerUuid);
    }

    public void openMainMenu(Player player) {
        if (zMenuHook.shouldPreferZMenuMain() && zMenuHook.openConfiguredMainMenu(player)) {
            return;
        }
        mainAuctionMenu.open(player);
    }

    public void openMainMenuInternal(Player player) {
        mainAuctionMenu.open(player);
    }

    public void openCategories(Player player) {
        categoriesMenu.open(player);
    }

    public void openSearch(Player player) {
        searchMenu.open(player);
    }

    public void openConfirmBuy(Player player, AuctionListing listing) {
        confirmBuyMenu.open(player, listing);
    }

    public void openConfirmSell(Player player, ItemStack itemTemplate, int amount, double price, String currencyId) {
        confirmSellMenu.open(player, itemTemplate, amount, price, currencyId);
    }

    public void openQuantitySelect(Player player, ItemStack handItem, double unitOrTotalPrice, String currencyId) {
        quantitySelectMenu.open(player, handItem, unitOrTotalPrice, currencyId);
    }

    public void openBulkSell(Player player, ItemStack template, double unitPrice, String currencyId) {
        bulkSellMenu.open(player, template, unitPrice, currencyId);
    }

    public void openShulkerPreview(Player player, AuctionListing listing, Runnable backAction) {
        shulkerPreviewMenu.open(player, listing, backAction);
    }

    public void openPlayerListings(Player player) {
        playerListingsMenu.open(player);
    }

    public void openRecoveryBox(Player player) {
        recoveryMenu.open(player);
    }

    public void openHistory(Player player) {
        historyMenu.open(player);
    }

    public void openAdmin(Player player) {
        adminMenu.open(player);
    }

    public Plugin getPlugin() { return plugin; }
    public ConfigManager getConfig() { return config; }
    public AuctionRepository getRepository() { return repository; }
    public AuctionCache getCache() { return cache; }
    public CategoryManager getCategoryManager() { return categoryManager; }
    public SearchService getSearchService() { return searchService; }
    public EconomyRegistry getEconomyRegistry() { return economyRegistry; }
    public TaxCalculator getTaxCalculator() { return taxCalculator; }
    public PriceLimitService getPriceLimits() { return priceLimits; }
    public PlayerLimitService getPlayerLimits() { return playerLimits; }
    public TransactionManager getTransactionManager() { return transactionManager; }
    public RecoveryService getRecoveryService() { return recoveryService; }
    public AntiDupeGuard getAntiDupe() { return antiDupe; }
    public ZMenuHook getZMenuHook() { return zMenuHook; }
    public SchedulerAdapter getScheduler() { return scheduler; }
    public DebugLogger getLogger() { return logger; }
}
