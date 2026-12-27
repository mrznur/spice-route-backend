CREATE TABLE rate_limit_events (
    id BIGSERIAL PRIMARY KEY,
    key_hash CHAR(64) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_rate_limit_events_key_time ON rate_limit_events (key_hash, occurred_at);
CREATE INDEX idx_rate_limit_events_time ON rate_limit_events (occurred_at);
