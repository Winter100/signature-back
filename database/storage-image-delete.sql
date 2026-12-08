CREATE TABLE storage_image_delete (
    object_key varchar(255) PRIMARY KEY,
    removed_at timestamptz NOT NULL,
    next_attempt_at timestamptz NOT NULL,
    failure_count bigint NOT NULL DEFAULT 0 CHECK (failure_count >= 0),
    deleted_at timestamptz
);

CREATE INDEX storage_image_delete_due_idx
    ON storage_image_delete (next_attempt_at, object_key)
    WHERE deleted_at IS NULL;
