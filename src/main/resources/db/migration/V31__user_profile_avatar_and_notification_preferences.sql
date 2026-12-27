ALTER TABLE users
    ADD COLUMN phone VARCHAR(30),
    ADD COLUMN avatar_data BYTEA,
    ADD COLUMN avatar_mime_type VARCHAR(100),
    ADD COLUMN avatar_filename VARCHAR(255),
    ADD COLUMN avatar_size BIGINT,
    ADD COLUMN email_notifications BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN push_notifications BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN weekly_reports BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN marketing_emails BOOLEAN NOT NULL DEFAULT FALSE;
