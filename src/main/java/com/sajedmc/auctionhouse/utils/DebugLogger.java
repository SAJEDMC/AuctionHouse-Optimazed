package com.sajedmc.auctionhouse.utils;

import com.sajedmc.auctionhouse.config.ConfigManager;
import org.bukkit.plugin.Plugin;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Centralized audit and scoped debug logger with sensitive data redaction.
 */
public final class DebugLogger {

    private static final Pattern PASSWORD_PATTERN = Pattern.compile("(?i)(password|pass|secret|token|webhook[_-]?url|authorization)\\s*[:=]\\s*[^\\s,;]+");
    private static final Pattern URL_WEBHOOK_PATTERN = Pattern.compile("https?://(?:canary\\.|ptb\\.)?discord(?:app)?\\.com/api/webhooks/\\S+");

    private final Plugin plugin;
    private final ConfigManager config;
    private final File logFile;

    public DebugLogger(Plugin plugin, ConfigManager config) {
        this.plugin = plugin;
        this.config = config;
        this.logFile = new File(plugin.getDataFolder(), config.getLogFileName());
    }

    public void debug(Scope scope, String message) {
        if (!config.isDebugEnabled() || !config.isDebugScopeEnabled(scope)) {
            return;
        }
        String sanitized = redact(message);
        plugin.getLogger().info("[DEBUG:" + scope.name() + "] " + sanitized);
    }

    public void auditToFile(String category, String message) {
        if (!config.isFileLoggingEnabled()) {
            return;
        }
        String sanitized = redact(message);
        String line = Instant.now() + " [" + category + "] " + sanitized;
        synchronized (this) {
            try {
                File parent = logFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                try (BufferedWriter writer = new BufferedWriter(new FileWriter(logFile, StandardCharsets.UTF_8, true))) {
                    writer.write(line);
                    writer.newLine();
                }
            } catch (IOException ex) {
                plugin.getLogger().warning("Failed to write audit log: " + ex.getMessage());
            }
        }
    }

    public static String redact(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String out = PASSWORD_PATTERN.matcher(input).replaceAll("$1=[REDACTED]");
        out = URL_WEBHOOK_PATTERN.matcher(out).replaceAll("[REDACTED_WEBHOOK_URL]");
        return out;
    }

    public enum Scope {
        DATABASE,
        ECONOMY,
        LIFECYCLE,
        GUI,
        REDIS
    }
}
