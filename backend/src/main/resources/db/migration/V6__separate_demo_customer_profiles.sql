DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM customers
        GROUP BY owner_id, LOWER(BTRIM(name))
        HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION
            'V6 preflight stopped: customer profiles collide after LOWER(BTRIM(name)) for the same owner; resolve duplicates manually without deleting or renaming records, then retry';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM orders
        WHERE demo_data IS TRUE
          AND owner_id IS NULL
    ) THEN
        RAISE EXCEPTION
            'V6 preflight stopped: demo orders with NULL owner_id cannot be linked to owner-scoped DEMO profiles; resolve ownership explicitly, then retry';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM orders o
        WHERE o.owner_id IS NOT NULL
          AND o.demo_data IS TRUE
          AND (
              o.customer_name IS NULL
              OR BTRIM(o.customer_name) = ''
              OR CHAR_LENGTH(BTRIM(o.customer_name)) > 120
          )
    ) THEN
        RAISE EXCEPTION
            'V6 stopped: an owned demo order has a blank or overlength customer name';
    END IF;

    IF to_regclass('ux_customers_owner_name') IS NULL THEN
        RAISE EXCEPTION 'V6 stopped: expected V5 customer index is missing';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conindid = to_regclass('ux_customers_owner_name')
    ) THEN
        RAISE EXCEPTION
            'V6 stopped: V5 customer index is constraint-owned';
    END IF;
END $$;

ALTER TABLE customers
    ADD COLUMN customer_provenance VARCHAR(7);

UPDATE customers
SET customer_provenance = 'UNKNOWN';

ALTER TABLE customers
    ALTER COLUMN customer_provenance SET DEFAULT 'REAL';

ALTER TABLE customers
    ALTER COLUMN customer_provenance SET NOT NULL;

ALTER TABLE customers
    ADD CONSTRAINT ck_customers_provenance
    CHECK (customer_provenance IN ('REAL', 'DEMO', 'UNKNOWN'));

DROP INDEX ux_customers_owner_name;

CREATE UNIQUE INDEX ux_customers_owner_name_real_unknown
    ON customers (owner_id, LOWER(BTRIM(name)))
    WHERE customer_provenance IN ('REAL', 'UNKNOWN');

CREATE UNIQUE INDEX ux_customers_owner_name_demo
    ON customers (owner_id, LOWER(BTRIM(name)))
    WHERE customer_provenance = 'DEMO';

DO $$
BEGIN
    INSERT INTO customers (name, owner_id, customer_provenance)
    SELECT DISTINCT ON (o.owner_id, LOWER(BTRIM(o.customer_name)))
           BTRIM(o.customer_name), o.owner_id, 'DEMO'
    FROM orders o
    WHERE o.owner_id IS NOT NULL
      AND o.demo_data IS TRUE
      AND BTRIM(o.customer_name) <> ''
      AND CHAR_LENGTH(BTRIM(o.customer_name)) <= 120
    ORDER BY o.owner_id, LOWER(BTRIM(o.customer_name)), o.id;
EXCEPTION
    WHEN unique_violation THEN
        RAISE EXCEPTION
            'V6 stopped: unexpected uniqueness conflict creating DEMO customer profiles; verify customer ID sequence and profile indexes';
END $$;

UPDATE orders o
SET customer_id = c.id
FROM customers c
WHERE c.customer_provenance = 'DEMO'
  AND o.demo_data IS TRUE
  AND o.owner_id IS NOT NULL
  AND o.owner_id = c.owner_id
  AND LOWER(BTRIM(o.customer_name)) = LOWER(BTRIM(c.name))
  AND o.customer_id IS DISTINCT FROM c.id;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM orders o
        WHERE o.demo_data IS TRUE
          AND NOT EXISTS (
              SELECT 1
              FROM customers c
              WHERE c.id = o.customer_id
                AND c.customer_provenance = 'DEMO'
                AND c.owner_id = o.owner_id
                AND LOWER(BTRIM(c.name)) = LOWER(BTRIM(o.customer_name))
          )
    ) THEN
        RAISE EXCEPTION
            'V6 stopped: a demo order is not linked to its matching same-owner DEMO customer profile';
    END IF;
END $$;
