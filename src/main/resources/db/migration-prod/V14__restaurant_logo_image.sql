ALTER TABLE restaurants
    ADD COLUMN logo_image BYTEA,
    ADD COLUMN logo_mime_type VARCHAR(100),
    ADD COLUMN logo_filename VARCHAR(255),
    ADD COLUMN logo_size BIGINT;