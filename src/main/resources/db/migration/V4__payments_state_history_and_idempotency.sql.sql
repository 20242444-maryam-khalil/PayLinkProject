CREATE TABLE payments (
    id              UUID            PRIMARY KEY,
    payment_ref     VARCHAR(64)     NOT NULL UNIQUE,
    idempotency_key VARCHAR(128)    NOT NULL UNIQUE,
    wallet_id       UUID            NOT NULL,
    biller_code     VARCHAR(64)     NOT NULL,
    customer_ref    VARCHAR(128)    NOT NULL,
    bill_amount     NUMERIC(19, 2)  NOT NULL,
    fee_amount      NUMERIC(19, 2)  NOT NULL,
    total_amount    NUMERIC(19, 2)  NOT NULL,
    currency        VARCHAR(3)      NOT NULL DEFAULT 'EGP',
    status          VARCHAR(32)     NOT NULL,
    retry_count     INT             NOT NULL DEFAULT 0,
    next_retry_at   TIMESTAMPTZ,
    failure_reason  VARCHAR(500),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE TABLE payment_state_history (
    id              UUID            PRIMARY KEY,
    payment_id      UUID            NOT NULL REFERENCES payments(id),
    payment_ref     VARCHAR(64)     NOT NULL,
    from_state      VARCHAR(32)     NOT NULL,
    to_state        VARCHAR(32)     NOT NULL,
    reason          VARCHAR(500)    NOT NULL,
    transitioned_at TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_psh_payment_id ON payment_state_history (payment_id, transitioned_at);

CREATE TABLE idempotency_records (
    id               UUID           PRIMARY KEY,
    idempotency_key  VARCHAR(128)   NOT NULL UNIQUE,
    request_hash     VARCHAR(64)    NOT NULL,
    payment_ref      VARCHAR(64)    NOT NULL,
    response_status  VARCHAR(32)    NOT NULL,
    response_payload TEXT           NOT NULL,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);