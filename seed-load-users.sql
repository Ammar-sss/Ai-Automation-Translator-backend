-- Local load-test data only. Do not run against production or real user data.
-- Adds loadtest-101 through loadtest-10000, using the password hash from the
-- existing loadtest-001 account. k6 uses locally minted JWTs, not these passwords.

BEGIN;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM users WHERE email = 'loadtest-001@loadtest.invalid') THEN
        RAISE EXCEPTION 'Expected base account loadtest-001@loadtest.invalid; seed the first 100 load-test accounts first';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM roles WHERE role_name = 'USER') THEN
        RAISE EXCEPTION 'Expected USER role; apply the application database migrations first';
    END IF;
END;
$$;

WITH seed_password AS (
    SELECT password
    FROM users
    WHERE email = 'loadtest-001@loadtest.invalid'
), generated_users AS (
    SELECT
        'loadtest-' || series.user_number AS username,
        'loadtest-' || lpad(series.user_number::text, GREATEST(3, length(series.user_number::text)), '0') || '@loadtest.invalid' AS email,
        seed_password.password
    FROM generate_series(101, 10000) AS series(user_number)
    CROSS JOIN seed_password
)
INSERT INTO users (username, email, password, enabled, email_verified, failed_attempts)
SELECT username, email, password, TRUE, TRUE, 0
FROM generated_users
ON CONFLICT (email) DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT users.id, roles.id
FROM users
JOIN roles ON roles.role_name = 'USER'
WHERE users.email IN (
    SELECT 'loadtest-' || lpad(series.user_number::text, GREATEST(3, length(series.user_number::text)), '0') || '@loadtest.invalid'
    FROM generate_series(101, 10000) AS series(user_number)
)
ON CONFLICT (user_id, role_id) DO NOTHING;

COMMIT;