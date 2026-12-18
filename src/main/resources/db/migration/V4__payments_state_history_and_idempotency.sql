CREATE TABLE payments (
    id                 UUID           PRIMARY KEY,
    payment_ref        VARCHAR(64)    NOT NULL UNIQUE,
    idempotency_key    VARCHAR(128)   NOT NULL UNIQUE,
    customer_id        BIGINT,
    agent_id           BIGINT,
    biller_id          BIGINT,
    wallet_id          UUID           NOT NULL,
    biller_code        VARCHAR(64)    NOT NULL,
    customer_ref       VARCHAR(128),
    bill_amount        NUMERIC(19, 4) NOT NULL,
    fee_amount         NUMERIC(19, 4) NOT NULL,
    total_amount       NUMERIC(19, 4) NOT NULL,
    currency           VARCHAR(3)     NOT NULL,
    status             VARCHAR(32)    NOT NULL,
    retry_count        INT            NOT NULL DEFAULT 0,
    failure_reason     VARCHAR(500),
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_payments_bill_amount_non_negative  CHECK (bill_amount >= 0.0000),
    CONSTRAINT chk_payments_fee_amount_non_negative   CHECK (fee_amount >= 0.0000),
    CONSTRAINT chk_payments_total_amount_non_negative CHECK (total_amount >= 0.0000)
);

CREATE INDEX idx_payments_customer_id ON payments (customer_id);
CREATE INDEX idx_payments_agent_id    ON payments (agent_id);
CREATE INDEX idx_payments_biller_id   ON payments (biller_id);
CREATE INDEX idx_payments_wallet_id   ON payments (wallet_id);
CREATE INDEX idx_payments_status      ON payments (status);

CREATE TABLE payment_state_history (
    id              UUID         PRIMARY KEY,
    payment_id      UUID         NOT NULL REFERENCES payments (id),
    payment_ref     VARCHAR(64)  NOT NULL,
    from_state      VARCHAR(32),
    to_state        VARCHAR(32)  NOT NULL,
    reason          VARCHAR(500) NOT NULL,
    transitioned_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_psh_payment_id  ON payment_state_history (payment_id, transitioned_at);
CREATE INDEX idx_psh_payment_ref ON payment_state_history (payment_ref);

CREATE TABLE idempotency_records (
    id               UUID         PRIMARY KEY,
    idempotency_key  VARCHAR(128) NOT NULL UNIQUE,
    request_hash     VARCHAR(64)  NOT NULL,
    payment_ref      VARCHAR(64)  NOT NULL,
    response_status  VARCHAR(32)  NOT NULL,
    response_payload TEXT         NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_idempotency_records_payment_ref ON idempotency_records (payment_ref);