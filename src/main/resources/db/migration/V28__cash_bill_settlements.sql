CREATE TABLE cash_bill_settlements (
    id UUID PRIMARY KEY,
    bill_id UUID NOT NULL UNIQUE REFERENCES bills(id) ON DELETE RESTRICT,
    amount_bdt NUMERIC(12,2) NOT NULL CHECK (amount_bdt > 0),
    currency VARCHAR(3) NOT NULL DEFAULT 'BDT' CHECK (currency = 'BDT'),
    recorded_by_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_cash_bill_settlements_recorded_at
    ON cash_bill_settlements(recorded_at DESC);
