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
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * GET /api/admin/orders/print?from=YYYY-MM-DD&to=YYYY-MM-DD&status=ALL|PENDING|CONFIRMED|PACKED|DISPATCHED|CANCELLED
 * OWNER/STAFF — date-range orders with line items for print/packing sheets.
 */
public class AdminOrderPrintServlet extends HttpServlet {

    private static final Set<String> ALLOWED_STATUSES = Set.of(
            "ALL", "PENDING", "CONFIRMED", "PACKED", "DISPATCHED", "CANCELLED"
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
            String fromRaw = JsonUtil.queryText(request, "from");
            String toRaw = JsonUtil.queryText(request, "to");
            if (fromRaw == null || fromRaw.isBlank() || toRaw == null || toRaw.isBlank()) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                        "from and to are required (YYYY-MM-DD)");
                return;
            }

            LocalDate from = LocalDate.parse(fromRaw.trim());
            LocalDate to = LocalDate.parse(toRaw.trim());
            if (to.isBefore(from)) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                        "to must be on or after from");
                return;
            }

            String statusRaw = JsonUtil.queryText(request, "status");
            String status = (statusRaw == null || statusRaw.isBlank())
                    ? "ALL"
                    : statusRaw.trim().toUpperCase(Locale.ROOT);
            if (!ALLOWED_STATUSES.contains(status)) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                        "status must be ALL, PENDING, CONFIRMED, PACKED, DISPATCHED, or CANCELLED");
                return;
            }

            String statusFilter = "ALL".equals(status) ? null : status;
            List<Map<String, Object>> orders = adminOrderDAO.listForPrint(from, to, statusFilter);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("from", from.toString());
            data.put("to", to.toString());
            data.put("status", status);
            data.put("count", orders.size());
            data.put("orders", orders);

            JsonUtil.writeSuccess(response, "Print orders loaded", data);
        } catch (DateTimeParseException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                    "from/to must be YYYY-MM-DD");
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Database error");
        }
    }
}
