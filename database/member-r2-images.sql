BEGIN;

ALTER TABLE members
    ADD COLUMN profile_image_key uuid,
    ADD COLUMN photo_card_image_key uuid;

CREATE UNIQUE INDEX members_profile_image_key_idx ON members (profile_image_key);
CREATE UNIQUE INDEX members_photo_card_image_key_idx ON members (photo_card_image_key);

ALTER TABLE storage_image_upload
    DROP CONSTRAINT storage_image_upload_status_check,
    ADD CONSTRAINT storage_image_upload_status_check CHECK (status IN ('PENDING', 'VERIFIED', 'ATTACHED'));

COMMIT;
