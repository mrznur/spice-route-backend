CREATE TABLE payments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    restaurant_id UUID NOT NULL
        REFERENCES restaurants(id) ON DELETE RESTRICT,

    subscription_id UUID NOT NULL
        REFERENCES subscriptions(id) ON DELETE RESTRICT,

    plan_id UUID NOT NULL
        REFERENCES subscription_plans(id) ON DELETE RESTRICT,

    initiated_by_user_id UUID NOT NULL
        REFERENCES users(id) ON DELETE RESTRICT,

    merchant_transaction_id VARCHAR(64) NOT NULL UNIQUE,
    idempotency_key VARCHAR(100) NOT NULL,

    amount_bdt BIGINT NOT NULL CHECK (amount_bdt > 0),
    currency VARCHAR(3) NOT NULL DEFAULT 'BDT'
        CHECK (currency = 'BDT'),

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN (
            'PENDING',
            'VALID',
            'FAILED',
            'CANCELLED',
            'REVIEW_REQUIRED'
        )),

    customer_name VARCHAR(150) NOT NULL,
    customer_email VARCHAR(254) NOT NULL,
    customer_phone VARCHAR(30) NOT NULL,
    customer_address VARCHAR(255) NOT NULL,
    customer_city VARCHAR(100) NOT NULL,
    customer_postal_code VARCHAR(20) NOT NULL,
    customer_country VARCHAR(100) NOT NULL DEFAULT 'Bangladesh',

    sslcommerz_validation_id VARCHAR(100),
    sslcommerz_transaction_id VARCHAR(100),
    sslcommerz_bank_transaction_id VARCHAR(100),
    sslcommerz_gateway_status VARCHAR(40),
    sslcommerz_card_type VARCHAR(50),
    sslcommerz_card_brand VARCHAR(50),
    sslcommerz_card_issuer VARCHAR(150),
    sslcommerz_card_issuer_country VARCHAR(100),
    sslcommerz_card_issuer_country_code VARCHAR(5),
    sslcommerz_risk_level VARCHAR(10),
    sslcommerz_risk_title VARCHAR(255),

    billing_period_start TIMESTAMPTZ,
    billing_period_end TIMESTAMPTZ,

    initiated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    verified_at TIMESTAMPTZ,
    activated_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT payments_idempotency_unique
        UNIQUE (restaurant_id, idempotency_key),

    CONSTRAINT payments_validation_id_unique
        UNIQUE (sslcommerz_validation_id),

    CONSTRAINT payments_billing_period_check CHECK (
        (billing_period_start IS NULL AND billing_period_end IS NULL)
        OR (
            billing_period_start IS NOT NULL
            AND billing_period_end IS NOT NULL
            AND billing_period_end > billing_period_start
        )
    ),

    CONSTRAINT payments_valid_requires_verification CHECK (
        status NOT IN ('VALID', 'REVIEW_REQUIRED')
        OR verified_at IS NOT NULL
    ),

    CONSTRAINT payments_activated_requires_valid CHECK (
        activated_at IS NULL OR status = 'VALID'
    )
);

CREATE INDEX idx_payments_restaurant_created
    ON payments(restaurant_id, created_at DESC);

CREATE INDEX idx_payments_subscription_created
    ON payments(subscription_id, created_at DESC);

CREATE INDEX idx_payments_status_created
    ON payments(status, created_at);

CREATE INDEX idx_payments_transaction_id
    ON payments(sslcommerz_transaction_id)
    WHERE sslcommerz_transaction_id IS NOT NULL;
