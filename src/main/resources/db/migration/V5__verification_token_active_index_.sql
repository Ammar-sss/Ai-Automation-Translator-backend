CREATE UNIQUE INDEX uq_verification_tokens_active_user
    ON verification_tokens (user_id)
    WHERE used_at IS NULL;