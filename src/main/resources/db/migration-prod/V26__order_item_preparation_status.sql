ALTER TABLE order_items
    ADD COLUMN preparation_status VARCHAR(20) NOT NULL DEFAULT 'PENDING';

UPDATE order_items item
SET preparation_status = CASE
    WHEN orders.status = 'PREPARING' THEN 'PREPARING'
    WHEN orders.status IN ('READY', 'COMPLETED') THEN 'READY'
    ELSE 'PENDING'
END
FROM orders
WHERE orders.id = item.order_id;

ALTER TABLE order_items
    ADD CONSTRAINT order_items_preparation_status_check
    CHECK (preparation_status IN ('PENDING', 'PREPARING', 'READY'));
