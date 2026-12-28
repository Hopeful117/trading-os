-- A decision form shown to the trader in an agent's client (ADR-104). One row per form: it can
-- be answered once, and keeps which agent submitted the decision and what was shown.
CREATE TABLE trade_plan_client_decision (
    id UUID NOT NULL,
    agent_id UUID NOT NULL,
    credential_id UUID NOT NULL,
    grant_id UUID NOT NULL,
    owner_user_id UUID NOT NULL,
    broker_account_id UUID NOT NULL,
    trading_account_id UUID NOT NULL,
    trade_plan_id UUID NOT NULL,
    trade_plan_version BIGINT NOT NULL,
    content_digest VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL,
    decision VARCHAR(10),
    decided_plan_version BIGINT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    decided_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_trade_plan_client_decision PRIMARY KEY (id),
    CONSTRAINT fk_trade_plan_client_decision_agent FOREIGN KEY (agent_id) REFERENCES agent_identity (id),
    CONSTRAINT ck_trade_plan_client_decision_status
        CHECK (status IN ('REQUESTED', 'RECORDING', 'RECORDED', 'FAILED', 'UNKNOWN')),
    CONSTRAINT ck_trade_plan_client_decision_decision CHECK (decision IN ('ACCEPT', 'REJECT'))
);

CREATE INDEX ix_trade_plan_client_decision_plan
    ON trade_plan_client_decision (trade_plan_id, trade_plan_version);

ALTER TABLE agent_grant DROP CONSTRAINT ck_agent_grant_permission;

ALTER TABLE agent_grant ADD CONSTRAINT ck_agent_grant_permission CHECK (permission IN (
    'accounts:read', 'accounts:sync', 'positions:read', 'markets:read',
    'risk:read', 'research:run', 'research:inspect', 'research:export',
    'plans:create', 'trade-plan-risk:evaluate',
    'trade-plan-approval:request', 'trade-plan-approval:status:read',
    'trade-plan-decision:submit-confirmed',
    'scans:run', 'executions:request', 'executions:continue-approved',
    'executions:status:read'
));
