ALTER TABLE menu_items
    ADD COLUMN image_data BYTEA,
    ADD COLUMN image_mime_type VARCHAR(100),
    ADD COLUMN image_filename VARCHAR(255),
    ADD COLUMN image_size BIGINT;

-- image_url is retained for safe rolling deployment compatibility, but new writes reject external URLs.
