-- V16: Add password reset tokens for user accounts
-- Idempotent: safe to re-run. No DELETEs.

-- 1. Add password reset columns to users table
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS reset_token_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS reset_token_expires_at TIMESTAMPTZ;

-- 2. Add unique constraint on reset_token_hash (nullable, for single-use tokens)
-- Note: PostgreSQL allows multiple NULLs in unique columns by default, which is what we want.
-- IF NOT EXISTS not supported for ADD CONSTRAINT in PostgreSQL; use DO block
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_users_reset_token_hash'
          AND conrelid = 'users'::regclass
    ) THEN
        ALTER TABLE users
            ADD CONSTRAINT uq_users_reset_token_hash UNIQUE (reset_token_hash);
    END IF;
END $$;

-- 3. Add index for token lookups
CREATE INDEX IF NOT EXISTS idx_users_reset_token_hash ON users (reset_token_hash)
    WHERE reset_token_hash IS NOT NULL;

-- 4. Add index for expired token cleanup
CREATE INDEX IF NOT EXISTS idx_users_reset_token_expires_at ON users (reset_token_expires_at)
    WHERE reset_token_expires_at IS NOT NULL;
