package dev.serverdev.antiscope.integration;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the short duration syntax used by ban commands ({@code 30d}, {@code 2h30m}, {@code 1w}).
 * An empty string or {@code permanent} means a permanent ban and parses to {@code 0}.
 */
public final class BanDuration {

    private static final Pattern PART = Pattern.compile("(\\d+)\\s*([smhdw])", Pattern.CASE_INSENSITIVE);

    private BanDuration() {
    }

    /** @return milliseconds, or 0 for a permanent ban; -1 when the text is not a valid duration */
    public static long parseMillis(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        String value = text.trim().toLowerCase(Locale.ROOT);
        if (value.equals("perm") || value.equals("permanent")) {
            return 0;
        }
        Matcher matcher = PART.matcher(value);
        long total = 0;
        int matched = 0;
        while (matcher.find()) {
            long amount = Long.parseLong(matcher.group(1));
            long unit = switch (matcher.group(2).toLowerCase(Locale.ROOT)) {
                case "s" -> 1_000L;
                case "m" -> 60_000L;
                case "h" -> 3_600_000L;
                case "d" -> 86_400_000L;
                case "w" -> 7L * 86_400_000L;
                default -> 0L;
            };
            total += amount * unit;
            matched += matcher.group().length();
        }
        // Reject strings with characters outside the recognised parts (spaces are allowed).
        int nonSpace = value.replace(" ", "").length();
        return matched == nonSpace && matched > 0 ? total : -1;
    }

    public static boolean isValid(String text) {
        return parseMillis(text) >= 0;
    }
}