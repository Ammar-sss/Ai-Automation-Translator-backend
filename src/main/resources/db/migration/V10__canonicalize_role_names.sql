WITH normalized_roles AS (
    SELECT id,
           CASE
               WHEN regexp_replace(upper(btrim(role_name)), '^(ROLE_)+', '') = ''
                   THEN upper(btrim(role_name))
               ELSE regexp_replace(upper(btrim(role_name)), '^(ROLE_)+', '')
           END AS canonical_name
      FROM roles
), canonical_roles AS (
    SELECT canonical_name, min(id) AS canonical_id
      FROM normalized_roles
     GROUP BY canonical_name
)
INSERT INTO user_roles (user_id, role_id)
SELECT DISTINCT user_roles.user_id, canonical_roles.canonical_id
  FROM user_roles
  JOIN normalized_roles ON normalized_roles.id = user_roles.role_id
  JOIN canonical_roles ON canonical_roles.canonical_name = normalized_roles.canonical_name
 WHERE normalized_roles.id <> canonical_roles.canonical_id
ON CONFLICT (user_id, role_id) DO NOTHING;

WITH normalized_roles AS (
    SELECT id,
           CASE
               WHEN regexp_replace(upper(btrim(role_name)), '^(ROLE_)+', '') = ''
                   THEN upper(btrim(role_name))
               ELSE regexp_replace(upper(btrim(role_name)), '^(ROLE_)+', '')
           END AS canonical_name
      FROM roles
), canonical_roles AS (
    SELECT canonical_name, min(id) AS canonical_id
      FROM normalized_roles
     GROUP BY canonical_name
)
DELETE FROM user_roles
 USING normalized_roles, canonical_roles
 WHERE user_roles.role_id = normalized_roles.id
   AND canonical_roles.canonical_name = normalized_roles.canonical_name
   AND normalized_roles.id <> canonical_roles.canonical_id;

WITH normalized_roles AS (
    SELECT id,
           CASE
               WHEN regexp_replace(upper(btrim(role_name)), '^(ROLE_)+', '') = ''
                   THEN upper(btrim(role_name))
               ELSE regexp_replace(upper(btrim(role_name)), '^(ROLE_)+', '')
           END AS canonical_name
      FROM roles
), canonical_roles AS (
    SELECT canonical_name, min(id) AS canonical_id
      FROM normalized_roles
     GROUP BY canonical_name
)
DELETE FROM roles
 USING normalized_roles, canonical_roles
 WHERE roles.id = normalized_roles.id
   AND canonical_roles.canonical_name = normalized_roles.canonical_name
   AND normalized_roles.id <> canonical_roles.canonical_id;

WITH normalized_roles AS (
    SELECT id,
           CASE
               WHEN regexp_replace(upper(btrim(role_name)), '^(ROLE_)+', '') = ''
                   THEN upper(btrim(role_name))
               ELSE regexp_replace(upper(btrim(role_name)), '^(ROLE_)+', '')
           END AS canonical_name
      FROM roles
)
UPDATE roles
   SET role_name = normalized_roles.canonical_name
  FROM normalized_roles
 WHERE roles.id = normalized_roles.id
   AND roles.role_name <> normalized_roles.canonical_name;