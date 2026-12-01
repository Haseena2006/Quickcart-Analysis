CREATE TABLE categories (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    owner_id BIGINT NOT NULL REFERENCES app_users(id),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX ux_categories_owner_name
    ON categories (owner_id, LOWER(name));

CREATE INDEX ix_categories_owner_id ON categories (owner_id);

INSERT INTO categories (name, owner_id)
SELECT category_name, owner_id
FROM (
    SELECT DISTINCT BTRIM(category) AS category_name, owner_id
    FROM products
    WHERE owner_id IS NOT NULL AND BTRIM(category) <> ''
    UNION
    SELECT DISTINCT BTRIM(category) AS category_name, owner_id
    FROM orders
    WHERE owner_id IS NOT NULL AND BTRIM(category) <> ''
    UNION
    SELECT default_categories.category_name, app_users.id
    FROM app_users
    CROSS JOIN (VALUES
        ('Electronics'),
        ('Fashion'),
        ('Home & Living'),
        ('Beauty'),
        ('Grocery'),
        ('Sports'),
        ('Other')
    ) AS default_categories(category_name)
) AS existing_categories
WHERE category_name <> ''
ON CONFLICT DO NOTHING;
