ALTER TABLE order_items
    ADD COLUMN preparation_status VARCHAR(20) NOT NULL DEFAULT 'PENDING';

ALTER TABLE order_items
    ADD CONSTRAINT order_items_preparation_status_check
    CHECK (preparation_status IN ('PENDING', 'PREPARING', 'READY'));
