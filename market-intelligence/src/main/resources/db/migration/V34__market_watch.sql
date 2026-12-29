-- Story 0280, ADR-110: situations that appeared while the markets were watched. Facts only, no opportunity.
CREATE TABLE market_watch_situations (
    situation_id UUID PRIMARY KEY,
    market_id UUID NOT NULL,
    identity VARCHAR(300) NOT NULL,
    situation_type VARCHAR(40) NOT NULL,
    intervals VARCHAR(80) NOT NULL,
    direction VARCHAR(20),
    level_price NUMERIC(38, 18),
    level_type VARCHAR(20),
    level_at TIMESTAMP WITH TIME ZONE,
    price NUMERIC(38, 18) NOT NULL,
    starting_point BOOLEAN NOT NULL,
    absent_at TIMESTAMP WITH TIME ZONE,
    appeared_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_seen_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ended_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_market_watch_situations_market ON market_watch_situations (market_id, last_seen_at);

CREATE TABLE market_watch_readings (
    reading_id UUID PRIMARY KEY,
    provider VARCHAR(80) NOT NULL,
    symbol VARCHAR(80) NOT NULL,
    market_id UUID,
    read_at TIMESTAMP WITH TIME ZONE NOT NULL,
    problem VARCHAR(40),
    unusable_intervals VARCHAR(80) NOT NULL
);

CREATE INDEX idx_market_watch_readings_market ON market_watch_readings (provider, symbol, read_at);
