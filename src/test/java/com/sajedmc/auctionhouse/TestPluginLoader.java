package com.sajedmc.auctionhouse;

import org.bukkit.plugin.InvalidPluginException;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Loads the plugin via its JAR so MockBukkit's ConfiguredPluginClassLoader has a jarFile set.
 * MockBukkit.load(Class) leaves jarFile null on some versions, causing
 * "No jar file selected" when ByteBuddy builds the plugin proxy.
 */
final class TestPluginLoader {

    private TestPluginLoader() {}

    static AuctionHouseOptimazed load(ServerMock server) {
        File jar = findPluginJar();
        try {
            MockBukkit.loadJar(jar);
        } catch (InvalidPluginException e) {
            throw new IllegalStateException("Failed to load plugin jar: " + jar.getAbsolutePath(), e);
        }
        var plugin = server.getPluginManager().getPlugin("AuctionHouseOptimazed");
        if (!(plugin instanceof AuctionHouseOptimazed ah)) {
            throw new IllegalStateException(
                    "Expected AuctionHouseOptimazed to be loaded from " + jar.getAbsolutePath()
                            + " but got: " + (plugin == null ? "null" : plugin.getClass().getName()));
        }
        return ah;
    }

    private static File findPluginJar() {
        Path libs = Path.of("build", "libs");
        if (!Files.isDirectory(libs)) {
            throw new IllegalStateException(
                    "build/libs is missing. Ensure the test task depends on the jar task.");
        }
        try (Stream<Path> stream = Files.list(libs)) {
            return stream
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.startsWith("AuctionHouse-Optimazed-")
                                && name.endsWith(".jar")
                                && !name.contains("-sources")
                                && !name.contains("-javadoc");
                    })
                    // Prefer thin jar ("-thin") over a fat/shadow jar if both exist
                    .sorted((a, b) -> {
                        boolean aThin = a.getFileName().toString().contains("-thin");
                        boolean bThin = b.getFileName().toString().contains("-thin");
                        if (aThin == bThin) {
                            return a.compareTo(b);
                        }
                        return aThin ? -1 : 1;
                    })
                    .map(Path::toFile)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "No AuctionHouse-Optimazed-*.jar found under build/libs. "
                                    + "Run the jar task before tests."));
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to locate plugin jar under build/libs", e);
        }
    }
}
