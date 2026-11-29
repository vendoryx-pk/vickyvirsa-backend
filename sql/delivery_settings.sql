-- Delivery charges: flat settings + orders.delivery_charge (run once on Postgres/Neon).
-- free_above_amount NULL = hamesha flat charge (no free shipping threshold).

CREATE TABLE IF NOT EXISTS delivery_settings (
    id              SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    flat_charge     NUMERIC(12, 2) NOT NULL DEFAULT 250.00,
    free_above_amount NUMERIC(12, 2) NULL,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO delivery_settings (id, flat_charge, free_above_amount)
VALUES (1, 250.00, 3000.00)
ON CONFLICT (id) DO NOTHING;

-- Snapshot on each order; old rows get 0 (column default).
ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS delivery_charge NUMERIC(12, 2) NOT NULL DEFAULT 0;
