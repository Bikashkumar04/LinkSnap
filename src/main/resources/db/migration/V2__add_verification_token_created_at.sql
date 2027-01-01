ALTER TABLE verification_token
    ADD COLUMN IF NOT EXISTS created_at timestamp(6) without time zone;

-- Existing verification tokens were issued with a 24-hour lifetime.
UPDATE verification_token
SET created_at = COALESCE(expiry_date - INTERVAL '24 hours', LOCALTIMESTAMP)
WHERE created_at IS NULL;

ALTER TABLE verification_token
    ALTER COLUMN created_at SET NOT NULL;
