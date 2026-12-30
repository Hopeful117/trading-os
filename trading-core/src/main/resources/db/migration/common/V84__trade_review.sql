-- The deals of the broker, kept because it only gives the last days (Story 0313). They link an order to its position
-- and hold the exact costs. A deal is written once and never changes.
CREATE TABLE broker_deal (
    id UUID PRIMARY KEY,
    broker_account_id UUID NOT NULL,
    deal_reference VARCHAR(255) NOT NULL,
    position_reference VARCHAR(255) NOT NULL,
    order_reference VARCHAR(255),
    closing BOOLEAN NOT NULL,
    quantity NUMERIC(38,12) NOT NULL,
    fee NUMERIC(38,12) NOT NULL,
    swap NUMERIC(38,12) NOT NULL,
    gross_result NUMERIC(38,12) NOT NULL,
    currency VARCHAR(16) NOT NULL,
    executed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_broker_deal_reference UNIQUE (broker_account_id, deal_reference)
);
CREATE INDEX ix_broker_deal_position ON broker_deal (broker_account_id, position_reference);
CREATE INDEX ix_broker_deal_order ON broker_deal (broker_account_id, order_reference);

-- The idea of Market Intelligence behind the plan, given before the plan exists (ADR-119).
ALTER TABLE trade_plan_agent_preparation ADD COLUMN idea_id UUID;
CREATE INDEX ix_trade_plan_agent_preparation_owner_idea ON trade_plan_agent_preparation (owner_user_id, idea_id);
