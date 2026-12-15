package com.sajedmc.auctionhouse.transaction;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.auction.PlayerLimitService;
import com.sajedmc.auctionhouse.auction.PriceLimitService;
import com.sajedmc.auctionhouse.cache.AuctionCache;
import com.sajedmc.auctionhouse.cache.RedisSyncManager;
import com.sajedmc.auctionhouse.categories.CategoryManager;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;
import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import com.sajedmc.auctionhouse.economy.EconomyProvider;
import com.sajedmc.auctionhouse.economy.EconomyRegistry;
import com.sajedmc.auctionhouse.economy.TaxCalculator;
import com.sajedmc.auctionhouse.folia.SchedulerAdapter;
import com.sajedmc.auctionhouse.history.PurchaseRecord;
import com.sajedmc.auctionhouse.notifications.NotificationService;
import com.sajedmc.auctionhouse.recovery.RecoveryService;
import com.sajedmc.auctionhouse.security.AntiDupeGuard;
import com.sajedmc.auctionhouse.security.ItemFilterService;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Crash-safe Transaction Saga & Anti-Dupe orchestrator for listing creation,
 * concurrent buying, cancellation, and admin saga recovery.
 */
public final class TransactionManager {

    private final ConfigManager config;
    private final AuctionRepository repository;
    private final AuctionCache cache;
    private final RedisSyncManager redis;
    private final EconomyRegistry economyRegistry;
    private final TaxCalculator taxCalculator;
    private final PriceLimitService priceLimits;
    private final PlayerLimitService playerLimits;
    private final ItemFilterService itemFilter;
    private final AntiDupeGuard antiDupe;
    private final CategoryManager categoryManager;
    private final RecoveryService recoveryService;
    private final NotificationService notifications;
    private final SchedulerAdapter scheduler;
    private final DebugLogger logger;

    public TransactionManager(
            ConfigManager config,
            AuctionRepository repository,
            AuctionCache cache,
            RedisSyncManager redis,
            EconomyRegistry economyRegistry,
            TaxCalculator taxCalculator,
            PriceLimitService priceLimits,
            PlayerLimitService playerLimits,
            ItemFilterService itemFilter,
            AntiDupeGuard antiDupe,
            CategoryManager categoryManager,
            RecoveryService recoveryService,
            NotificationService notifications,
            SchedulerAdapter scheduler,
            DebugLogger logger
    ) {
        this.config = config;
        this.repository = repository;
        this.cache = cache;
        this.redis = redis;
        this.economyRegistry = economyRegistry;
        this.taxCalculator = taxCalculator;
        this.priceLimits = priceLimits;
        this.playerLimits = playerLimits;
        this.itemFilter = itemFilter;
        this.antiDupe = antiDupe;
        this.categoryManager = categoryManager;
        this.recoveryService = recoveryService;
        this.notifications = notifications;
        this.scheduler = scheduler;
        this.logger = logger;
    }

    /**
     * Validates and creates an active auction listing, removing the exact item quantity from the seller first.
     */
    public CompletableFuture<ListingCreateResult> createListing(
            Player seller,
            ItemStack itemTemplate,
            int amount,
            double price,
            String currencyId
    ) {
        CompletableFuture<ListingCreateResult> future = new CompletableFuture<>();
        if (seller == null || itemTemplate == null || itemTemplate.getType().isAir() || amount <= 0) {
            future.complete(ListingCreateResult.fail("sell.no-item", Map.of()));
            return future;
        }

        // Item filter check (BLACKLIST / WHITELIST)
        ItemFilterService.FilterResult filterRes = itemFilter.evaluate(itemTemplate);
        if (!filterRes.allowed()) {
            String msgKey = config.getFilterMode() == ConfigManager.FilterMode.WHITELIST
                    ? "sell.not-whitelisted"
                    : "sell.blacklisted";
            future.complete(ListingCreateResult.fail(msgKey, Map.of()));
            return future;
        }

        Optional<CurrencyDefinition> currencyOpt = economyRegistry.getCurrency(currencyId);
        if (currencyOpt.isEmpty() || !currencyOpt.get().isEnabled()
                || economyRegistry.resolveAvailableProvider(currencyOpt.get().getId()).isEmpty()) {
            future.complete(ListingCreateResult.fail("sell.currency-unavailable", Map.of("currency", String.valueOf(currencyId))));
            return future;
        }
        CurrencyDefinition currency = currencyOpt.get();

        PriceLimitService.ValidationResult priceCheck = priceLimits.validatePrice(itemTemplate.getType(), currency, price, amount);
        if (!priceCheck.valid()) {
            future.complete(ListingCreateResult.fail("sell.invalid-price", Map.of(
                    "min", currency.formatAmount(priceCheck.minAllowed()),
                    "max", currency.formatAmount(priceCheck.maxAllowed())
            )));
            return future;
        }

        PlayerLimitService.PlayerLimits limits = playerLimits.resolve(seller);
        if (amount > limits.maxQuantity()) {
            future.complete(ListingCreateResult.fail("sell.invalid-quantity", Map.of("available", String.valueOf(limits.maxQuantity()))));
            return future;
        }

        String categoryId = categoryManager.classify(itemTemplate);
        long durationSeconds = playerLimits.resolveDurationForCategory(seller, categoryId);
        double sellerTax = taxCalculator.calculateSellerTax(seller, price, currency, categoryId);
        double netPayout = Math.max(0.0, price - sellerTax);

        // Execute inventory verification & removal safely on seller's EntityScheduler
        scheduler.runForEntity(seller, () -> {
            if (!seller.isOnline()) {
                future.complete(ListingCreateResult.fail("sell.cancelled-prepare", Map.of()));
                return;
            }
            if (!antiDupe.playerHasExactAmount(seller, itemTemplate, amount)) {
                future.complete(ListingCreateResult.fail("sell.invalid-quantity", Map.of("available", "0")));
                return;
            }

            // Prepare exact item clone with requested amount
            ItemStack listedStack = itemTemplate.clone();
            listedStack.setAmount(amount);

            String encoded = ItemSerializer.serialize(listedStack, config.getStorageConfig().getBoolean("storage.compress-nbt", true));
            int maxBytes = config.getConfig().getInt("security.max-item-nbt-bytes", 65536);
            if (encoded.length() > maxBytes) {
                future.complete(ListingCreateResult.fail("sell.blacklisted", Map.of()));
                return;
            }

            // Remove items atomically from seller before DB persistence
            if (!antiDupe.removeExactAmount(seller, itemTemplate, amount)) {
                future.complete(ListingCreateResult.fail("sell.invalid-quantity", Map.of("available", "0")));
                return;
            }

            UUID sellerUuid = seller.getUniqueId();
            String sellerName = seller.getName();

            scheduler.runAsync(() -> {
                try {
                    int currentCount = repository.countActiveListingsBySeller(sellerUuid);
                    if (currentCount >= limits.maxListings()) {
                        returnItemOnAbort(seller, listedStack, null, "LIMIT_REACHED");
                        future.complete(ListingCreateResult.fail("sell.limit-reached", Map.of("limit", String.valueOf(limits.maxListings()))));
                        return;
                    }
                    double currentTotalVal = repository.sumActiveValueBySeller(sellerUuid);
                    if (currentTotalVal + price > limits.maxTotalValue()) {
                        returnItemOnAbort(seller, listedStack, null, "VALUE_LIMIT_REACHED");
                        future.complete(ListingCreateResult.fail("sell.value-limit-reached", Map.of("max", currency.formatAmount(limits.maxTotalValue()))));
                        return;
                    }

                    long now = System.currentTimeMillis();
                    long expiresAt = now + (durationSeconds * 1000L);
                    UUID listingId = UUID.randomUUID();
                    String displayName = ItemSerializer.extractDisplayName(listedStack);
                    String hash = ItemSerializer.computeIntegrityHash(listedStack);

                    AuctionListing preparing = new AuctionListing(
                            listingId,
                            sellerUuid,
                            sellerName,
                            null,
                            null,
                            currency.getId(),
                            price,
                            amount,
                            encoded,
                            hash,
                            listedStack.getType().name(),
                            displayName,
                            categoryId,
                            ListingStatus.PREPARING,
                            now,
                            expiresAt,
                            now,
                            1L
                    );
                    repository.createListing(preparing);

                    boolean activated = repository.compareAndSetListingStatus(
                            listingId,
                            ListingStatus.PREPARING,
                            1L,
                            ListingStatus.ACTIVE,
                            null,
                            null,
                            now
                    );
                    if (!activated) {
                        throw new IllegalStateException("Failed to activate PREPARING listing " + listingId);
                    }
                    AuctionListing active = preparing.withTransition(ListingStatus.ACTIVE, null, null, now);
                    cache.putListing(active);

                    repository.insertTransactionLog(new TransactionLogEntry(
                            UUID.randomUUID(),
                            null,
                            listingId,
                            TransactionLogEntry.ActionType.LISTING_CREATE,
                            sellerUuid,
                            sellerName,
                            null,
                            null,
                            currency.getId(),
                            price,
                            sellerTax,
                            "ACTIVE",
                            "Listed " + amount + "x " + listedStack.getType().name(),
                            now
                    ));
                    logger.auditToFile("LISTING_CREATE", sellerName + " listed " + amount + "x " + listedStack.getType() + " for " + currency.formatAmount(price) + " [" + listingId + "]");
                    redis.publishEvent(RedisSyncManager.EventType.LISTING_CREATED, listingId);

                    notifications.getDiscord().sendEvent(
                            "listing-created",
                            "**" + sellerName + "** listed **" + amount + "x " + displayName + "**",
                            Map.of(
                                    "Price", currency.formatAmount(price),
                                    "Currency", currency.getDisplayName(),
                                    "Category", categoryId,
                                    "Listing ID", listingId.toString()
                            )
                    );

                    future.complete(ListingCreateResult.ok(active, sellerTax, netPayout));
                } catch (Exception ex) {
                    logger.debug(DebugLogger.Scope.LIFECYCLE, "Error creating listing: " + ex.getMessage());
                    returnItemOnAbort(seller, listedStack, null, "CREATE_ABORT");
                    future.complete(ListingCreateResult.fail("sell.cancelled-prepare", Map.of()));
                }
            });
        });

        return future;
    }

    private void returnItemOnAbort(Player seller, ItemStack stack, UUID listingId, String reason) {
        scheduler.runForEntity(seller, () -> recoveryService.deliverDirectOrQueue(seller, stack, listingId, reason));
    }

    /**
     * Executes an atomic, lock-protected, Saga-backed purchase of an active listing.
     */
    public CompletableFuture<PurchaseResult> purchaseListing(
            Player buyer,
            UUID listingId,
            String expectedCurrencyId,
            String idempotencyKey
    ) {
        CompletableFuture<PurchaseResult> future = new CompletableFuture<>();
        if (buyer == null || listingId == null) {
            future.complete(PurchaseResult.fail("buy.listing-unavailable", Map.of()));
            return future;
        }
        UUID buyerUuid = buyer.getUniqueId();
        String buyerName = buyer.getName();
        String idemKey = (idempotencyKey == null || idempotencyKey.isBlank())
                ? buyerUuid + ":" + listingId + ":" + UUID.randomUUID()
                : idempotencyKey;

        if (!antiDupe.tryBeginPlayerAction(buyerUuid)) {
            future.complete(PurchaseResult.fail("general.cooldown", Map.of()));
            return future;
        }

        scheduler.runAsync(() -> {
            String lockToken = null;
            try {
                // Idempotency check
                Optional<TransactionSaga> existingSaga = repository.findSagaByIdempotencyKey(idemKey);
                if (existingSaga.isPresent()) {
                    future.complete(PurchaseResult.fail("buy.listing-unavailable", Map.of()));
                    return;
                }

                lockToken = redis.acquireLock(listingId);
                if (lockToken == null) {
                    future.complete(PurchaseResult.fail("buy.listing-unavailable", Map.of()));
                    return;
                }

                Optional<AuctionListing> listingOpt = repository.findListingById(listingId);
                if (listingOpt.isEmpty()) {
                    cache.invalidateListing(listingId);
                    future.complete(PurchaseResult.fail("buy.listing-unavailable", Map.of()));
                    return;
                }
                AuctionListing listing = listingOpt.get();
                long now = System.currentTimeMillis();

                if (listing.getStatus() != ListingStatus.ACTIVE || listing.isExpired(now)) {
                    cache.invalidateListing(listingId);
                    future.complete(PurchaseResult.fail("buy.listing-unavailable", Map.of()));
                    return;
                }
                if (listing.getSellerUuid().equals(buyerUuid)) {
                    future.complete(PurchaseResult.fail("buy.cannot-buy-own", Map.of()));
                    return;
                }
                if (expectedCurrencyId != null && !listing.getCurrencyId().equalsIgnoreCase(expectedCurrencyId)) {
                    future.complete(PurchaseResult.fail("buy.currency-mismatch", Map.of("currency", listing.getCurrencyId())));
                    return;
                }
                if (!antiDupe.verifyListingIntegrity(listing)) {
                    future.complete(PurchaseResult.fail("buy.listing-unavailable", Map.of()));
                    return;
                }

                Optional<CurrencyDefinition> currencyOpt = economyRegistry.getCurrency(listing.getCurrencyId());
                Optional<EconomyProvider> providerOpt = economyRegistry.resolveAvailableProvider(listing.getCurrencyId());
                if (currencyOpt.isEmpty() || providerOpt.isEmpty()) {
                    future.complete(PurchaseResult.fail("sell.currency-unavailable", Map.of("currency", listing.getCurrencyId())));
                    return;
                }
                CurrencyDefinition currency = currencyOpt.get();
                EconomyProvider provider = providerOpt.get();

                double grossPrice = listing.getPrice();
                double buyerTax = taxCalculator.calculateBuyerTax(buyer, grossPrice, currency, listing.getCategoryId());
                double sellerTax = taxCalculator.calculateSellerTax(Bukkit.getPlayer(listing.getSellerUuid()), grossPrice, currency, listing.getCategoryId());
                double totalCharged = Math.round((grossPrice + buyerTax) * 100.0) / 100.0;
                double sellerPayout = Math.max(0.0, Math.round((grossPrice - sellerTax) * 100.0) / 100.0);

                // Atomic DB CAS: ACTIVE -> RESERVED
                boolean reserved = repository.compareAndSetListingStatus(
                        listingId,
                        ListingStatus.ACTIVE,
                        listing.getVersion(),
                        ListingStatus.RESERVED,
                        buyerUuid,
                        buyerName,
                        now
                );
                if (!reserved) {
                    cache.invalidateListing(listingId);
                    future.complete(PurchaseResult.fail("buy.listing-unavailable", Map.of()));
                    return;
                }
                cache.invalidateListing(listingId);

                UUID txId = UUID.randomUUID();
                TransactionSaga saga = new TransactionSaga(
                        txId,
                        idemKey,
                        listingId,
                        buyerUuid,
                        buyerName,
                        listing.getSellerUuid(),
                        listing.getSellerName(),
                        currency.getId(),
                        grossPrice,
                        buyerTax,
                        sellerTax,
                        totalCharged,
                        sellerPayout,
                        SagaState.PAYMENT_PENDING,
                        null,
                        now,
                        now
                );
                repository.insertSagaIfAbsent(saga);
                logger.debug(DebugLogger.Scope.LIFECYCLE, "Started saga " + txId + " for listing " + listingId);

                // Execute economy withdraw on GlobalRegionScheduler for Bukkit/Vault thread safety
                EconomyProvider.TransactionResult withdrawRes = runGlobalSync(() ->
                        provider.withdraw(buyerUuid, totalCharged, currency.getProviderCurrencyId())
                );

                if (!withdrawRes.success()) {
                    long failTs = System.currentTimeMillis();
                    // Compensate: release listing back to ACTIVE if not expired
                    repository.compareAndSetListingStatus(
                            listingId,
                            ListingStatus.RESERVED,
                            listing.getVersion() + 1,
                            ListingStatus.ACTIVE,
                            null,
                            null,
                            failTs
                    );
                    repository.updateSagaState(txId, SagaState.PAYMENT_PENDING, SagaState.REFUNDED, withdrawRes.errorMessage(), failTs);
                    cache.refreshActiveListings();
                    repository.insertTransactionLog(new TransactionLogEntry(
                            UUID.randomUUID(), txId, listingId,
                            TransactionLogEntry.ActionType.TRANSACTION_FAILURE,
                            buyerUuid, buyerName, listing.getSellerUuid(), listing.getSellerName(),
                            currency.getId(), totalCharged, buyerTax,
                            "WITHDRAW_FAILED", withdrawRes.errorMessage(), failTs
                    ));
                    double bal = runGlobalSync(() -> provider.getBalance(buyerUuid, currency.getProviderCurrencyId()));
                    future.complete(PurchaseResult.fail("buy.insufficient-funds", Map.of(
                            "total", currency.formatAmount(totalCharged),
                            "balance", currency.formatAmount(bal)
                    )));
                    return;
                }

                long paidTs = System.currentTimeMillis();
                repository.updateSagaState(txId, SagaState.PAYMENT_PENDING, SagaState.PAYMENT_COMPLETED, null, paidTs);
                repository.insertTransactionLog(new TransactionLogEntry(
                        UUID.randomUUID(), txId, listingId,
                        TransactionLogEntry.ActionType.ECONOMY_WITHDRAW,
                        buyerUuid, buyerName, null, null,
                        currency.getId(), totalCharged, buyerTax,
                        "COMPLETED", "Withdrew " + totalCharged + " from buyer", paidTs
                ));

                // Commit SOLD in database
                boolean soldCommitted = repository.compareAndSetListingStatus(
                        listingId,
                        ListingStatus.RESERVED,
                        listing.getVersion() + 1,
                        ListingStatus.SOLD,
                        buyerUuid,
                        buyerName,
                        paidTs
                );
                if (!soldCommitted) {
                    // Extremely rare invariant violation; attempt refund or mark RECOVERY_REQUIRED
                    repository.updateSagaState(txId, SagaState.PAYMENT_COMPLETED, SagaState.RECOVERY_REQUIRED, "Failed CAS RESERVED->SOLD", paidTs);
                    future.complete(PurchaseResult.fail("buy.recovery-queued", Map.of("tx", txId.toString())));
                    return;
                }

                repository.updateSagaState(txId, SagaState.PAYMENT_COMPLETED, SagaState.SELLER_PAYOUT_PENDING, null, paidTs);

                repository.insertPurchaseHistory(new PurchaseRecord(
                        UUID.randomUUID(),
                        listingId,
                        listing.getSellerUuid(),
                        listing.getSellerName(),
                        buyerUuid,
                        buyerName,
                        listing.getItemDisplayName(),
                        listing.getItemMaterial(),
                        listing.getItemEncoded(),
                        listing.getAmount(),
                        grossPrice,
                        buyerTax,
                        sellerTax,
                        currency.getId(),
                        "SOLD",
                        paidTs
                ));

                // Seller payout
                EconomyProvider.TransactionResult depositRes = runGlobalSync(() ->
                        provider.deposit(listing.getSellerUuid(), sellerPayout, currency.getProviderCurrencyId())
                );

                long finalTs = System.currentTimeMillis();
                if (depositRes.success()) {
                    repository.updateSagaState(txId, SagaState.SELLER_PAYOUT_PENDING, SagaState.SELLER_PAID, null, finalTs);
                    repository.insertTransactionLog(new TransactionLogEntry(
                            UUID.randomUUID(), txId, listingId,
                            TransactionLogEntry.ActionType.ECONOMY_DEPOSIT,
                            listing.getSellerUuid(), listing.getSellerName(), buyerUuid, buyerName,
                            currency.getId(), sellerPayout, sellerTax,
                            "SELLER_PAID", "Paid seller " + sellerPayout, finalTs
                    ));
                } else {
                    // Never silently fail or double-pay! Escalate to RECOVERY_REQUIRED for admin audit.
                    repository.updateSagaState(txId, SagaState.SELLER_PAYOUT_PENDING, SagaState.RECOVERY_REQUIRED, depositRes.errorMessage(), finalTs);
                    repository.insertTransactionLog(new TransactionLogEntry(
                            UUID.randomUUID(), txId, listingId,
                            TransactionLogEntry.ActionType.TRANSACTION_FAILURE,
                            listing.getSellerUuid(), listing.getSellerName(), buyerUuid, buyerName,
                            currency.getId(), sellerPayout, sellerTax,
                            "RECOVERY_REQUIRED", "Seller deposit failed: " + depositRes.errorMessage(), finalTs
                    ));
                }

                // Deliver item to buyer (or persistent recovery mailbox if full/offline)
                deliverBoughtItem(buyer, listing, txId);

                // Notify seller (online or offline persistent notification)
                notifications.notifyPlayer(
                        listing.getSellerUuid(),
                        config.getMessage("buy.sold-notification"),
                        Map.of(
                                "buyer", buyerName,
                                "amount", String.valueOf(listing.getAmount()),
                                "item", listing.getItemDisplayName(),
                                "price", currency.formatAmount(grossPrice),
                                "net", currency.formatAmount(sellerPayout)
                        ),
                        "buy-item"
                );

                cache.invalidateListing(listingId);
                cache.invalidatePlayer(listing.getSellerUuid());
                cache.invalidatePlayer(buyerUuid);
                redis.publishEvent(RedisSyncManager.EventType.LISTING_SOLD, listingId);

                notifications.getDiscord().sendEvent(
                        "listing-sold",
                        "**" + buyerName + "** bought **" + listing.getAmount() + "x " + listing.getItemDisplayName() + "** from **" + listing.getSellerName() + "**",
                        Map.of(
                                "Price", currency.formatAmount(grossPrice),
                                "Buyer Tax", currency.formatAmount(buyerTax),
                                "Seller Tax", currency.formatAmount(sellerTax),
                                "Transaction ID", txId.toString()
                        )
                );

                logger.auditToFile("LISTING_BUY", buyerName + " bought " + listing.getAmount() + "x " + listing.getItemMaterial() + " from " + listing.getSellerName() + " for " + currency.formatAmount(totalCharged) + " [tx=" + txId + "]");
                future.complete(PurchaseResult.ok(listing, currency, totalCharged, buyerTax, txId));
            } catch (Exception ex) {
                logger.debug(DebugLogger.Scope.LIFECYCLE, "Unexpected purchase exception: " + ex.getMessage());
                future.complete(PurchaseResult.fail("buy.payment-failed", Map.of()));
            } finally {
                if (lockToken != null) {
                    redis.releaseLock(listingId, lockToken);
                }
                antiDupe.endPlayerAction(buyerUuid);
            }
        });

        return future;
    }

    private void deliverBoughtItem(Player buyer, AuctionListing listing, UUID txId) {
        ItemStack item = listing.deserializeItem();
        scheduler.runForEntity(buyer, () -> {
            if (buyer.isOnline() && buyer.getInventory().firstEmpty() != -1) {
                buyer.getInventory().addItem(item);
                repository.insertTransactionLog(new TransactionLogEntry(
                        UUID.randomUUID(), txId, listing.getListingId(),
                        TransactionLogEntry.ActionType.ITEM_RETURN,
                        buyer.getUniqueId(), buyer.getName(), null, null,
                        listing.getCurrencyId(), listing.getPrice(), 0.0,
                        "DELIVERED_BUYER", "Delivered directly to buyer inventory", System.currentTimeMillis()
                ));
            } else {
                scheduler.runAsync(() -> recoveryService.enqueueForOwner(listing, buyer.getUniqueId(), buyer.getName(), "BUY_INVENTORY_FULL"));
                if (buyer.isOnline()) {
                    com.sajedmc.auctionhouse.utils.MessageUtil.sendPrefixed(
                            buyer, config.getPrefix(), config.getMessage("buy.inventory-full"), Map.of()
                    );
                }
            }
        });
    }

    /**
     * Cancels an active listing and returns its item to the seller (or persistent recovery storage).
     */
    public CompletableFuture<CancelResult> cancelListing(UUID actorUuid, String actorName, UUID listingId, boolean adminOverride) {
        CompletableFuture<CancelResult> future = new CompletableFuture<>();
        scheduler.runAsync(() -> {
            String lockToken = redis.acquireLock(listingId);
            if (lockToken == null) {
                future.complete(CancelResult.fail("cancel.failed"));
                return;
            }
            try {
                Optional<AuctionListing> opt = repository.findListingById(listingId);
                if (opt.isEmpty()) {
                    future.complete(CancelResult.fail("buy.listing-unavailable"));
                    return;
                }
                AuctionListing listing = opt.get();
                if (!adminOverride && !listing.getSellerUuid().equals(actorUuid)) {
                    future.complete(CancelResult.fail("cancel.not-owner"));
                    return;
                }
                if (listing.getStatus() != ListingStatus.ACTIVE) {
                    future.complete(CancelResult.fail("cancel.failed"));
                    return;
                }
                long now = System.currentTimeMillis();
                boolean cancelled = repository.compareAndSetListingStatus(
                        listingId,
                        ListingStatus.ACTIVE,
                        listing.getVersion(),
                        ListingStatus.CANCELLED,
                        null,
                        null,
                        now
                );
                if (!cancelled) {
                    future.complete(CancelResult.fail("cancel.failed"));
                    return;
                }
                cache.invalidateListing(listingId);
                cache.invalidatePlayer(listing.getSellerUuid());
                redis.publishEvent(RedisSyncManager.EventType.LISTING_CANCELLED, listingId);

                repository.insertTransactionLog(new TransactionLogEntry(
                        UUID.randomUUID(),
                        null,
                        listingId,
                        adminOverride ? TransactionLogEntry.ActionType.ADMIN_ACTION : TransactionLogEntry.ActionType.LISTING_CANCEL,
                        actorUuid,
                        actorName,
                        listing.getSellerUuid(),
                        listing.getSellerName(),
                        listing.getCurrencyId(),
                        listing.getPrice(),
                        0.0,
                        "CANCELLED",
                        adminOverride ? "Admin cancelled listing" : "Seller cancelled listing",
                        now
                ));

                // Attempt immediate return if seller online; otherwise enqueue in persistent recovery storage
                Player onlineSeller = Bukkit.getPlayer(listing.getSellerUuid());
                if (onlineSeller != null && onlineSeller.isOnline()) {
                    scheduler.runForEntity(onlineSeller, () -> {
                        boolean direct = recoveryService.deliverDirectOrQueue(
                                onlineSeller,
                                listing.deserializeItem(),
                                listingId,
                                adminOverride ? "ADMIN_CANCEL" : "SELLER_CANCEL"
                        );
                        scheduler.runAsync(() -> {
                            ListingStatus finalState = direct ? ListingStatus.RETURNED : ListingStatus.RETURN_PENDING;
                            repository.compareAndSetListingStatus(listingId, ListingStatus.CANCELLED, listing.getVersion() + 1, finalState, null, null, System.currentTimeMillis());
                        });
                        future.complete(CancelResult.ok(listing, !direct));
                    });
                } else {
                    recoveryService.enqueueForOwner(listing, listing.getSellerUuid(), listing.getSellerName(), adminOverride ? "ADMIN_CANCEL" : "SELLER_CANCEL");
                    repository.compareAndSetListingStatus(listingId, ListingStatus.CANCELLED, listing.getVersion() + 1, ListingStatus.RETURN_PENDING, null, null, now);
                    future.complete(CancelResult.ok(listing, true));
                }

                notifications.getDiscord().sendEvent(
                        adminOverride ? "admin-action" : "listing-cancelled",
                        "**" + actorName + "** cancelled listing **" + listing.getAmount() + "x " + listing.getItemDisplayName() + "**",
                        Map.of("Seller", listing.getSellerName(), "Listing ID", listingId.toString())
                );
            } finally {
                redis.releaseLock(listingId, lockToken);
            }
        });
        return future;
    }

    /**
     * Resolves a stuck or RECOVERY_REQUIRED transaction saga manually by an administrator.
     */
    public CompletableFuture<Boolean> resolveSaga(UUID txId, SagaResolution resolution, UUID adminUuid, String adminName) {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        scheduler.runAsync(() -> {
            Optional<TransactionSaga> opt = repository.findSagaById(txId);
            if (opt.isEmpty()) {
                future.complete(false);
                return;
            }
            TransactionSaga saga = opt.get();
            if (saga.getState().isTerminal()) {
                future.complete(false);
                return;
            }
            Optional<CurrencyDefinition> currencyOpt = economyRegistry.getCurrency(saga.getCurrencyId());
            Optional<EconomyProvider> providerOpt = economyRegistry.resolveAvailableProvider(saga.getCurrencyId());
            if (currencyOpt.isEmpty() || providerOpt.isEmpty()) {
                future.complete(false);
                return;
            }
            CurrencyDefinition currency = currencyOpt.get();
            EconomyProvider provider = providerOpt.get();
            long now = System.currentTimeMillis();

            boolean ok = switch (resolution) {
                case RETRY_SELLER_PAYOUT -> {
                    EconomyProvider.TransactionResult res = runGlobalSync(() ->
                            provider.deposit(saga.getSellerUuid(), saga.getSellerPayout(), currency.getProviderCurrencyId())
                    );
                    if (res.success()) {
                        yield repository.updateSagaState(txId, saga.getState(), SagaState.SELLER_PAID, "Resolved by admin " + adminName, now);
                    }
                    yield false;
                }
                case REFUND_BUYER -> {
                    EconomyProvider.TransactionResult res = runGlobalSync(() ->
                            provider.deposit(saga.getBuyerUuid(), saga.getTotalCharged(), currency.getProviderCurrencyId())
                    );
                    if (res.success()) {
                        yield repository.updateSagaState(txId, saga.getState(), SagaState.REFUNDED, "Refunded by admin " + adminName, now);
                    }
                    yield false;
                }
                case MARK_RESOLVED -> repository.updateSagaState(txId, saga.getState(), SagaState.SELLER_PAID, "Manually closed by " + adminName, now);
            };

            if (ok) {
                repository.insertTransactionLog(new TransactionLogEntry(
                        UUID.randomUUID(), txId, saga.getListingId(),
                        TransactionLogEntry.ActionType.ADMIN_ACTION,
                        adminUuid, adminName, saga.getSellerUuid(), saga.getSellerName(),
                        saga.getCurrencyId(), saga.getGrossPrice(), 0.0,
                        resolution.name(), "Admin resolved saga " + txId, now
                ));
            }
            future.complete(ok);
        });
        return future;
    }

    private <T> T runGlobalSync(java.util.function.Supplier<T> supplier) {
        if (Bukkit.isPrimaryThread()) {
            return supplier.get();
        }
        CompletableFuture<T> cf = new CompletableFuture<>();
        scheduler.runGlobal(() -> {
            try {
                cf.complete(supplier.get());
            } catch (Throwable t) {
                cf.completeExceptionally(t);
            }
        });
        return cf.join();
    }

    public enum SagaResolution {
        RETRY_SELLER_PAYOUT,
        REFUND_BUYER,
        MARK_RESOLVED
    }

    public record ListingCreateResult(boolean success, AuctionListing listing, double sellerTax, double netPayout, String messageKey, Map<String, String> placeholders) {
        public static ListingCreateResult ok(AuctionListing listing, double sellerTax, double netPayout) {
            return new ListingCreateResult(true, listing, sellerTax, netPayout, "sell.listed-success", Map.of());
        }

        public static ListingCreateResult fail(String messageKey, Map<String, String> placeholders) {
            return new ListingCreateResult(false, null, 0.0, 0.0, messageKey, placeholders);
        }
    }

    public record PurchaseResult(boolean success, AuctionListing listing, CurrencyDefinition currency, double totalCharged, double buyerTax, UUID txId, String messageKey, Map<String, String> placeholders) {
        public static PurchaseResult ok(AuctionListing listing, CurrencyDefinition currency, double totalCharged, double buyerTax, UUID txId) {
            return new PurchaseResult(true, listing, currency, totalCharged, buyerTax, txId, "buy.purchase-success", Map.of());
        }

        public static PurchaseResult fail(String messageKey, Map<String, String> placeholders) {
            return new PurchaseResult(false, null, null, 0.0, 0.0, null, messageKey, placeholders);
        }
    }

    public record CancelResult(boolean success, AuctionListing listing, boolean sentToRecovery, String messageKey) {
        public static CancelResult ok(AuctionListing listing, boolean sentToRecovery) {
            return new CancelResult(true, listing, sentToRecovery, sentToRecovery ? "cancel.success-mailbox" : "cancel.success");
        }

        public static CancelResult fail(String messageKey) {
            return new CancelResult(false, null, false, messageKey);
        }
    }
}
