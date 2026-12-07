ALTER TABLE payments
    ADD COLUMN checkout_subscription_status VARCHAR(20),
    ADD COLUMN checkout_plan_code VARCHAR(30),
    ADD COLUMN checkout_trial_started_at TIMESTAMPTZ,
    ADD COLUMN checkout_trial_ends_at TIMESTAMPTZ,
    ADD COLUMN checkout_cancelled_at TIMESTAMPTZ,
    ADD COLUMN checkout_started_at TIMESTAMPTZ;

ALTER TABLE payments
    ADD CONSTRAINT payments_checkout_status_check
    CHECK (
        checkout_subscription_status IS NULL
        OR checkout_subscription_status IN (
            'ACTIVE',
            'TRIALING',
            'PAST_DUE',
            'SUSPENDED',
            'CANCELLED',
            'EXPIRED'
        )
    );
