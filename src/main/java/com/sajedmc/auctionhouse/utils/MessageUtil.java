package com.sajedmc.auctionhouse.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Map;

/**
 * MiniMessage formatting and multi-channel messaging utility.
 */
public final class MessageUtil {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private MessageUtil() {
    }

    public static Component parse(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        return MINI_MESSAGE.deserialize(raw);
    }

    public static Component parse(String raw, Map<String, String> placeholders) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        String formatted = applyPlaceholders(raw, placeholders);
        return MINI_MESSAGE.deserialize(formatted);
    }

    public static String applyPlaceholders(String raw, Map<String, String> placeholders) {
        if (raw == null) {
            return "";
        }
        if (placeholders == null || placeholders.isEmpty()) {
            return raw;
        }
        String result = raw;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue() == null ? "" : entry.getValue();
            result = result.replace("{" + key + "}", value);
        }
        return result;
    }

    public static String toPlainText(Component component) {
        if (component == null) {
            return "";
        }
        return PLAIN.serialize(component);
    }

    public static void sendPrefixed(CommandSender sender, String prefix, String rawMessage, Map<String, String> placeholders) {
        if (sender == null || rawMessage == null || rawMessage.isEmpty()) {
            return;
        }
        String full = (prefix != null ? prefix : "") + applyPlaceholders(rawMessage, placeholders);
        sender.sendMessage(MINI_MESSAGE.deserialize(full));
    }

    public static void sendActionBar(Player player, String rawMessage, Map<String, String> placeholders) {
        if (player == null || rawMessage == null || rawMessage.isEmpty()) {
            return;
        }
        player.sendActionBar(parse(rawMessage, placeholders));
    }

    public static void sendTitle(Player player, String titleRaw, String subtitleRaw, Map<String, String> placeholders) {
        if (player == null) {
            return;
        }
        Component title = parse(titleRaw, placeholders);
        Component subtitle = parse(subtitleRaw, placeholders);
        player.showTitle(Title.title(title, subtitle, Title.Times.times(
                Duration.ofMillis(250),
                Duration.ofMillis(2000),
                Duration.ofMillis(350)
        )));
    }
}
