-- 2-level categories (parent → subcategory) for existing Neon/Postgres schema.
-- Safe to re-run (IF NOT EXISTS / ON CONFLICT).

-- parent_id NULL = top-level category; non-null = subcategory of a top-level parent.
ALTER TABLE categories
    ADD COLUMN IF NOT EXISTS parent_id INTEGER NULL
        REFERENCES categories (category_id) ON DELETE RESTRICT;

CREATE INDEX IF NOT EXISTS idx_categories_parent_id ON categories (parent_id);
CREATE INDEX IF NOT EXISTS idx_categories_slug ON categories (slug);
CREATE INDEX IF NOT EXISTS idx_categories_is_active ON categories (is_active);

-- Ensure slug uniqueness (ignore if already present under another name).
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'categories_slug_key'
           OR conname = 'categories_slug_unique'
    ) THEN
        ALTER TABLE categories ADD CONSTRAINT categories_slug_key UNIQUE (slug);
    END IF;
EXCEPTION
    WHEN duplicate_object THEN NULL;
    WHEN unique_violation THEN
        RAISE NOTICE 'categories.slug already has duplicates — fix manually before UNIQUE';
END $$;

-- Seed Uncategorized (top-level). Used as safe bucket for orphan products.
INSERT INTO categories (slug, category_name, description, sort_order, is_active, parent_id)
VALUES ('uncategorized', 'Uncategorized', 'Default bucket for unassigned products', 9999, TRUE, NULL)
ON CONFLICT (slug) DO NOTHING;

-- Orphan / missing FK products → Uncategorized (do not move valid categorized products).
UPDATE products p
SET category_id = c.category_id,
    updated_at = now()
FROM categories c
WHERE c.slug = 'uncategorized'
  AND (
        p.category_id IS NULL
        OR NOT EXISTS (
            SELECT 1 FROM categories x WHERE x.category_id = p.category_id
        )
      );
