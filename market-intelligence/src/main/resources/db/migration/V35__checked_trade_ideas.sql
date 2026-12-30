-- Story 0297, ADR-114: the trade ideas checked with Claude and what happened next. No account, quantity or money.
CREATE TABLE checked_trade_ideas (
    idea_id UUID PRIMARY KEY,
    owner_user_id UUID NOT NULL,
    origin VARCHAR(20) NOT NULL,
    market_id UUID NOT NULL,
    provider VARCHAR(80) NOT NULL,
    symbol VARCHAR(80) NOT NULL,
    checked_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ends_at TIMESTAMP WITH TIME ZONE NOT NULL,
    direction VARCHAR(10) NOT NULL,
    entry_type VARCHAR(10) NOT NULL,
    entry_price NUMERIC(38, 18) NOT NULL,
    stop_loss NUMERIC(38, 18) NOT NULL,
    targets VARCHAR(400) NOT NULL,
    spread NUMERIC(38, 18),
    usual_spread_ahead NUMERIC(38, 18),
    outcome VARCHAR(30),
    reason VARCHAR(40),
    result_r NUMERIC(20, 4),
    entered_at TIMESTAMP WITH TIME ZONE,
    closed_at TIMESTAMP WITH TIME ZONE,
    measured_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_checked_trade_ideas_origin CHECK (origin IN ('TRADER', 'CLAUDE')),
    CONSTRAINT ck_checked_trade_ideas_result CHECK ((outcome IS NULL) = (measured_at IS NULL))
);

CREATE INDEX idx_checked_trade_ideas_owner ON checked_trade_ideas (owner_user_id, checked_at);
CREATE INDEX idx_checked_trade_ideas_waiting ON checked_trade_ideas (outcome, ends_at);
