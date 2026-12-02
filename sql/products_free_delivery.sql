-- Per-product free delivery flag (run once on Postgres/Neon).
-- When every cart line has free_delivery = TRUE, delivery_charge = 0
-- (also still free when subtotal >= delivery_settings.free_above_amount).

ALTER TABLE products
    ADD COLUMN IF NOT EXISTS free_delivery BOOLEAN NOT NULL DEFAULT FALSE;
