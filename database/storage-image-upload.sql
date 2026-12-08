CREATE TABLE storage_image_upload (
    id uuid PRIMARY KEY,
    object_key varchar(255) NOT NULL UNIQUE,
    owner_id bigint NOT NULL,
    purpose varchar(16) NOT NULL CHECK (purpose IN ('SIGNATURE', 'PROFILE', 'PHOTO_CARD')),
    content_type varchar(32) NOT NULL CHECK (content_type IN ('image/png', 'image/jpeg')),
    content_length bigint NOT NULL CHECK (content_length BETWEEN 1 AND 5242880),
    status varchar(16) NOT NULL CHECK (status IN ('PENDING', 'VERIFIED')),
    issued_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    verified_at timestamptz
);

CREATE INDEX storage_image_upload_issued_at_idx ON storage_image_upload (issued_at);
