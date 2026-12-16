package com.vendoryx.servlet;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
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
 * Public guest checkout (no auth) — VickyVirsa B2C.
 * Body: { customerName, phone, address, city, notes?, email?, whatsapp?, marketingConsent?,
 *         metaEventId?, items:[{productId, quantity}] }
 * metaEventId = browser Pixel Purchase eventID (Meta CAPI dedupe).
 */
public class GuestOrderServlet extends HttpServlet {

    private final OrderService orderService = new OrderService();

    @Override
    protected void doOptions(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        CorsUtil.apply(req, resp);
        resp.setStatus(HttpServletResponse.SC_OK);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        CorsUtil.apply(request, response);
        try {
            JsonObject body = JsonUtil.parseObject(JsonUtil.readBody(request));
            if (body == null) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "JSON body required");
                return;
            }

            String customerName = JsonUtil.text(body, "customerName");
            String phone = JsonUtil.text(body, "phone");
            String address = JsonUtil.text(body, "address");
            String city = JsonUtil.text(body, "city");
            String notes = JsonUtil.text(body, "notes");
            String email = JsonUtil.textAny(body, "email");
            String whatsapp = JsonUtil.textAny(body, "whatsapp", "whatsApp");
            String metaEventId = JsonUtil.textAny(body, "metaEventId", "meta_event_id", "eventID", "eventId");
            Boolean marketingConsent = JsonUtil.bool(body, "marketingConsent");
            if (marketingConsent == null) {
                marketingConsent = JsonUtil.bool(body, "marketing_consent");
            }

            if (!body.has("items") || !body.get("items").isJsonArray()) {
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
                Integer quantity = JsonUtil.integer(item, "quantity");
                items.add(new AbstractMap.SimpleEntry<>(productId, quantity));
            }

            String clientIp = clientIp(request);
            String clientUserAgent = request.getHeader("User-Agent");

            Map<String, Object> created = orderService.placeGuestOrder(
                    customerName, phone, address, city, notes, email, whatsapp, marketingConsent, items,
                    metaEventId, clientIp, clientUserAgent);
            JsonUtil.writeSuccess(response, "Order placed", created);
        } catch (BusinessException e) {
            JsonUtil.writeError(response, e.getHttpStatus(), e.getMessage());
        } catch (JsonSyntaxException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid JSON body");
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Database error");
        }
    }

    /** Prefer first X-Forwarded-For hop (VPS / proxy), else remote addr. */
    private static String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String first = xff.split(",")[0].trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }
}
