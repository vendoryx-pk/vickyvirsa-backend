-- =============================================================================
-- PURGE dummy / test orders + customers (go-live cleanup)
-- Run on LIVE Neon (DBeaver) BEFORE real customers order.
--
-- KEEPS: products, variants, images, categories, delivery_settings,
--        shipping_rates, admin_users, shops (legacy B2B), etc.
-- DELETES: payments, email_log, order_status_history, order_items, orders,
--          customers
-- ALSO: restores product_variants.stock that dummy (non-CANCELLED) orders took.
--
-- SAFE USE:
--   1) Backup / Neon branch snapshot first
--   2) Run PART A (preview) — check counts
--   3) Run PART B (delete) inside one transaction
--   4) Run PART C (verify)
-- =============================================================================

-- -----------------------------------------------------------------------------
-- PART A — PREVIEW (read-only)
-- -----------------------------------------------------------------------------
SELECT 'orders' AS table_name, COUNT(*) AS row_count FROM orders
UNION ALL
SELECT 'order_items', COUNT(*) FROM order_items
UNION ALL
SELECT 'order_status_history', COUNT(*) FROM order_status_history
UNION ALL
SELECT 'payments', COUNT(*) FROM payments
UNION ALL
SELECT 'email_log', COUNT(*) FROM email_log
UNION ALL
SELECT 'customers', COUNT(*) FROM customers
ORDER BY table_name;

-- Stock that will be restored (non-cancelled orders with variant lines)
SELECT
  oi.variant_id,
  oi.product_name,
  oi.variant_name,
  SUM(oi.quantity) AS qty_to_restore
FROM order_items oi
JOIN orders o ON o.order_id = oi.order_id
WHERE o.order_status <> 'CANCELLED'
  AND oi.variant_id IS NOT NULL
GROUP BY oi.variant_id, oi.product_name, oi.variant_name
ORDER BY oi.variant_id;

-- Sample of what will be wiped
SELECT order_id, order_number, customer_name, customer_phone, order_status, created_at
FROM orders
ORDER BY order_id
LIMIT 50;

SELECT customer_id, full_name, phone, city, total_orders, last_order_at
FROM customers
ORDER BY customer_id
LIMIT 50;


-- -----------------------------------------------------------------------------
-- PART B — DELETE (copy/run this whole block only after PART A looks right)
-- If email_log table missing: comment that one DELETE line.
-- -----------------------------------------------------------------------------

BEGIN;

-- 1) Put stock back for orders that still "hold" inventory (not CANCELLED)
UPDATE product_variants v
SET stock_quantity = v.stock_quantity + src.qty,
    updated_at = now()
FROM (
  SELECT oi.variant_id, SUM(oi.quantity)::int AS qty
  FROM order_items oi
  JOIN orders o ON o.order_id = oi.order_id
  WHERE o.order_status <> 'CANCELLED'
    AND oi.variant_id IS NOT NULL
  GROUP BY oi.variant_id
) src
WHERE v.variant_id = src.variant_id;

-- 2) Child rows first (order-scoped)
DELETE FROM payments;
DELETE FROM email_log;              -- skip if relation does not exist
DELETE FROM order_status_history;
DELETE FROM order_items;

-- 3) Orders
DELETE FROM orders;

-- 4) Guest / CRM customers (all test buyer profiles)
DELETE FROM customers;

COMMIT;
-- Agar kuch galat lage: ROLLBACK; (COMMIT se pehle)


-- -----------------------------------------------------------------------------
-- PART C — VERIFY (should all be 0)
-- -----------------------------------------------------------------------------
SELECT 'orders' AS table_name, COUNT(*) AS row_count FROM orders
UNION ALL
SELECT 'order_items', COUNT(*) FROM order_items
UNION ALL
SELECT 'order_status_history', COUNT(*) FROM order_status_history
UNION ALL
SELECT 'payments', COUNT(*) FROM payments
UNION ALL
SELECT 'email_log', COUNT(*) FROM email_log
UNION ALL
SELECT 'customers', COUNT(*) FROM customers
ORDER BY table_name;

-- Products still intact?
SELECT COUNT(*) AS products FROM products;
SELECT COUNT(*) AS variants FROM product_variants;
SELECT COUNT(*) AS admin_users FROM admin_users;
