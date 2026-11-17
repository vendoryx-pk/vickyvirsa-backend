package com.vendoryx.servlet;

import com.vendoryx.dao.AdminCustomerDAO;
import com.vendoryx.util.CorsUtil;
import com.vendoryx.util.JsonUtil;
import com.vendoryx.util.RoleGuard;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.SQLException;

/**
 * GET /api/admin/customers?q=&page=&size=
 * OWNER/STAFF — search by phone/name (also email/whatsapp), paginated.
 */
public class AdminCustomerServlet extends HttpServlet {

    private final AdminCustomerDAO adminCustomerDAO = new AdminCustomerDAO();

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
            String q = JsonUtil.queryText(request, "q");
            int page = JsonUtil.pageOrDefault(request, 1);
            int size = JsonUtil.sizeOrDefault(request, 20, 100);
            JsonUtil.writeSuccess(response, "Customers loaded",
                    adminCustomerDAO.list(q, page, size));
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Database error");
        }
    }
}
