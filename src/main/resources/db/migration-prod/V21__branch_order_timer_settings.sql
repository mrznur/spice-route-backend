ALTER TABLE branches
    ADD COLUMN order_timer_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN order_timer_customer_visible BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN default_preparation_minutes INTEGER NOT NULL DEFAULT 20
        CHECK (default_preparation_minutes BETWEEN 1 AND 240);

ALTER TABLE orders
    ADD COLUMN preparation_timer_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN customer_timer_visible BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN preparation_minutes INTEGER NOT NULL DEFAULT 20
        CHECK (preparation_minutes BETWEEN 1 AND 240),
    ADD COLUMN preparation_started_at TIMESTAMPTZ;
