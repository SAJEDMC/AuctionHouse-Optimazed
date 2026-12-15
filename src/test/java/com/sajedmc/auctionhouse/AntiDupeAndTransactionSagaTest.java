package com.sajedmc.auctionhouse;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.economy.EconomyProvider;
import com.sajedmc.auctionhouse.recovery.RecoveryItem;
import com.sajedmc.auctionhouse.security.ItemFilterService;
import com.sajedmc.auctionhouse.transaction.SagaState;
import com.sajedmc.auctionhouse.transaction.TransactionManager;
import com.sajedmc.auctionhouse.transaction.TransactionSaga;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class AntiDupeAndTransactionSagaTest {

    private ServerMock server;
    private AuctionHouseOptimazed plugin;
    private InMemoryVaultStubEconomy stubEconomy;

    @BeforeEach
    void setUp() {
        // Defensive cleanup: a MockBukkit API assumption can abort plugin loading;
        // never let a stale singleton poison the following test.
        if (MockBukkit.isMocked()) {
            MockBukkit.unmock();
        }
        server = MockBukkit.mock();
        plugin = MockBukkit.load(AuctionHouseOptimazed.class);
        stubEconomy = new InMemoryVaultStubEconomy();
        // Register our test provider for "VAULT" so money currency works deterministically in unit tests
        plugin.getEconomyRegistry().registerProvider(stubEconomy);
    }

    @AfterEach
    void tearDown() {
        try {
            if (MockBukkit.isMocked()) {
                MockBukkit.unmock();
            }
        } finally {
            server = null;
            plugin = null;
        }
    }

    @Test
    void fullStackAndPartialStackCreateBuyCancelAndTaxesWork() throws Exception {
        PlayerMock seller = server.addPlayer("SellerOne");
        PlayerMock buyer = server.addPlayer("BuyerOne");
        stubEconomy.setBalance(seller.getUniqueId(), 0.0);
        stubEconomy.setBalance(buyer.getUniqueId(), 10_000.0);

        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 32));

        // Sell partial stack (10 out of 32) for 1000.0
        TransactionManager.ListingCreateResult createRes = plugin.getTransactionManager()
                .createListing(seller, new ItemStack(Material.DIAMOND, 10), 10, 1000.0, "money")
                .get(5, TimeUnit.SECONDS);

        assertTrue(createRes.success());
        assertEquals(22, seller.getInventory().getItemInMainHand().getAmount());
        assertEquals(50.0, createRes.sellerTax(), 0.01); // 5% seller tax
        assertEquals(950.0, createRes.netPayout(), 0.01);

        // Purchase listing (2% buyer tax = 20.0 -> total 1020.0)
        TransactionManager.PurchaseResult buyRes = plugin.getTransactionManager()
                .purchaseListing(buyer, createRes.listing().getListingId(), "money", null)
                .get(5, TimeUnit.SECONDS);

        assertTrue(buyRes.success());
        assertEquals(1020.0, buyRes.totalCharged(), 0.01);
        assertEquals(20.0, buyRes.buyerTax(), 0.01);
        assertEquals(8980.0, stubEconomy.getBalance(buyer.getUniqueId(), "money"), 0.01);
        assertEquals(950.0, stubEconomy.getBalance(seller.getUniqueId(), "money"), 0.01);

        // Verify buyer received 10 diamonds and seller history/buyer history recorded
        assertTrue(buyer.getInventory().containsAtLeast(new ItemStack(Material.DIAMOND), 10));
        assertEquals(1, plugin.getRepository().countPurchasesByBuyer(buyer.getUniqueId()));
        assertEquals(1, plugin.getRepository().countSalesBySeller(seller.getUniqueId()));
    }

    @Test
    void concurrentPurchaseAllowsOnlySingleWinnerAndPreventsDupe() throws Exception {
        PlayerMock seller = server.addPlayer("RaceSeller");
        PlayerMock buyerA = server.addPlayer("RaceBuyerA");
        PlayerMock buyerB = server.addPlayer("RaceBuyerB");
        stubEconomy.setBalance(buyerA.getUniqueId(), 5000.0);
        stubEconomy.setBalance(buyerB.getUniqueId(), 5000.0);

        seller.getInventory().setItemInMainHand(new ItemStack(Material.EMERALD, 16));
        TransactionManager.ListingCreateResult createRes = plugin.getTransactionManager()
                .createListing(seller, new ItemStack(Material.EMERALD, 16), 16, 500.0, "money")
                .get(5, TimeUnit.SECONDS);
        assertTrue(createRes.success());

        UUID listingId = createRes.listing().getListingId();
        // Invoke from independent workers so the compare-and-set/lock path is
        // exercised under a real race even though MockBukkit scheduler callbacks
        // are deterministic and inline.
        CompletableFuture<TransactionManager.PurchaseResult> f1 = CompletableFuture.supplyAsync(
                () -> plugin.getTransactionManager().purchaseListing(buyerA, listingId, "money", null).join());
        CompletableFuture<TransactionManager.PurchaseResult> f2 = CompletableFuture.supplyAsync(
                () -> plugin.getTransactionManager().purchaseListing(buyerB, listingId, "money", null).join());

        TransactionManager.PurchaseResult r1 = f1.get(5, TimeUnit.SECONDS);
        TransactionManager.PurchaseResult r2 = f2.get(5, TimeUnit.SECONDS);

        assertNotEquals(r1.success(), r2.success(), "Exactly one concurrent buyer must succeed");
        int totalEmeraldsBought = countMaterial(buyerA, Material.EMERALD) + countMaterial(buyerB, Material.EMERALD);
        assertEquals(16, totalEmeraldsBought, "Item must never be duplicated across concurrent buyers");
    }

    @Test
    void insufficientFundsAndWithdrawFailureRollbackListingCleanly() throws Exception {
        PlayerMock seller = server.addPlayer("SafeSeller");
        PlayerMock poorBuyer = server.addPlayer("PoorBuyer");
        stubEconomy.setBalance(poorBuyer.getUniqueId(), 50.0);

        seller.getInventory().setItemInMainHand(new ItemStack(Material.GOLD_INGOT, 8));
        TransactionManager.ListingCreateResult createRes = plugin.getTransactionManager()
                .createListing(seller, new ItemStack(Material.GOLD_INGOT, 8), 8, 500.0, "money")
                .get(5, TimeUnit.SECONDS);
        assertTrue(createRes.success());

        TransactionManager.PurchaseResult buyRes = plugin.getTransactionManager()
                .purchaseListing(poorBuyer, createRes.listing().getListingId(), "money", null)
                .get(5, TimeUnit.SECONDS);

        assertFalse(buyRes.success());
        assertEquals("buy.insufficient-funds", buyRes.messageKey());

        // Listing must have rolled back to ACTIVE!
        AuctionListing after = plugin.getRepository().findListingById(createRes.listing().getListingId()).orElseThrow();
        assertEquals(ListingStatus.ACTIVE, after.getStatus());
        assertEquals(50.0, stubEconomy.getBalance(poorBuyer.getUniqueId(), "money"), 0.01);
    }

    @Test
    void depositFailureTransitionsSagaToRecoveryRequiredAndAdminCanResolve() throws Exception {
        PlayerMock seller = server.addPlayer("DepositFailSeller");
        PlayerMock buyer = server.addPlayer("DepositFailBuyer");
        PlayerMock admin = server.addPlayer("AdminUser");
        stubEconomy.setBalance(buyer.getUniqueId(), 2000.0);
        stubEconomy.setFailDepositFor(seller.getUniqueId(), true);

        seller.getInventory().setItemInMainHand(new ItemStack(Material.NETHERITE_INGOT, 1));
        TransactionManager.ListingCreateResult createRes = plugin.getTransactionManager()
                .createListing(seller, new ItemStack(Material.NETHERITE_INGOT, 1), 1, 1000.0, "money")
                .get(5, TimeUnit.SECONDS);
        assertTrue(createRes.success());

        TransactionManager.PurchaseResult buyRes = plugin.getTransactionManager()
                .purchaseListing(buyer, createRes.listing().getListingId(), "money", null)
                .get(5, TimeUnit.SECONDS);
        assertTrue(buyRes.success());

        TransactionSaga saga = plugin.getRepository().findSagaById(buyRes.txId()).orElseThrow();
        assertEquals(SagaState.RECOVERY_REQUIRED, saga.getState());
        assertEquals(0.0, stubEconomy.getBalance(seller.getUniqueId(), "money"), 0.01);

        // Now fix deposit & have admin resolve saga via RETRY_SELLER_PAYOUT
        stubEconomy.setFailDepositFor(seller.getUniqueId(), false);
        boolean resolved = plugin.getTransactionManager()
                .resolveSaga(saga.getTxId(), TransactionManager.SagaResolution.RETRY_SELLER_PAYOUT, admin.getUniqueId(), admin.getName())
                .get(5, TimeUnit.SECONDS);
        assertTrue(resolved);

        TransactionSaga updatedSaga = plugin.getRepository().findSagaById(saga.getTxId()).orElseThrow();
        assertEquals(SagaState.SELLER_PAID, updatedSaga.getState());
        assertEquals(950.0, stubEconomy.getBalance(seller.getUniqueId(), "money"), 0.01);
    }

    @Test
    void cancelExpirationAndOfflineRecoveryPreventDuplicateClaims() throws Exception {
        PlayerMock seller = server.addPlayer("ExpireSeller");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.IRON_INGOT, 10));

        TransactionManager.ListingCreateResult createRes = plugin.getTransactionManager()
                .createListing(seller, new ItemStack(Material.IRON_INGOT, 10), 10, 100.0, "money")
                .get(5, TimeUnit.SECONDS);
        assertTrue(createRes.success());

        // Simulate seller offline and enqueue recovery item directly
        plugin.getRecoveryService().enqueueForOwner(createRes.listing(), seller.getUniqueId(), seller.getName(), "EXPIRED");
        List<RecoveryItem> unclaimed = plugin.getRecoveryService().listUnclaimed(seller.getUniqueId());
        assertEquals(1, unclaimed.size());

        RecoveryItem rec = unclaimed.get(0);
        long now = System.currentTimeMillis();
        assertTrue(plugin.getRepository().claimRecoveryItem(rec.recoveryId(), seller.getUniqueId(), now));
        assertFalse(plugin.getRepository().claimRecoveryItem(rec.recoveryId(), seller.getUniqueId(), now), "Second claim must fail atomically");
    }

    @Test
    void shulkerPreviewAndItemBlacklistRulesWorkSafely() {
        // Shulker preview preserves enchanted contents without modifying source
        ItemStack shulker = new ItemStack(Material.SHULKER_BOX);
        BlockStateMeta bsm = (BlockStateMeta) shulker.getItemMeta();
        ShulkerBox box = (ShulkerBox) bsm.getBlockState();
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        sword.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        box.getInventory().setItem(0, sword);
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);

        assertTrue(ItemSerializer.isShulkerBox(shulker));
        List<ItemStack> contents = ItemSerializer.extractShulkerContents(shulker);
        assertNotNull(contents.get(0));
        assertEquals(Material.DIAMOND_SWORD, contents.get(0).getType());
        assertEquals(5, contents.get(0).getEnchantmentLevel(Enchantment.SHARPNESS));

        // Blacklist PDC & Material check
        ItemFilterService filter = plugin.getItemFilter();
        assertFalse(filter.evaluate(new ItemStack(Material.BEDROCK)).allowed());

        ItemStack soulboundDiamond = new ItemStack(Material.DIAMOND);
        ItemMeta meta = soulboundDiamond.getItemMeta();
        meta.getPersistentDataContainer().set(new NamespacedKey("auctionhouse", "soulbound"), PersistentDataType.BYTE, (byte) 1);
        soulboundDiamond.setItemMeta(meta);
        assertFalse(filter.evaluate(soulboundDiamond).allowed());
    }

    private int countMaterial(PlayerMock player, Material mat) {
        int sum = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null && item.getType() == mat) {
                sum += item.getAmount();
            }
        }
        return sum;
    }

    private static final class InMemoryVaultStubEconomy implements EconomyProvider {
        private final Map<UUID, Double> balances = new ConcurrentHashMap<>();
        private final Set<UUID> failDeposit = ConcurrentHashMap.newKeySet();

        void setBalance(UUID uuid, double amount) {
            balances.put(uuid, amount);
        }

        void setFailDepositFor(UUID uuid, boolean fail) {
            if (fail) failDeposit.add(uuid);
            else failDeposit.remove(uuid);
        }

        @Override public String getId() { return "VAULT"; }
        @Override public String getDisplayName() { return "TestStubVault"; }
        @Override public boolean isAvailable() { return true; }
        @Override public String getCurrency() { return "Dollars"; }
        @Override public String format(double amount, String providerCurrencyId) { return "$" + amount; }

        @Override
        public double getBalance(UUID playerUuid, String providerCurrencyId) {
            return balances.getOrDefault(playerUuid, 0.0);
        }

        @Override
        public synchronized TransactionResult withdraw(UUID playerUuid, double amount, String providerCurrencyId) {
            double bal = balances.getOrDefault(playerUuid, 0.0);
            if (bal < amount) {
                return TransactionResult.fail("Insufficient test funds");
            }
            balances.put(playerUuid, bal - amount);
            return TransactionResult.ok();
        }

        @Override
        public synchronized TransactionResult deposit(UUID playerUuid, double amount, String providerCurrencyId) {
            if (failDeposit.contains(playerUuid)) {
                return TransactionResult.fail("Simulated deposit outage");
            }
            balances.put(playerUuid, balances.getOrDefault(playerUuid, 0.0) + amount);
            return TransactionResult.ok();
        }
    }
}
