package com.sajedmc.auctionhouse.migration;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sajedmc.auctionhouse.auction.AuctionListing;
import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.cache.AuctionCache;
import com.sajedmc.auctionhouse.categories.CategoryManager;
import com.sajedmc.auctionhouse.config.ConfigManager;
import com.sajedmc.auctionhouse.database.AuctionRepository;
import com.sajedmc.auctionhouse.history.PurchaseRecord;
import com.sajedmc.auctionhouse.utils.ItemSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * Verified data migration engine supporting AuctionHouse Optimazed JSON/YAML portable snapshots
 * with pre-migration backups, Dry Run validation, and detailed import/failure reports.
 */
public final class MigrationService {

    private final Plugin plugin;
    private final ConfigManager config;
    private final AuctionRepository repository;
    private final AuctionCache cache;
    private final CategoryManager categoryManager;
    private final Gson gson = new Gson();

    public MigrationService(
            Plugin plugin,
            ConfigManager config,
            AuctionRepository repository,
            AuctionCache cache,
            CategoryManager categoryManager
    ) {
        this.plugin = plugin;
        this.config = config;
        this.repository = repository;
        this.cache = cache;
        this.categoryManager = categoryManager;
    }

    public MigrationReport migrateFromFile(String sourceFileName, boolean dryRun) {
        File importDir = new File(plugin.getDataFolder(), "migrations");
        if (!importDir.exists()) {
            importDir.mkdirs();
        }
        File sourceFile = new File(importDir, sourceFileName);
        if (!sourceFile.exists()) {
            return new MigrationReport(
                    sourceFileName, "UNKNOWN", dryRun, 0, 0, 0, 1,
                    List.of("Migration file not found: " + sourceFile.getAbsolutePath())
            );
        }

        String lower = sourceFileName.toLowerCase(Locale.ROOT);
        if (!dryRun && config.getStorageConfig().getBoolean("storage.migration-backup-before-run", true)) {
            createBackup(sourceFile);
        }

        if (lower.endsWith(".json")) {
            return importJson(sourceFile, dryRun);
        }
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) {
            return importYaml(sourceFile, dryRun);
        }

        return new MigrationReport(
                sourceFileName, "UNSUPPORTED", dryRun, 0, 0, 0, 1,
                List.of("Unsupported migration format. Verified formats: .json, .yml/.yaml portable schema.")
        );
    }

    private void createBackup(File sourceFile) {
        String backupDirName = config.getStorageConfig().getString("storage.backup-directory", "backups");
        File backupDir = new File(plugin.getDataFolder(), backupDirName);
        if (!backupDir.exists()) {
            backupDir.mkdirs();
        }
        File target = new File(backupDir, "pre-migrate-" + System.currentTimeMillis() + "-" + sourceFile.getName());
        try {
            Files.copy(sourceFile.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            File dbFile = new File(plugin.getDataFolder(), config.getDatabaseConfig().getString("database.sqlite.file", "auctionhouse.db"));
            if (dbFile.exists()) {
                Files.copy(dbFile.toPath(), new File(backupDir, "pre-migrate-" + System.currentTimeMillis() + "-" + dbFile.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("Backup creation failed: " + ex.getMessage());
        }
    }

    private MigrationReport importJson(File file, boolean dryRun) {
        List<String> errors = new ArrayList<>();
        Set<UUID> players = new HashSet<>();
        int importedListings = 0;
        int importedHistory = 0;
        int failed = 0;

        try {
            String raw = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            JsonObject root = gson.fromJson(raw, JsonObject.class);
            if (root == null) {
                return new MigrationReport(file.getName(), "JSON_PORTABLE_V1", dryRun, 0, 0, 0, 1, List.of("Empty JSON root"));
            }

            if (root.has("listings") && root.get("listings").isJsonArray()) {
                JsonArray arr = root.getAsJsonArray("listings");
                for (int i = 0; i < arr.size(); i++) {
                    try {
                        JsonObject obj = arr.get(i).getAsJsonObject();
                        AuctionListing listing = parseJsonListing(obj);
                        players.add(listing.getSellerUuid());
                        if (!dryRun) {
                            if (repository.findListingById(listing.getListingId()).isEmpty()) {
                                repository.createListing(listing);
                            }
                        }
                        importedListings++;
                    } catch (Exception ex) {
                        failed++;
                        errors.add("listings[" + i + "]: " + ex.getMessage());
                    }
                }
            }

            if (root.has("history") && root.get("history").isJsonArray()) {
                JsonArray arr = root.getAsJsonArray("history");
                for (int i = 0; i < arr.size(); i++) {
                    try {
                        JsonObject obj = arr.get(i).getAsJsonObject();
                        PurchaseRecord rec = parseJsonHistory(obj);
                        players.add(rec.sellerUuid());
                        players.add(rec.buyerUuid());
                        if (!dryRun) {
                            repository.insertPurchaseHistory(rec);
                        }
                        importedHistory++;
                    } catch (Exception ex) {
                        failed++;
                        errors.add("history[" + i + "]: " + ex.getMessage());
                    }
                }
            }

            if (!dryRun && importedListings > 0) {
                cache.refreshActiveListings();
            }
        } catch (Exception ex) {
            failed++;
            errors.add("Fatal JSON parse error: " + ex.getMessage());
        }

        return new MigrationReport(file.getName(), "JSON_PORTABLE_V1", dryRun, players.size(), importedListings, importedHistory, failed, errors);
    }

    private MigrationReport importYaml(File file, boolean dryRun) {
        List<String> errors = new ArrayList<>();
        Set<UUID> players = new HashSet<>();
        int importedListings = 0;
        int failed = 0;

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection listingsSec = yaml.getConfigurationSection("listings");
        if (listingsSec == null) {
            return new MigrationReport(file.getName(), "YAML_PORTABLE_V1", dryRun, 0, 0, 0, 1, List.of("Missing 'listings' section"));
        }
        for (String key : listingsSec.getKeys(false)) {
            ConfigurationSection sec = listingsSec.getConfigurationSection(key);
            if (sec == null) continue;
            try {
                UUID sellerUuid = UUID.fromString(Objects.requireNonNull(sec.getString("seller-uuid")));
                String sellerName = sec.getString("seller-name", "Unknown");
                Material mat = Material.matchMaterial(sec.getString("material", "STONE"));
                if (mat == null || mat.isAir()) throw new IllegalArgumentException("Invalid material");
                int amount = Math.max(1, sec.getInt("amount", 1));
                double price = sec.getDouble("price", 10.0);
                if (price <= 0) throw new IllegalArgumentException("Price must be > 0");
                String currency = sec.getString("currency", "money");
                long now = System.currentTimeMillis();
                long expiresAt = sec.getLong("expires-at", now + 86400_000L);

                ItemStack stack = new ItemStack(mat, amount);
                String encoded = sec.contains("item-encoded")
                        ? sec.getString("item-encoded")
                        : ItemSerializer.serialize(stack, true);
                ItemStack decoded = ItemSerializer.deserialize(encoded);

                AuctionListing listing = new AuctionListing(
                        UUID.randomUUID(),
                        sellerUuid,
                        sellerName,
                        null,
                        null,
                        currency,
                        price,
                        decoded.getAmount(),
                        encoded,
                        ItemSerializer.computeIntegrityHash(decoded),
                        decoded.getType().name(),
                        ItemSerializer.extractDisplayName(decoded),
                        categoryManager.classify(decoded),
                        ListingStatus.ACTIVE,
                        now,
                        expiresAt,
                        now,
                        1L
                );
                players.add(sellerUuid);
                if (!dryRun) {
                    repository.createListing(listing);
                }
                importedListings++;
            } catch (Exception ex) {
                failed++;
                errors.add("listings." + key + ": " + ex.getMessage());
            }
        }
        if (!dryRun && importedListings > 0) {
            cache.refreshActiveListings();
        }
        return new MigrationReport(file.getName(), "YAML_PORTABLE_V1", dryRun, players.size(), importedListings, 0, failed, errors);
    }

    private AuctionListing parseJsonListing(JsonObject obj) {
        UUID listingId = obj.has("listingId") ? UUID.fromString(obj.get("listingId").getAsString()) : UUID.randomUUID();
        UUID sellerUuid = UUID.fromString(obj.get("sellerUuid").getAsString());
        String sellerName = obj.has("sellerName") ? obj.get("sellerName").getAsString() : "Unknown";
        String currencyId = obj.has("currencyId") ? obj.get("currencyId").getAsString() : "money";
        double price = obj.get("price").getAsDouble();
        if (price <= 0) throw new IllegalArgumentException("Invalid price");

        String encoded;
        ItemStack stack;
        if (obj.has("itemEncoded")) {
            encoded = obj.get("itemEncoded").getAsString();
            stack = ItemSerializer.deserialize(encoded);
        } else {
            Material mat = Material.matchMaterial(obj.get("material").getAsString());
            if (mat == null || mat.isAir()) throw new IllegalArgumentException("Invalid material");
            int amount = obj.has("amount") ? obj.get("amount").getAsInt() : 1;
            stack = new ItemStack(mat, amount);
            encoded = ItemSerializer.serialize(stack, true);
        }

        long now = System.currentTimeMillis();
        long createdAt = obj.has("createdAt") ? obj.get("createdAt").getAsLong() : now;
        long expiresAt = obj.has("expiresAt") ? obj.get("expiresAt").getAsLong() : now + 86400_000L;

        return new AuctionListing(
                listingId,
                sellerUuid,
                sellerName,
                null,
                null,
                currencyId,
                price,
                stack.getAmount(),
                encoded,
                ItemSerializer.computeIntegrityHash(stack),
                stack.getType().name(),
                ItemSerializer.extractDisplayName(stack),
                categoryManager.classify(stack),
                ListingStatus.ACTIVE,
                createdAt,
                expiresAt,
                now,
                1L
        );
    }

    private PurchaseRecord parseJsonHistory(JsonObject obj) {
        UUID listingId = obj.has("listingId") ? UUID.fromString(obj.get("listingId").getAsString()) : UUID.randomUUID();
        UUID sellerUuid = UUID.fromString(obj.get("sellerUuid").getAsString());
        String sellerName = obj.has("sellerName") ? obj.get("sellerName").getAsString() : "Seller";
        UUID buyerUuid = UUID.fromString(obj.get("buyerUuid").getAsString());
        String buyerName = obj.has("buyerName") ? obj.get("buyerName").getAsString() : "Buyer";
        String material = obj.has("material") ? obj.get("material").getAsString() : "STONE";
        Material mat = Material.matchMaterial(material);
        if (mat == null) mat = Material.STONE;
        int amount = obj.has("amount") ? obj.get("amount").getAsInt() : 1;
        String encoded = obj.has("itemEncoded") ? obj.get("itemEncoded").getAsString() : ItemSerializer.serialize(new ItemStack(mat, amount), true);
        double price = obj.get("price").getAsDouble();
        double buyerTax = obj.has("buyerTax") ? obj.get("buyerTax").getAsDouble() : 0.0;
        double sellerTax = obj.has("sellerTax") ? obj.get("sellerTax").getAsDouble() : 0.0;
        String currencyId = obj.has("currencyId") ? obj.get("currencyId").getAsString() : "money";
        long ts = obj.has("timestamp") ? obj.get("timestamp").getAsLong() : System.currentTimeMillis();

        return new PurchaseRecord(
                UUID.randomUUID(), listingId, sellerUuid, sellerName, buyerUuid, buyerName,
                ItemSerializer.prettifyMaterial(mat), mat.name(), encoded, amount, price,
                buyerTax, sellerTax, currencyId, "IMPORTED", ts
        );
    }

    public record MigrationReport(
            String sourceFile,
            String detectedFormat,
            boolean dryRun,
            int playersDetected,
            int listingsImported,
            int historyImported,
            int failedCount,
            List<String> errors
    ) {
    }
}
