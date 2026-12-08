BEGIN;

ALTER TABLE signature ADD COLUMN IF NOT EXISTS sign_image_key uuid;
CREATE UNIQUE INDEX IF NOT EXISTS uk_signature_sign_image_key ON signature (sign_image_key);

COMMIT;
