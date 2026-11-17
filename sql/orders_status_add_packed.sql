-- Allow PACKED in orders.order_status (app transitions: CONFIRMED -> PACKED -> DISPATCHED).
-- Run once on Neon. Safe to re-run (drops then recreates check).

ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_order_status_check;

ALTER TABLE orders ADD CONSTRAINT orders_order_status_check
    CHECK (order_status IN (
        'PENDING',
        'CONFIRMED',
        'PACKED',
        'DISPATCHED',
        'DELIVERED',
        'CANCELLED',
        'RETURNED'
    ));
