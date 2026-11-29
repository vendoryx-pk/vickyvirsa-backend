package com.vendoryx.dao;

import com.vendoryx.config.DBConnection;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Admin order list/detail for VickyVirsa B2C schema. */
public class AdminOrderDAO {

    public Map<String, Object> list(String status, LocalDate from, LocalDate to, String q,
                                    int page, int size) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();

        if (status != null && !status.isBlank()) {
            where.append(" AND o.order_status = ?");
            params.add(status.trim().toUpperCase());
        }
        if (from != null) {
            where.append(" AND o.created_at >= ?");
            params.add(Timestamp.valueOf(from.atStartOfDay()));
        }
        if (to != null) {
            where.append(" AND o.created_at < ?");
            params.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
        }
        if (q != null && !q.isBlank()) {
            where.append(" AND (o.order_number ILIKE ? OR o.ship_phone ILIKE ? OR o.customer_phone ILIKE ?)");
            String like = "%" + q.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }

        String countSql = "SELECT COUNT(*) FROM orders o" + where;
        int total;
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(countSql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                total = rs.getInt(1);
            }
        }

        String dataSql = """
                SELECT o.order_id, o.order_number, o.customer_id, o.ship_name, o.ship_phone, o.ship_city,
                       o.subtotal, o.shipping_fee, o.delivery_charge, o.discount_amount, o.total_amount,
                       o.payment_method, o.payment_status, o.order_status,
                       o.courier_name, o.tracking_number, o.created_at, o.updated_at
                FROM orders o
                """ + where + " ORDER BY o.created_at DESC LIMIT ? OFFSET ?";
        List<Map<String, Object>> items = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(dataSql)) {
            bind(ps, params);
            ps.setInt(params.size() + 1, size);
            ps.setInt(params.size() + 2, (page - 1) * size);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapOrderSummary(rs));
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("page", page);
        result.put("size", size);
        result.put("total", total);
        return result;
    }

    public Map<String, Object> getDetail(long orderId) throws SQLException {
        try (Connection conn = DBConnection.getConnection()) {
            Map<String, Object> order = loadHeader(conn, orderId);
            if (order == null) {
                return null;
            }
            order.put("customer", loadCustomer(conn, ((Number) order.get("customerId")).longValue()));
            order.put("items", loadItems(conn, orderId));
            order.put("payments", loadPayments(conn, orderId));
            order.put("statusHistory", loadHistory(conn, orderId));
            return order;
        }
    }

    /**
     * Print/packing list: orders in [from, to] (to day inclusive), optional status (null = all),
     * each with line items. Ordered by created_at ASC.
     */
    public List<Map<String, Object>> listForPrint(LocalDate from, LocalDate to, String status)
            throws SQLException {
        StringBuilder where = new StringBuilder("""
                WHERE o.created_at >= ?
                  AND o.created_at < ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(Timestamp.valueOf(from.atStartOfDay()));
        params.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));

        if (status != null && !status.isBlank()) {
            where.append(" AND o.order_status = ?");
            params.add(status.trim().toUpperCase());
        }

        String sql = """
                SELECT o.order_id, o.order_number,
                       COALESCE(NULLIF(TRIM(o.ship_name), ''), o.customer_name) AS customer_name,
                       COALESCE(NULLIF(TRIM(o.ship_phone), ''), o.customer_phone) AS phone,
                       NULLIF(TRIM(o.ship_email), '') AS email,
                       COALESCE(NULLIF(TRIM(o.ship_address), ''), o.customer_address) AS address,
                       COALESCE(NULLIF(TRIM(o.ship_city), ''), o.customer_city) AS city,
                       o.subtotal, o.shipping_fee, o.delivery_charge, o.total_amount,
                       o.payment_method, o.order_status, o.created_at,
                       o.customer_notes, o.admin_notes
                FROM orders o
                """ + where + " ORDER BY o.created_at ASC, o.order_id ASC";

        List<Map<String, Object>> orders = new ArrayList<>();
        List<Long> orderIds = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long orderId = rs.getLong("order_id");
                    orderIds.add(orderId);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("orderId", orderId);
                    m.put("orderNumber", rs.getString("order_number"));
                    m.put("customerName", rs.getString("customer_name"));
                    m.put("phone", rs.getString("phone"));
                    m.put("email", rs.getString("email"));
                    m.put("address", rs.getString("address"));
                    m.put("city", rs.getString("city"));
                    BigDecimal subtotal = rs.getBigDecimal("subtotal");
                    BigDecimal deliveryCharge = rs.getBigDecimal("delivery_charge");
                    BigDecimal codAmount = rs.getBigDecimal("total_amount");
                    m.put("subtotal", subtotal);
                    m.put("deliveryCharge", deliveryCharge);
                    m.put("shippingFee", rs.getBigDecimal("shipping_fee"));
                    m.put("codAmount", codAmount);
                    m.put("total", codAmount);
                    m.put("paymentMethod", rs.getString("payment_method"));
                    m.put("status", rs.getString("order_status"));
                    m.put("createdAt", ts(rs.getTimestamp("created_at")));
                    m.put("customerNote", rs.getString("customer_notes"));
                    m.put("internalNote", rs.getString("admin_notes"));
                    m.put("items", new ArrayList<Map<String, Object>>());
                    orders.add(m);
                }
            }

            if (!orderIds.isEmpty()) {
                Map<Long, List<Map<String, Object>>> itemsByOrder = loadItemsForOrders(conn, orderIds);
                for (Map<String, Object> order : orders) {
                    long id = ((Number) order.get("orderId")).longValue();
                    order.put("items", itemsByOrder.getOrDefault(id, List.of()));
                }
            }
        }
        return orders;
    }

    /**
     * Courier slip payload only — no internal notes, prices beyond COD total, or stock/cost.
     * Filter by order ids (preferred) or by status. Ordered by created_at ASC.
     */
    public List<Map<String, Object>> listCourierSlips(List<Long> orderIds, String status)
            throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();

        if (orderIds != null && !orderIds.isEmpty()) {
            where.append(" AND o.order_id IN (");
            for (int i = 0; i < orderIds.size(); i++) {
                if (i > 0) {
                    where.append(',');
                }
                where.append('?');
                params.add(orderIds.get(i));
            }
            where.append(')');
        } else if (status != null && !status.isBlank()) {
            where.append(" AND o.order_status = ?");
            params.add(status.trim().toUpperCase());
        } else {
            return List.of();
        }

        String sql = """
                SELECT o.order_id, o.order_number, o.created_at,
                       COALESCE(NULLIF(TRIM(o.ship_name), ''), o.customer_name) AS customer_name,
                       COALESCE(NULLIF(TRIM(o.ship_phone), ''), o.customer_phone) AS phone,
                       COALESCE(NULLIF(TRIM(o.ship_address), ''), o.customer_address) AS address,
                       COALESCE(NULLIF(TRIM(o.ship_city), ''), o.customer_city) AS city,
                       o.subtotal, o.delivery_charge, o.total_amount, o.customer_notes
                FROM orders o
                """ + where + " ORDER BY o.created_at ASC, o.order_id ASC";

        List<Map<String, Object>> slips = new ArrayList<>();
        List<Long> foundIds = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                Object v = params.get(i);
                if (v instanceof Long l) {
                    ps.setLong(i + 1, l);
                } else {
                    ps.setString(i + 1, String.valueOf(v));
                }
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long orderId = rs.getLong("order_id");
                    foundIds.add(orderId);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("orderId", orderId);
                    m.put("orderNumber", rs.getString("order_number"));
                    m.put("createdAt", ts(rs.getTimestamp("created_at")));
                    m.put("customerName", rs.getString("customer_name"));
                    m.put("phone", rs.getString("phone"));
                    m.put("address", rs.getString("address"));
                    m.put("city", rs.getString("city"));
                    m.put("subtotal", rs.getBigDecimal("subtotal"));
                    m.put("deliveryCharge", rs.getBigDecimal("delivery_charge"));
                    m.put("codAmount", rs.getBigDecimal("total_amount"));
                    // customer_notes intentionally omitted from courier slips
                    m.put("items", new ArrayList<Map<String, Object>>());
                    slips.add(m);
                }
            }

            if (!foundIds.isEmpty()) {
                Map<Long, List<Map<String, Object>>> itemsByOrder = loadCourierItemsForOrders(conn, foundIds);
                for (int i = 0; i < slips.size(); i++) {
                    slips.get(i).put("items", itemsByOrder.getOrDefault(foundIds.get(i), List.of()));
                }
            }
        }
        return slips;
    }

    private Map<Long, List<Map<String, Object>>> loadItemsForOrders(Connection conn, List<Long> orderIds)
            throws SQLException {
        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < orderIds.size(); i++) {
            if (i > 0) {
                placeholders.append(',');
            }
            placeholders.append('?');
        }
        String sql = """
                SELECT order_id, product_name, variant_name, quantity, unit_price, line_total
                FROM order_items
                WHERE order_id IN (""" + placeholders + ") ORDER BY order_id, order_item_id";

        Map<Long, List<Map<String, Object>>> byOrder = new LinkedHashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < orderIds.size(); i++) {
                ps.setLong(i + 1, orderIds.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long orderId = rs.getLong("order_id");
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("productName", rs.getString("product_name"));
                    item.put("variantName", rs.getString("variant_name"));
                    item.put("quantity", rs.getInt("quantity"));
                    item.put("price", rs.getBigDecimal("unit_price"));
                    item.put("lineTotal", rs.getBigDecimal("line_total"));
                    byOrder.computeIfAbsent(orderId, k -> new ArrayList<>()).add(item);
                }
            }
        }
        return byOrder;
    }

    /** Courier items: name + qty only (no unit price / line total). */
    private Map<Long, List<Map<String, Object>>> loadCourierItemsForOrders(Connection conn, List<Long> orderIds)
            throws SQLException {
        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < orderIds.size(); i++) {
            if (i > 0) {
                placeholders.append(',');
            }
            placeholders.append('?');
        }
        String sql = """
                SELECT order_id, product_name, variant_name, quantity
                FROM order_items
                WHERE order_id IN (""" + placeholders + ") ORDER BY order_id, order_item_id";

        Map<Long, List<Map<String, Object>>> byOrder = new LinkedHashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < orderIds.size(); i++) {
                ps.setLong(i + 1, orderIds.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long orderId = rs.getLong("order_id");
                    String productName = rs.getString("product_name");
                    String variantName = rs.getString("variant_name");
                    String name = productName;
                    if (variantName != null && !variantName.isBlank()
                            && (productName == null || !variantName.equalsIgnoreCase(productName.trim()))) {
                        name = (productName == null || productName.isBlank())
                                ? variantName
                                : productName + " (" + variantName + ")";
                    }
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("name", name);
                    item.put("qty", rs.getInt("quantity"));
                    byOrder.computeIfAbsent(orderId, k -> new ArrayList<>()).add(item);
                }
            }
        }
        return byOrder;
    }

    public Map<String, Object> lockOrder(Connection conn, long orderId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT order_id FROM orders WHERE order_id = ? FOR UPDATE")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
            }
        }
        return loadHeader(conn, orderId);
    }

    public void updateStatus(Connection conn, long orderId, String newStatus, String comments,
                             String courierName, String trackingNumber) throws SQLException {
        StringBuilder sql = new StringBuilder("""
                UPDATE orders SET
                    order_status = ?,
                    updated_at = now()
                """);
        List<Object> params = new ArrayList<>();
        params.add(newStatus);

        switch (newStatus) {
            case "CONFIRMED" -> sql.append(", confirmed_at = COALESCE(confirmed_at, now())");
            case "DISPATCHED" -> {
                sql.append(", dispatched_at = COALESCE(dispatched_at, now())");
                if (courierName != null && !courierName.isBlank()) {
                    sql.append(", courier_name = ?");
                    params.add(courierName.trim());
                }
                if (trackingNumber != null && !trackingNumber.isBlank()) {
                    sql.append(", tracking_number = ?");
                    params.add(trackingNumber.trim());
                }
            }
            case "DELIVERED" -> sql.append(", delivered_at = COALESCE(delivered_at, now())");
            case "CANCELLED" -> {
                sql.append(", cancelled_at = COALESCE(cancelled_at, now())");
                if (comments != null && !comments.isBlank()) {
                    sql.append(", cancel_reason = ?");
                    params.add(comments.trim());
                }
            }
            case "RETURNED" -> {
                // no dedicated returned_at column; keep admin trail via history
            }
            default -> {
            }
        }

        sql.append(" WHERE order_id = ?");
        params.add(orderId);

        try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                Object v = params.get(i);
                if (v instanceof Long l) {
                    ps.setLong(i + 1, l);
                } else {
                    ps.setString(i + 1, String.valueOf(v));
                }
            }
            ps.executeUpdate();
        }
    }

    public void insertStatusHistory(Connection conn, long orderId, String oldStatus, String newStatus,
                                    Integer adminId, String internalNote, String customerNote)
            throws SQLException {
        String sql = """
                INSERT INTO order_status_history
                    (order_id, old_status, new_status, changed_by_admin_id, comments, customer_note)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            if (oldStatus == null) {
                ps.setNull(2, Types.VARCHAR);
            } else {
                ps.setString(2, oldStatus);
            }
            ps.setString(3, newStatus);
            if (adminId == null) {
                ps.setNull(4, Types.INTEGER);
            } else {
                ps.setInt(4, adminId);
            }
            if (internalNote == null || internalNote.isBlank()) {
                ps.setNull(5, Types.VARCHAR);
            } else {
                ps.setString(5, internalNote.trim());
            }
            if (customerNote == null || customerNote.isBlank()) {
                ps.setNull(6, Types.VARCHAR);
            } else {
                ps.setString(6, customerNote.trim());
            }
            ps.executeUpdate();
        }
    }

    public void restoreStockForOrder(Connection conn, long orderId) throws SQLException {
        String sql = """
                UPDATE product_variants v
                SET stock_quantity = v.stock_quantity + oi.quantity,
                    updated_at = now()
                FROM order_items oi
                WHERE oi.order_id = ?
                  AND oi.variant_id = v.variant_id
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            ps.executeUpdate();
        }
    }

    /** COD delivery capture: orders.payment_status=PAID, payments.status=SUCCESS */
    public void markCodPaid(Connection conn, long orderId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                UPDATE orders
                SET payment_status = 'PAID', updated_at = now()
                WHERE order_id = ? AND payment_method = 'COD'
                """)) {
            ps.setLong(1, orderId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("""
                UPDATE payments
                SET status = 'SUCCESS', updated_at = now()
                WHERE order_id = ?
                  AND method_code = 'COD'
                  AND status IN ('INITIATED', 'PENDING')
                """)) {
            ps.setLong(1, orderId);
            ps.executeUpdate();
        }
    }

    private Map<String, Object> loadHeader(Connection conn, long orderId) throws SQLException {
        String sql = """
                SELECT o.order_id, o.order_number, o.customer_id,
                       o.ship_name, o.ship_phone, o.ship_email, o.ship_address, o.ship_city,
                       o.ship_province, o.ship_postal_code,
                       o.subtotal, o.shipping_fee, o.delivery_charge, o.discount_amount, o.total_amount,
                       o.payment_method, o.payment_status, o.order_status,
                       o.courier_name, o.tracking_number, o.customer_notes, o.admin_notes,
                       o.cancel_reason, o.confirmed_at, o.dispatched_at, o.delivered_at, o.cancelled_at,
                       o.created_at, o.updated_at,
                       o.customer_name, o.customer_phone, o.customer_address, o.customer_city
                FROM orders o
                WHERE o.order_id = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return mapOrderDetail(rs);
            }
        }
    }

    private Map<String, Object> loadCustomer(Connection conn, long customerId) throws SQLException {
        String sql = """
                SELECT customer_id, full_name, phone, email, total_orders, total_spent, last_order_at
                FROM customers WHERE customer_id = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("customerId", rs.getLong("customer_id"));
                c.put("fullName", rs.getString("full_name"));
                c.put("phone", rs.getString("phone"));
                c.put("email", rs.getString("email"));
                c.put("totalOrders", rs.getInt("total_orders"));
                c.put("totalSpent", rs.getBigDecimal("total_spent"));
                c.put("lastOrderAt", ts(rs.getTimestamp("last_order_at")));
                return c;
            }
        }
    }

    private List<Map<String, Object>> loadItems(Connection conn, long orderId) throws SQLException {
        String sql = """
                SELECT order_item_id, variant_id, product_name, variant_name, sku,
                       quantity, unit_price, line_total
                FROM order_items WHERE order_id = ? ORDER BY order_item_id
                """;
        List<Map<String, Object>> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("orderItemId", rs.getLong("order_item_id"));
                    m.put("variantId", rs.getLong("variant_id"));
                    m.put("productName", rs.getString("product_name"));
                    m.put("variantName", rs.getString("variant_name"));
                    m.put("sku", rs.getString("sku"));
                    m.put("quantity", rs.getInt("quantity"));
                    m.put("unitPrice", rs.getBigDecimal("unit_price"));
                    m.put("lineTotal", rs.getBigDecimal("line_total"));
                    items.add(m);
                }
            }
        }
        return items;
    }

    private List<Map<String, Object>> loadPayments(Connection conn, long orderId) throws SQLException {
        String sql = """
                SELECT payment_id, method_code, amount, currency, status, provider, provider_reference, created_at
                FROM payments WHERE order_id = ? ORDER BY payment_id
                """;
        List<Map<String, Object>> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("paymentId", rs.getLong("payment_id"));
                    m.put("methodCode", rs.getString("method_code"));
                    m.put("amount", rs.getBigDecimal("amount"));
                    m.put("currency", rs.getString("currency"));
                    m.put("status", rs.getString("status"));
                    m.put("provider", rs.getString("provider"));
                    m.put("providerReference", rs.getString("provider_reference"));
                    m.put("createdAt", ts(rs.getTimestamp("created_at")));
                    items.add(m);
                }
            }
        }
        return items;
    }

    private List<Map<String, Object>> loadHistory(Connection conn, long orderId) throws SQLException {
        String sql = """
                SELECT history_id, old_status, new_status, changed_by_admin_id,
                       comments, customer_note, changed_at
                FROM order_status_history WHERE order_id = ? ORDER BY changed_at ASC, history_id ASC
                """;
        List<Map<String, Object>> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("historyId", rs.getLong("history_id"));
                    m.put("oldStatus", rs.getString("old_status"));
                    m.put("newStatus", rs.getString("new_status"));
                    int adminId = rs.getInt("changed_by_admin_id");
                    m.put("changedByAdminId", rs.wasNull() ? null : adminId);
                    String internal = rs.getString("comments");
                    m.put("comments", internal); // legacy alias of internalNote
                    m.put("internalNote", internal);
                    m.put("customerNote", rs.getString("customer_note"));
                    m.put("changedAt", ts(rs.getTimestamp("changed_at")));
                    items.add(m);
                }
            }
        }
        return items;
    }

    private Map<String, Object> mapOrderSummary(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", rs.getLong("order_id"));
        m.put("orderNumber", rs.getString("order_number"));
        m.put("customerId", rs.getLong("customer_id"));
        m.put("shipName", rs.getString("ship_name"));
        m.put("shipPhone", rs.getString("ship_phone"));
        m.put("shipCity", rs.getString("ship_city"));
        BigDecimal subtotal = rs.getBigDecimal("subtotal");
        BigDecimal deliveryCharge = rs.getBigDecimal("delivery_charge");
        BigDecimal totalAmount = rs.getBigDecimal("total_amount");
        m.put("subtotal", subtotal);
        m.put("deliveryCharge", deliveryCharge);
        m.put("shippingFee", rs.getBigDecimal("shipping_fee"));
        m.put("discountAmount", rs.getBigDecimal("discount_amount"));
        m.put("codAmount", totalAmount);
        m.put("totalAmount", totalAmount);
        m.put("paymentMethod", rs.getString("payment_method"));
        m.put("paymentStatus", rs.getString("payment_status"));
        m.put("orderStatus", rs.getString("order_status"));
        m.put("courierName", rs.getString("courier_name"));
        m.put("trackingNumber", rs.getString("tracking_number"));
        m.put("createdAt", ts(rs.getTimestamp("created_at")));
        m.put("updatedAt", ts(rs.getTimestamp("updated_at")));
        return m;
    }

    private Map<String, Object> mapOrderDetail(ResultSet rs) throws SQLException {
        Map<String, Object> m = mapOrderSummary(rs);
        m.put("shipEmail", rs.getString("ship_email"));
        m.put("shipAddress", rs.getString("ship_address"));
        m.put("shipProvince", rs.getString("ship_province"));
        m.put("shipPostalCode", rs.getString("ship_postal_code"));
        m.put("customerNotes", rs.getString("customer_notes"));
        m.put("adminNotes", rs.getString("admin_notes"));
        m.put("cancelReason", rs.getString("cancel_reason"));
        m.put("confirmedAt", ts(rs.getTimestamp("confirmed_at")));
        m.put("dispatchedAt", ts(rs.getTimestamp("dispatched_at")));
        m.put("deliveredAt", ts(rs.getTimestamp("delivered_at")));
        m.put("cancelledAt", ts(rs.getTimestamp("cancelled_at")));
        m.put("customerName", rs.getString("customer_name"));
        m.put("customerPhone", rs.getString("customer_phone"));
        m.put("customerAddress", rs.getString("customer_address"));
        m.put("customerCity", rs.getString("customer_city"));
        return m;
    }

    private static String ts(Timestamp t) {
        return t == null ? null : t.toInstant().toString();
    }

    private void bind(PreparedStatement ps, List<Object> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            Object v = params.get(i);
            if (v instanceof Integer n) {
                ps.setInt(i + 1, n);
            } else if (v instanceof BigDecimal bd) {
                ps.setBigDecimal(i + 1, bd);
            } else if (v instanceof Timestamp ts) {
                ps.setTimestamp(i + 1, ts);
            } else {
                ps.setString(i + 1, String.valueOf(v));
            }
        }
    }
}
