package com.vendoryx.servlet;

import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.vendoryx.dao.ProductDAO;
import com.vendoryx.service.ProductViewingTracker;
import com.vendoryx.util.CorsUtil;
import com.vendoryx.util.IpRateLimiter;
import com.vendoryx.util.JsonUtil;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Public VickyVirsa catalog (no auth).
 * GET  /api/products — filters: cat|category, sub|subcategory (slugs), minPrice, maxPrice, sort, inStock, q
 * GET  /api/products/{id}
 * GET  /api/products/{id}/social-proof → soldLast7Days, activeViewers, lowStock
 * POST /api/products/{id}/viewing — body { sessionId } → activeViewers, soldLast7Days, lowStock
 */
public class ProductPublicServlet extends HttpServlet {

    /** UUID v1–v5 canonical string form only. */
    private static final Pattern SESSION_UUID = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$");

    /** Viewing heartbeats: 60 requests / minute / IP (no IP stored beyond the rate window). */
    private static final IpRateLimiter VIEWING_RATE_LIMITER = new IpRateLimiter(60, 60_000L);

    private final ProductDAO productDAO = new ProductDAO();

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
            PathParts path = parsePath(request);
            if (path.action() == PathAction.VIEWING) {
                JsonUtil.writeError(response, HttpServletResponse.SC_METHOD_NOT_ALLOWED,
                        "Use POST for viewing heartbeat");
                return;
            }
            if (path.action() == PathAction.SOCIAL_PROOF && path.productId() != null) {
                writeSocialProof(response, path.productId(), false, null);
                return;
            }
            if (path.productId() != null) {
                Map<String, Object> product = productDAO.getActivePublicById(path.productId());
                if (product == null) {
                    JsonUtil.writeError(response, HttpServletResponse.SC_NOT_FOUND, "Product not found");
                    return;
                }
                // Lightweight social-proof on detail (sold is cached 60s).
                Map<String, Object> proof = productDAO.getPublicSocialProof(path.productId());
                product.put("soldLast7Days", proof.get("soldLast7Days"));
                product.put("lowStock", proof.get("lowStock"));
                product.put("activeViewers",
                        ProductViewingTracker.getInstance().activeCount(path.productId()));
                JsonUtil.writeSuccess(response, "Product loaded", product);
                return;
            }

            String category = firstQuery(request, "cat", "category");
            String subcategory = firstQuery(request, "sub", "subcategory");
            BigDecimal minPrice = parseMoneyParam(request, "minPrice");
            BigDecimal maxPrice = parseMoneyParam(request, "maxPrice");
            String sort = JsonUtil.queryText(request, "sort");
            Boolean inStock = parseInStock(request);
            String q = JsonUtil.queryText(request, "q");
            int page = JsonUtil.pageOrDefault(request, 1);
            int size = JsonUtil.sizeOrDefault(request, 10_000, 10_000);

            JsonUtil.writeSuccess(response, "Products loaded",
                    productDAO.listActivePublicCatalog(
                            category, subcategory, minPrice, maxPrice, sort, inStock, q, page, size));
        } catch (NumberFormatException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid product id or price");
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
            PathParts path = parsePath(request);
            if (path.action() != PathAction.VIEWING || path.productId() == null) {
                JsonUtil.writeError(response, HttpServletResponse.SC_NOT_FOUND, "Not found");
                return;
            }

            String ip = clientIp(request);
            if (!VIEWING_RATE_LIMITER.tryAcquire(ip)) {
                JsonUtil.writeError(response, 429, "Too many requests");
                return;
            }

            if (!productDAO.existsActivePublic(path.productId())) {
                JsonUtil.writeError(response, HttpServletResponse.SC_NOT_FOUND, "Product not found");
                return;
            }

            JsonObject body = JsonUtil.parseObject(JsonUtil.readBody(request));
            String sessionId = JsonUtil.textAny(body, "sessionId", "session_id");
            if (!isValidSessionUuid(sessionId)) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                        "sessionId must be a random UUID");
                return;
            }

            writeSocialProof(response, path.productId(), true, sessionId.trim());
        } catch (NumberFormatException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid product id");
        } catch (JsonSyntaxException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid JSON body");
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Database error: " + e.getMessage());
        }
    }

    private void writeSocialProof(HttpServletResponse response, long productId,
                                  boolean heartbeat, String sessionId) throws SQLException, IOException {
        if (!productDAO.existsActivePublic(productId)) {
            JsonUtil.writeError(response, HttpServletResponse.SC_NOT_FOUND, "Product not found");
            return;
        }

        ProductViewingTracker tracker = ProductViewingTracker.getInstance();
        int activeViewers = heartbeat
                ? tracker.heartbeat(productId, sessionId)
                : tracker.activeCount(productId);

        Map<String, Object> stats = productDAO.getPublicSocialProof(productId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("activeViewers", activeViewers);
        data.put("soldLast7Days", stats.get("soldLast7Days"));
        data.put("lowStock", stats.get("lowStock"));

        JsonUtil.writeSuccess(response, heartbeat ? "Viewing recorded" : "Social proof loaded", data);
    }

    private static boolean isValidSessionUuid(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        if (!SESSION_UUID.matcher(trimmed).matches()) {
            return false;
        }
        try {
            UUID.fromString(trimmed);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    private static String firstQuery(HttpServletRequest request, String primary, String fallback) {
        String value = JsonUtil.queryText(request, primary);
        if (value != null && !value.isBlank()) {
            return value;
        }
        return JsonUtil.queryText(request, fallback);
    }

    private static BigDecimal parseMoneyParam(HttpServletRequest request, String name) {
        String raw = JsonUtil.queryText(request, name);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return new BigDecimal(raw.trim());
    }

    private static Boolean parseInStock(HttpServletRequest request) {
        String raw = JsonUtil.queryText(request, "inStock");
        if (raw == null) {
            raw = JsonUtil.queryText(request, "in_stock");
        }
        if (raw == null || raw.isBlank()) {
            return null;
        }
        if ("true".equalsIgnoreCase(raw) || "1".equals(raw)) {
            return true;
        }
        if ("false".equalsIgnoreCase(raw) || "0".equals(raw)) {
            return false;
        }
        return null;
    }

    private PathParts parsePath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath() != null ? request.getContextPath() : "";
        if (uri.startsWith(context)) {
            uri = uri.substring(context.length());
        }
        if ("/api/products".equals(uri) || "/api/products/".equals(uri)) {
            return new PathParts(null, PathAction.LIST);
        }
        if (uri.startsWith("/api/products/")) {
            return parseProductRest(uri.substring("/api/products/".length()));
        }
        String pathInfo = request.getPathInfo();
        if (pathInfo == null || pathInfo.isBlank() || "/".equals(pathInfo)) {
            return new PathParts(null, PathAction.LIST);
        }
        String trimmed = pathInfo.startsWith("/") ? pathInfo.substring(1) : pathInfo;
        return parseProductRest(trimmed);
    }

    private static PathParts parseProductRest(String rest) {
        if (rest == null || rest.isEmpty()) {
            return new PathParts(null, PathAction.LIST);
        }
        String[] parts = rest.split("/");
        if (parts.length == 1) {
            return new PathParts(Long.parseLong(parts[0]), PathAction.DETAIL);
        }
        if (parts.length == 2) {
            long id = Long.parseLong(parts[0]);
            if ("viewing".equalsIgnoreCase(parts[1])) {
                return new PathParts(id, PathAction.VIEWING);
            }
            if ("social-proof".equalsIgnoreCase(parts[1])) {
                return new PathParts(id, PathAction.SOCIAL_PROOF);
            }
        }
        throw new NumberFormatException("bad path");
    }

    private enum PathAction {
        LIST,
        DETAIL,
        SOCIAL_PROOF,
        VIEWING
    }

    private record PathParts(Long productId, PathAction action) {}
}
