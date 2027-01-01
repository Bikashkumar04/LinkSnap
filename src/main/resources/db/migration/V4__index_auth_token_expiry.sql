CREATE INDEX refresh_tokens_expiry_date_idx ON refresh_tokens (expiry_date);
CREATE INDEX password_reset_tokens_expires_at_idx ON password_reset_tokens (expires_at);
CREATE INDEX verification_token_expiry_date_idx ON verification_token (expiry_date);
