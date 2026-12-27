CREATE TABLE user_avatars (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    avatar_data BYTEA NOT NULL,
    avatar_mime_type VARCHAR(100) NOT NULL,
    avatar_filename VARCHAR(255) NOT NULL,
    avatar_size BIGINT NOT NULL
);

INSERT INTO user_avatars (user_id, avatar_data, avatar_mime_type, avatar_filename, avatar_size)
SELECT id, avatar_data, avatar_mime_type, COALESCE(avatar_filename, 'avatar'), COALESCE(avatar_size, OCTET_LENGTH(avatar_data))
FROM users
WHERE avatar_data IS NOT NULL
  AND avatar_mime_type IS NOT NULL;

ALTER TABLE users
    DROP COLUMN avatar_data,
    DROP COLUMN avatar_mime_type,
    DROP COLUMN avatar_filename,
    DROP COLUMN avatar_size;
