CREATE TABLE billers (
    id BIGSERIAL PRIMARY KEY,
    biller_code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    protocol VARCHAR(32) NOT NULL,
    api_version VARCHAR(16) NOT NULL DEFAULT 'v1',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE biller_services (
    id BIGSERIAL PRIMARY KEY,
    biller_id BIGINT NOT NULL REFERENCES billers(id) ON DELETE CASCADE,
    service_code VARCHAR(64) NOT NULL UNIQUE,
    service_name VARCHAR(120) NOT NULL,
    required_field VARCHAR(64) NOT NULL,
    min_amount NUMERIC(19, 4) NOT NULL DEFAULT 5.0000,
    max_amount NUMERIC(19, 4) NOT NULL DEFAULT 10000.0000,
    fee_policy_code VARCHAR(64) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE bill_inquiries (
    id UUID PRIMARY KEY,
    inquiry_ref VARCHAR(64) NOT NULL UNIQUE,
    biller_code VARCHAR(64) NOT NULL,
    subscriber_ref VARCHAR(128) NOT NULL,
    bill_amount NUMERIC(19, 4) NOT NULL,
    fee_amount NUMERIC(19, 4) NOT NULL,
    total_amount NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'EGP',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE callback_logs (
    id UUID PRIMARY KEY,
    biller_code VARCHAR(64) NOT NULL,
    callback_event_id VARCHAR(128) NOT NULL,
    payment_ref VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    payload TEXT,
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_callback_biller_event UNIQUE (biller_code, callback_event_id)
);

CREATE TABLE message_templates (
    id BIGSERIAL PRIMARY KEY,
    template_code VARCHAR(64) NOT NULL UNIQUE,
    channel VARCHAR(16) NOT NULL,
    body_template TEXT NOT NULL
);

CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    payment_ref VARCHAR(64) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    recipient VARCHAR(160) NOT NULL,
    status VARCHAR(24) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    last_error VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE settlement_files (
    id UUID PRIMARY KEY,
    file_name VARCHAR(160) NOT NULL UNIQUE,
    biller_code VARCHAR(64) NOT NULL,
    total_records INT NOT NULL DEFAULT 0,
    discrepancy_count INT NOT NULL DEFAULT 0,
    imported_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE settlement_records (
    id UUID PRIMARY KEY,
    settlement_file_id UUID NOT NULL REFERENCES settlement_files(id) ON DELETE CASCADE,
    payment_ref VARCHAR(64) NOT NULL,
    biller_status VARCHAR(32) NOT NULL,
    amount NUMERIC(19, 4) NOT NULL
);

CREATE TABLE reconciliation_reports (
    id UUID PRIMARY KEY,
    report_date DATE NOT NULL,
    biller_code VARCHAR(64) NOT NULL,
    total_matched INT NOT NULL DEFAULT 0,
    total_discrepancies INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE reconciliation_differences (
    id UUID PRIMARY KEY,
    report_id UUID NOT NULL REFERENCES reconciliation_reports(id) ON DELETE CASCADE,
    payment_ref VARCHAR(64) NOT NULL,
    paylink_status VARCHAR(32) NOT NULL,
    biller_status VARCHAR(32) NOT NULL,
    reason VARCHAR(500) NOT NULL
);

INSERT INTO billers (biller_code, name, protocol, api_version, active) VALUES
    ('ELECTRO_CO', 'ElectroCo Electricity', 'REST_JSON', 'v2', TRUE),
    ('AQUA_CO', 'AquaCo Water', 'SOAP_XML', 'v1', TRUE),
    ('TOPUP_NET', 'TopUpNet Mobile', 'REST_ASYNC', 'v1', TRUE)
ON CONFLICT (biller_code) DO NOTHING;