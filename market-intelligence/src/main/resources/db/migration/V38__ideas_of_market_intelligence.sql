-- Story 0298, ADR-115: the ideas of Market Intelligence are kept beside the others. They belong to no trader.
ALTER TABLE checked_trade_ideas ALTER COLUMN owner_user_id DROP NOT NULL;
ALTER TABLE checked_trade_ideas ADD COLUMN rule_name VARCHAR(80);
ALTER TABLE checked_trade_ideas ADD COLUMN decided_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE checked_trade_ideas ADD COLUMN facts VARCHAR(1000);
ALTER TABLE checked_trade_ideas DROP CONSTRAINT ck_checked_trade_ideas_origin;
ALTER TABLE checked_trade_ideas ADD CONSTRAINT ck_checked_trade_ideas_origin CHECK (
    (origin IN ('TRADER', 'CLAUDE') AND owner_user_id IS NOT NULL
        AND rule_name IS NULL AND decided_at IS NULL AND facts IS NULL)
    OR (origin = 'MARKET_INTELLIGENCE' AND owner_user_id IS NULL
        AND rule_name IS NOT NULL AND decided_at IS NOT NULL AND facts IS NOT NULL));

-- One idea at most for each rule, market and candle.
CREATE UNIQUE INDEX ux_checked_trade_ideas_proposal ON checked_trade_ideas (rule_name, market_id, decided_at);
