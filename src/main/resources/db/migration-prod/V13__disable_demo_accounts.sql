-- V13: Disable Spice Route demo accounts and revoke their refresh tokens
-- Idempotent: safe to re-run. No DELETEs (preserves FK constraints from V12).
-- Run in both migration/ and migration-prod/.

-- 1. Suspend the demo restaurant (guards: only if ACTIVE)
UPDATE restaurants
SET status = 'SUSPENDED'
WHERE slug = 'spice-route-demo'
  AND status = 'ACTIVE';

-- 2. Deactivate the three demo users (guards: only if currently active, scoped to demo restaurant)
UPDATE users
SET is_active = FALSE
WHERE email IN (
    'demo@spiceroute.local',
    'rahim@spiceroute.local',
    'nadia@spiceroute.local'
)
  AND is_active = TRUE
  AND restaurant_id = (
    SELECT id FROM restaurants WHERE slug = 'spice-route-demo'
  );

-- 3. Revoke all unused refresh tokens for those three demo users (idempotent)
UPDATE refresh_tokens rt
SET used = TRUE
FROM users u
JOIN restaurants r ON r.id = u.restaurant_id
WHERE rt.user_id = u.id
  AND r.slug = 'spice-route-demo'
  AND u.email IN (
    'demo@spiceroute.local',
    'rahim@spiceroute.local',
    'nadia@spiceroute.local'
  )
  AND rt.used = FALSE;
