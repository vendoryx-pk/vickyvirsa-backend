package com.vendoryx.servlet;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.vendoryx.dao.DeliverySettingsDAO;
import com.vendoryx.service.BusinessException;
import com.vendoryx.service.OrderService;
import com.vendoryx.util.CorsUtil;
import com.vendoryx.util.JsonUtil;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.SQLException;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Public delivery settings + cart quote (same charge rule as guest order create).
 * GET  /api/delivery-info → { flatCharge, freeAbove }
 * POST /api/delivery-info body { items:[{productId, quantity}] }
 *      → { subtotal, deliveryCharge, total, allItemsFreeDelivery, flatCharge, freeAbove }
 */
public class DeliveryInfoServlet extends HttpServlet {

    private final DeliverySettingsDAO deliverySettingsDAO = new DeliverySettingsDAO();
    private final OrderService orderService = new OrderService();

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

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        CorsUtil.apply(request, response);
        try {
            JsonObject body = JsonUtil.parseObject(JsonUtil.readBody(request));
            if (body == null || !body.has("items") || !body.get("items").isJsonArray()) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "items[] is required");
                return;
            }

            JsonArray itemsArr = body.getAsJsonArray("items");
            List<Map.Entry<Integer, Integer>> items = new ArrayList<>();
            for (JsonElement el : itemsArr) {
                if (!el.isJsonObject()) {
                    JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                            "Each item must be an object with productId and quantity");
                    return;
                }
                JsonObject item = el.getAsJsonObject();
                Integer productId = JsonUtil.integer(item, "productId");
                if (productId == null) {
                    productId = JsonUtil.integer(item, "product_id");
                }
                Integer quantity = JsonUtil.integer(item, "quantity");
                if (quantity == null) {
                    quantity = JsonUtil.integer(item, "qty");
                }
                items.add(new AbstractMap.SimpleEntry<>(productId, quantity));
            }

            Map<String, Object> quote = orderService.quoteGuestDelivery(items);
            JsonUtil.writeSuccess(response, "Delivery quote", quote);
        } catch (BusinessException e) {
            JsonUtil.writeError(response, e.getHttpStatus(), e.getMessage());
        } catch (JsonSyntaxException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid JSON body");
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Database error: " + e.getMessage());
        }
    }
}
