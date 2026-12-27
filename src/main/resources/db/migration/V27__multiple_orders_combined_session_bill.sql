ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_dining_session_id_key;
ALTER TABLE bills DROP CONSTRAINT IF EXISTS bills_order_id_key;

ALTER TABLE bills ADD COLUMN dining_session_id UUID;
UPDATE bills b
SET dining_session_id = o.dining_session_id
FROM orders o
WHERE b.order_id = o.id;

ALTER TABLE bills ALTER COLUMN dining_session_id SET NOT NULL;
ALTER TABLE bills
    ADD CONSTRAINT bills_dining_session_id_fkey
    FOREIGN KEY (dining_session_id) REFERENCES dining_sessions(id) ON DELETE RESTRICT;
CREATE UNIQUE INDEX uq_bills_dining_session ON bills(dining_session_id);
CREATE INDEX idx_orders_dining_session_created ON orders(dining_session_id, created_at);
