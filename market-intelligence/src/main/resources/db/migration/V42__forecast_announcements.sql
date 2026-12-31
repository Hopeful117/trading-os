-- Story 0319: what the calendar said about the four hours when the forecast was kept. Null for older forecasts.
ALTER TABLE range_forecasts ADD COLUMN announcement_status VARCHAR(16);
ALTER TABLE range_forecasts ADD COLUMN announcement_categories VARCHAR(100);
