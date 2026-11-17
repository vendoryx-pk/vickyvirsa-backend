-- Allow customers.phone as E.164 (+92...) OR local mobile (03XXXXXXXXX).
ALTER TABLE customers DROP CONSTRAINT IF EXISTS chk_customer_phone;

ALTER TABLE customers ADD CONSTRAINT chk_customer_phone
    CHECK (
        phone ~ '^\+[0-9]{10,15}$'
        OR phone ~ '^03[0-9]{9}$'
    );
