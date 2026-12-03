CREATE TABLE IF NOT EXISTS customers (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    email VARCHAR(254),
    address VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    owner_id BIGINT NOT NULL REFERENCES app_users(id)
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_customers_owner_name
    ON customers (owner_id, LOWER(name));
CREATE INDEX IF NOT EXISTS ix_customers_owner_id ON customers(owner_id);

INSERT INTO customers (name, owner_id)
SELECT DISTINCT ON (owner_id, LOWER(BTRIM(customer_name)))
       BTRIM(customer_name), owner_id
FROM orders
WHERE owner_id IS NOT NULL AND BTRIM(customer_name) <> ''
ORDER BY owner_id, LOWER(BTRIM(customer_name)), id
ON CONFLICT DO NOTHING;

ALTER TABLE orders ADD COLUMN IF NOT EXISTS customer_id BIGINT;
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fk_orders_customer'
          AND conrelid = 'orders'::regclass
    ) THEN
        ALTER TABLE orders ADD CONSTRAINT fk_orders_customer
            FOREIGN KEY (customer_id) REFERENCES customers(id);
    END IF;
END $$;

UPDATE orders o
SET customer_id = c.id
FROM customers c
WHERE o.owner_id = c.owner_id
  AND LOWER(BTRIM(o.customer_name)) = LOWER(BTRIM(c.name));

CREATE INDEX IF NOT EXISTS ix_orders_customer_id ON orders(customer_id);
