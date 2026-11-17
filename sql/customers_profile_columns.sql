-- Customer profile fields for guest upsert + admin CRM (run once on Neon).
ALTER TABLE customers ADD COLUMN IF NOT EXISTS whatsapp VARCHAR(30);
ALTER TABLE customers ADD COLUMN IF NOT EXISTS city VARCHAR(80);
ALTER TABLE customers ADD COLUMN IF NOT EXISTS marketing_consent BOOLEAN NOT NULL DEFAULT FALSE;
