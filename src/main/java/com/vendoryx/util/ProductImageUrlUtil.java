package com.vendoryx.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Normalize product image URLs for API responses and writes.
 * Cloudinary / absolute http(s) URLs pass through with no path prefix.
 */
public final class ProductImageUrlUtil {

    private ProductImageUrlUtil() {}

    /**
     * @return cleaned URL, or null when empty / junk (caller treats as missing).
     */
    public static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String raw = value.trim();
        if (raw.isEmpty()) {
            return null;
        }

        if ((raw.startsWith("\"") && raw.endsWith("\""))
                || (raw.startsWith("'") && raw.endsWith("'"))) {
            raw = raw.substring(1, raw.length() - 1).trim();
            if (raw.isEmpty()) {
                return null;
            }
        }

        String lower = raw.toLowerCase(Locale.ROOT);
        if ("null".equals(lower)
                || "undefined".equals(lower)
                || "(error)".equals(lower)
                || "error".equals(lower)
                || "n/a".equals(lower)) {
            return null;
        }

        if (startsWithIgnoreCase(raw, "https://") || startsWithIgnoreCase(raw, "http://")) {
            return raw;
        }
        if (raw.startsWith("//")) {
            return "https:" + raw;
        }
        if (raw.regionMatches(true, 0, "data:", 0, 5)) {
            return raw;
        }
        // Unknown scheme — do not prefix (avoids turning bad values into "/https:...").
        int scheme = raw.indexOf(':');
        if (scheme > 0 && raw.substring(0, scheme).chars().allMatch(ch ->
                Character.isLetterOrDigit(ch) || ch == '+' || ch == '.' || ch == '-')) {
            return raw;
        }
        return raw.startsWith("/") ? raw : "/" + raw;
    }

    public static boolean isAbsolute(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        return startsWithIgnoreCase(url, "https://")
                || startsWithIgnoreCase(url, "http://")
                || url.regionMatches(true, 0, "data:", 0, 5);
    }

    /**
     * Prefer hosted absolute URLs when mixed with legacy relative paths.
     */
    public static String pickPreferred(List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            return null;
        }
        List<String> cleaned = new ArrayList<>();
        for (String url : urls) {
            String n = normalize(url);
            if (n != null) {
                cleaned.add(n);
            }
        }
        if (cleaned.isEmpty()) {
            return null;
        }
        for (String url : cleaned) {
            if (isAbsolute(url)) {
                return url;
            }
        }
        return cleaned.get(0);
    }

    public static List<String> preferHosted(List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> cleaned = new LinkedHashSet<>();
        for (String url : urls) {
            String n = normalize(url);
            if (n != null) {
                cleaned.add(n);
            }
        }
        List<String> absolute = cleaned.stream().filter(ProductImageUrlUtil::isAbsolute).toList();
        if (!absolute.isEmpty()) {
            return absolute;
        }
        return List.copyOf(cleaned);
    }

    private static boolean startsWithIgnoreCase(String value, String prefix) {
        return value.regionMatches(true, 0, prefix, 0, prefix.length());
    }
}
