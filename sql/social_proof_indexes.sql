-- Social-proof: speed up soldLast7Days (order_items × orders, last 7 days).
-- Run once on Neon / Postgres.

CREATE INDEX IF NOT EXISTS idx_orders_created_at
    ON orders (created_at);

-- B2C line items are keyed by variant_id; sold totals join product_variants.product_id.
CREATE INDEX IF NOT EXISTS idx_order_items_variant_id
    ON order_items (variant_id);

-- Legacy / B2B rows may store product_id directly on order_items.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'order_items'
          AND column_name = 'product_id'
    ) THEN
        EXECUTE 'CREATE INDEX IF NOT EXISTS idx_order_items_product_id ON order_items (product_id)';
    END IF;
END $$;
