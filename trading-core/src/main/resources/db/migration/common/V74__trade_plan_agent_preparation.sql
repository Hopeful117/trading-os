-- A plan an agent prepared for the trader (ADR-105). One row per request: it keeps which agent asked,
-- and the price and risk Trading OS used, so that a retry creates the same plan and not a second one.
CREATE TABLE trade_plan_agent_preparation (
    id UUID NOT NULL,
    agent_id UUID NOT NULL,
    credential_id UUID NOT NULL,
    grant_id UUID NOT NULL,
    owner_user_id UUID NOT NULL,
    broker_account_id UUID NOT NULL,
    trading_account_id UUID NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL,
    request_digest VARCHAR(64) NOT NULL,
    reference_price NUMERIC(38, 18) NOT NULL,
    monetary_risk NUMERIC(38, 18) NOT NULL,
    status VARCHAR(20) NOT NULL,
    trade_plan_id UUID,
    trade_plan_version BIGINT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_trade_plan_agent_preparation PRIMARY KEY (id),
    CONSTRAINT uq_trade_plan_agent_preparation_key UNIQUE (agent_id, idempotency_key),
    CONSTRAINT fk_trade_plan_agent_preparation_agent FOREIGN KEY (agent_id) REFERENCES agent_identity (id),
    CONSTRAINT ck_trade_plan_agent_preparation_status CHECK (status IN ('CREATING', 'CREATED', 'REFUSED'))
);

CREATE INDEX ix_trade_plan_agent_preparation_plan ON trade_plan_agent_preparation (trade_plan_id);
