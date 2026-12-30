-- Story 0291, ADR-113: forecasts of the range of four hours, kept before their result is known, then verified.
CREATE TABLE range_forecasts (
    forecast_id UUID PRIMARY KEY,
    market_id UUID NOT NULL,
    symbol VARCHAR(80) NOT NULL,
    method VARCHAR(40) NOT NULL,
    starts_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ends_at TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    range_10 NUMERIC(38, 18) NOT NULL,
    range_50 NUMERIC(38, 18) NOT NULL,
    range_80 NUMERIC(38, 18) NOT NULL,
    range_90 NUMERIC(38, 18) NOT NULL,
    usual_10 NUMERIC(38, 18) NOT NULL,
    usual_50 NUMERIC(38, 18) NOT NULL,
    usual_80 NUMERIC(38, 18) NOT NULL,
    usual_90 NUMERIC(38, 18) NOT NULL,
    status VARCHAR(20) NOT NULL,
    real_range NUMERIC(38, 18),
    verified_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_range_forecasts_start UNIQUE (market_id, method, starts_at),
    CONSTRAINT ck_range_forecasts_before_result CHECK (recorded_at < ends_at),
    CONSTRAINT ck_range_forecasts_result CHECK ((status = 'VERIFIED') = (real_range IS NOT NULL))
);

CREATE INDEX idx_range_forecasts_start ON range_forecasts (starts_at);
