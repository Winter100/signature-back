BEGIN;

ALTER TABLE creator_apply
    ADD COLUMN IF NOT EXISTS introduction varchar(500),
    ADD COLUMN IF NOT EXISTS canceled_at timestamp with time zone,
    DROP CONSTRAINT IF EXISTS creator_apply_status_check;

ALTER TABLE creator_apply
    ADD CONSTRAINT creator_apply_status_check
        CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'CANCELED'));

COMMIT;
