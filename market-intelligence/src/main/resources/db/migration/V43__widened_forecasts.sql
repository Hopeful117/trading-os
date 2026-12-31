-- Story 0320: the values of RANGE_4H_V2, under check. Recorded before the result and never shown.
ALTER TABLE range_forecasts ADD COLUMN widened_10 NUMERIC(38, 18);
ALTER TABLE range_forecasts ADD COLUMN widened_50 NUMERIC(38, 18);
ALTER TABLE range_forecasts ADD COLUMN widened_80 NUMERIC(38, 18);
ALTER TABLE range_forecasts ADD COLUMN widened_90 NUMERIC(38, 18);
