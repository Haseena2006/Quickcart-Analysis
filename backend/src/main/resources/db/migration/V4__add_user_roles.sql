DO $$
DECLARE
    role_data_type TEXT;
    role_max_length INTEGER;
    invalid_role_count BIGINT;
BEGIN
    SELECT data_type, character_maximum_length
    INTO role_data_type, role_max_length
    FROM information_schema.columns
    WHERE table_schema = current_schema()
      AND table_name = 'app_users'
      AND column_name = 'role';

    IF NOT FOUND THEN
        ALTER TABLE app_users ADD COLUMN role VARCHAR(16);
    ELSIF role_data_type NOT IN ('character varying', 'character', 'text') THEN
        RAISE EXCEPTION 'app_users.role has unsupported type %; expected a text column', role_data_type;
    ELSIF role_max_length IS NOT NULL AND role_max_length < 5 THEN
        RAISE EXCEPTION 'app_users.role has length %; at least 5 characters are required', role_max_length;
    END IF;

    UPDATE app_users
    SET role = 'USER'
    WHERE role IS NULL OR BTRIM(role) = '';

    UPDATE app_users
    SET role = BTRIM(role)
    WHERE BTRIM(role) IN ('USER', 'ADMIN');

    SELECT COUNT(*)
    INTO invalid_role_count
    FROM app_users
    WHERE role IS NULL OR role NOT IN ('USER', 'ADMIN');

    IF invalid_role_count > 0 THEN
        RAISE EXCEPTION 'app_users contains % unsupported role value(s); expected USER or ADMIN', invalid_role_count;
    END IF;

    IF role_data_type = 'character' THEN
        ALTER TABLE app_users ALTER COLUMN role DROP DEFAULT;
        ALTER TABLE app_users ALTER COLUMN role TYPE VARCHAR(16) USING BTRIM(role::text);
    END IF;

    ALTER TABLE app_users ALTER COLUMN role SET DEFAULT 'USER';
    ALTER TABLE app_users ALTER COLUMN role SET NOT NULL;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'app_users'::regclass
          AND contype = 'c'
          AND conname = 'ck_app_users_role_allowed_values'
    ) THEN
        ALTER TABLE app_users
            ADD CONSTRAINT ck_app_users_role_allowed_values
            CHECK (role IN ('USER', 'ADMIN'));
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'app_users'::regclass
          AND contype = 'c'
          AND conname = 'ck_app_users_role_allowed_values'
          AND NOT convalidated
    ) THEN
        ALTER TABLE app_users VALIDATE CONSTRAINT ck_app_users_role_allowed_values;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'app_users'::regclass
          AND contype = 'c'
          AND conname = 'ck_app_users_role_allowed_values'
          AND convalidated
    ) THEN
        RAISE EXCEPTION 'app_users.role constraint verification failed; V4 was not applied';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM app_users
        WHERE role IS NULL OR role NOT IN ('USER', 'ADMIN')
    ) THEN
        RAISE EXCEPTION 'app_users role verification failed; V4 was not applied';
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = current_schema()
          AND table_name = 'app_users'
          AND column_name = 'role'
          AND is_nullable = 'NO'
          AND column_default LIKE '%USER%'
    ) THEN
        RAISE EXCEPTION 'app_users.role schema verification failed; V4 was not applied';
    END IF;
END $$;
