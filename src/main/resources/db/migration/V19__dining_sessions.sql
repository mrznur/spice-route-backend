-- One active dining session per physical table. Repeated QR scans reuse the open session.
CREATE TABLE dining_sessions (
    id UUID PRIMARY KEY,
    restaurant_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    table_id UUID NOT NULL,
    public_token VARCHAR(64) NOT NULL UNIQUE,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN', 'CLOSED')),
    opened_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_at TIMESTAMPTZ,
    CONSTRAINT fk_dining_sessions_restaurant_branch_table
        FOREIGN KEY (restaurant_id, branch_id, table_id)
        REFERENCES tables (restaurant_id, branch_id, id)
        ON DELETE CASCADE,
    CONSTRAINT ck_dining_sessions_closed_at
        CHECK (
            (status = 'OPEN' AND closed_at IS NULL)
            OR (status = 'CLOSED' AND closed_at IS NOT NULL)
        )
);

-- The partial unique index is the final concurrency guard: simultaneous scans
-- cannot create two open sessions for the same table.
CREATE UNIQUE INDEX uq_dining_sessions_one_open_per_table
    ON dining_sessions (table_id)
    WHERE status = 'OPEN';

CREATE INDEX idx_dining_sessions_restaurant_branch_opened
    ON dining_sessions (restaurant_id, branch_id, opened_at DESC);
