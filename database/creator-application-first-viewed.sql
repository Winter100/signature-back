ALTER TABLE creator_apply ADD COLUMN IF NOT EXISTS first_viewed_at timestamp with time zone;

CREATE INDEX IF NOT EXISTS idx_creator_apply_pending_unread
    ON creator_apply (id)
    WHERE status = 'PENDING' AND first_viewed_at IS NULL;
