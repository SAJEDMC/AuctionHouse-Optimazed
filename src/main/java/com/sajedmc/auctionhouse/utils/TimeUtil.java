package com.sajedmc.auctionhouse.utils;

import java.time.Duration;

/**
 * Duration formatting and parsing utilities.
 */
public final class TimeUtil {

    private TimeUtil() {
    }

    public static String formatRemaining(long expiresAtMillis, long nowMillis) {
        long diff = expiresAtMillis - nowMillis;
        if (diff <= 0) {
            return "Expired";
        }
        return formatDurationSeconds(diff / 1000L);
    }

    public static String formatDurationSeconds(long totalSeconds) {
        if (totalSeconds <= 0) {
            return "0s";
        }
        Duration duration = Duration.ofSeconds(totalSeconds);
        long days = duration.toDays();
        long hours = duration.toHoursPart();
        long minutes = duration.toMinutesPart();
        long seconds = duration.toSecondsPart();

        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("d ");
        if (hours > 0) sb.append(hours).append("h ");
        if (minutes > 0) sb.append(minutes).append("m ");
        if (days == 0 && hours == 0 && (seconds > 0 || sb.isEmpty())) {
            sb.append(seconds).append("s");
        }
        return sb.toString().trim();
    }
}
