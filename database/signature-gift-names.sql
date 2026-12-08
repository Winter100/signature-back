BEGIN;

ALTER TABLE signature ADD COLUMN IF NOT EXISTS creator_nickname varchar(255);

UPDATE signature AS gift
SET creator_nickname = creator.nickname
FROM members AS creator
WHERE gift.creator_id = creator.id AND gift.creator_nickname IS NULL;

-- Keep the original creator ID for grouping even after the member row is removed.
DO $$
DECLARE
    constraint_name text;
BEGIN
    FOR constraint_name IN
        SELECT c.conname
        FROM pg_constraint AS c
        JOIN pg_attribute AS a
          ON a.attrelid = c.conrelid AND c.conkey = ARRAY[a.attnum]
        WHERE c.contype = 'f'
          AND c.conrelid = 'signature'::regclass
          AND c.confrelid = 'members'::regclass
          AND a.attname = 'creator_id'
    LOOP
        EXECUTE format('ALTER TABLE signature DROP CONSTRAINT %I', constraint_name);
    END LOOP;
END;
$$;

COMMIT;
