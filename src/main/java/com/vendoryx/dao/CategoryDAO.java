package com.vendoryx.dao;

import com.vendoryx.config.DBConnection;
import com.vendoryx.model.Category;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class CategoryDAO {

    public static final String UNCATEGORIZED_SLUG = "uncategorized";

    private static final String SELECT = """
            SELECT category_id, slug, category_name, description, image_url, sort_order, is_active, parent_id
            FROM categories
            """;

    public List<Category> listActive() throws SQLException {
        return queryList(SELECT + " WHERE is_active = TRUE ORDER BY sort_order ASC, category_name ASC");
    }

    public List<Category> listAll() throws SQLException {
        return queryList(SELECT + " ORDER BY sort_order ASC, category_name ASC");
    }

    /**
     * Public active tree — only storefront fields:
     * {@code id, name, slug, parentId, sortOrder, subcategories[]}.
     */
    public List<Map<String, Object>> listActiveTree() throws SQLException {
        List<Category> all = listActive();

        Map<Integer, Map<String, Object>> parents = new LinkedHashMap<>();
        for (Category c : all) {
            if (c.getParentId() == null) {
                Map<String, Object> node = toPublicNode(c);
                node.put("subcategories", new ArrayList<Map<String, Object>>());
                parents.put(c.getCategoryId(), node);
            }
        }

        for (Category c : all) {
            if (c.getParentId() == null) {
                continue;
            }
            Map<String, Object> parent = parents.get(c.getParentId());
            if (parent == null) {
                continue; // inactive/missing parent — hide orphan subs from public tree
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> subs = (List<Map<String, Object>>) parent.get("subcategories");
            subs.add(toPublicNode(c));
        }

        return new ArrayList<>(parents.values());
    }

    /** Flat admin list with parentId + direct product / child counts. */
    public List<Map<String, Object>> listAdminFlat() throws SQLException {
        List<Category> all = listAll();
        Map<Integer, Long> productCounts = countAllProductsByCategory();
        Map<Integer, Long> childCounts = countChildrenByParent();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Category c : all) {
            Map<String, Object> m = toAdminMap(c);
            m.put("productCount", productCounts.getOrDefault(c.getCategoryId(), 0L));
            m.put("subcategoryCount", childCounts.getOrDefault(c.getCategoryId(), 0L));
            out.add(m);
        }
        return out;
    }

    public Category getById(int categoryId) throws SQLException {
        String sql = SELECT + " WHERE category_id = ?";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return map(rs);
                }
            }
        }
        return null;
    }

    public Category getBySlug(String slug) throws SQLException {
        if (slug == null || slug.isBlank()) {
            return null;
        }
        String sql = SELECT + " WHERE LOWER(slug) = LOWER(?)";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, slug.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return map(rs);
                }
            }
        }
        return null;
    }

    public int requireUncategorizedId() throws SQLException {
        Category c = getBySlug(UNCATEGORIZED_SLUG);
        if (c == null) {
            throw new SQLException("Missing Uncategorized category — run sql/categories_two_level.sql");
        }
        return c.getCategoryId();
    }

    public boolean slugExists(String slug, Integer excludeId) throws SQLException {
        String sql = excludeId == null
                ? "SELECT 1 FROM categories WHERE slug = ? LIMIT 1"
                : "SELECT 1 FROM categories WHERE slug = ? AND category_id <> ? LIMIT 1";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, slug);
            if (excludeId != null) {
                ps.setInt(2, excludeId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public String generateUniqueSlug(String name) throws SQLException {
        return uniquifySlug(ProductDAO.slugify(name), null);
    }

    /**
     * Subcategory auto-slug: {@code <parent-slug>-<name-slug>} (e.g. chargers-oppo).
     * Top-level: name slug only. Appends -2, -3… if taken.
     */
    public String suggestSlug(String name, Integer parentId) throws SQLException {
        return suggestSlug(name, parentId, null);
    }

    public String suggestSlug(String name, Integer parentId, Integer excludeId) throws SQLException {
        String nameSlug = ProductDAO.slugify(name);
        String base = nameSlug;
        if (parentId != null && parentId > 0) {
            Category parent = getById(parentId);
            if (parent == null) {
                throw new IllegalArgumentException("parentId not found: " + parentId);
            }
            if (parent.getSlug() != null && !parent.getSlug().isBlank()) {
                base = parent.getSlug() + "-" + nameSlug;
            }
        }
        return uniquifySlug(base, excludeId);
    }

    private String uniquifySlug(String base, Integer excludeId) throws SQLException {
        String candidate = base == null || base.isBlank() ? "category" : base;
        String root = candidate;
        int n = 2;
        while (slugExists(candidate, excludeId)) {
            candidate = root + "-" + n;
            n++;
            if (n > 10_000) {
                throw new SQLException("Unable to generate unique category slug");
            }
        }
        return candidate;
    }

    public Category create(Category category) throws SQLException {
        String name = category.getCategoryName();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("categoryName is required");
        }
        Integer parentId = normalizeParentId(category.getParentId(), null);
        String slug = category.getSlug();
        if (slug == null || slug.isBlank()) {
            slug = suggestSlug(name, parentId);
        } else {
            slug = ProductDAO.slugify(slug);
            if (slugExists(slug, null)) {
                throw new IllegalArgumentException("slug already exists: " + slug);
            }
        }
        String sql = """
                INSERT INTO categories (slug, category_name, description, image_url, sort_order, is_active, parent_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING category_id
                """;
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, slug);
            ps.setString(2, name.trim());
            ps.setString(3, category.getDescription());
            ps.setString(4, category.getImageUrl());
            ps.setInt(5, category.getSortOrder());
            ps.setBoolean(6, category.isActive());
            if (parentId == null) {
                ps.setNull(7, Types.INTEGER);
            } else {
                ps.setInt(7, parentId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return getById(rs.getInt(1));
            }
        }
    }

    /**
     * @param parentIdProvided if true, {@code category.parentId} (including null) replaces existing parent
     */
    public Category update(Category category, boolean parentIdProvided) throws SQLException {
        Category existing = getById(category.getCategoryId());
        if (existing == null) {
            return null;
        }
        String name = category.getCategoryName() != null ? category.getCategoryName() : existing.getCategoryName();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("categoryName is required");
        }
        Integer parentId;
        if (parentIdProvided) {
            parentId = normalizeParentId(category.getParentId(), category.getCategoryId());
        } else {
            parentId = existing.getParentId();
        }
        if (UNCATEGORIZED_SLUG.equalsIgnoreCase(existing.getSlug()) && parentId != null) {
            throw new IllegalArgumentException("Uncategorized must remain a top-level category");
        }

        String slug;
        if (category.getSlug() != null && !category.getSlug().isBlank()) {
            slug = ProductDAO.slugify(category.getSlug());
            if (UNCATEGORIZED_SLUG.equalsIgnoreCase(existing.getSlug())
                    && !UNCATEGORIZED_SLUG.equalsIgnoreCase(slug)) {
                throw new IllegalArgumentException("Cannot rename Uncategorized slug");
            }
            if (slugExists(slug, category.getCategoryId())) {
                throw new IllegalArgumentException("slug already exists: " + slug);
            }
        } else if (parentIdProvided
                && parentId != null
                && !java.util.Objects.equals(parentId, existing.getParentId())) {
            slug = suggestSlug(name, parentId, category.getCategoryId());
        } else {
            slug = existing.getSlug();
        }

        boolean deactivating = existing.isActive() && !category.isActive();
        if (deactivating) {
            assertCanDeactivate(category.getCategoryId());
        }

        String sql = """
                UPDATE categories
                SET slug = ?, category_name = ?, description = ?, image_url = ?,
                    sort_order = ?, is_active = ?, parent_id = ?, updated_at = now()
                WHERE category_id = ?
                """;
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, slug);
            ps.setString(2, name.trim());
            ps.setString(3, category.getDescription() != null ? category.getDescription() : existing.getDescription());
            ps.setString(4, category.getImageUrl() != null ? category.getImageUrl() : existing.getImageUrl());
            ps.setInt(5, category.getSortOrder());
            ps.setBoolean(6, category.isActive());
            if (parentId == null) {
                ps.setNull(7, Types.INTEGER);
            } else {
                ps.setInt(7, parentId);
            }
            ps.setInt(8, category.getCategoryId());
            if (ps.executeUpdate() == 0) {
                return null;
            }
        }
        return getById(category.getCategoryId());
    }

    /**
     * Soft-delete: set {@code is_active = false}.
     * Blocked when active products or active subcategories still exist (counts in message).
     */
    public Category softDeactivate(int categoryId) throws SQLException {
        Category existing = getById(categoryId);
        if (existing == null) {
            return null;
        }
        if (UNCATEGORIZED_SLUG.equalsIgnoreCase(existing.getSlug())) {
            throw new IllegalArgumentException("Cannot deactivate Uncategorized");
        }
        if (!existing.isActive()) {
            return existing;
        }
        assertCanDeactivate(categoryId);
        String sql = """
                UPDATE categories
                SET is_active = FALSE, updated_at = now()
                WHERE category_id = ?
                """;
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, categoryId);
            if (ps.executeUpdate() == 0) {
                return null;
            }
        }
        return getById(categoryId);
    }

    public void assertCanDeactivate(int categoryId) throws SQLException {
        long activeProducts = countActiveProducts(categoryId);
        long activeSubs = countActiveChildren(categoryId);
        if (activeProducts > 0 || activeSubs > 0) {
            throw new IllegalArgumentException(
                    "Cannot deactivate: " + activeProducts + " active product(s), "
                            + activeSubs + " active subcategory(ies)");
        }
    }

    /**
     * Hard delete only when no products and no subcategories.
     * @return deleted category, or null if not found
     */
    public Category deleteIfEmpty(int categoryId) throws SQLException {
        Category existing = getById(categoryId);
        if (existing == null) {
            return null;
        }
        if (UNCATEGORIZED_SLUG.equalsIgnoreCase(existing.getSlug())) {
            throw new IllegalArgumentException("Cannot delete Uncategorized");
        }
        if (countChildren(categoryId) > 0) {
            throw new IllegalArgumentException("Category has subcategories; move or delete them first");
        }
        if (countProducts(categoryId) > 0) {
            throw new IllegalArgumentException("Category has products; reassign them first");
        }
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM categories WHERE category_id = ?")) {
            ps.setInt(1, categoryId);
            if (ps.executeUpdate() == 0) {
                return null;
            }
        }
        return existing;
    }

    /** Validate product may be assigned to this category (top-level or subcategory). */
    public void assertAssignable(int categoryId) throws SQLException {
        Category c = getById(categoryId);
        if (c == null) {
            throw new IllegalArgumentException("categoryId not found: " + categoryId);
        }
    }

    private Integer normalizeParentId(Integer parentId, Integer selfId) throws SQLException {
        if (parentId == null || parentId <= 0) {
            return null;
        }
        if (selfId != null && parentId.equals(selfId)) {
            throw new IllegalArgumentException("Category cannot be its own parent");
        }
        Category parent = getById(parentId);
        if (parent == null) {
            throw new IllegalArgumentException("parentId not found: " + parentId);
        }
        if (parent.getParentId() != null) {
            throw new IllegalArgumentException("Only 2 levels allowed: parent must be a top-level category");
        }
        if (selfId != null && countChildren(selfId) > 0) {
            throw new IllegalArgumentException("Cannot nest a category that already has subcategories");
        }
        return parentId;
    }

    private long countChildren(int categoryId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM categories WHERE parent_id = ?")) {
            ps.setInt(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long countActiveChildren(int categoryId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM categories WHERE parent_id = ? AND is_active = TRUE")) {
            ps.setInt(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long countProducts(int categoryId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM products WHERE category_id = ?")) {
            ps.setInt(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long countActiveProducts(int categoryId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM products WHERE category_id = ? AND is_active = TRUE")) {
            ps.setInt(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private Map<Integer, Long> countAllProductsByCategory() throws SQLException {
        Map<Integer, Long> map = new LinkedHashMap<>();
        String sql = "SELECT category_id, COUNT(*) AS cnt FROM products GROUP BY category_id";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.put(rs.getInt("category_id"), rs.getLong("cnt"));
            }
        }
        return map;
    }

    private Map<Integer, Long> countChildrenByParent() throws SQLException {
        Map<Integer, Long> map = new LinkedHashMap<>();
        String sql = "SELECT parent_id, COUNT(*) AS cnt FROM categories WHERE parent_id IS NOT NULL GROUP BY parent_id";
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.put(rs.getInt("parent_id"), rs.getLong("cnt"));
            }
        }
        return map;
    }

    private List<Category> queryList(String sql) throws SQLException {
        List<Category> list = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        }
        return list;
    }

    private Category map(ResultSet rs) throws SQLException {
        Category c = new Category();
        c.setCategoryId(rs.getInt("category_id"));
        c.setSlug(rs.getString("slug"));
        c.setCategoryName(rs.getString("category_name"));
        c.setDescription(rs.getString("description"));
        c.setImageUrl(rs.getString("image_url"));
        c.setSortOrder(rs.getInt("sort_order"));
        c.setActive(rs.getBoolean("is_active"));
        int parent = rs.getInt("parent_id");
        c.setParentId(rs.wasNull() ? null : parent);
        return c;
    }

    /** Public storefront node — only id, name, slug, parentId, sortOrder. */
    private static Map<String, Object> toPublicNode(Category c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getCategoryId());
        m.put("name", c.getCategoryName());
        m.put("slug", c.getSlug());
        m.put("parentId", c.getParentId());
        m.put("sortOrder", c.getSortOrder());
        return m;
    }

    private static Map<String, Object> toAdminMap(Category c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("categoryId", c.getCategoryId());
        m.put("slug", c.getSlug());
        m.put("categoryName", c.getCategoryName());
        m.put("description", c.getDescription());
        m.put("imageUrl", c.getImageUrl());
        m.put("sortOrder", c.getSortOrder());
        m.put("isActive", c.isActive());
        m.put("parentId", c.getParentId());
        return m;
    }
}
