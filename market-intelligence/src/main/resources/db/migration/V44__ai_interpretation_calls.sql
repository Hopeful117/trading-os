-- Story 0322: what the AI Engine received for each interpretation, and what came back. Read by nothing that decides.
CREATE TABLE ai_interpretation_calls (
    call_id UUID PRIMARY KEY,
    -- Not unique: a call may be repeated with the same execution.
    execution_id UUID NOT NULL,
    phase VARCHAR(40),
    research_mode VARCHAR(40),
    capabilities TEXT NOT NULL,
    market_id UUID,
    provider VARCHAR(80),
    model VARCHAR(120),
    instruction TEXT,
    message TEXT NOT NULL,
    -- FALSE: the engine did not say what it sent, and message holds the request of Market Intelligence.
    sent_reported BOOLEAN NOT NULL,
    output_schema VARCHAR(80),
    max_output_tokens INTEGER,
    status VARCHAR(20) NOT NULL,
    error_type VARCHAR(200),
    error_message TEXT,
    answer TEXT,
    raw_output TEXT,
    submitted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX ai_interpretation_calls_execution ON ai_interpretation_calls (execution_id);
