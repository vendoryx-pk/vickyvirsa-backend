package com.vendoryx.util;

/**
 * Pakistan phone normalization used by guest checkout and order tracking.
 * Input: {@code 03XXXXXXXXX} or {@code +92...} (also 3... / 92...).
 * Customers check allows both local and E.164; new rows prefer E.164 for uniqueness.
 */
public final class PhoneUtil {

    private PhoneUtil() {}

    /**
     * Accepts 03XXXXXXXXX / 3XXXXXXXXX / 92... / +92...
     * @return E.164 ({@code +92...}) or null if invalid
     */
    public static String normalizePhoneE164(String phone) {
        String local = normalizePhoneLocal03(phone);
        if (local == null) {
            return null;
        }
        return "+92" + local.substring(1);
    }

    /**
     * Digits-only local mobile: {@code 03XXXXXXXXX} (11 digits).
     * @return local form or null if invalid
     */
    public static String normalizePhoneLocal03(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String digits = phone.replaceAll("\\D", "");
        if (digits.startsWith("92") && digits.length() == 12) {
            digits = "0" + digits.substring(2);
        } else if (digits.length() == 10 && digits.startsWith("3")) {
            digits = "0" + digits;
        }
        if (digits.matches("^03[0-9]{9}$")) {
            return digits;
        }
        return null;
    }
}
