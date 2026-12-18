CREATE TABLE refund_requests (
    id             UUID           PRIMARY KEY,
    payment_id     UUID           NOT NULL REFERENCES payments (id),
    payment_ref    VARCHAR(64)    NOT NULL,
    customer_id    BIGINT,
    agent_id       BIGINT,
    biller_id      BIGINT,
    wallet_id      UUID           NOT NULL,
    refund_amount  NUMERIC(19, 4) NOT NULL,
    currency       VARCHAR(3)     NOT NULL,
    requested_by   VARCHAR(128)   NOT NULL,
    reason         VARCHAR(500)   NOT NULL,
    status         VARCHAR(32)    NOT NULL,
    reviewed_by    VARCHAR(128),
    review_note    VARCHAR(500),
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    reviewed_at    TIMESTAMPTZ,
    CONSTRAINT chk_refund_requests_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT chk_refund_requests_amount_positive
        CHECK (refund_amount > 0.0000)
);

CREATE INDEX idx_refund_requests_payment_ref
    ON refund_requests (payment_ref);

CREATE INDEX idx_refund_requests_payment_status
    ON refund_requests (payment_ref, status);

CREATE UNIQUE INDEX uq_refund_requests_one_pending_per_payment
    ON refund_requests (payment_ref)
    WHERE status = 'PENDING';