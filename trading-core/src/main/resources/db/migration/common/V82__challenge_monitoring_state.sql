-- The latest check of each challenge, replaced at each check (ADR-112). The evaluations kept as evidence stay in
-- risk_evaluation, and the recorded columns say when the last one was kept and for which situation.
CREATE TABLE challenge_monitoring_state (
    challenge_id UUID PRIMARY KEY REFERENCES challenge_instance(id) ON DELETE CASCADE,
    evaluation_id UUID NOT NULL,
    evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(32) NOT NULL,
    decision VARCHAR(32),
    daily_reference_balance NUMERIC(30,12),
    daily_loss_limit NUMERIC(30,12),
    daily_loss_used NUMERIC(30,12),
    daily_loss_remaining NUMERIC(30,12),
    total_drawdown_limit NUMERIC(30,12),
    total_drawdown_used NUMERIC(30,12),
    total_drawdown_remaining NUMERIC(30,12),
    result_payload TEXT NOT NULL,
    recorded_signature TEXT NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL
);
