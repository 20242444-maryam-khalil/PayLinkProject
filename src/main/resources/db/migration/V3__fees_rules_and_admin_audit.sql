CREATE TABLE fee_policies (
    id BIGSERIAL PRIMARY KEY,
    policy_code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    strategy_type VARCHAR(32) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    flat_fee NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    percentage_rate NUMERIC(9, 6) NOT NULL DEFAULT 0.000000,
    min_fee NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    max_fee NUMERIC(19, 4),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    effective_from TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    effective_to TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_fee_policies_strategy CHECK (strategy_type IN ('FLAT', 'PERCENTAGE', 'TIERED', 'HYBRID')),
    CONSTRAINT chk_fee_policies_flat_non_negative CHECK (flat_fee >= 0.0000),
    CONSTRAINT chk_fee_policies_rate_non_negative CHECK (percentage_rate >= 0.000000),
    CONSTRAINT chk_fee_policies_min_non_negative CHECK (min_fee >= 0.0000),
    CONSTRAINT chk_fee_policies_max_valid CHECK (max_fee IS NULL OR max_fee >= min_fee)
);

CREATE TABLE fee_tiers (
    id BIGSERIAL PRIMARY KEY,
    fee_policy_id BIGINT NOT NULL REFERENCES fee_policies(id) ON DELETE CASCADE,
    min_amount NUMERIC(19, 4) NOT NULL,
    max_amount NUMERIC(19, 4),
    flat_fee NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    percentage_rate NUMERIC(9, 6) NOT NULL DEFAULT 0.000000,
    priority INT NOT NULL DEFAULT 1,
    CONSTRAINT chk_fee_tiers_min_non_negative CHECK (min_amount >= 0.0000),
    CONSTRAINT chk_fee_tiers_max_valid CHECK (max_amount IS NULL OR max_amount >= min_amount),
    CONSTRAINT chk_fee_tiers_flat_non_negative CHECK (flat_fee >= 0.0000),
    CONSTRAINT chk_fee_tiers_rate_non_negative CHECK (percentage_rate >= 0.000000)
);

CREATE TABLE fee_assessments (
    id BIGSERIAL PRIMARY KEY,
    transaction_id BIGINT NOT NULL REFERENCES transactions(id),
    fee_policy_id BIGINT NOT NULL REFERENCES fee_policies(id),
    base_amount NUMERIC(19, 4) NOT NULL,
    assessed_fee NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_fee_assessments_base_positive CHECK (base_amount > 0.0000),
    CONSTRAINT chk_fee_assessments_fee_non_negative CHECK (assessed_fee >= 0.0000)
);

CREATE TABLE admin_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    actor_id BIGINT REFERENCES users(id),
    actor_role VARCHAR(40) NOT NULL,
    action VARCHAR(80) NOT NULL,
    target_entity VARCHAR(64) NOT NULL,
    target_id VARCHAR(64) NOT NULL,
    details TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TRIGGER trg_admin_audit_logs_immutable
BEFORE UPDATE OR DELETE ON admin_audit_logs
FOR EACH ROW
EXECUTE FUNCTION prevent_immutable_row_modification();

CREATE INDEX idx_fee_tiers_policy_priority ON fee_tiers(fee_policy_id, priority);
CREATE INDEX idx_fee_assessments_transaction_id ON fee_assessments(transaction_id);
CREATE INDEX idx_admin_audit_logs_target ON admin_audit_logs(target_entity, target_id);