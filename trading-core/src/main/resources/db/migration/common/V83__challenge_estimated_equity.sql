-- Equity of the latest check of a challenge when it is an estimate, because a position is open and the broker gives
-- no equity (ADR-117). Null means that the equity behind the margins is exact.
ALTER TABLE challenge_monitoring_state ADD COLUMN estimated_equity NUMERIC(30,12);
