package com.vendoryx.dao;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * VickyVirsa guest COD checkout persistence (Neon B2C schema).
 */
public class GuestCheckoutDAO {

    public record CheckoutVariant(
            long variantId,
            long productId,
            String productName,
            String variantName,
            String sku,
            BigDecimal price,
            int stockQuantity,
            boolean freeDelivery
    ) {}

    public record ShippingQuote(BigDecimal fee, BigDecimal freeOver, String matchedCity) {}

    public record CreatedOrder(long orderId, String orderNumber, BigDecimal totalAmount,
                               String orderStatus, String paymentMethod, String paymentStatus,
                               BigDecimal subtotal, BigDecimal deliveryCharge) {}

    /** Cheapest active variant for product; locks row. Null if product/variant missing. */
    public CheckoutVariant lockCheapestActiveVariant(Connection conn, long productId) throws SQLException {
        return loadCheapestActiveVariant(conn, productId, true);
    }

    /** Cheapest active variant without row lock (cart/checkout quote). */
    public CheckoutVariant findCheapestActiveVariant(Connection conn, long productId) throws SQLException {
        return loadCheapestActiveVariant(conn, productId, false);
    }

    private CheckoutVariant loadCheapestActiveVariant(Connection conn, long productId, boolean forUpdate)
            throws SQLException {
        String sql = """
                SELECT v.variant_id, v.product_id, p.product_name, v.variant_name, v.sku,
                       v.price, v.stock_quantity, p.free_delivery
                FROM product_variants v
                JOIN products p ON p.product_id = v.product_id
                WHERE v.product_id = ?
                  AND v.is_active = TRUE
                  AND p.is_active = TRUE
                ORDER BY v.price ASC, v.sort_order ASC, v.variant_id ASC
                LIMIT 1
                """ + (forUpdate ? " FOR UPDATE OF v" : "");
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, productId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new CheckoutVariant(
                        rs.getLong("variant_id"),
                        rs.getLong("product_id"),
                        rs.getString("product_name"),
                        rs.getString("variant_name"),
                        rs.getString("sku"),
                        rs.getBigDecimal("price"),
                        rs.getInt("stock_quantity"),
                        rs.getBoolean("free_delivery")
                );
            }
        }
    }

    /** Atomic stock decrement. Returns false if insufficient stock / inactive. */
    public boolean deductVariantStock(Connection conn, long variantId, int qty) throws SQLException {
        String sql = """
                UPDATE product_variants
                SET stock_quantity = stock_quantity - ?,
                    updated_at = now()
                WHERE variant_id = ?
                  AND is_active = TRUE
                  AND stock_quantity >= ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, qty);
            ps.setLong(2, variantId);
            ps.setInt(3, qty);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * City rate preferred; falls back to active city='*'.
     * Null if neither found.
     */
    public ShippingQuote resolveShipping(Connection conn, String city) throws SQLException {
        String sql = """
                SELECT city, fee, free_over
                FROM shipping_rates
                WHERE is_active = TRUE
                  AND (LOWER(city) = LOWER(?) OR city = '*')
                ORDER BY CASE WHEN LOWER(city) = LOWER(?) THEN 0 ELSE 1 END,
                         rate_id ASC
                LIMIT 1
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, city);
            ps.setString(2, city);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new ShippingQuote(
                        rs.getBigDecimal("fee"),
                        rs.getBigDecimal("free_over"),
                        rs.getString("city")
                );
            }
        }
    }

    /**
     * Upsert by phone inside the order transaction.
     * Input accepts {@code 03...} and {@code +92...}; lookup matches both stored forms.
     * New/updated rows store E.164 (constraint also allows local {@code 03...}).
     * Non-blank name/email/whatsapp/city overwrite; blank values keep existing.
     * {@code marketingConsent == null} leaves consent unchanged (insert defaults false).
     * Always bumps {@code total_orders}, {@code total_spent}, {@code last_order_at}.
     */
    public long upsertCustomer(Connection conn, String fullName, String phoneLocal03, String phoneE164,
                               String email, String whatsapp, String city, Boolean marketingConsent,
                               BigDecimal orderTotal) throws SQLException {
        Long existingId = findCustomerIdByPhone(conn, phoneLocal03, phoneE164);
        if (existingId != null) {
            updateCustomerProfile(conn, existingId, fullName, phoneE164, email, whatsapp, city,
                    marketingConsent, orderTotal);
            return existingId;
        }
        try {
            return insertCustomer(conn, fullName, phoneE164, email, whatsapp, city,
                    marketingConsent, orderTotal);
        } catch (SQLException e) {
            // Concurrent insert on same phone — lock existing row and update.
            if (!"23505".equals(e.getSQLState())) {
                throw e;
            }
            Long racedId = findCustomerIdByPhone(conn, phoneLocal03, phoneE164);
            if (racedId == null) {
                throw e;
            }
            updateCustomerProfile(conn, racedId, fullName, phoneE164, email, whatsapp, city,
                    marketingConsent, orderTotal);
            return racedId;
        }
    }

    private Long findCustomerIdByPhone(Connection conn, String phoneLocal03, String phoneE164)
            throws SQLException {
        String sql = """
                SELECT customer_id FROM customers
                WHERE phone = ? OR phone = ?
                ORDER BY CASE WHEN phone = ? THEN 0 ELSE 1 END
                LIMIT 1
                FOR UPDATE
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, phoneE164);
            ps.setString(2, phoneLocal03);
            ps.setString(3, phoneE164);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return rs.getLong(1);
            }
        }
    }

    private void updateCustomerProfile(Connection conn, long customerId, String fullName,
                                       String phoneE164, String email, String whatsapp, String city,
                                       Boolean marketingConsent, BigDecimal orderTotal) throws SQLException {
        String sql = """
                UPDATE customers SET
                    phone = ?,
                    full_name = CASE
                        WHEN ? IS NOT NULL AND BTRIM(?) <> '' THEN BTRIM(?)
                        ELSE full_name
                    END,
                    email = CASE
                        WHEN ? IS NOT NULL AND BTRIM(?) <> '' THEN BTRIM(?)
                        ELSE email
                    END,
                    whatsapp = CASE
                        WHEN ? IS NOT NULL AND BTRIM(?) <> '' THEN BTRIM(?)
                        ELSE whatsapp
                    END,
                    city = CASE
                        WHEN ? IS NOT NULL AND BTRIM(?) <> '' THEN BTRIM(?)
                        ELSE city
                    END,
                    marketing_consent = COALESCE(?, marketing_consent),
                    total_orders = total_orders + 1,
                    total_spent = total_spent + ?,
                    last_order_at = now(),
                    updated_at = now()
                WHERE customer_id = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int i = 1;
            ps.setString(i++, phoneE164);
            i = bindNullableTextThrice(ps, i, fullName);
            i = bindNullableTextThrice(ps, i, email);
            i = bindNullableTextThrice(ps, i, whatsapp);
            i = bindNullableTextThrice(ps, i, city);
            if (marketingConsent == null) {
                ps.setNull(i++, Types.BOOLEAN);
            } else {
                ps.setBoolean(i++, marketingConsent);
            }
            ps.setBigDecimal(i++, orderTotal);
            ps.setLong(i, customerId);
            ps.executeUpdate();
        }
    }

    private long insertCustomer(Connection conn, String fullName, String phoneE164,
                                String email, String whatsapp, String city, Boolean marketingConsent,
                                BigDecimal orderTotal) throws SQLException {
        String sql = """
                INSERT INTO customers (
                    full_name, phone, email, whatsapp, city, marketing_consent,
                    total_orders, total_spent, last_order_at
                ) VALUES (?, ?, ?, ?, ?, ?, 1, ?, now())
                RETURNING customer_id
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, fullName);
            ps.setString(2, phoneE164);
            setNullableString(ps, 3, email);
            setNullableString(ps, 4, whatsapp);
            setNullableString(ps, 5, city);
            ps.setBoolean(6, marketingConsent != null && marketingConsent);
            ps.setBigDecimal(7, orderTotal);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Failed to insert customer");
                }
                return rs.getLong(1);
            }
        }
    }

    private static int bindNullableTextThrice(PreparedStatement ps, int start, String value)
            throws SQLException {
        if (value == null || value.isBlank()) {
            ps.setNull(start, Types.VARCHAR);
            ps.setNull(start + 1, Types.VARCHAR);
            ps.setNull(start + 2, Types.VARCHAR);
        } else {
            String trimmed = value.trim();
            ps.setString(start, trimmed);
            ps.setString(start + 1, trimmed);
            ps.setString(start + 2, trimmed);
        }
        return start + 3;
    }

    private static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null || value.isBlank()) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value.trim());
        }
    }

    public CreatedOrder insertOrder(Connection conn, long customerId, String shipName, String shipPhone,
                                    String shipEmail, String shipAddress, String shipCity,
                                    BigDecimal subtotal, BigDecimal deliveryCharge, BigDecimal discount,
                                    BigDecimal totalAmount, String customerNotes) throws SQLException {
        String sql = """
                INSERT INTO orders (
                    customer_id,
                    ship_name, ship_phone, ship_email, ship_address, ship_city,
                    subtotal, shipping_fee, delivery_charge, discount_amount, total_amount,
                    payment_method, payment_status, order_status, customer_notes,
                    customer_name, customer_phone, customer_address, customer_city
                ) VALUES (
                    ?,
                    ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?,
                    'COD', 'UNPAID', 'PENDING', ?,
                    ?, ?, ?, ?
                )
                RETURNING order_id, order_number, total_amount, order_status, payment_method, payment_status,
                          subtotal, delivery_charge
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int i = 1;
            ps.setLong(i++, customerId);
            ps.setString(i++, shipName);
            ps.setString(i++, shipPhone);
            if (shipEmail == null || shipEmail.isBlank()) {
                ps.setNull(i++, Types.VARCHAR);
            } else {
                ps.setString(i++, shipEmail);
            }
            ps.setString(i++, shipAddress);
            ps.setString(i++, shipCity);
            ps.setBigDecimal(i++, subtotal);
            // Keep shipping_fee in sync for older readers / reports.
            ps.setBigDecimal(i++, deliveryCharge);
            ps.setBigDecimal(i++, deliveryCharge);
            ps.setBigDecimal(i++, discount);
            ps.setBigDecimal(i++, totalAmount);
            ps.setString(i++, customerNotes);
            ps.setString(i++, shipName);
            ps.setString(i++, shipPhone);
            ps.setString(i++, shipAddress);
            ps.setString(i, shipCity);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Failed to insert guest order");
                }
                return new CreatedOrder(
                        rs.getLong("order_id"),
                        rs.getString("order_number"),
                        rs.getBigDecimal("total_amount"),
                        rs.getString("order_status"),
                        rs.getString("payment_method"),
                        rs.getString("payment_status"),
                        rs.getBigDecimal("subtotal"),
                        rs.getBigDecimal("delivery_charge")
                );
            }
        }
    }

    public void insertOrderItem(Connection conn, long orderId, CheckoutVariant variant,
                                int quantity, BigDecimal unitPrice, BigDecimal lineTotal)
            throws SQLException {
        String sql = """
                INSERT INTO order_items (
                    order_id, variant_id, product_name, variant_name, sku,
                    quantity, unit_price, line_total
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            ps.setLong(2, variant.variantId());
            ps.setString(3, variant.productName());
            ps.setString(4, variant.variantName());
            ps.setString(5, variant.sku());
            ps.setInt(6, quantity);
            ps.setBigDecimal(7, unitPrice);
            ps.setBigDecimal(8, lineTotal);
            ps.executeUpdate();
        }
    }

    public void insertStatusHistory(Connection conn, long orderId, String newStatus, String comments)
            throws SQLException {
        String sql = """
                INSERT INTO order_status_history (order_id, old_status, new_status, changed_by_admin_id, comments)
                VALUES (?, NULL, ?, NULL, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            ps.setString(2, newStatus);
            ps.setString(3, comments);
            ps.executeUpdate();
        }
    }

    public void insertCodPayment(Connection conn, long orderId, BigDecimal amount) throws SQLException {
        String sql = """
                INSERT INTO payments (order_id, method_code, amount, currency, status)
                VALUES (?, 'COD', ?, 'PKR', 'INITIATED')
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            ps.setBigDecimal(2, amount);
            ps.executeUpdate();
        }
    }

    public Map<String, Object> toResponse(CreatedOrder order) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", order.orderId());
        data.put("orderNumber", order.orderNumber());
        data.put("subtotal", order.subtotal());
        data.put("deliveryCharge", order.deliveryCharge());
        data.put("shippingFee", order.deliveryCharge()); // legacy alias
        data.put("codAmount", order.totalAmount());
        data.put("total", order.totalAmount());
        data.put("status", order.orderStatus());
        data.put("paymentMethod", order.paymentMethod());
        data.put("paymentStatus", order.paymentStatus());
        return data;
    }
}
