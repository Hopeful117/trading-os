-- FTMO challenges of 100,000 USD and their follow-up on a broker account (Story 0288, ADR-111).
-- Rules read on the official pages on 2026-12-29. Existing definitions and policies do not change.
ALTER TABLE challenge_definition ADD COLUMN duration_days INTEGER;
ALTER TABLE challenge_definition ADD COLUMN daily_loss_basis VARCHAR(32);
ALTER TABLE challenge_definition ADD CONSTRAINT ck_challenge_definition_terms
    CHECK ((duration_days IS NULL OR duration_days > 0)
        AND (daily_loss_basis IS NULL OR daily_loss_basis IN ('DAY_START_BALANCE', 'INITIAL_CAPITAL')));

ALTER TABLE challenge_instance ADD COLUMN daily_loss_basis VARCHAR(32);
ALTER TABLE challenge_instance ADD COLUMN evaluation_started_on DATE;
ALTER TABLE challenge_instance ADD COLUMN ends_on DATE;
ALTER TABLE challenge_instance ADD COLUMN ended_at TIMESTAMP WITH TIME ZONE;

-- PostgreSQL and H2 give a different name to the unnamed check of V23.
ALTER TABLE challenge_instance DROP CONSTRAINT IF EXISTS challenge_instance_status_check;
ALTER TABLE challenge_instance DROP CONSTRAINT IF EXISTS CONSTRAINT_3CC54;
ALTER TABLE challenge_instance DROP CONSTRAINT ck_challenge_active_marker;
ALTER TABLE challenge_instance ADD CONSTRAINT ck_challenge_instance_status
    CHECK (status IN ('ACTIVE','PASSED','BREACHED','ENDED'));
ALTER TABLE challenge_instance ADD CONSTRAINT ck_challenge_active_marker
    CHECK ((status = 'ACTIVE' AND active_marker = 'ACTIVE'
            AND passed_at IS NULL AND breached_at IS NULL AND ended_at IS NULL
            AND terminal_reason IS NULL AND terminal_risk_evaluation_id IS NULL)
        OR (status = 'PASSED' AND active_marker IS NULL
            AND passed_at IS NOT NULL AND breached_at IS NULL AND ended_at IS NULL
            AND terminal_reason IS NOT NULL AND TRIM(terminal_reason) <> '')
        OR (status = 'BREACHED' AND active_marker IS NULL
            AND passed_at IS NULL AND breached_at IS NOT NULL AND ended_at IS NULL
            AND terminal_reason IS NOT NULL AND TRIM(terminal_reason) <> '')
        OR (status = 'ENDED' AND active_marker IS NULL
            AND passed_at IS NULL AND breached_at IS NULL AND ended_at IS NOT NULL
            AND terminal_reason IS NOT NULL AND TRIM(terminal_reason) <> ''));

INSERT INTO risk_profile (
    id, semantic_version, policy_id, policy_version, authority, created_at, provenance
) VALUES (
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288',
    '1.0.0',
    'FTMO_2STEP_100K_RISK',
    '1.0.0',
    'PROP_FIRM',
    TIMESTAMP WITH TIME ZONE '2026-12-30 00:00:00+00',
    'FTMO 2-Step 100k and its Free Trial; official pages read 2026-12-29; https://ftmo.com/en/trading-objectives/; https://ftmo.com/en/ftmo-free-trial/; daily loss 5% of the initial capital from the balance at 00:00 CE(S)T; static maximum loss 10%'
);

INSERT INTO risk_profile_rule (
    profile_id, profile_semantic_version, rule_id, rule_version, category,
    severity, priority, maximum_ratio, provenance, breach_boundary
) VALUES
(
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0',
    'MAX_POSITION_RISK', '1.0.0', 'POSITION', 'BLOCKING', 10, 0.01,
    'Trading OS safety rule; FTMO sets no limit per position', 'INCLUSIVE'
),
(
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0',
    'MAX_EXPOSURE', '1.0.0', 'PORTFOLIO', 'BLOCKING', 20, 2.00,
    'Trading OS safety rule of ADR-107, not an FTMO rule', 'INCLUSIVE'
),
(
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0',
    'DAILY_DRAWDOWN', '1.0.0', 'ACCOUNT', 'BLOCKING', 30, 0.05,
    'FTMO 2-Step maximum daily loss; an equity below the limit is a breach, an equity on the limit is not', 'STRICT'
),
(
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0',
    'MAX_TOTAL_DRAWDOWN', '1.0.0', 'ACCOUNT', 'BLOCKING', 40, 0.10,
    'FTMO 2-Step maximum loss, static; an equity below the limit is a breach, an equity on the limit is not', 'STRICT'
);

INSERT INTO challenge_definition (
    id, definition_version, provider, product, plan_code, capital_currency,
    starting_capital, profit_target_ratio, progression_value_source,
    required_settlement_model, required_instrument_product_type,
    risk_policy_id, risk_policy_version, source_url, retrieved_at,
    effective_from, provenance, created_at, risk_time_zone, risk_day_reset_time,
    required_market_provider, required_provider_registration_reference,
    duration_days, daily_loss_basis
) VALUES
(
    '02880000-0000-4000-8000-000000000001', '1.0.0', 'FTMO', 'FREE_TRIAL_2_STEP', 'STANDARD', 'USD',
    100000, 0.05, 'BALANCE', NULL, NULL,
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0',
    'https://ftmo.com/en/ftmo-free-trial/',
    TIMESTAMP WITH TIME ZONE '2026-12-29 10:03:00+00', TIMESTAMP WITH TIME ZONE '2026-12-29 10:03:00+00',
    'FTMO Free Trial 2-Step; official page read 2026-12-29; target 5%; daily loss 5%; static maximum loss 10%; two trading days; 14 days; also ends without a trade in the first 7 days, which Trading OS does not follow',
    TIMESTAMP WITH TIME ZONE '2026-12-30 00:00:00+00', 'Europe/Paris', TIME '00:00:00',
    'CTRADER', '3d6c3f0a-8d2d-4f4d-9a4c-7a2e1b5c9012', 14, 'INITIAL_CAPITAL'
),
(
    '02880000-0000-4000-8000-000000000002', '1.0.0', 'FTMO', '2_STEP', 'STANDARD', 'USD',
    100000, 0.10, 'BALANCE', NULL, NULL,
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0',
    'https://ftmo.com/en/trading-objectives/',
    TIMESTAMP WITH TIME ZONE '2026-12-29 08:18:00+00', TIMESTAMP WITH TIME ZONE '2026-12-29 08:18:00+00',
    'FTMO 2-Step Standard 100k; official page read 2026-12-29; Challenge target 10%; Verification target 5%; four trading days per phase; daily loss 5%; static maximum loss 10%; no time limit; the Swing variant sold from 2026-12-17 in some countries has other limits',
    TIMESTAMP WITH TIME ZONE '2026-12-30 00:00:00+00', 'Europe/Paris', TIME '00:00:00',
    'CTRADER', '3d6c3f0a-8d2d-4f4d-9a4c-7a2e1b5c9012', NULL, 'INITIAL_CAPITAL'
);

INSERT INTO challenge_definition_phase (
    definition_id, definition_version, phase_key, phase_order,
    profit_target_ratio, progression_value_source, minimum_trading_days,
    risk_policy_id, risk_policy_version, provider_confirmation_required
) VALUES
(
    '02880000-0000-4000-8000-000000000001', '1.0.0', 'FREE_TRIAL', 1, 0.05, 'BALANCE', 2,
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0', FALSE
),
(
    '02880000-0000-4000-8000-000000000002', '1.0.0', 'CHALLENGE', 1, 0.10, 'BALANCE', 4,
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0', TRUE
),
(
    '02880000-0000-4000-8000-000000000002', '1.0.0', 'VERIFICATION', 2, 0.05, 'BALANCE', 4,
    '0a10c7e2-9d1e-4f5a-b6c8-123456789288', '1.0.0', FALSE
);
