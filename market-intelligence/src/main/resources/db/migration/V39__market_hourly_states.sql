-- Story 0308: each hour, what cannot be rebuilt later from the candles. Public market facts only.
CREATE TABLE market_hourly_states (
    market_id UUID NOT NULL,
    observed_hour TIMESTAMP WITH TIME ZONE NOT NULL,
    symbol VARCHAR(80) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    bid NUMERIC(38, 18) NOT NULL,
    ask NUMERIC(38, 18) NOT NULL,
    trend_four_hours INTEGER,
    trend_one_hour INTEGER,
    announcements INTEGER,
    minutes_to_announcement INTEGER,
    currencies_not_covered INTEGER,
    PRIMARY KEY (market_id, observed_hour)
);
