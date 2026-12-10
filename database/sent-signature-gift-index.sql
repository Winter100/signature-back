CREATE INDEX IF NOT EXISTS idx_signature_creator_gifted_at
    ON signature (creator_id, created_at DESC, id DESC);
