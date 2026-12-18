-- V6: Phase 2 runtime fixes for the payments domain (Member 2).
--
-- 1. Aligns the payments table with PaymentEntity, which maps three columns
--    that V4 never created:
--      - version       (@Version column used for optimistic locking)
--      - next_retry_at (drives the 1m/5m/15m Unknown re-query schedule)
--      - wallet_code / agent_wallet_code / account_id (see below)
--
-- 2. wallet_code / agent_wallet_code: the wallet services identify wallets by
--    wallet code, not by the opaque wallet UUID the payment API receives.
--    Storing the code on the payment lets the Unknown reconciliation job and
--    the refund flow capture/release/credit the right wallet.
--
-- 3. account_id: the account reference used by the fraud module to evaluate
--    daily tier limits (FR-18) and velocity (FR-19) from real payment history.
--
-- 4. Drops dead schema that no JPA entity maps: idempotency_keys (V1,
--    superseded by idempotency_records in V4), bill_payments (V2, superseded
--    by payments in V4) and settlement_batches (V2). CASCADE also removes the
--    FK from transactions.idempotency_key_id; the nullable column itself
--    stays because TransactionEntity still maps it.
--
-- 5. fraud_account_snapshots: durable fraud account state (verification tier
--    + temporary velocity block) so the 10-minute velocity block survives a
--    restart and is shared by every instance (FR-18/FR-19).

ALTER TABLE payments ADD COLUMN wallet_code       VARCHAR(48);
ALTER TABLE payments ADD COLUMN agent_wallet_code VARCHAR(48);
ALTER TABLE payments ADD COLUMN account_id        UUID;
ALTER TABLE payments ADD COLUMN version           BIGINT     NOT NULL DEFAULT 0;
ALTER TABLE payments ADD COLUMN next_retry_at     TIMESTAMPTZ;

CREATE INDEX idx_payments_wallet_code ON payments (wallet_code);
CREATE INDEX idx_payments_account_id  ON payments (account_id);

DROP TABLE IF EXISTS bill_payments;
DROP TABLE IF EXISTS settlement_batches CASCADE;
DROP TABLE IF EXISTS idempotency_keys CASCADE;

CREATE TABLE fraud_account_snapshots (
    account_ref         UUID         PRIMARY KEY,
    verification_tier   VARCHAR(16)  NOT NULL DEFAULT 'BASIC',
    permanently_blocked BOOLEAN      NOT NULL DEFAULT FALSE,
    blocked_until       TIMESTAMPTZ,
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_fraud_verification_tier
        CHECK (verification_tier IN ('BASIC', 'VERIFIED'))
);
