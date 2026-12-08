BEGIN;

-- Optional: preload this temporary table from the R2 inventory in the same session.
CREATE TEMP TABLE IF NOT EXISTS retired_photo_card_objects (
    object_key text PRIMARY KEY
) ON COMMIT DROP;

WITH object_keys AS (
    SELECT 'members/photo-card/' || photo_card_image_key::text AS object_key
    FROM members
    WHERE photo_card_image_key IS NOT NULL
    UNION
    SELECT 'members/photo-card/' || id::text
    FROM storage_image_upload
    WHERE purpose = 'PHOTO_CARD'
    UNION
    SELECT object_key
    FROM retired_photo_card_objects
    WHERE object_key LIKE 'members/photo-card/_%'
), schedule AS (
    SELECT CURRENT_TIMESTAMP AS removed_at,
           (CURRENT_TIMESTAMP + INTERVAL '24 hours') AT TIME ZONE 'Asia/Seoul' AS earliest_local
)
INSERT INTO storage_image_delete (object_key, removed_at, next_attempt_at)
SELECT object_key, removed_at,
       (date_trunc('day', earliest_local) +
           CASE WHEN earliest_local = date_trunc('day', earliest_local)
                THEN INTERVAL '0 days' ELSE INTERVAL '1 day' END) AT TIME ZONE 'Asia/Seoul'
FROM object_keys CROSS JOIN schedule
ON CONFLICT (object_key) DO NOTHING;

DROP TABLE retired_photo_card_objects;

DELETE FROM storage_image_upload WHERE purpose = 'PHOTO_CARD';
ALTER TABLE storage_image_upload
    DROP CONSTRAINT IF EXISTS storage_image_upload_purpose_check,
    ADD CONSTRAINT storage_image_upload_purpose_check CHECK (purpose IN ('SIGNATURE', 'PROFILE'));

ALTER TABLE members
    DROP COLUMN photo_card_image_key,
    DROP COLUMN IF EXISTS photo_card_key;
DROP TABLE IF EXISTS creator_photo_cards;

COMMIT;
