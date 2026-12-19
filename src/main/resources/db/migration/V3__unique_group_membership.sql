ALTER TABLE group_members
    ADD CONSTRAINT uk_group_members_group_user UNIQUE (group_id, user_id);
