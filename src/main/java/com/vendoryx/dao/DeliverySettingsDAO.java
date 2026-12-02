package com.vendoryx.dao;

import com.vendoryx.config.DBConnection;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single-row {@code delivery_settings}: flat_charge + free_above_amount (null = always charge).
 */
public class DeliverySettingsDAO {

    public record DeliverySettings(BigDecimal flatCharge, BigDecimal freeAbove) {}

    public DeliverySettings get() throws SQLException {
        try (Connection conn = DBConnection.getConnection()) {
            return get(conn);
        }
    }

    public DeliverySettings get(Connection conn) throws SQLException {
        String sql = """
                SELECT flat_charge, free_above_amount
                FROM delivery_settings
                WHERE id = 1
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new SQLException("delivery_settings row missing (run sql/delivery_settings.sql)");
            }
            BigDecimal flat = rs.getBigDecimal("flat_charge");
            BigDecimal freeAbove = rs.getBigDecimal("free_above_amount");
            if (rs.wasNull()) {
                freeAbove = null;
            }
            return new DeliverySettings(
                    flat != null ? flat : BigDecimal.ZERO,
                    freeAbove
            );
        }
    }

    public DeliverySettings update(BigDecimal flatCharge, BigDecimal freeAbove) throws SQLException {
        if (flatCharge == null || flatCharge.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("flatCharge must be >= 0");
        }
        if (freeAbove != null && freeAbove.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("freeAbove must be >= 0 or null");
        }
        BigDecimal flat = flatCharge.setScale(2, RoundingMode.HALF_UP);
        BigDecimal free = freeAbove == null ? null : freeAbove.setScale(2, RoundingMode.HALF_UP);

        String sql = """
                UPDATE delivery_settings
                SET flat_charge = ?,
                    free_above_amount = ?,
                    updated_at = now()
                WHERE id = 1
                """;
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, flat);
            if (free == null) {
                ps.setNull(2, Types.NUMERIC);
            } else {
                ps.setBigDecimal(2, free);
            }
            if (ps.executeUpdate() != 1) {
                throw new SQLException("delivery_settings row missing (run sql/delivery_settings.sql)");
            }
        }
        return new DeliverySettings(flat, free);
    }

    /**
     * Server-side delivery charge (never trust client-sent fees).
     * <ul>
     *   <li>0 if every cart product has {@code free_delivery = true}</li>
     *   <li>0 if freeAbove threshold is set and subtotal &gt;= freeAbove</li>
     *   <li>otherwise flat charge</li>
     * </ul>
     */
    public static BigDecimal calculateCharge(DeliverySettings settings, BigDecimal subtotal,
                                             boolean allItemsFreeDelivery) {
        if (allItemsFreeDelivery) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal flat = settings.flatCharge() != null
                ? settings.flatCharge().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (settings.freeAbove() != null
                && subtotal != null
                && subtotal.compareTo(settings.freeAbove()) >= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return flat;
    }

    /** Same as {@link #calculateCharge(DeliverySettings, BigDecimal, boolean)} with no free-delivery products. */
    public static BigDecimal calculateCharge(DeliverySettings settings, BigDecimal subtotal) {
        return calculateCharge(settings, subtotal, false);
    }

    public static Map<String, Object> toPublicMap(DeliverySettings settings) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("flatCharge", settings.flatCharge().setScale(2, RoundingMode.HALF_UP));
        m.put("freeAbove", settings.freeAbove() == null
                ? null
                : settings.freeAbove().setScale(2, RoundingMode.HALF_UP));
        return m;
    }
}
