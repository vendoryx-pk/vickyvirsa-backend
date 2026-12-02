package com.vendoryx.filter;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.vendoryx.util.JwtUtil;
import com.vendoryx.util.JsonUtil;
import com.vendoryx.util.RoleGuard;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Protects /api/* except public catalog / guest checkout / login.
 * /api/admin/* requires JWT with role OWNER or STAFF.
 */
public class AuthFilter implements Filter {

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;

        if ("OPTIONS".equalsIgnoreCase(req.getMethod())) {
            resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }

        String path = req.getRequestURI();
        String context = req.getContextPath() != null ? req.getContextPath() : "";
        if (path.startsWith(context)) {
            path = path.substring(context.length());
        }

        if (isPublic(path, req.getMethod())) {
            chain.doFilter(request, response);
            return;
        }

        String authHeader = req.getHeader("Authorization");
        if (authHeader == null || !authHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            writeJson(resp, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized");
            return;
        }

        String token = authHeader.substring(7).trim();
        if (token.isEmpty()) {
            writeJson(resp, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized");
            return;
        }

        try {
            DecodedJWT jwt = JwtUtil.verify(token);
            Integer adminId = JwtUtil.getAdminId(jwt);
            String role = JwtUtil.getRole(jwt);
            if (adminId != null) {
                req.setAttribute(RoleGuard.ATTR_ADMIN_ID, adminId);
            }
            req.setAttribute(RoleGuard.ATTR_ROLE, role);

            if (path.startsWith("/api/admin/") && !RoleGuard.isAdminRole(role)) {
                writeJson(resp, HttpServletResponse.SC_FORBIDDEN, "Forbidden");
                return;
            }

            chain.doFilter(request, response);
        } catch (JWTVerificationException e) {
            writeJson(resp, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized");
        }
    }

    private static boolean isPublic(String path, String method) {
        if ("/api/auth/login".equals(path)
                || "/health".equals(path)
                || "/api/health".equals(path)) {
            return true;
        }
        if ("GET".equalsIgnoreCase(method)) {
            if ("/api/products".equals(path)
                    || "/api/delivery-info".equals(path)
                    || "/api/categories".equals(path)) {
                return true;
            }
            if (path.startsWith("/api/products/")) {
                return isPublicProductGet(path.substring("/api/products/".length()));
            }
        }
        if ("POST".equalsIgnoreCase(method)) {
            if ("/api/orders/guest".equals(path)
                    || "/api/orders/track".equals(path)
                    || "/api/delivery-info".equals(path)) {
                return true;
            }
            // Live-viewing heartbeat: POST /api/products/{id}/viewing
            if (path.startsWith("/api/products/")) {
                return isPublicProductViewingPost(path.substring("/api/products/".length()));
            }
        }
        return false;
    }

    /** GET /api/products/{id} or GET /api/products/{id}/social-proof */
    private static boolean isPublicProductGet(String rest) {
        if (rest == null || rest.isEmpty()) {
            return false;
        }
        String[] parts = rest.split("/");
        if (parts.length == 1) {
            return !parts[0].isEmpty();
        }
        return parts.length == 2
                && !parts[0].isEmpty()
                && "social-proof".equalsIgnoreCase(parts[1]);
    }

    /** POST /api/products/{id}/viewing */
    private static boolean isPublicProductViewingPost(String rest) {
        if (rest == null || rest.isEmpty()) {
            return false;
        }
        String[] parts = rest.split("/");
        return parts.length == 2
                && !parts[0].isEmpty()
                && "viewing".equalsIgnoreCase(parts[1]);
    }

    private void writeJson(HttpServletResponse resp, int status, String message) throws IOException {
        resp.setStatus(status);
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        PrintWriter out = resp.getWriter();
        out.print(JsonUtil.gson().toJson(body));
        out.flush();
    }
}
