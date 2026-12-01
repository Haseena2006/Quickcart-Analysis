ALTER TABLE app_users ADD COLUMN IF NOT EXISTS created_at TIMESTAMP;
UPDATE app_users SET created_at = CURRENT_TIMESTAMP WHERE created_at IS NULL;
ALTER TABLE app_users ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE app_users ALTER COLUMN created_at SET NOT NULL;

ALTER TABLE orders ADD COLUMN IF NOT EXISTS owner_id BIGINT;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS demo_data BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE products ADD COLUMN IF NOT EXISTS owner_id BIGINT;
ALTER TABLE products ADD COLUMN IF NOT EXISTS demo_data BOOLEAN NOT NULL DEFAULT FALSE;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_orders_owner') THEN
        ALTER TABLE orders ADD CONSTRAINT fk_orders_owner FOREIGN KEY (owner_id) REFERENCES app_users(id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_products_owner') THEN
        ALTER TABLE products ADD CONSTRAINT fk_products_owner FOREIGN KEY (owner_id) REFERENCES app_users(id);
    END IF;
END $$;

DO $$
DECLARE constraint_row RECORD;
BEGIN
    FOR constraint_row IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'products'::regclass
          AND contype = 'u'
          AND array_length(conkey, 1) = 1
          AND (SELECT attname FROM pg_attribute
               WHERE attrelid = 'products'::regclass AND attnum = conkey[1]) = 'sku'
    LOOP
        EXECUTE format('ALTER TABLE products DROP CONSTRAINT %I', constraint_row.conname);
    END LOOP;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS ux_products_owner_sku
    ON products (owner_id, LOWER(sku))
    WHERE sku IS NOT NULL AND owner_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_orders_owner_created_at ON orders (owner_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_products_owner_id ON products (owner_id);
