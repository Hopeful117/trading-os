-- One row for each finished hour with at least one price (Story 0295). It is calculated from price_observations.
CREATE TABLE hourly_spreads (
    market_id UUID NOT NULL,
    hour_start TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    average_spread NUMERIC(38, 18) NOT NULL,
    maximum_spread NUMERIC(38, 18) NOT NULL,
    measured_minutes INTEGER NOT NULL,
    CONSTRAINT pk_hourly_spreads PRIMARY KEY (market_id, hour_start),
    CONSTRAINT fk_hourly_spreads_market FOREIGN KEY (market_id) REFERENCES markets (market_id),
    CONSTRAINT ck_hourly_spreads_values CHECK (average_spread >= 0 AND maximum_spread >= average_spread
        AND measured_minutes BETWEEN 0 AND 60)
);
