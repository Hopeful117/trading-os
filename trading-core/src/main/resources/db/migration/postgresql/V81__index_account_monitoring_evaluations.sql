-- The follow-up of a challenge reads the latest evaluation of an account. Without an index, each read scans the
-- whole table, which gains one row per evaluation. PostgreSQL only, because the index is partial.
CREATE INDEX idx_risk_evaluation_account_monitoring
    ON risk_evaluation (account_id, requested_at DESC)
    WHERE evaluation_mode = 'ACCOUNT_MONITORING';
