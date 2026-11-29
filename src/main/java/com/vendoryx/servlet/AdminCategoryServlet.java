package com.vendoryx.servlet;

import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.vendoryx.dao.AdminAuditDAO;
import com.vendoryx.dao.CategoryDAO;
import com.vendoryx.model.Category;
import com.vendoryx.util.CorsUtil;
import com.vendoryx.util.JsonUtil;
import com.vendoryx.util.RoleGuard;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * /api/admin/categories — OWNER/STAFF CRUD for categories + subcategories ({@code parentId}).
 * DELETE soft-deactivates ({@code is_active=false}); blocked if active subcategories exist.
 */
public class AdminCategoryServlet extends HttpServlet {

    private final CategoryDAO categoryDAO = new CategoryDAO();
    private final AdminAuditDAO auditDAO = new AdminAuditDAO();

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
            // Live form helper: ?suggestSlug=1&name=Oppo&parentId=3 → { slug: "chargers-oppo" }
            if ("1".equals(JsonUtil.queryText(request, "suggestSlug"))
                    || "true".equalsIgnoreCase(JsonUtil.queryText(request, "suggestSlug"))) {
                String name = JsonUtil.queryText(request, "name");
                if (name == null || name.isBlank()) {
                    name = JsonUtil.queryText(request, "categoryName");
                }
                if (name == null || name.isBlank()) {
                    JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "name is required");
                    return;
                }
                Integer parentId = JsonUtil.queryInt(request, "parentId");
                Integer excludeId = JsonUtil.queryInt(request, "excludeId");
                String slug = categoryDAO.suggestSlug(name, parentId, excludeId);
                JsonUtil.writeSuccess(response, "Slug suggested", Map.of("slug", slug));
                return;
            }

            Integer id = JsonUtil.queryInt(request, "id");
            if (id != null) {
                Category category = categoryDAO.getById(id);
                if (category == null) {
                    JsonUtil.writeError(response, HttpServletResponse.SC_NOT_FOUND, "Category not found");
                    return;
                }
                JsonUtil.writeSuccess(response, "Category loaded", category);
                return;
            }
            JsonUtil.writeSuccess(response, "Categories loaded", categoryDAO.listAdminFlat());
        } catch (IllegalArgumentException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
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
        if (!RoleGuard.requireAdmin(request, response)) {
            return;
        }
        try {
            ParsedCategory parsed = parseCategory(JsonUtil.readBody(request), false);
            if (parsed == null || parsed.category.getCategoryName() == null
                    || parsed.category.getCategoryName().isBlank()) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "categoryName is required");
                return;
            }
            Category created = categoryDAO.create(parsed.category);
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("slug", created.getSlug());
            meta.put("categoryName", created.getCategoryName());
            meta.put("parentId", created.getParentId());
            auditDAO.log(RoleGuard.getAdminId(request), "CATEGORY_CREATE", "category",
                    created.getCategoryId(), meta);
            JsonUtil.writeSuccess(response, "Category created", created);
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

    @Override
    protected void doPut(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        CorsUtil.apply(request, response);
        if (!RoleGuard.requireAdmin(request, response)) {
            return;
        }
        try {
            Integer id = JsonUtil.queryInt(request, "id");
            ParsedCategory parsed = parseCategory(JsonUtil.readBody(request), true);
            if (id == null || id <= 0 || parsed == null || parsed.category.getCategoryName() == null
                    || parsed.category.getCategoryName().isBlank()) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                        "id query param and categoryName are required");
                return;
            }
            parsed.category.setCategoryId(id);
            Category updated = categoryDAO.update(parsed.category, parsed.parentIdProvided);
            if (updated == null) {
                JsonUtil.writeError(response, HttpServletResponse.SC_NOT_FOUND, "Category not found");
                return;
            }
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("slug", updated.getSlug());
            meta.put("categoryName", updated.getCategoryName());
            meta.put("parentId", updated.getParentId());
            auditDAO.log(RoleGuard.getAdminId(request), "CATEGORY_UPDATE", "category", id, meta);
            JsonUtil.writeSuccess(response, "Category updated", updated);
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

    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        CorsUtil.apply(request, response);
        if (!RoleGuard.requireAdmin(request, response)) {
            return;
        }
        try {
            Integer id = JsonUtil.queryInt(request, "id");
            if (id == null || id <= 0) {
                JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, "id query param is required");
                return;
            }
            Category deleted = categoryDAO.softDeactivate(id);
            if (deleted == null) {
                JsonUtil.writeError(response, HttpServletResponse.SC_NOT_FOUND, "Category not found");
                return;
            }
            auditDAO.log(RoleGuard.getAdminId(request), "CATEGORY_DELETE", "category", id,
                    Map.of("slug", deleted.getSlug(), "categoryName", deleted.getCategoryName(),
                            "isActive", deleted.isActive()));
            JsonUtil.writeSuccess(response, "Category deactivated", deleted);
        } catch (IllegalArgumentException e) {
            JsonUtil.writeError(response, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
        } catch (SQLException e) {
            e.printStackTrace();
            JsonUtil.writeError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Database error: " + e.getMessage());
        }
    }

    private ParsedCategory parseCategory(String raw, boolean forUpdate) {
        JsonObject body = JsonUtil.parseObject(raw);
        if (body == null) {
            return forUpdate ? null : null;
        }
        String name = JsonUtil.textAny(body, "categoryName", "category_name", "name");
        if (name == null || name.isBlank()) {
            return null;
        }
        Category c = new Category();
        c.setCategoryName(name);
        c.setSlug(JsonUtil.textAny(body, "slug"));
        c.setDescription(JsonUtil.text(body, "description"));
        c.setImageUrl(JsonUtil.textAny(body, "imageUrl", "image_url"));
        Integer sort = JsonUtil.integer(body, "sortOrder");
        if (sort == null) {
            sort = JsonUtil.integer(body, "sort_order");
        }
        c.setSortOrder(sort != null ? sort : 0);
        Boolean active = JsonUtil.bool(body, "active");
        if (active == null) {
            active = JsonUtil.bool(body, "isActive");
        }
        c.setActive(active != null ? active : true);

        boolean parentIdProvided = body.has("parentId") || body.has("parent_id");
        if (parentIdProvided) {
            Integer parentId = JsonUtil.integer(body, "parentId");
            if (parentId == null) {
                parentId = JsonUtil.integer(body, "parent_id");
            }
            // Explicit JSON null → top-level
            if ((body.has("parentId") && body.get("parentId").isJsonNull())
                    || (body.has("parent_id") && body.get("parent_id").isJsonNull())) {
                c.setParentId(null);
            } else {
                c.setParentId(parentId);
            }
        }
        return new ParsedCategory(c, parentIdProvided);
    }

    private record ParsedCategory(Category category, boolean parentIdProvided) {}
}
