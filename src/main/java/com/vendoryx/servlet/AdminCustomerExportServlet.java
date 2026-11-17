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
import java.io.PrintWriter;
import java.sql.SQLException;
import java.time.LocalDate;

/**
 * GET /api/admin/customers/export?q=
 * OWNER/STAFF — CSV: name, phone, whatsapp, email, city, total_orders, consent
 */
public class AdminCustomerExportServlet extends HttpServlet {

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
            String filename = "customers-" + LocalDate.now() + ".csv";
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType("text/csv; charset=UTF-8");
            response.setHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
            PrintWriter out = response.getWriter();
            adminCustomerDAO.writeExportCsv(out, q);
        } catch (SQLException e) {
            e.printStackTrace();
            if (!response.isCommitted()) {
                response.resetBuffer();
                JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Database error");
            }
        }
    }
}
