BEGIN;

ALTER TABLE platform ADD COLUMN IF NOT EXISTS sort_order integer;

WITH ranked AS (
    SELECT id, row_number() OVER (ORDER BY lower("value"), "value", id) - 1 AS sort_order
    FROM platform
)
UPDATE platform
SET sort_order = ranked.sort_order
FROM ranked
WHERE platform.id = ranked.id AND platform.sort_order IS NULL;

ALTER TABLE platform ALTER COLUMN sort_order SET NOT NULL;

DO $$
DECLARE
    constraint_name text;
BEGIN
    FOR constraint_name IN
        SELECT c.conname
        FROM pg_constraint AS c
        JOIN pg_attribute AS a ON a.attrelid = c.conrelid AND c.conkey = ARRAY[a.attnum]
        WHERE c.contype = 'f'
          AND c.conrelid = 'member_creator_platforms'::regclass
          AND c.confrelid = 'platform'::regclass
          AND a.attname = 'platform_id'
    LOOP
        EXECUTE format('ALTER TABLE member_creator_platforms DROP CONSTRAINT %I', constraint_name);
    END LOOP;
END;
$$;

ALTER TABLE member_creator_platforms
    ADD CONSTRAINT member_creator_platforms_platform_fk FOREIGN KEY (platform_id) REFERENCES platform (id) ON DELETE CASCADE;

CREATE INDEX IF NOT EXISTS idx_member_creator_platforms_platform_id ON member_creator_platforms (platform_id);

COMMIT;
