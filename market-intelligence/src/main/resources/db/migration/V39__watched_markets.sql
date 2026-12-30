-- Story 0309, ADR-118: the markets that the trader chose to watch, changed on the site without a restart.
-- A provider without a line here has no list yet: the list of the settings is copied at the next start.
CREATE TABLE market_watch_lists (
    provider VARCHAR(80) PRIMARY KEY,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE market_watch_markets (
    provider VARCHAR(80) NOT NULL REFERENCES market_watch_lists (provider),
    symbol VARCHAR(80) NOT NULL,
    added_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (provider, symbol)
);
