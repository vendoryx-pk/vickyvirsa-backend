package com.vendoryx.servlet;

import com.vendoryx.dao.DeliverySettingsDAO;
import com.vendoryx.util.CorsUtil;
import com.vendoryx.util.JsonUtil;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.SQLException;

/** Public GET {@code /api/delivery-info} → {@code { flatCharge, freeAbove }}. */
public class DeliveryInfoServlet extends HttpServlet {

    private final DeliverySettingsDAO deliverySettingsDAO = new DeliverySettingsDAO();

    @Override
    protected void doOptions(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        CorsUtil.apply(req, resp);
        resp.setStatus(HttpServletResponse.SC_OK);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        CorsUtil.apply(request, response);
        try {
            JsonUtil.writeSuccess(response, "Delivery info",
                    DeliverySettingsDAO.toPublicMap(deliverySettingsDAO.get()));
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Database error: " + e.getMessage());
        }
    }
}
