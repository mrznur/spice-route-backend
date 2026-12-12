-- V15: Add email verification for OWNER accounts
-- Idempotent: safe to re-run. No DELETEs.
-- Run in both migration/ and migration-prod/.

-- 1. Add email verification columns to users table
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS verification_token_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS verification_token_expires_at TIMESTAMPTZ;

-- 2. Add unique constraint on verification_token_hash (nullable, for single-use tokens)
-- Note: PostgreSQL allows multiple NULLs in unique columns by default, which is what we want.
-- IF NOT EXISTS not supported for ADD CONSTRAINT in PostgreSQL; use DO block
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_users_verification_token_hash'
          AND conrelid = 'users'::regclass
    ) THEN
        ALTER TABLE users
            ADD CONSTRAINT uq_users_verification_token_hash UNIQUE (verification_token_hash);
    END IF;
END $$;

-- 3. Backfill existing OWNER, MANAGER, SUPER_ADMIN accounts as verified
-- This ensures existing production users are not locked out.
UPDATE users
SET email_verified = TRUE
WHERE email_verified = FALSE
  AND role IN ('OWNER', 'MANAGER', 'SUPER_ADMIN');

-- 4. Add index for token lookups
CREATE INDEX IF NOT EXISTS idx_users_verification_token_hash ON users (verification_token_hash)
    WHERE verification_token_hash IS NOT NULL;

-- 5. Add index for expired token cleanup
CREATE INDEX IF NOT EXISTS idx_users_verification_token_expires_at ON users (verification_token_expires_at)
    WHERE verification_token_expires_at IS NOT NULL;
