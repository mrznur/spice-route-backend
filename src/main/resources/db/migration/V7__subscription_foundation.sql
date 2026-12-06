-- Subscription foundation: plans, restaurant subscriptions and legacy access.

CREATE TABLE subscription_plans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(30) NOT NULL UNIQUE,
    name VARCHAR(80) NOT NULL,
    description TEXT,

    monthly_price_bdt BIGINT NOT NULL DEFAULT 0
        CHECK (monthly_price_bdt >= 0),

    max_branches INTEGER,
    max_tables INTEGER,
    max_managers INTEGER,

    qr_codes BOOLEAN NOT NULL DEFAULT FALSE,
    basic_analytics BOOLEAN NOT NULL DEFAULT FALSE,
    full_analytics BOOLEAN NOT NULL DEFAULT FALSE,
    manager_accounts BOOLEAN NOT NULL DEFAULT FALSE,
    ai_summaries BOOLEAN NOT NULL DEFAULT FALSE,
    pdf_exports BOOLEAN NOT NULL DEFAULT FALSE,
    email_support BOOLEAN NOT NULL DEFAULT FALSE,
    priority_support BOOLEAN NOT NULL DEFAULT FALSE,
    custom_integrations BOOLEAN NOT NULL DEFAULT FALSE,
    sso_saml BOOLEAN NOT NULL DEFAULT FALSE,
    dedicated_onboarding BOOLEAN NOT NULL DEFAULT FALSE,
    sla BOOLEAN NOT NULL DEFAULT FALSE,
    dedicated_support BOOLEAN NOT NULL DEFAULT FALSE,

    trial_days INTEGER NOT NULL DEFAULT 0
        CHECK (trial_days >= 0),

    is_public BOOLEAN NOT NULL DEFAULT TRUE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT subscription_plans_positive_limits CHECK (
        (max_branches IS NULL OR max_branches > 0)
        AND (max_tables IS NULL OR max_tables > 0)
        AND (max_managers IS NULL OR max_managers >= 0)
    )
);

CREATE TABLE subscriptions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    restaurant_id UUID NOT NULL UNIQUE
        REFERENCES restaurants(id) ON DELETE CASCADE,

    plan_id UUID NOT NULL
        REFERENCES subscription_plans(id) ON DELETE RESTRICT,

    status VARCHAR(20) NOT NULL
        CHECK (status IN (
            'TRIALING',
            'ACTIVE',
            'PAST_DUE',
            'SUSPENDED',
            'CANCELLED',
            'EXPIRED'
        )),

    is_grandfathered BOOLEAN NOT NULL DEFAULT FALSE,

    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    trial_started_at TIMESTAMPTZ,
    trial_ends_at TIMESTAMPTZ,

    current_period_start TIMESTAMPTZ,
    current_period_end TIMESTAMPTZ,

    cancel_at_period_end BOOLEAN NOT NULL DEFAULT FALSE,
    cancelled_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT subscriptions_trial_dates CHECK (
        (status <> 'TRIALING')
        OR (
            trial_started_at IS NOT NULL
            AND trial_ends_at IS NOT NULL
            AND trial_ends_at > trial_started_at
        )
    )
);

CREATE INDEX idx_subscriptions_plan_id
    ON subscriptions(plan_id);

CREATE INDEX idx_subscriptions_status
    ON subscriptions(status);

CREATE INDEX idx_subscriptions_trial_ends_at
    ON subscriptions(trial_ends_at)
    WHERE status = 'TRIALING';

-- Public plans.

INSERT INTO subscription_plans (
    code, name, description, monthly_price_bdt,
    max_branches, max_tables, max_managers,
    qr_codes, basic_analytics, full_analytics,
    manager_accounts, ai_summaries, pdf_exports,
    email_support, priority_support,
    custom_integrations, sso_saml,
    dedicated_onboarding, sla, dedicated_support,
    trial_days, is_public
)
VALUES
(
    'STARTER', 'Starter',
    'Free plan for a single restaurant.',
    0, 1, 10, 0,
    TRUE, TRUE, FALSE,
    FALSE, FALSE, FALSE,
    TRUE, FALSE,
    FALSE, FALSE, FALSE, FALSE, FALSE,
    0, TRUE
),
(
    'GROWTH', 'Growth',
    'For expanding restaurant groups.',
    999, 5, NULL, NULL,
    TRUE, TRUE, TRUE,
    TRUE, TRUE, TRUE,
    FALSE, TRUE,
    FALSE, FALSE, FALSE, FALSE, FALSE,
    14, TRUE
),
(
    'ENTERPRISE', 'Enterprise',
    'For large chains and franchises.',
    2999, NULL, NULL, NULL,
    TRUE, TRUE, TRUE,
    TRUE, TRUE, TRUE,
    FALSE, TRUE,
    TRUE, TRUE, TRUE, TRUE, TRUE,
    0, TRUE
),
(
    'LEGACY', 'Legacy',
    'Internal grandfathered plan preserving existing restaurant access.',
    0, NULL, NULL, NULL,
    TRUE, TRUE, TRUE,
    TRUE, TRUE, TRUE,
    TRUE, TRUE,
    TRUE, TRUE, TRUE, TRUE, TRUE,
    0, FALSE
);

-- Preserve every existing restaurant without restricting its current usage.

INSERT INTO subscriptions (
    restaurant_id,
    plan_id,
    status,
    is_grandfathered,
    started_at
)
SELECT
    r.id,
    p.id,
    'ACTIVE',
    TRUE,
    COALESCE(r.created_at, now())
FROM restaurants r
CROSS JOIN subscription_plans p
WHERE p.code = 'LEGACY';
