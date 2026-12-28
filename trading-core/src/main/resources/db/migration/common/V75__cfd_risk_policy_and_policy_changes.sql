-- Risk policy for CFD accounts and the trace of policy changes (Story 0264, ADR-107).
-- Existing policies and assignments are not touched: a trader moves an account explicitly.
INSERT INTO risk_profile (
    id, semantic_version, policy_id, policy_version, authority, created_at, provenance
) VALUES (
    '0a10c7e2-9d1e-4f5a-b6c8-123456789264',
    '1.0.0',
    'TRADING_OS_CFD_RISK',
    '1.0.0',
    'PLATFORM',
    TIMESTAMP WITH TIME ZONE '2026-12-28 00:00:00+00',
    'Trading OS CFD Risk Policy v1, human-approved with Story 0264 and ADR-107, 2026-12-28; derived from the FTMO loss limits read the same day at https://ftmo.com/en/trading-objectives/'
);

INSERT INTO risk_profile_rule (
    profile_id, profile_semantic_version, rule_id, rule_version, category,
    severity, priority, maximum_ratio, provenance
) VALUES
(
    '0a10c7e2-9d1e-4f5a-b6c8-123456789264', '1.0.0',
    'MAX_POSITION_RISK', '1.0.0', 'POSITION', 'BLOCKING', 10, 0.01,
    'Trading OS safety rule; FTMO sets no limit per position'
),
(
    '0a10c7e2-9d1e-4f5a-b6c8-123456789264', '1.0.0',
    'MAX_EXPOSURE', '1.0.0', 'PORTFOLIO', 'BLOCKING', 20, 2.00,
    'Trading OS safety rule, not an FTMO rule: 3% daily loss minus one losing position of 1%, divided by an assumed sudden price move of 1%'
),
(
    '0a10c7e2-9d1e-4f5a-b6c8-123456789264', '1.0.0',
    'DAILY_DRAWDOWN', '1.0.0', 'ACCOUNT', 'BLOCKING', 30, 0.03,
    'Strictest FTMO daily loss limit (1-Step), measured by Trading OS against the balance at the start of the risk day'
),
(
    '0a10c7e2-9d1e-4f5a-b6c8-123456789264', '1.0.0',
    'MAX_TOTAL_DRAWDOWN', '1.0.0', 'ACCOUNT', 'BLOCKING', 40, 0.10,
    'FTMO maximum loss of 10%, measured by Trading OS against the starting balance'
);

CREATE TABLE account_risk_policy_change (
    id UUID NOT NULL,
    account_id UUID NOT NULL,
    broker_account_id UUID NOT NULL,
    previous_profile_id UUID NOT NULL,
    previous_profile_semantic_version VARCHAR(64) NOT NULL,
    new_profile_id UUID NOT NULL,
    new_profile_semantic_version VARCHAR(64) NOT NULL,
    changed_by_user_id UUID NOT NULL,
    reason VARCHAR(500) NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_account_risk_policy_change PRIMARY KEY (id),
    CONSTRAINT fk_account_risk_policy_change_account FOREIGN KEY (account_id) REFERENCES accounts (account_id),
    CONSTRAINT fk_account_risk_policy_change_previous FOREIGN KEY (previous_profile_id, previous_profile_semantic_version)
        REFERENCES risk_profile (id, semantic_version),
    CONSTRAINT fk_account_risk_policy_change_new FOREIGN KEY (new_profile_id, new_profile_semantic_version)
        REFERENCES risk_profile (id, semantic_version)
);

CREATE INDEX ix_account_risk_policy_change_account ON account_risk_policy_change (account_id, changed_at);
