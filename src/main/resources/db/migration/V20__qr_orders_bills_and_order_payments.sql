CREATE TABLE orders (
    id UUID PRIMARY KEY,
    restaurant_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    table_id UUID NOT NULL,
    dining_session_id UUID NOT NULL UNIQUE REFERENCES dining_sessions(id) ON DELETE RESTRICT,
    order_number VARCHAR(32) NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL CHECK (status IN ('RECEIVED','PREPARING','READY','COMPLETED','CANCELLED')),
    customer_note VARCHAR(500),
    subtotal_bdt NUMERIC(12,2) NOT NULL CHECK (subtotal_bdt >= 0),
    total_bdt NUMERIC(12,2) NOT NULL CHECK (total_bdt >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_orders_restaurant_branch_table FOREIGN KEY (restaurant_id, branch_id, table_id)
      REFERENCES tables (restaurant_id, branch_id, id) ON DELETE RESTRICT
);
CREATE INDEX idx_orders_branch_status_created ON orders(branch_id, status, created_at DESC);

CREATE TABLE order_items (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    menu_item_id UUID,
    item_name VARCHAR(120) NOT NULL,
    unit_price_bdt NUMERIC(12,2) NOT NULL CHECK (unit_price_bdt >= 0),
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 50),
    line_total_bdt NUMERIC(12,2) NOT NULL CHECK (line_total_bdt >= 0),
    special_instructions VARCHAR(300)
);
CREATE INDEX idx_order_items_order ON order_items(order_id);

CREATE TABLE bills (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL UNIQUE REFERENCES orders(id) ON DELETE RESTRICT,
    bill_number VARCHAR(32) NOT NULL UNIQUE,
    currency VARCHAR(3) NOT NULL DEFAULT 'BDT',
    subtotal_bdt NUMERIC(12,2) NOT NULL CHECK (subtotal_bdt >= 0),
    total_bdt NUMERIC(12,2) NOT NULL CHECK (total_bdt >= 0),
    status VARCHAR(16) NOT NULL DEFAULT 'UNPAID' CHECK (status IN ('UNPAID','PAID','VOID')),
    generated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    paid_at TIMESTAMPTZ
);

CREATE TABLE order_payments (
    id UUID PRIMARY KEY,
    bill_id UUID NOT NULL REFERENCES bills(id) ON DELETE RESTRICT,
    merchant_transaction_id VARCHAR(64) NOT NULL UNIQUE,
    idempotency_key VARCHAR(100) NOT NULL,
    amount_bdt NUMERIC(12,2) NOT NULL CHECK (amount_bdt > 0),
    currency VARCHAR(3) NOT NULL DEFAULT 'BDT',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
      CHECK (status IN ('PENDING','VALID','FAILED','CANCELLED','REVIEW_REQUIRED')),
    gateway_page_url VARCHAR(1000),
    qr_token VARCHAR(128) NOT NULL,
    customer_name VARCHAR(150) NOT NULL,
    customer_email VARCHAR(254) NOT NULL,
    customer_phone VARCHAR(30) NOT NULL,
    customer_address VARCHAR(255) NOT NULL,
    customer_city VARCHAR(100) NOT NULL,
    customer_postal_code VARCHAR(20) NOT NULL,
    sslcommerz_validation_id VARCHAR(100) UNIQUE,
    sslcommerz_transaction_id VARCHAR(100),
    sslcommerz_gateway_status VARCHAR(40),
    sslcommerz_risk_level VARCHAR(10),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    verified_at TIMESTAMPTZ,
    CONSTRAINT uq_order_payment_idempotency UNIQUE (bill_id, idempotency_key)
);
CREATE UNIQUE INDEX uq_order_payment_one_pending_per_bill ON order_payments(bill_id) WHERE status = 'PENDING';
CREATE INDEX idx_order_payments_bill_created ON order_payments(bill_id, created_at DESC);
