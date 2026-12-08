BEGIN;

ALTER TABLE personal_signature
    ADD COLUMN IF NOT EXISTS title varchar(50),
    ADD COLUMN IF NOT EXISTS description varchar(255);

COMMIT;
