BEGIN;

ALTER TABLE platform ADD COLUMN IF NOT EXISTS image_key uuid;
CREATE UNIQUE INDEX IF NOT EXISTS uk_platform_image_key ON platform (image_key);

ALTER TABLE storage_image_upload
    DROP CONSTRAINT IF EXISTS storage_image_upload_purpose_check,
    ADD CONSTRAINT storage_image_upload_purpose_check CHECK (purpose IN ('SIGNATURE', 'PROFILE', 'PLATFORM_MARK'));

COMMIT;
