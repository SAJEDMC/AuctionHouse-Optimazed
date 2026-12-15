package com.sajedmc.auctionhouse;

import com.sajedmc.auctionhouse.migration.MigrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MigrationAndTestDataTest {

    private ServerMock server;
    private AuctionHouseOptimazed plugin;

    @BeforeEach
    void setUp() {
        // Defensive cleanup: a MockBukkit API assumption can abort plugin loading;
        // never let a stale singleton poison the following test.
        if (MockBukkit.isMocked()) {
            MockBukkit.unmock();
        }
        server = MockBukkit.mock();
        plugin = MockBukkit.load(AuctionHouseOptimazed.class);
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
    void migrationDryRunAndCommitImportPortableJson() throws Exception {
        File migrationsDir = new File(plugin.getDataFolder(), "migrations");
        migrationsDir.mkdirs();
        File sample = new File(migrationsDir, "sample-export.json");
        UUID seller = UUID.randomUUID();
        String json = """
                {
                  "listings": [
                    {
                      "sellerUuid": "%s",
                      "sellerName": "MigratedSeller",
                      "material": "DIAMOND",
                      "amount": 5,
                      "price": 250.0,
                      "currencyId": "money"
                    }
                  ]
                }
                """.formatted(seller);
        Files.writeString(sample.toPath(), json, StandardCharsets.UTF_8);

        MigrationService.MigrationReport dry = plugin.getMigrationService().migrateFromFile("sample-export.json", true);
        assertTrue(dry.dryRun());
        assertEquals(1, dry.listingsImported());
        assertEquals(0, dry.failedCount());
        assertEquals(0, plugin.getRepository().countActiveListingsBySeller(seller), "Dry run must not persist");

        MigrationService.MigrationReport commit = plugin.getMigrationService().migrateFromFile("sample-export.json", false);
        assertFalse(commit.dryRun());
        assertEquals(1, commit.listingsImported());
        assertEquals(1, plugin.getRepository().countActiveListingsBySeller(seller));
    }

    @Test
    void testDataGeneratorDoesNotRunWhenDisabledByDefault() {
        assertFalse(plugin.getTestDataGenerator().isEnabled());
        assertEquals(0, plugin.getTestDataGenerator().generate(10));

        plugin.getConfigManager().getConfig().set("test-tools.allow-test-data-generator", true);
        assertTrue(plugin.getTestDataGenerator().isEnabled());
        assertEquals(5, plugin.getTestDataGenerator().generate(5));
        assertTrue(plugin.getCache().getCachedActiveCount() >= 5);
    }
}
