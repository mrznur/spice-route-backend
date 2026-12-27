ALTER TABLE users
    ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE;

-- Existing operational staff accounts also need to establish a private password.
UPDATE users
SET must_change_password = TRUE
WHERE role IN ('MANAGER', 'WAITER', 'KITCHEN_STAFF');
