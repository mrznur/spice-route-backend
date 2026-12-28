CREATE INDEX IF NOT EXISTS idx_orders_restaurant_created
    ON orders (restaurant_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_orders_restaurant_branch_created
    ON orders (restaurant_id, branch_id, created_at DESC);
