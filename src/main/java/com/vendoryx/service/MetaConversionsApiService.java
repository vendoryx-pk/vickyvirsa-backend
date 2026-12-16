package com.vendoryx.service;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.vendoryx.config.Env;
import com.vendoryx.dao.GuestCheckoutDAO.CheckoutVariant;
import com.vendoryx.dao.GuestCheckoutDAO.CreatedOrder;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Meta Conversions API — Purchase after guest order commit.
 * Uses same {@code event_id} as browser Pixel for dedupe. Never fails the order.
 */
public class MetaConversionsApiService {

    private static final MetaConversionsApiService INSTANCE = new MetaConversionsApiService();

    private static final String DEFAULT_PIXEL_ID = "2015297212482322";
    private static final String DEFAULT_API_VERSION = "v21.0";
    private static final String EVENT_SOURCE_URL = "https://vickyvirsa.com/order-success";

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ExecutorService executor = Executors.newFixedThreadPool(2, new ThreadFactory() {
        private final AtomicInteger n = new AtomicInteger();

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "meta-capi-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    });

    public static MetaConversionsApiService getInstance() {
        return INSTANCE;
    }

    public record PurchaseLine(String productId, int quantity, BigDecimal unitPrice) {}

    /**
     * Fire-and-forget Purchase. Skips when disabled, token missing, or metaEventId blank.
     */
    public void sendPurchaseAsync(String metaEventId, CreatedOrder order,
                                  List<CheckoutVariant> variants, List<Integer> quantities,
                                  String customerName, String phoneE164, String email,
                                  String city, Boolean marketingConsent,
                                  String clientIp, String clientUserAgent) {
        if (metaEventId == null || metaEventId.isBlank()) {
            return;
        }
        if (!isEnabled()) {
            System.out.println("Meta CAPI skipped: disabled or META_CAPI_ACCESS_TOKEN unset");
            return;
        }

        List<PurchaseLine> lines = new ArrayList<>();
        for (int i = 0; i < variants.size(); i++) {
            CheckoutVariant v = variants.get(i);
            int qty = quantities.get(i);
            lines.add(new PurchaseLine(String.valueOf(v.productId()), qty, v.price()));
        }

        final String eventId = metaEventId.trim();
        final String name = customerName;
        final String phone = phoneE164;
        final String mail = email;
        final String cityNorm = city;
        final boolean consent = Boolean.TRUE.equals(marketingConsent);
        final String ip = blankToNull(clientIp);
        final String ua = blankToNull(clientUserAgent);

        executor.execute(() -> {
            try {
                postPurchase(eventId, order, lines, name, phone, mail, cityNorm, consent, ip, ua);
            } catch (Exception e) {
                System.err.println("Meta CAPI Purchase failed (order not affected) order="
                        + order.orderNumber() + ": " + e.getMessage());
                e.printStackTrace();
            }
        });
    }

    private void postPurchase(String eventId, CreatedOrder order, List<PurchaseLine> lines,
                              String customerName, String phoneE164, String email,
                              String city, boolean marketingConsent,
                              String clientIp, String clientUserAgent) throws Exception {
        String token = accessToken();
        String pixelId = pixelId();
        String version = apiVersion();

        JsonObject userData = new JsonObject();
        // Purchase CAPI: always send hashed phone/name/city so Meta accepts the event.
        // Email only when present. Extra advanced-match fields OK with or without marketingConsent
        // (order already collected these for COD fulfillment).
        addHashed(userData, "ph", normalizePhoneDigits(phoneE164));
        String[] nameParts = splitName(customerName);
        addHashed(userData, "fn", nameParts[0]);
        addHashed(userData, "ln", nameParts[1]);
        addHashed(userData, "ct", normalizeCity(city));
        addHashed(userData, "country", "pk");
        if (email != null && !email.isBlank()) {
            addHashed(userData, "em", normalizeEmail(email));
        }
        if (clientIp != null) {
            userData.addProperty("client_ip_address", clientIp);
        }
        if (clientUserAgent != null) {
            userData.addProperty("client_user_agent", clientUserAgent);
        }

        JsonArray contentIds = new JsonArray();
        JsonArray contents = new JsonArray();
        int numItems = 0;
        for (PurchaseLine line : lines) {
            contentIds.add(line.productId());
            JsonObject c = new JsonObject();
            c.addProperty("id", line.productId());
            c.addProperty("quantity", line.quantity());
            if (line.unitPrice() != null) {
                c.addProperty("item_price", line.unitPrice().doubleValue());
            }
            contents.add(c);
            numItems += line.quantity();
        }

        JsonObject customData = new JsonObject();
        customData.addProperty("currency", "PKR");
        customData.addProperty("value", order.totalAmount() != null
                ? order.totalAmount().doubleValue() : 0d);
        customData.addProperty("order_id", order.orderNumber());
        customData.add("content_ids", contentIds);
        customData.add("contents", contents);
        customData.addProperty("num_items", numItems);
        customData.addProperty("content_type", "product");

        JsonObject event = new JsonObject();
        event.addProperty("event_name", "Purchase");
        event.addProperty("event_time", Instant.now().getEpochSecond());
        event.addProperty("event_id", eventId);
        event.addProperty("event_source_url", EVENT_SOURCE_URL);
        event.addProperty("action_source", "website");
        event.add("user_data", userData);
        event.add("custom_data", customData);

        JsonArray data = new JsonArray();
        data.add(event);
        JsonObject payload = new JsonObject();
        payload.add("data", data);

        String url = "https://graph.facebook.com/" + version + "/" + pixelId
                + "/events?access_token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        int code = response.statusCode();
        String body = response.body() != null ? response.body() : "";
        if (code >= 200 && code < 300) {
            System.out.println("Meta CAPI Purchase OK order=" + order.orderNumber()
                    + " event_id=" + eventId + " http=" + code);
        } else {
            System.err.println("Meta CAPI Purchase HTTP " + code + " order=" + order.orderNumber()
                    + " event_id=" + eventId + " body=" + body);
        }
    }

    private static boolean isEnabled() {
        String enabled = Env.first("META_CAPI_ENABLED");
        if (enabled != null && ("false".equalsIgnoreCase(enabled.trim())
                || "0".equals(enabled.trim()))) {
            return false;
        }
        String token = accessToken();
        return token != null && !token.isBlank();
    }

    private static String accessToken() {
        return Env.first("META_CAPI_ACCESS_TOKEN");
    }

    private static String pixelId() {
        String id = Env.first("META_PIXEL_ID");
        return (id != null && !id.isBlank()) ? id.trim() : DEFAULT_PIXEL_ID;
    }

    private static String apiVersion() {
        String v = Env.first("META_CAPI_API_VERSION");
        return (v != null && !v.isBlank()) ? v.trim() : DEFAULT_API_VERSION;
    }

    private static void addHashed(JsonObject userData, String key, String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return;
        }
        JsonArray arr = new JsonArray();
        arr.add(sha256Hex(normalized));
        userData.add(key, arr);
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(dig);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /** Digits only with country code (e.g. 92300...). */
    static String normalizePhoneDigits(String phoneE164) {
        if (phoneE164 == null || phoneE164.isBlank()) {
            return null;
        }
        String digits = phoneE164.replaceAll("\\D", "");
        return digits.isEmpty() ? null : digits;
    }

    static String normalizeCity(String city) {
        if (city == null || city.isBlank()) {
            return null;
        }
        return city.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    /** [fn, ln] — Meta expects lowercase letters only. */
    static String[] splitName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return new String[]{null, null};
        }
        String cleaned = fullName.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z\\s]", "");
        cleaned = cleaned.replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) {
            return new String[]{null, null};
        }
        int space = cleaned.indexOf(' ');
        if (space < 0) {
            return new String[]{cleaned, null};
        }
        return new String[]{cleaned.substring(0, space), cleaned.substring(space + 1).trim()};
    }

    private static String blankToNull(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        return s.trim();
    }
}
