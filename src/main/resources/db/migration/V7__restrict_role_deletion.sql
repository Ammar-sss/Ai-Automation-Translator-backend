ALTER TABLE user_roles
    DROP CONSTRAINT fk_userol_on_role;

ALTER TABLE user_roles
    ADD CONSTRAINT fk_userol_on_role
        FOREIGN KEY (role_id) REFERENCES roles (id) ON DELETE RESTRICT;
