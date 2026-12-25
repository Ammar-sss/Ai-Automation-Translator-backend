DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM terms
         GROUP BY user_id, lower(btrim(term_word)), source_language, target_language
        HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'Cannot add normalized vocabulary uniqueness while duplicate normalized terms exist';
    END IF;
END $$;

ALTER TABLE terms DROP CONSTRAINT uc_user_term;
CREATE UNIQUE INDEX ux_terms_user_normalized_key
    ON terms (user_id, lower(btrim(term_word)), source_language, target_language);

ALTER TABLE example_definitions RENAME TO example_translations;
ALTER TABLE example_translations RENAME CONSTRAINT pk_example_definitions TO pk_example_translations;
ALTER TABLE example_translations RENAME CONSTRAINT fk_example_definitions_on_term TO fk_example_translations_on_term;
ALTER TABLE example_translations RENAME COLUMN example_definition TO example_translation;
ALTER INDEX idx_example_definitions_term_id RENAME TO idx_example_translations_term_id;