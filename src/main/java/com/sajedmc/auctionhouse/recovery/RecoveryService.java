package com.sajedmc.auctionhouse.recovery;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;
import com.sajedmc.auctionhouse.folia.SchedulerAdapter;
import com.sajedmc.auctionhouse.notifications.NotificationService;
import com.sajedmc.auctionhouse.transaction.TransactionLogEntry;
import com.sajedmc.auctionhouse.utils.DebugLogger;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Safe item escrow & return mailbox guaranteeing zero duplicate item deliveries.
 */
public final class RecoveryService {

    private final ConfigManager config;
    private final AuctionRepository repository;
    private final SchedulerAdapter scheduler;
    private final NotificationService notifications;
    private final DebugLogger logger;

    public RecoveryService(
            ConfigManager config,
            AuctionRepository repository,
            SchedulerAdapter scheduler,
            NotificationService notifications,
            DebugLogger logger
    ) {
        this.config = config;
        this.repository = repository;
        this.scheduler = scheduler;
        this.notifications = notifications;
        this.logger = logger;
    }

    public void enqueueForOwner(AuctionListing listing, UUID ownerUuid, String ownerName, String reason) {
        long now = System.currentTimeMillis();
        RecoveryItem entry = new RecoveryItem(
                UUID.randomUUID(),
                ownerUuid,
                ownerName,
                listing.getListingId(),
                reason,
                listing.getItemEncoded(),
                listing.getItemHash(),
                listing.getItemMaterial(),
                listing.getItemDisplayName(),
                listing.getAmount(),
                false,
                now,
                0L
        );
        repository.insertRecoveryItem(entry);
        repository.insertTransactionLog(new TransactionLogEntry(
                UUID.randomUUID(),
                null,
                listing.getListingId(),
                TransactionLogEntry.ActionType.ITEM_RETURN,
                ownerUuid,
                ownerName,
                null,
                null,
                listing.getCurrencyId(),
                listing.getPrice(),
                0.0,
                "QUEUED:" + reason,
                "Queued " + listing.getAmount() + "x " + listing.getItemMaterial() + " in recovery box",
                now
        ));
        logger.auditToFile("ITEM_RETURN", "Queued recovery item " + entry.recoveryId() + " for " + ownerName + " (" + reason + ")");
    }

    /**
     * Attempts to deliver an item directly to an online player if inventory space exists;
     * otherwise stores it safely in persistent recovery storage.
     */
    public boolean deliverDirectOrQueue(Player player, ItemStack item, UUID sourceListingId, String reason) {
        if (player != null && player.isOnline() && player.getInventory().firstEmpty() != -1) {
            player.getInventory().addItem(item.clone());
            return true;
        }
        UUID ownerUuid = player != null ? player.getUniqueId() : null;
        if (ownerUuid == null) {
            return false;
        }
        String encoded = com.sajedmc.auctionhouse.utils.ItemSerializer.serialize(item, config.getStorageConfig().getBoolean("storage.compress-nbt", true));
        String hash = com.sajedmc.auctionhouse.utils.ItemSerializer.computeIntegrityHash(item);
        RecoveryItem entry = new RecoveryItem(
                UUID.randomUUID(),
                ownerUuid,
                player.getName(),
                sourceListingId,
                reason,
                encoded,
                hash,
                item.getType().name(),
                com.sajedmc.auctionhouse.utils.ItemSerializer.extractDisplayName(item),
                item.getAmount(),
                false,
                System.currentTimeMillis(),
                0L
        );
        repository.insertRecoveryItem(entry);
        return false;
    }

    /**
     * Atomically claims a single recovery item on behalf of a player, checking inventory space first.
     */
    public CompletableFuture<Boolean> claimSingle(Player player, RecoveryItem item) {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        scheduler.runForEntity(player, () -> {
            if (!player.isOnline()) {
                future.complete(false);
                return;
            }
            if (player.getInventory().firstEmpty() == -1) {
                MessageUtil.sendPrefixed(player, config.getPrefix(), config.getMessage("recovery.inventory-full"), Map.of());
                SoundUtil.play(player, config, "fail");
                future.complete(false);
                return;
            }
            scheduler.runAsync(() -> {
                long now = System.currentTimeMillis();
                boolean claimed = repository.claimRecoveryItem(item.recoveryId(), player.getUniqueId(), now);
                if (!claimed) {
                    future.complete(false);
                    return;
                }
                repository.insertTransactionLog(new TransactionLogEntry(
                        UUID.randomUUID(),
                        null,
                        item.sourceListingId(),
                        TransactionLogEntry.ActionType.ITEM_RETURN,
                        player.getUniqueId(),
                        player.getName(),
                        null,
                        null,
                        null,
                        0.0,
                        0.0,
                        "CLAIMED",
                        "Claimed recovery item " + item.recoveryId(),
                        now
                ));
                scheduler.runForEntity(player, () -> {
                    if (!player.isOnline()) {
                        // Edge case: player disconnected mid-claim after DB flag flipped; do NOT lose item—reinsert unclaimed!
                        scheduler.runAsync(() -> repository.insertRecoveryItem(new RecoveryItem(
                                UUID.randomUUID(),
                                item.ownerUuid(),
                                item.ownerName(),
                                item.sourceListingId(),
                                "REQUEUED_DISCONNECT",
                                item.itemEncoded(),
                                item.itemHash(),
                                item.itemMaterial(),
                                item.itemDisplayName(),
                                item.amount(),
                                false,
                                System.currentTimeMillis(),
                                0L
                        )));
                        future.complete(false);
                        return;
                    }
                    ItemStack stack = item.deserializeItem();
                    Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
                    if (!overflow.isEmpty()) {
                        for (ItemStack extra : overflow.values()) {
                            player.getWorld().dropItemNaturally(player.getLocation(), extra);
                        }
                    }
                    MessageUtil.sendPrefixed(player, config.getPrefix(), config.getMessage("recovery.claimed-item"), Map.of(
                            "amount", String.valueOf(item.amount()),
                            "item", item.itemDisplayName()
                    ));
                    SoundUtil.play(player, config, "claim-return");
                    future.complete(true);
                });
            });
        });
        return future;
    }

    public List<RecoveryItem> listUnclaimed(UUID ownerUuid) {
        return repository.findUnclaimedRecoveryItems(ownerUuid);
    }

    public void notifyReturnAvailable(UUID ownerUuid, String itemDisplayName, int amount, String reasonKey) {
        Player online = Bukkit.getPlayer(ownerUuid);
        String msg = "<yellow>Your <white>" + amount + "x " + itemDisplayName + "</white> was placed in <white>/ah recover</white> (" + reasonKey + ").</yellow>";
        notifications.notifyPlayer(ownerUuid, msg, Map.of(), "expire");
    }
}
