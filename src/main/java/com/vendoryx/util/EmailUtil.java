package com.vendoryx.util;

import java.util.regex.Pattern;

/** Lightweight email checks for guest checkout. */
public final class EmailUtil {

    private static final Pattern EMAIL = Pattern.compile(
            "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private EmailUtil() {}

    /** @return trimmed email or null if blank; throws IllegalArgumentException if invalid */
    public static String normalizeOptional(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        String trimmed = email.trim();
        if (!EMAIL.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Invalid email format");
        }
        return trimmed;
    }
}
