BEGIN;

DO $$
DECLARE
    nickname_column smallint;
    constraint_name text;
    index_name regclass;
BEGIN
    SELECT attnum INTO STRICT nickname_column
    FROM pg_attribute
    WHERE attrelid = 'members'::regclass AND attname = 'nickname' AND NOT attisdropped;

    FOR constraint_name IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'members'::regclass
          AND contype = 'u'
          AND conkey = ARRAY[nickname_column]
    LOOP
        EXECUTE format('ALTER TABLE members DROP CONSTRAINT %I', constraint_name);
    END LOOP;

    FOR index_name IN
        SELECT indexrelid::regclass
        FROM pg_index
        WHERE indrelid = 'members'::regclass
          AND indisunique AND NOT indisprimary
          AND indnkeyatts = 1 AND indkey[0] = nickname_column
          AND indexprs IS NULL AND indpred IS NULL
          AND NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conindid = indexrelid)
    LOOP
        EXECUTE format('DROP INDEX %s', index_name);
    END LOOP;
END;
$$;

COMMIT;
