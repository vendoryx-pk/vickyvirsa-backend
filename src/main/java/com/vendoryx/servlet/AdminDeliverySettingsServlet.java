package com.vendoryx.servlet;

import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.vendoryx.dao.DeliverySettingsDAO;
import com.vendoryx.dao.DeliverySettingsDAO.DeliverySettings;
import com.vendoryx.util.CorsUtil;
import com.vendoryx.util.JsonUtil;
import com.vendoryx.util.RoleGuard;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;

/**
 * OWNER-only: GET/PUT {@code /api/admin/settings/delivery}.
 * Body PUT: {@code { "flatCharge": 250, "freeAbove": 3000 }} — freeAbove null = always charge.
 */
public class AdminDeliverySettingsServlet extends HttpServlet {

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
        if (!RoleGuard.requireOwner(request, response)) {
            return;
        }
        try {
            DeliverySettings settings = deliverySettingsDAO.get();
            JsonUtil.writeSuccess(response, "Delivery settings loaded",
                    DeliverySettingsDAO.toPublicMap(settings));
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Database error: " + e.getMessage());
        }
    }

    @Override
    protected void doPut(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        CorsUtil.apply(request, response);
        if (!RoleGuard.requireOwner(request, response)) {
            return;
        }
        try {
            JsonObject body = JsonUtil.parseObject(JsonUtil.readBody(request));
            if (body == null) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "JSON body required");
                return;
            }
            BigDecimal flatCharge = JsonUtil.money(body, "flatCharge");
            if (flatCharge == null && body.has("flat_charge")) {
                flatCharge = JsonUtil.money(body, "flat_charge");
            }
            if (flatCharge == null) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "flatCharge is required");
                return;
            }

            BigDecimal freeAbove;
            if (body.has("freeAbove") && body.get("freeAbove").isJsonNull()) {
                freeAbove = null;
            } else if (body.has("free_above") && body.get("free_above").isJsonNull()) {
                freeAbove = null;
            } else if (JsonUtil.hasNonNull(body, "freeAbove")) {
                freeAbove = JsonUtil.money(body, "freeAbove");
                if (freeAbove == null) {
                    JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "freeAbove must be a number or null");
                    return;
                }
            } else if (JsonUtil.hasNonNull(body, "free_above")) {
                freeAbove = JsonUtil.money(body, "free_above");
                if (freeAbove == null) {
                    JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "freeAbove must be a number or null");
                    return;
                }
            } else if (!body.has("freeAbove") && !body.has("free_above")) {
                // omit → keep existing
                freeAbove = deliverySettingsDAO.get().freeAbove();
            } else {
                freeAbove = null;
            }

            DeliverySettings updated = deliverySettingsDAO.update(flatCharge, freeAbove);
            JsonUtil.writeSuccess(response, "Delivery settings updated",
                    DeliverySettingsDAO.toPublicMap(updated));
        } catch (IllegalArgumentException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
        } catch (JsonSyntaxException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid JSON body");
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Database error: " + e.getMessage());
        }
    }
}
