CREATE INDEX idx_terms_user_id_id_desc
    ON terms (user_id, id DESC);

CREATE INDEX idx_verification_tokens_user_created
    ON verification_tokens (user_id, created_at DESC);

DROP INDEX idx_verification_tokens_created_at;
DROP INDEX idx_verification_tokens_user_id;
