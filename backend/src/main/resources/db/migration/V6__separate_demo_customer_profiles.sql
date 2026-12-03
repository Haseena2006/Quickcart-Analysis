ALTER TABLE customers
    ADD COLUMN IF NOT EXISTS demo_data BOOLEAN NOT NULL DEFAULT FALSE;

-- V5 creates this as a standalone expression index, not a table constraint.
DROP INDEX IF EXISTS ux_customers_owner_name;

CREATE UNIQUE INDEX IF NOT EXISTS ux_customers_owner_name_demo
    ON customers (owner_id, LOWER(name), demo_data);

UPDATE customers c
SET demo_data = TRUE
WHERE EXISTS (
    SELECT 1
    FROM orders o
    WHERE o.customer_id = c.id
      AND o.owner_id = c.owner_id
      AND o.demo_data = TRUE
)
AND NOT EXISTS (
    SELECT 1
    FROM orders o
    WHERE o.customer_id = c.id
      AND o.owner_id = c.owner_id
      AND o.demo_data = FALSE
);

INSERT INTO customers (name, owner_id, demo_data)
SELECT DISTINCT ON (o.owner_id, LOWER(BTRIM(o.customer_name)))
       BTRIM(o.customer_name), o.owner_id, TRUE
FROM orders o
WHERE o.owner_id IS NOT NULL
  AND o.demo_data = TRUE
  AND BTRIM(o.customer_name) <> ''
  AND CHAR_LENGTH(BTRIM(o.customer_name)) <= 120
  AND NOT EXISTS (
      SELECT 1
      FROM customers c
      WHERE c.owner_id = o.owner_id
        AND LOWER(BTRIM(c.name)) = LOWER(BTRIM(o.customer_name))
        AND c.demo_data = TRUE
  )
ORDER BY o.owner_id, LOWER(BTRIM(o.customer_name)), o.id
ON CONFLICT DO NOTHING;

UPDATE orders o
SET customer_id = demo_customers.id
FROM (
    SELECT DISTINCT ON (c.owner_id, LOWER(BTRIM(c.name)))
           c.id, c.owner_id, LOWER(BTRIM(c.name)) AS normalized_name
    FROM customers c
    WHERE c.demo_data = TRUE
    ORDER BY c.owner_id, LOWER(BTRIM(c.name)), c.id
) demo_customers
WHERE o.demo_data = TRUE
  AND o.owner_id = demo_customers.owner_id
  AND LOWER(BTRIM(o.customer_name)) = demo_customers.normalized_name
  AND o.owner_id IS NOT NULL
  AND o.customer_id IS DISTINCT FROM demo_customers.id;
