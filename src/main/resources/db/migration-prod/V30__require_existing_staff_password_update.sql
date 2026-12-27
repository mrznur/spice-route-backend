-- Require existing operational staff to replace their previous credentials.
UPDATE users
SET must_change_password = TRUE
WHERE role IN ('MANAGER', 'WAITER', 'KITCHEN_STAFF');
