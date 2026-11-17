package com.vendoryx.servlet;

import com.vendoryx.dao.AdminOrderDAO;
import com.vendoryx.util.CorsUtil;
import com.vendoryx.util.JsonUtil;
import com.vendoryx.util.RoleGuard;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * GET /api/admin/orders/courier-slips?ids=1,2,3
 * GET /api/admin/orders/courier-slips?status=PACKED
 * OWNER/STAFF — courier-facing fields only (no internal notes / prices / stock).
 */
public class AdminOrderCourierSlipsServlet extends HttpServlet {

    private static final Set<String> ALLOWED_STATUSES = Set.of(
            "PENDING", "CONFIRMED", "PACKED", "DISPATCHED", "DELIVERED", "CANCELLED", "RETURNED"
    );

    private final AdminOrderDAO adminOrderDAO = new AdminOrderDAO();

    @Override
    protected void doOptions(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        CorsUtil.apply(req, resp);
        resp.setStatus(HttpServletResponse.SC_OK);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        CorsUtil.apply(request, response);
        if (!RoleGuard.requireAdmin(request, response)) {
            return;
        }

        try {
            List<Long> ids;
            try {
                ids = parseIds(JsonUtil.queryText(request, "ids"));
            } catch (IllegalArgumentException e) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
                return;
            }

            String statusRaw = JsonUtil.queryText(request, "status");
            String status = (statusRaw == null || statusRaw.isBlank())
                    ? null
                    : statusRaw.trim().toUpperCase(Locale.ROOT);

            if (ids.isEmpty() && status == null) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                        "Provide ids=1,2,3 or status=PACKED");
                return;
            }
            if (!ids.isEmpty() && status != null) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                        "Use either ids or status, not both");
                return;
            }
            if (status != null && !ALLOWED_STATUSES.contains(status)) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                        "Invalid status");
                return;
            }

            List<Map<String, Object>> slips = adminOrderDAO.listCourierSlips(
                    ids.isEmpty() ? null : ids, status);

            Map<String, Object> data = new LinkedHashMap<>();
            if (!ids.isEmpty()) {
                data.put("ids", ids);
            } else {
                data.put("status", status);
            }
            data.put("count", slips.size());
            data.put("slips", slips);

            JsonUtil.writeSuccess(response, "Courier slips loaded", data);
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Database error");
        }
    }

    private static List<Long> parseIds(String raw) {
        List<Long> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String part : raw.split(",")) {
            String s = part.trim();
            if (s.isEmpty()) {
                continue;
            }
            try {
                long id = Long.parseLong(s);
                if (id <= 0) {
                    throw new IllegalArgumentException("ids must be positive integers");
                }
                if (!out.contains(id)) {
                    out.add(id);
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("ids must be comma-separated integers");
            }
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("ids must include at least one order id");
        }
        return out;
    }
}
