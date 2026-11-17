package com.vendoryx.dao;

import com.vendoryx.config.DBConnection;

import java.io.IOException;
import java.io.Writer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Admin customer list / CSV export. */
public class AdminCustomerDAO {

    public Map<String, Object> list(String q, int page, int size) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            where.append(" AND (c.full_name ILIKE ? OR c.phone ILIKE ? OR c.whatsapp ILIKE ? OR c.email ILIKE ?)");
            String like = "%" + q.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
        }

        String countSql = "SELECT COUNT(*) FROM customers c" + where;
        int total;
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(countSql)) {
            bindStrings(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                total = rs.getInt(1);
            }
        }

        String dataSql = """
                SELECT c.customer_id, c.full_name, c.phone, c.whatsapp, c.email, c.city,
                       c.total_orders, c.total_spent, c.marketing_consent, c.last_order_at, c.updated_at
                FROM customers c
                """ + where + " ORDER BY c.last_order_at DESC NULLS LAST, c.customer_id DESC LIMIT ? OFFSET ?";

        List<Map<String, Object>> items = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(dataSql)) {
            bindStrings(ps, params);
            ps.setInt(params.size() + 1, size);
            ps.setInt(params.size() + 2, (page - 1) * size);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapCustomer(rs));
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

    /** Writes CSV header + rows: name, phone, whatsapp, email, city, total_orders, consent */
    public void writeExportCsv(Writer out, String q) throws SQLException, IOException {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            where.append(" AND (c.full_name ILIKE ? OR c.phone ILIKE ? OR c.whatsapp ILIKE ? OR c.email ILIKE ?)");
            String like = "%" + q.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
        }

        String sql = """
                SELECT c.full_name, c.phone, c.whatsapp, c.email, c.city,
                       c.total_orders, c.marketing_consent
                FROM customers c
                """ + where + " ORDER BY c.last_order_at DESC NULLS LAST, c.customer_id DESC";

        out.write("name,phone,whatsapp,email,city,total_orders,consent\n");
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            bindStrings(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.write(csv(rs.getString("full_name")));
                    out.write(',');
                    out.write(csv(rs.getString("phone")));
                    out.write(',');
                    out.write(csv(rs.getString("whatsapp")));
                    out.write(',');
                    out.write(csv(rs.getString("email")));
                    out.write(',');
                    out.write(csv(rs.getString("city")));
                    out.write(',');
                    out.write(Integer.toString(rs.getInt("total_orders")));
                    out.write(',');
                    out.write(rs.getBoolean("marketing_consent") ? "true" : "false");
                    out.write('\n');
                }
            }
        }
        out.flush();
    }

    private Map<String, Object> mapCustomer(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("customerId", rs.getLong("customer_id"));
        m.put("name", rs.getString("full_name"));
        m.put("phone", rs.getString("phone"));
        m.put("whatsapp", rs.getString("whatsapp"));
        m.put("email", rs.getString("email"));
        m.put("city", rs.getString("city"));
        m.put("totalOrders", rs.getInt("total_orders"));
        m.put("totalSpent", rs.getBigDecimal("total_spent"));
        m.put("marketingConsent", rs.getBoolean("marketing_consent"));
        m.put("lastOrderAt", ts(rs.getTimestamp("last_order_at")));
        m.put("updatedAt", ts(rs.getTimestamp("updated_at")));
        return m;
    }

    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuotes = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        String escaped = value.replace("\"", "\"\"");
        return needsQuotes ? "\"" + escaped + "\"" : escaped;
    }

    private static String ts(Timestamp t) {
        return t == null ? null : t.toInstant().toString();
    }

    private void bindStrings(PreparedStatement ps, List<Object> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            ps.setString(i + 1, String.valueOf(params.get(i)));
        }
    }
}
