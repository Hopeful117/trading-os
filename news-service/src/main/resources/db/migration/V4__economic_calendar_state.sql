-- One row per distinct content of an announcement (Story 0318). Rows are never overwritten: only last_read_at moves.
CREATE TABLE economic_calendar_states (
    id UUID NOT NULL,
    source_name VARCHAR(100) NOT NULL,
    external_id TEXT NOT NULL,
    series_id TEXT,
    name TEXT NOT NULL,
    agency TEXT,
    country TEXT,
    currencies TEXT,
    period TEXT,
    scheduled_at TIMESTAMP WITH TIME ZONE NOT NULL,
    time_precision VARCHAR(20) NOT NULL,
    importance VARCHAR(20) NOT NULL,
    previous_value TEXT,
    revised_previous_value TEXT,
    forecast_value TEXT,
    actual_value TEXT,
    unit TEXT,
    multiplier TEXT,
    reconstructed BOOLEAN NOT NULL,
    first_read_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_read_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_economic_calendar_states PRIMARY KEY (id)
);

CREATE INDEX ix_economic_calendar_states_announcement ON economic_calendar_states (source_name, external_id);
CREATE INDEX ix_economic_calendar_states_scheduled_at ON economic_calendar_states (scheduled_at);
