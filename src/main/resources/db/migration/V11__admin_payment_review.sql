ALTER TABLE payments
    DROP CONSTRAINT payments_status_check;

ALTER TABLE payments
    ADD CONSTRAINT payments_status_check
    CHECK (status IN (
        'PENDING',
        'VALID',
        'FAILED',
        'CANCELLED',
        'REVIEW_REQUIRED',
        'REVIEW_REJECTED'
    ));

ALTER TABLE payments
    DROP CONSTRAINT payments_valid_requires_verification;

ALTER TABLE payments
    ADD CONSTRAINT payments_valid_requires_verification
    CHECK (
        status NOT IN ('VALID', 'REVIEW_REQUIRED', 'REVIEW_REJECTED')
        OR verified_at IS NOT NULL
    );

ALTER TABLE payments
    ADD COLUMN reviewed_by_user_id UUID
        REFERENCES users(id) ON DELETE RESTRICT,
    ADD COLUMN reviewed_at TIMESTAMPTZ,
    ADD COLUMN review_reason VARCHAR(1000);

ALTER TABLE payments
    ADD CONSTRAINT payments_review_audit_check
    CHECK (
        (
            reviewed_by_user_id IS NULL
            AND reviewed_at IS NULL
            AND review_reason IS NULL
        )
        OR
        (
            reviewed_by_user_id IS NOT NULL
            AND reviewed_at IS NOT NULL
            AND review_reason IS NOT NULL
            AND length(trim(review_reason)) > 0
            AND status IN ('VALID', 'REVIEW_REJECTED')
        )
    );
