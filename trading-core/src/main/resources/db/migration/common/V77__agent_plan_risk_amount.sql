-- A plan prepared from an amount to risk (ADR-106). The amount is what the trader asked for; the quantity
-- is what Trading OS calculated, kept so that a retry creates the same plan even when the price moved.
-- Both stay empty for the rows written before this migration.
ALTER TABLE trade_plan_agent_preparation ADD COLUMN risk_amount NUMERIC(38, 18);
ALTER TABLE trade_plan_agent_preparation ADD COLUMN quantity NUMERIC(38, 18);
