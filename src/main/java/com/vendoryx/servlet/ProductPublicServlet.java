package com.vendoryx.servlet;

import com.vendoryx.dao.ProductDAO;
import com.vendoryx.util.CorsUtil;
import com.vendoryx.util.JsonUtil;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Map;

/**
 * Public VickyVirsa catalog (no auth).
 * GET /api/products — filters: cat|category, sub|subcategory (slugs), minPrice, maxPrice, sort, inStock, q, page, size
 * GET /api/products/{id}
 */
public class ProductPublicServlet extends HttpServlet {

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
            Long id = pathProductId(request);
            if (id != null) {
                Map<String, Object> product = productDAO.getActivePublicById(id);
                if (product == null) {
                    JsonUtil.writeError(response, HttpServletResponse.SC_NOT_FOUND, "Product not found");
                    return;
                }
                JsonUtil.writeSuccess(response, "Product loaded", product);
                return;
            }

            // Prefer readable storefront params: ?cat=chargers&sub=chargers-oppo
            String category = firstQuery(request, "cat", "category");
            String subcategory = firstQuery(request, "sub", "subcategory");
            BigDecimal minPrice = parseMoneyParam(request, "minPrice");
            BigDecimal maxPrice = parseMoneyParam(request, "maxPrice");
            String sort = JsonUtil.queryText(request, "sort");
            Boolean inStock = parseInStock(request);
            String q = JsonUtil.queryText(request, "q");
            int page = JsonUtil.pageOrDefault(request, 1);
            int size = JsonUtil.sizeOrDefault(request, 24, 100);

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

    private Long pathProductId(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath() != null ? request.getContextPath() : "";
        if (uri.startsWith(context)) {
            uri = uri.substring(context.length());
        }
        if ("/api/products".equals(uri) || "/api/products/".equals(uri)) {
            return null;
        }
        if (uri.startsWith("/api/products/")) {
            String rest = uri.substring("/api/products/".length());
            if (rest.isEmpty() || rest.contains("/")) {
                throw new NumberFormatException("bad path");
            }
            return Long.parseLong(rest);
        }
        String pathInfo = request.getPathInfo();
        if (pathInfo == null || pathInfo.isBlank() || "/".equals(pathInfo)) {
            return null;
        }
        String idPart = pathInfo.startsWith("/") ? pathInfo.substring(1) : pathInfo;
        if (idPart.contains("/")) {
            throw new NumberFormatException("bad path");
        }
        return Long.parseLong(idPart);
    }
}
