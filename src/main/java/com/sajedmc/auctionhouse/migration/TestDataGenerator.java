package com.sajedmc.auctionhouse.migration;

import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.cache.AuctionCache;
import com.sajedmc.auctionhouse.categories.CategoryManager;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;
import com.sajedmc.auctionhouse.economy.EconomyRegistry;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Admin-only synthetic listing generator for staging/QA testing.
 * Strictly guarded behind config flag {@code test-tools.allow-test-data-generator}.
 */
public final class TestDataGenerator {

    private static final List<Material> SAMPLE_MATERIALS = List.of(
            Material.DIAMOND,
            Material.NETHERITE_INGOT,
            Material.GOLDEN_APPLE,
            Material.DIAMOND_SWORD,
            Material.NETHERITE_PICKAXE,
            Material.ELYTRA,
            Material.ENDER_PEARL,
            Material.EMERALD,
            Material.SHULKER_BOX,
            Material.OAK_LOG,
            Material.REDSTONE,
            Material.POTION
    );

    private static final List<String> TEST_SELLERS = List.of(
            "TestMerchant1", "TestMerchant2", "TestMerchant3", "TestBuilder", "TestMiner"
    );

    private final ConfigManager config;
    private final AuctionRepository repository;
    private final AuctionCache cache;
    private final CategoryManager categoryManager;
    private final EconomyRegistry economyRegistry;
    private final Random random = new Random();

    public TestDataGenerator(
            ConfigManager config,
            AuctionRepository repository,
            AuctionCache cache,
            CategoryManager categoryManager,
            EconomyRegistry economyRegistry
    ) {
        this.config = config;
        this.repository = repository;
        this.cache = cache;
        this.categoryManager = categoryManager;
        this.economyRegistry = economyRegistry;
    }

    public boolean isEnabled() {
        return config.getConfig().getBoolean("test-tools.allow-test-data-generator", false);
    }

    public int generate(int count) {
        if (!isEnabled() || count <= 0) {
            return 0;
        }
        int capped = Math.min(count, 250);
        String currencyId = economyRegistry.getDefaultCurrency().map(c -> c.getId()).orElse("money");
        long now = System.currentTimeMillis();

        for (int i = 0; i < capped; i++) {
            Material mat = SAMPLE_MATERIALS.get(random.nextInt(SAMPLE_MATERIALS.size()));
            int maxStack = Math.max(1, mat.getMaxStackSize());
            int amount = maxStack == 1 ? 1 : (1 + random.nextInt(maxStack));
            ItemStack item = new ItemStack(mat, amount);
            if (mat == Material.DIAMOND_SWORD || mat == Material.NETHERITE_PICKAXE) {
                ItemMeta meta = item.getItemMeta();
                if (meta != null) {
                    meta.addEnchant(Enchantment.UNBREAKING, 3, true);
                    item.setItemMeta(meta);
                }
            }
            String sellerName = TEST_SELLERS.get(random.nextInt(TEST_SELLERS.size()));
            UUID sellerUuid = UUID.nameUUIDFromBytes(("ah-test:" + sellerName).getBytes());
            double price = Math.round((10.0 + random.nextDouble() * 4990.0) * 100.0) / 100.0;
            String encoded = ItemSerializer.serialize(item, true);

            AuctionListing listing = new AuctionListing(
                    UUID.randomUUID(),
                    sellerUuid,
                    sellerName,
                    null,
                    null,
                    currencyId,
                    price,
                    amount,
                    encoded,
                    ItemSerializer.computeIntegrityHash(item),
                    mat.name(),
                    ItemSerializer.extractDisplayName(item),
                    categoryManager.classify(item),
                    ListingStatus.ACTIVE,
                    now - (i * 1000L),
                    now + 86400_000L,
                    now,
                    1L
            );
            repository.createListing(listing);
        }
        cache.refreshActiveListings();
        return capped;
    }
}
