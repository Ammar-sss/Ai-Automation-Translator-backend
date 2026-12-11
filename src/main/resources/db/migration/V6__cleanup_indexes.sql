CREATE INDEX idx_verification_tokens_created_at ON verification_tokens (created_at);
CREATE INDEX idx_refresh_tokens_expiry ON refresh_tokens (expiry_date);