package com.sajedmc.auctionhouse.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sajedmc.auctionhouse.AuctionHouseOptimazed;
import com.sajedmc.auctionhouse.folia.SchedulerAdapter;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Optional GitHub Releases updater. It never replaces the running plugin jar.
 * Verified update jars are staged in plugins/update and are applied by Paper on restart.
 */
public final class UpdateService {

    private static final String USER_AGENT = "AuctionHouse-Optimazed-Updater";
    private static final long MAX_DOWNLOAD_BYTES = 100L * 1024L * 1024L;
    private static final Pattern REPOSITORY_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+");

    private final AuctionHouseOptimazed plugin;
    private final SchedulerAdapter scheduler;
    private final HttpClient httpClient;
    private final AtomicBoolean busy = new AtomicBoolean(false);

    public UpdateService(AuctionHouseOptimazed plugin, SchedulerAdapter scheduler) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public boolean isEnabled() {
        return plugin.getConfigManager().getConfig().getBoolean("updates.enabled", false);
    }

    public void check(CommandSender sender, boolean downloadWhenAvailable) {
        if (!isEnabled()) {
            send(sender, "<yellow>Updater is disabled. Set updates.enabled: true in config.yml.</yellow>");
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            send(sender, "<yellow>An update check is already running.</yellow>");
            return;
        }

        scheduler.runAsync(() -> {
            String result;
            try {
                Release release = fetchLatestRelease();
                String currentVersion = plugin.getPluginMeta().getVersion();
                if (!isNewer(release.tagName(), currentVersion)) {
                    result = "<green>AuctionHouse Optimazed is up to date (v" + escape(currentVersion) + ").</green>";
                } else if (downloadWhenAvailable) {
                    Path staged = downloadAndStage(release);
                    result = "<green>Update v" + escape(release.tagName()) + " downloaded and verified.</green> "
                            + "<yellow>Restart the server to apply it. File: " + escape(staged.getFileName().toString()) + "</yellow>";
                } else {
                    result = "<gold>Update available: v" + escape(release.tagName()) + " (installed: v"
                            + escape(currentVersion) + "). Use /ah update install to download it.</gold>";
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("Update check failed: " + safeMessage(ex));
                result = "<red>Update check failed: " + escape(safeMessage(ex)) + "</red>";
            } finally {
                busy.set(false);
            }
            String finalResult = result;
            sendOnCorrectThread(sender, finalResult);
        });
    }

    /** Checks for updates during startup, and only downloads automatically when explicitly enabled. */
    public void checkOnStartup() {
        if (!isEnabled() || !plugin.getConfigManager().getConfig().getBoolean("updates.check-on-startup", true)) {
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            return;
        }
        scheduler.runAsync(() -> {
            try {
                Release release = fetchLatestRelease();
                String currentVersion = plugin.getPluginMeta().getVersion();
                if (isNewer(release.tagName(), currentVersion)) {
                    plugin.getLogger().info("A new AuctionHouse Optimazed release is available: " + release.tagName());
                    if (plugin.getConfigManager().getConfig().getBoolean("updates.download-automatically", false)) {
                        Path staged = downloadAndStage(release);
                        plugin.getLogger().info("Verified update staged at " + staged + ". Restart the server to apply it.");
                    }
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("Could not check for AuctionHouse Optimazed updates: " + safeMessage(ex));
            } finally {
                busy.set(false);
            }
        });
    }

    private Release fetchLatestRelease() throws IOException, InterruptedException {
        String repository = plugin.getConfigManager().getConfig().getString("updates.github-repository", "").trim();
        if (!REPOSITORY_PATTERN.matcher(repository).matches()) {
            throw new IOException("Set updates.github-repository to a GitHub repository in owner/name format");
        }

        boolean includePrereleases = plugin.getConfigManager().getConfig().getBoolean("updates.include-prereleases", false);
        String endpoint = "https://api.github.com/repos/" + repository + (includePrereleases ? "/releases?per_page=20" : "/releases/latest");
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("GitHub returned HTTP " + response.statusCode() + " while looking up releases");
        }

        JsonObject selected;
        JsonElement root = JsonParser.parseString(response.body());
        if (root.isJsonArray()) {
            JsonArray releases = root.getAsJsonArray();
            selected = null;
            for (JsonElement element : releases) {
                if (!element.isJsonObject()) continue;
                JsonObject candidate = element.getAsJsonObject();
                if (candidate.has("draft") && candidate.get("draft").getAsBoolean()) continue;
                selected = candidate;
                break;
            }
            if (selected == null) throw new IOException("No published GitHub release was found");
        } else if (root.isJsonObject()) {
            selected = root.getAsJsonObject();
        } else {
            throw new IOException("GitHub returned an unexpected release response");
        }

        String tag = stringValue(selected, "tag_name");
        String htmlUrl = stringValue(selected, "html_url");
        if (tag.isBlank()) throw new IOException("The GitHub release has no tag_name");
        if (selected.has("draft") && selected.get("draft").getAsBoolean()) {
            throw new IOException("The selected GitHub release is still a draft");
        }
        if (!includePrereleases && selected.has("prerelease") && selected.get("prerelease").getAsBoolean()) {
            throw new IOException("The latest release is a prerelease; enable updates.include-prereleases to use it");
        }

        JsonArray assets = selected.has("assets") && selected.get("assets").isJsonArray()
                ? selected.getAsJsonArray("assets") : new JsonArray();
        String assetPattern = plugin.getConfigManager().getConfig().getString(
                "updates.asset-name-pattern", "AuctionHouse-Optimazed-*.jar");
        JsonObject chosen = null;
        for (JsonElement element : assets) {
            if (!element.isJsonObject()) continue;
            JsonObject asset = element.getAsJsonObject();
            String name = stringValue(asset, "name");
            if (matchesAssetPattern(name, assetPattern)) {
                chosen = asset;
                break;
            }
        }
        if (chosen == null) {
            throw new IOException("No release asset matched updates.asset-name-pattern: " + assetPattern);
        }
        String downloadUrl = stringValue(chosen, "browser_download_url");
        validateHttpsGitHubUrl(downloadUrl);
        return new Release(tag, htmlUrl, stringValue(chosen, "name"), downloadUrl,
                stringValue(chosen, "digest"), chosen.has("size") ? chosen.get("size").getAsLong() : -1L);
    }

    private Path downloadAndStage(Release release) throws IOException, InterruptedException, NoSuchAlgorithmException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(release.downloadUrl()))
                .timeout(Duration.ofMinutes(3))
                .header("Accept", "application/octet-stream")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream responseBody = response.body()) {
            if (response.statusCode() != 200) {
                throw new IOException("GitHub asset download returned HTTP " + response.statusCode());
            }
            validateHttpsGitHubUrl(response.uri().toString());
            if (release.assetSize() > MAX_DOWNLOAD_BYTES) {
                throw new IOException("The release asset exceeds the 100 MB safety limit");
            }

            // JavaPlugin#getFile() is protected on modern Paper APIs. The plugin data
            // folder lives directly under the server's plugins directory, so use its
            // parent for Paper's standard plugins/update staging directory.
            Path dataDirectory = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
            Path pluginsDirectory = dataDirectory.getParent();
            if (pluginsDirectory == null) {
                throw new IOException("Could not resolve the server plugins directory from the plugin data folder");
            }
            Path updateDirectory = pluginsDirectory.resolve("update");
            Files.createDirectories(updateDirectory);
            Path temporary = Files.createTempFile(updateDirectory, "auctionhouse-update-", ".part");
            boolean moved = false;
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long total = 0L;
                try (OutputStream output = Files.newOutputStream(temporary)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = responseBody.read(buffer)) != -1) {
                        total += read;
                        if (total > MAX_DOWNLOAD_BYTES) {
                            throw new IOException("The downloaded asset exceeds the 100 MB safety limit");
                        }
                        digest.update(buffer, 0, read);
                        output.write(buffer, 0, read);
                    }
                }
                if (total == 0L) throw new IOException("The downloaded release asset is empty");

                String actualDigest = HexFormat.of().formatHex(digest.digest());
                if (!release.digest().isBlank()) {
                    String expected = release.digest().replaceFirst("^sha256:", "").trim().toLowerCase(Locale.ROOT);
                    if (!expected.matches("[0-9a-f]{64}") || !MessageDigest.isEqual(
                            actualDigest.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                            expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
                        throw new IOException("The downloaded asset SHA-256 digest did not match GitHub's release metadata");
                    }
                }
                verifyPluginJar(temporary);

                String loadedJarName = getLoadedPluginJarPath().getFileName().toString();
                Path destination = updateDirectory.resolve(loadedJarName);
                try {
                    Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
                }
                moved = true;
                return destination;
            } finally {
                if (!moved) Files.deleteIfExists(temporary);
            }
        }
    }


    /**
     * Resolves the jar from which this plugin class was loaded without calling
     * JavaPlugin#getFile(), which is protected in modern Paper API versions.
     */
    private Path getLoadedPluginJarPath() throws IOException {
        try {
            var codeSource = plugin.getClass().getProtectionDomain().getCodeSource();
            if (codeSource == null || codeSource.getLocation() == null) {
                throw new IOException("The loaded plugin jar location is unavailable");
            }

            Path jarPath = Path.of(codeSource.getLocation().toURI()).toAbsolutePath().normalize();
            Path fileName = jarPath.getFileName();
            if (!Files.isRegularFile(jarPath) || fileName == null
                    || !fileName.toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                throw new IOException("The plugin code source is not a plugin jar: " + jarPath);
            }
            return jarPath;
        } catch (java.net.URISyntaxException | SecurityException | IllegalArgumentException ex) {
            throw new IOException("Could not resolve the loaded plugin jar path", ex);
        }
    }

    private static void verifyPluginJar(Path jar) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            if (zip.getEntry("plugin.yml") == null) {
                throw new IOException("Downloaded file is not a Bukkit/Paper plugin jar (plugin.yml is missing)");
            }
            if (zip.getEntry("com/sajedmc/auctionhouse/AuctionHouseOptimazed.class") == null) {
                throw new IOException("Downloaded jar does not contain AuctionHouse Optimazed's main class");
            }
        } catch (java.util.zip.ZipException ex) {
            throw new IOException("Downloaded file is not a valid jar archive", ex);
        }
    }

    private static boolean isNewer(String candidate, String current) {
        Version a = Version.parse(candidate);
        Version b = Version.parse(current);
        int length = Math.max(a.numbers().length, b.numbers().length);
        for (int i = 0; i < length; i++) {
            long left = i < a.numbers().length ? a.numbers()[i] : 0L;
            long right = i < b.numbers().length ? b.numbers()[i] : 0L;
            if (left != right) return left > right;
        }
        if (a.prerelease().isEmpty() && !b.prerelease().isEmpty()) return true;
        if (!a.prerelease().isEmpty() && b.prerelease().isEmpty()) return false;
        return a.prerelease().compareToIgnoreCase(b.prerelease()) > 0;
    }

    private static boolean matchesAssetPattern(String name, String glob) {
        if (name == null || glob == null || glob.isBlank()) return false;
        StringBuilder regex = new StringBuilder("^");
        for (char c : glob.toCharArray()) {
            if (c == '*') regex.append(".*");
            else if (c == '?') regex.append('.');
            else regex.append(Pattern.quote(String.valueOf(c)));
        }
        regex.append('$');
        return name.matches(regex.toString());
    }

    private static void validateHttpsGitHubUrl(String raw) throws IOException {
        try {
            URI uri = URI.create(raw);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean allowedHost = host.equals("github.com") || host.endsWith(".github.com")
                    || host.equals("githubusercontent.com") || host.endsWith(".githubusercontent.com");
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !allowedHost) {
                throw new IOException("Refusing non-GitHub or non-HTTPS update URL");
            }
        } catch (IllegalArgumentException ex) {
            throw new IOException("GitHub returned an invalid update URL", ex);
        }
    }

    private static String stringValue(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
    }

    private void sendOnCorrectThread(CommandSender sender, String message) {
        Runnable sendTask = () -> send(sender, message);
        if (sender instanceof Player player) {
            scheduler.runForEntity(player, sendTask);
        } else {
            scheduler.runGlobal(sendTask);
        }
    }

    private void send(CommandSender sender, String message) {
        sender.sendMessage(com.sajedmc.auctionhouse.utils.MessageUtil.parse(
                plugin.getConfigManager().getPrefix() + message));
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("<", "‹").replace(">", "›").replace("\n", " ").replace("\r", " ");
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private record Release(String tagName, String htmlUrl, String assetName,
                           String downloadUrl, String digest, long assetSize) { }

    private record Version(long[] numbers, String prerelease) {
        static Version parse(String raw) {
            String normalized = raw == null ? "0" : raw.trim().replaceFirst("^[vV]", "");
            int plus = normalized.indexOf('+');
            if (plus >= 0) normalized = normalized.substring(0, plus);
            int dash = normalized.indexOf('-');
            String prerelease = dash >= 0 ? normalized.substring(dash + 1) : "";
            String numeric = dash >= 0 ? normalized.substring(0, dash) : normalized;
            String[] parts = numeric.split("\\.");
            long[] numbers = new long[parts.length];
            for (int i = 0; i < parts.length; i++) {
                String digits = parts[i].replaceAll("[^0-9].*$", "");
                try { numbers[i] = digits.isBlank() ? 0L : Long.parseLong(digits); }
                catch (NumberFormatException ignored) { numbers[i] = 0L; }
            }
            return new Version(numbers, prerelease);
        }
    }
}
