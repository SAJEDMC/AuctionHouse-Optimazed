package com.sajedmc.auctionhouse;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sajedmc.auctionhouse.auction.PlayerLimitService;
import com.sajedmc.auctionhouse.auction.PriceLimitService;
import com.sajedmc.auctionhouse.cache.AuctionCache;
import com.sajedmc.auctionhouse.cache.RedisSyncManager;
import com.sajedmc.auctionhouse.categories.CategoryManager;
import com.sajedmc.auctionhouse.commands.AuctionCommand;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;
import com.sajedmc.auctionhouse.database.DatabaseManager;
import com.sajedmc.auctionhouse.database.SqlAuctionRepository;
import com.sajedmc.auctionhouse.economy.EconomyRegistry;
import com.sajedmc.auctionhouse.economy.TaxCalculator;
import com.sajedmc.auctionhouse.economy.providers.*;
import com.sajedmc.auctionhouse.expiration.ExpirationService;
import com.sajedmc.auctionhouse.folia.SchedulerAdapter;
import com.sajedmc.auctionhouse.gui.GuiListener;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.integrations.PlaceholderApiHook;
import com.sajedmc.auctionhouse.integrations.ZAuctionHouseAdapter;
import com.sajedmc.auctionhouse.integrations.ZMenuHook;
import com.sajedmc.auctionhouse.migration.MigrationService;
import com.sajedmc.auctionhouse.migration.TestDataGenerator;
import com.sajedmc.auctionhouse.notifications.DiscordWebhookService;
import com.sajedmc.auctionhouse.notifications.NotificationService;
import com.sajedmc.auctionhouse.recovery.RecoveryService;
import com.sajedmc.auctionhouse.search.SearchService;
import com.sajedmc.auctionhouse.security.AntiDupeGuard;
import com.sajedmc.auctionhouse.security.ItemFilterService;
import com.sajedmc.auctionhouse.transaction.TransactionManager;
import com.sajedmc.auctionhouse.update.UpdateService;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.SQLException;
import java.util.List;

/**
 * Main entry point for AuctionHouse Optimazed.
 * Delegates all domain, database, economy, security, GUI, and command responsibilities to modular services.
 */
public class AuctionHouseOptimazed extends JavaPlugin {

    private ConfigManager configManager;
    private DebugLogger debugLogger;
    private SchedulerAdapter scheduler;
    private DatabaseManager databaseManager;
    private AuctionRepository repository;
    private AuctionCache cache;
    private RedisSyncManager redisSync;
    private EconomyRegistry economyRegistry;
    private TaxCalculator taxCalculator;
    private PriceLimitService priceLimits;
    private PlayerLimitService playerLimits;
    private ItemFilterService itemFilter;
    private AntiDupeGuard antiDupe;
    private CategoryManager categoryManager;
    private SearchService searchService;
    private DiscordWebhookService discordWebhook;
    private NotificationService notificationService;
    private RecoveryService recoveryService;
    private TransactionManager transactionManager;
    private ExpirationService expirationService;
    private ZMenuHook zMenuHook;
    private ZAuctionHouseAdapter zAuctionHouseAdapter;
    private MigrationService migrationService;
    private TestDataGenerator testDataGenerator;
    private GuiManager guiManager;
    private AuctionCommand auctionCommand;
    private UpdateService updateService;

    @Override
    public void onEnable() {
        this.configManager = new ConfigManager(this);
        this.configManager.loadAll();

        this.debugLogger = new DebugLogger(this, configManager);
        this.scheduler = new SchedulerAdapter(this);

        // Database initialization & migrations
        this.databaseManager = new DatabaseManager(this, configManager, debugLogger);
        try {
            this.databaseManager.initialize();
        } catch (SQLException ex) {
            getLogger().severe("Failed to initialize database: " + ex.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        this.repository = new SqlAuctionRepository(databaseManager, debugLogger);
        this.cache = new AuctionCache(configManager, repository);

        // Optional Redis multi-server sync
        this.redisSync = new RedisSyncManager(configManager, debugLogger);
        try {
            this.redisSync.initialize(event -> {
                debugLogger.debug(DebugLogger.Scope.REDIS, "Received Redis sync event " + event.eventType() + " for " + event.listingId());
                cache.invalidateListing(event.listingId());
                cache.refreshActiveListings();
            });
        } catch (Exception ex) {
            getLogger().warning("Redis initialization failed (continuing in local mode): " + ex.getMessage());
        }

        // Economy providers & currencies
        this.economyRegistry = new EconomyRegistry(configManager, debugLogger);
        registerBuiltInEconomyProviders();
        this.economyRegistry.reloadCurrencies();
        this.taxCalculator = new TaxCalculator(configManager);

        // Domain services
        this.priceLimits = new PriceLimitService(configManager);
        this.playerLimits = new PlayerLimitService(configManager);
        this.itemFilter = new ItemFilterService(configManager);
        this.antiDupe = new AntiDupeGuard(configManager);
        this.categoryManager = new CategoryManager(configManager);
        this.categoryManager.reload();
        this.searchService = new SearchService(categoryManager);

        // Notifications & Recovery
        this.discordWebhook = new DiscordWebhookService(configManager, scheduler, debugLogger);
        this.notificationService = new NotificationService(configManager, repository, scheduler, discordWebhook);
        this.recoveryService = new RecoveryService(configManager, repository, scheduler, notificationService, debugLogger);

        // Transaction Saga & Expiration
        this.transactionManager = new TransactionManager(
                configManager, repository, cache, redisSync, economyRegistry, taxCalculator,
                priceLimits, playerLimits, itemFilter, antiDupe, categoryManager,
                recoveryService, notificationService, scheduler, debugLogger
        );
        this.expirationService = new ExpirationService(
                configManager, repository, cache, redisSync, recoveryService, notificationService, scheduler, debugLogger
        );

        // Optional external integrations
        this.zMenuHook = new ZMenuHook(configManager);
        this.zAuctionHouseAdapter = new ZAuctionHouseAdapter(configManager, debugLogger);
        if (configManager.getConfig().getBoolean("integrations.placeholderapi.enabled", true)
                && Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PlaceholderApiHook(this, cache, economyRegistry).register();
            getLogger().info("Hooked into PlaceholderAPI (%ah_*%).");
        }

        // Migration & Admin Test Data Generator
        this.migrationService = new MigrationService(this, configManager, repository, cache, categoryManager);
        this.testDataGenerator = new TestDataGenerator(configManager, repository, cache, categoryManager, economyRegistry);

        // GUI & Listeners
        this.guiManager = new GuiManager(
                this, configManager, repository, cache, categoryManager, searchService,
                economyRegistry, taxCalculator, priceLimits, playerLimits, transactionManager,
                recoveryService, antiDupe, zMenuHook, scheduler, debugLogger
        );
        Bukkit.getPluginManager().registerEvents(new GuiListener(guiManager, notificationService), this);

        // Commands & Paper LifecycleEvents Brigadier alias registration (reflection-free)
        this.auctionCommand = new AuctionCommand(this, guiManager);
        PluginCommand cmd = getCommand("auctionhouse");
        if (cmd != null) {
            cmd.setExecutor(auctionCommand);
            cmd.setTabCompleter(auctionCommand);
        }
        registerConfiguredAliases();

        // Warm cache & start expiration sweep
        scheduler.runAsync(() -> cache.refreshActiveListings());
        expirationService.start();

        this.updateService = new UpdateService(this, scheduler);
        this.updateService.checkOnStartup();

        getLogger().info("AuctionHouse Optimazed v" + getPluginMeta().getVersion() + " enabled (" + databaseManager.getDatabaseType() + ").");
    }

    private void registerBuiltInEconomyProviders() {
        // Vault is a soft dependency. Do not load its API-linked classes when it is absent.
        // This allows servers without an economy plugin to use the rest of AuctionHouse safely.
        if (Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            try {
                // Keep the optional Vault API out of this class's linkage path. Some servers
                // do not install Vault at all, because it is declared as a soft dependency.
                Class<?> bootstrap = Class.forName(
                        "com.sajedmc.auctionhouse.economy.providers.VaultBootstrap",
                        true,
                        getClass().getClassLoader()
                );
                bootstrap.getMethod("register", EconomyRegistry.class).invoke(null, economyRegistry);
                if (!economyRegistry.getProvider("VAULT").map(provider -> provider.isAvailable()).orElse(false)) {
                    getLogger().warning("Vault is installed, but no Vault Economy service is registered. The 'money' currency is unavailable until an economy plugin (for example EssentialsX Economy) provides one.");
                }
            } catch (ReflectiveOperationException | LinkageError ex) {
                economyRegistry.registerProvider(new UnavailableEconomyProvider("VAULT", "Vault"));
                getLogger().warning("Vault is enabled but its Economy API could not be hooked: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
            }
        } else {
            economyRegistry.registerProvider(new UnavailableEconomyProvider("VAULT", "Vault"));
            getLogger().info("Vault was not found. The plugin will load normally; the default 'money' currency will become available when Vault and a Vault-compatible economy plugin are installed.");
        }
        economyRegistry.registerProvider(new PlayerPointsProvider());
        economyRegistry.registerProvider(new CoinsEngineProvider());
        economyRegistry.registerProvider(new TokenManagerProvider());
        economyRegistry.registerProvider(new GemsEconomyProvider());
        economyRegistry.registerProvider(new ExperienceEconomyProvider());
        economyRegistry.registerProvider(new ItemCurrencyProvider());
    }

    private void registerConfiguredAliases() {
        List<String> aliases = configManager.getAliasesConfig().getStringList("aliases");
        if (aliases.isEmpty()) {
            return;
        }
        try {
            getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
                Commands commands = event.registrar();
                for (String alias : aliases) {
                    if (alias == null || alias.isBlank()) continue;
                    String normalized = alias.trim().toLowerCase();
                    if (normalized.equals("auctionhouse") || normalized.equals("ah") || normalized.equals("auction")) {
                        continue; // Already declared in plugin.yml
                    }
                    LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(normalized)
                            .executes(ctx -> {
                                auctionCommand.execute(ctx.getSource().getSender(), new String[0]);
                                return 1;
                            })
                            .then(Commands.argument("args", StringArgumentType.greedyString())
                                    .executes(ctx -> {
                                        String raw = StringArgumentType.getString(ctx, "args");
                                        auctionCommand.execute(ctx.getSource().getSender(), raw.split("\\s+"));
                                        return 1;
                                    }));
                    commands.register(root.build(), "AuctionHouse Optimazed alias");
                }
            });
        } catch (Throwable ignored) {
            // MockBukkit or pre-lifecycle environments fall back cleanly to plugin.yml commands
        }
    }

    public void reloadPlugin() {
        configManager.loadAll();
        categoryManager.reload();
        economyRegistry.reloadCurrencies();
        cache.invalidateAll();
        scheduler.runAsync(() -> cache.refreshActiveListings());
    }

    @Override
    public void onDisable() {
        if (expirationService != null) expirationService.stop();
        if (scheduler != null) scheduler.cancelAllTasks();
        if (redisSync != null) redisSync.shutdown();
        if (databaseManager != null) databaseManager.shutdown();
        getLogger().info("AuctionHouse Optimazed disabled cleanly.");
    }

    public ConfigManager getConfigManager() { return configManager; }
    public DebugLogger getDebugLogger() { return debugLogger; }
    public SchedulerAdapter getScheduler() { return scheduler; }
    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public AuctionRepository getRepository() { return repository; }
    public AuctionCache getCache() { return cache; }
    public RedisSyncManager getRedisSync() { return redisSync; }
    public EconomyRegistry getEconomyRegistry() { return economyRegistry; }
    public TaxCalculator getTaxCalculator() { return taxCalculator; }
    public PriceLimitService getPriceLimits() { return priceLimits; }
    public PlayerLimitService getPlayerLimits() { return playerLimits; }
    public ItemFilterService getItemFilter() { return itemFilter; }
    public AntiDupeGuard getAntiDupe() { return antiDupe; }
    public CategoryManager getCategoryManager() { return categoryManager; }
    public SearchService getSearchService() { return searchService; }
    public RecoveryService getRecoveryService() { return recoveryService; }
    public TransactionManager getTransactionManager() { return transactionManager; }
    public ZMenuHook getZMenuHook() { return zMenuHook; }
    public ZAuctionHouseAdapter getZAuctionHouseAdapter() { return zAuctionHouseAdapter; }
    public MigrationService getMigrationService() { return migrationService; }
    public TestDataGenerator getTestDataGenerator() { return testDataGenerator; }
    public GuiManager getGuiManager() { return guiManager; }
    public UpdateService getUpdateService() { return updateService; }
}
