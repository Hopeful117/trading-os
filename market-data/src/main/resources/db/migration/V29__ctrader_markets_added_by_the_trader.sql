-- Story 0310, ADR-118: cTrader markets that the trader added on the site, with the product type they confirmed (ADR-081).
-- They have no contract: a plan on them is refused until the settings hold one.
CREATE TABLE ctrader_added_markets (
    environment VARCHAR(16) NOT NULL,
    external_account_id BIGINT NOT NULL,
    provider_name VARCHAR(80) NOT NULL,
    symbol VARCHAR(80) NOT NULL,
    product_type VARCHAR(32) NOT NULL,
    added_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    PRIMARY KEY (environment, external_account_id, provider_name),
    CONSTRAINT uq_ctrader_added_markets_symbol UNIQUE (environment, external_account_id, symbol)
);
