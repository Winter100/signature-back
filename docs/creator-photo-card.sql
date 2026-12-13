BEGIN;

CREATE TABLE IF NOT EXISTS creator_photo_cards (
    id uuid PRIMARY KEY,
    content_type varchar(255) NOT NULL,
    image bytea NOT NULL
);

ALTER TABLE members ADD COLUMN IF NOT EXISTS photo_card_key uuid REFERENCES creator_photo_cards (id);

CREATE TABLE IF NOT EXISTS member_creator_content_types (
    member_id bigint NOT NULL REFERENCES members (id) ON DELETE CASCADE,
    content_type varchar(255) NOT NULL,
    PRIMARY KEY (member_id, content_type)
);

CREATE TABLE IF NOT EXISTS member_creator_platforms (
    member_id bigint NOT NULL REFERENCES members (id) ON DELETE CASCADE,
    platform varchar(255) NOT NULL,
    PRIMARY KEY (member_id, platform)
);

COMMIT;
