CREATE TABLE settlement_batches (
    id BIGSERIAL PRIMARY KEY,
    batch_code VARCHAR(64) NOT NULL UNIQUE,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN',
    total_debit NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    total_credit NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    opened_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    closed_at TIMESTAMPTZ,
    CONSTRAINT chk_settlement_batches_status CHECK (status IN ('OPEN', 'SETTLED', 'FAILED'))
);

CREATE TABLE transactions (
    id BIGSERIAL PRIMARY KEY,
    transaction_ref VARCHAR(64) NOT NULL UNIQUE,
    idempotency_key_id BIGINT REFERENCES idempotency_keys(id),
    settlement_batch_id BIGINT REFERENCES settlement_batches(id),
    tx_type VARCHAR(32) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    currency VARCHAR(3) NOT NULL,
    amount NUMERIC(19, 4) NOT NULL,
    fee_amount NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    description VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    CONSTRAINT chk_transactions_type CHECK (tx_type IN ('TOP_UP', 'TRANSFER', 'BILL_PAYMENT', 'FEE', 'REFUND', 'SETTLEMENT')),
    CONSTRAINT chk_transactions_status CHECK (status IN ('PENDING', 'POSTED', 'FAILED', 'REVERSED')),
    CONSTRAINT chk_transactions_amount_positive CHECK (amount > 0.0000),
    CONSTRAINT chk_transactions_fee_non_negative CHECK (fee_amount >= 0.0000)
);

CREATE TABLE ledger_entries (
    id BIGSERIAL PRIMARY KEY,
    transaction_id BIGINT NOT NULL REFERENCES transactions(id),
    wallet_id BIGINT NOT NULL REFERENCES wallets(id),
    entry_type VARCHAR(16) NOT NULL,
    amount NUMERIC(19, 4) NOT NULL,
    balance_after NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_ledger_entries_type CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    CONSTRAINT chk_ledger_entries_amount_positive CHECK (amount > 0.0000),
    CONSTRAINT chk_ledger_entries_balance_non_negative CHECK (balance_after >= 0.0000)
);

CREATE TABLE bill_payments (
    id BIGSERIAL PRIMARY KEY,
    transaction_id BIGINT NOT NULL UNIQUE REFERENCES transactions(id),
    biller_code VARCHAR(64) NOT NULL,
    subscriber_ref VARCHAR(128) NOT NULL,
    bill_amount NUMERIC(19, 4) NOT NULL,
    provider_status VARCHAR(32) NOT NULL DEFAULT 'INITIATED',
    provider_ref VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_bill_payments_amount_positive CHECK (bill_amount > 0.0000),
    CONSTRAINT chk_bill_payments_status CHECK (provider_status IN ('INITIATED', 'CONFIRMED', 'FAILED', 'REFUNDED'))
);

CREATE OR REPLACE FUNCTION prevent_immutable_row_modification()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Table % is immutable and does not allow % or DELETE operations', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_entries_immutable
BEFORE UPDATE OR DELETE ON ledger_entries
FOR EACH ROW
EXECUTE FUNCTION prevent_immutable_row_modification();

CREATE INDEX idx_transactions_idempotency_key_id ON transactions(idempotency_key_id);
CREATE INDEX idx_transactions_settlement_batch_id ON transactions(settlement_batch_id);
CREATE INDEX idx_ledger_entries_transaction_id ON ledger_entries(transaction_id);
CREATE INDEX idx_ledger_entries_wallet_id_created_at ON ledger_entries(wallet_id, created_at);