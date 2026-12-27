-- Add operational staff roles while retaining the existing restaurant tenancy rule.
ALTER TABLE users
    DROP CONSTRAINT IF EXISTS users_role_check;

ALTER TABLE users
    ADD CONSTRAINT users_role_allowed
    CHECK (role IN ('SUPER_ADMIN', 'OWNER', 'MANAGER', 'WAITER', 'KITCHEN_STAFF'));
