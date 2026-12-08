BEGIN;

ALTER TABLE creator_apply ADD COLUMN IF NOT EXISTS rejection_acknowledged_at timestamp with time zone;

DO $$
DECLARE
    constraint_name text;
BEGIN
    FOR constraint_name IN
        SELECT constraint_row.conname
        FROM pg_constraint AS constraint_row
        JOIN pg_attribute AS column_row
          ON column_row.attrelid = constraint_row.conrelid
         AND constraint_row.conkey = ARRAY[column_row.attnum]
        WHERE constraint_row.contype = 'u'
          AND constraint_row.conrelid = 'creator_apply'::regclass
          AND column_row.attname = 'member_id'
    LOOP
        EXECUTE format('ALTER TABLE creator_apply DROP CONSTRAINT %I', constraint_name);
    END LOOP;
END;
$$;

CREATE INDEX IF NOT EXISTS idx_creator_apply_member_latest
    ON creator_apply (member_id, created_at DESC, id DESC);

COMMIT;
