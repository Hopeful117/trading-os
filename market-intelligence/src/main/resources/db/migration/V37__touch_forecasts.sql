-- Story 0293: the stated chances to move a distance in four hours, kept with their forecast, then compared with the result.
CREATE TABLE touch_forecasts (
    forecast_id UUID NOT NULL REFERENCES range_forecasts (forecast_id) ON DELETE CASCADE,
    tenths_of_atr INTEGER NOT NULL,
    distance NUMERIC(38, 18) NOT NULL,
    chance INTEGER NOT NULL,
    usual_chance INTEGER NOT NULL,
    touched_up BOOLEAN,
    touched_down BOOLEAN,
    CONSTRAINT pk_touch_forecasts PRIMARY KEY (forecast_id, tenths_of_atr),
    CONSTRAINT ck_touch_forecasts_chances CHECK (chance BETWEEN 1 AND 99 AND usual_chance BETWEEN 1 AND 99),
    CONSTRAINT ck_touch_forecasts_result CHECK ((touched_up IS NULL) = (touched_down IS NULL))
);
