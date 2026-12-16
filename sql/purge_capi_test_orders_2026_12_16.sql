-- =============================================================================
-- Delete TODAY's CAPI / Pixel DEV test orders + orphan test customers
-- Safe: only matches known test order numbers / DEV names / test phones.
-- Does NOT wipe all orders/customers.
--
-- 1) Run PART A (preview)
-- 2) Run PART B (delete) if preview looks right
-- 3) Run PART C (verify)
-- =============================================================================

-- -----------------------------------------------------------------------------
-- PART A — PREVIEW
-- -----------------------------------------------------------------------------
SELECT order_id, order_number, customer_name, customer_phone, order_status, created_at
FROM orders
WHERE order_number IN ('VV-261216-0001', 'VV-261216-0002', 'VV-261216-0003')
   OR customer_name ILIKE 'DEV %'
   OR customer_name ILIKE '%CANCEL%'
   OR customer_notes ILIKE '%AUTO TEST%'
   OR customer_notes ILIKE '%pixel verify%'
   OR customer_notes ILIKE '%CAPI%'
ORDER BY order_id;

SELECT customer_id, full_name, phone, city, total_orders, last_order_at
FROM customers
WHERE full_name ILIKE 'DEV %'
   OR full_name ILIKE '%CANCEL%'
   OR phone IN ('03001234567', '03009876543', '03001112233')
ORDER BY customer_id;


-- -----------------------------------------------------------------------------
-- PART B — DELETE (only after PART A looks correct)
-- -----------------------------------------------------------------------------
BEGIN;

-- Restore stock for these non-cancelled test orders
UPDATE product_variants v
SET stock_quantity = v.stock_quantity + src.qty,
    updated_at = now()
FROM (
  SELECT oi.variant_id, SUM(oi.quantity)::int AS qty
  FROM order_items oi
  JOIN orders o ON o.order_id = oi.order_id
  WHERE o.order_status <> 'CANCELLED'
    AND oi.variant_id IS NOT NULL
    AND (
      o.order_number IN ('VV-261216-0001', 'VV-261216-0002', 'VV-261216-0003')
      OR o.customer_name ILIKE 'DEV %'
      OR o.customer_name ILIKE '%CANCEL%'
      OR o.customer_notes ILIKE '%AUTO TEST%'
      OR o.customer_notes ILIKE '%pixel verify%'
      OR o.customer_notes ILIKE '%CAPI%'
    )
  GROUP BY oi.variant_id
) src
WHERE v.variant_id = src.variant_id;

-- Child rows for matched orders
DELETE FROM payments
WHERE order_id IN (
  SELECT order_id FROM orders
  WHERE order_number IN ('VV-261216-0001', 'VV-261216-0002', 'VV-261216-0003')
     OR customer_name ILIKE 'DEV %'
     OR customer_name ILIKE '%CANCEL%'
     OR customer_notes ILIKE '%AUTO TEST%'
     OR customer_notes ILIKE '%pixel verify%'
     OR customer_notes ILIKE '%CAPI%'
);

-- email_log optional — comment out if table missing
DELETE FROM email_log
WHERE order_id IN (
  SELECT order_id FROM orders
  WHERE order_number IN ('VV-261216-0001', 'VV-261216-0002', 'VV-261216-0003')
     OR customer_name ILIKE 'DEV %'
     OR customer_name ILIKE '%CANCEL%'
     OR customer_notes ILIKE '%AUTO TEST%'
     OR customer_notes ILIKE '%pixel verify%'
     OR customer_notes ILIKE '%CAPI%'
);

DELETE FROM order_status_history
WHERE order_id IN (
  SELECT order_id FROM orders
  WHERE order_number IN ('VV-261216-0001', 'VV-261216-0002', 'VV-261216-0003')
     OR customer_name ILIKE 'DEV %'
     OR customer_name ILIKE '%CANCEL%'
     OR customer_notes ILIKE '%AUTO TEST%'
     OR customer_notes ILIKE '%pixel verify%'
     OR customer_notes ILIKE '%CAPI%'
);

DELETE FROM order_items
WHERE order_id IN (
  SELECT order_id FROM orders
  WHERE order_number IN ('VV-261216-0001', 'VV-261216-0002', 'VV-261216-0003')
     OR customer_name ILIKE 'DEV %'
     OR customer_name ILIKE '%CANCEL%'
     OR customer_notes ILIKE '%AUTO TEST%'
     OR customer_notes ILIKE '%pixel verify%'
     OR customer_notes ILIKE '%CAPI%'
);

DELETE FROM orders
WHERE order_number IN ('VV-261216-0001', 'VV-261216-0002', 'VV-261216-0003')
   OR customer_name ILIKE 'DEV %'
   OR customer_name ILIKE '%CANCEL%'
   OR customer_notes ILIKE '%AUTO TEST%'
   OR customer_notes ILIKE '%pixel verify%'
   OR customer_notes ILIKE '%CAPI%';

-- Test customers only (no remaining orders)
DELETE FROM customers c
WHERE (
    c.full_name ILIKE 'DEV %'
    OR c.full_name ILIKE '%CANCEL%'
    OR c.phone IN ('03001234567', '03009876543', '03001112233')
  )
  AND NOT EXISTS (
    SELECT 1 FROM orders o WHERE o.customer_id = c.customer_id
  );

COMMIT;


-- -----------------------------------------------------------------------------
-- PART C — VERIFY (should return 0 rows)
-- -----------------------------------------------------------------------------
SELECT order_id, order_number, customer_name
FROM orders
WHERE order_number IN ('VV-261216-0001', 'VV-261216-0002', 'VV-261216-0003')
   OR customer_name ILIKE 'DEV %';

SELECT customer_id, full_name, phone
FROM customers
WHERE full_name ILIKE 'DEV %'
   OR phone IN ('03001234567', '03009876543', '03001112233');
