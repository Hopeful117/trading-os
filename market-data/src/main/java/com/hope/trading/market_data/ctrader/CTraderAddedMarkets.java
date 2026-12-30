package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.authentication.CTraderMarketDataProperties;
import com.hope.trading.market_data.helper.InstrumentProductType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

/** The markets that the trader added on the site, for the configured account only (Story 0310). */
@Repository
@ConditionalOnProperty(name = "ctrader.market-data.enabled", havingValue = "true")
public class CTraderAddedMarkets {
    /** The product type is the one that the trader confirmed. */
    public record AddedMarket(String providerName, String symbol, InstrumentProductType productType) { }

    private static final String OF_THE_ACCOUNT = " WHERE environment = ? AND external_account_id = ?";

    private final JdbcTemplate jdbc;
    private final CTraderMarketDataProperties properties;

    public CTraderAddedMarkets(JdbcTemplate jdbc, CTraderMarketDataProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public List<AddedMarket> all() {
        return jdbc.query("SELECT provider_name, symbol, product_type FROM ctrader_added_markets" + OF_THE_ACCOUNT
                        + " ORDER BY added_at, provider_name",
                (row, number) -> new AddedMarket(row.getString(1), row.getString(2),
                        InstrumentProductType.valueOf(row.getString(3))),
                properties.environment().name(), properties.externalAccountId());
    }

    /** False when the name of the account or the name in Trading OS is already taken. */
    public boolean add(AddedMarket market, Instant now) {
        try {
            jdbc.update("INSERT INTO ctrader_added_markets (environment, external_account_id, provider_name, symbol,"
                            + " product_type, added_at) VALUES (?, ?, ?, ?, ?, ?)", properties.environment().name(),
                    properties.externalAccountId(), market.providerName(), market.symbol(),
                    market.productType().name(), now.atOffset(ZoneOffset.UTC));
            return true;
        } catch (DuplicateKeyException exception) {
            return false;
        }
    }

    public void delete(AddedMarket market) {
        jdbc.update("DELETE FROM ctrader_added_markets" + OF_THE_ACCOUNT + " AND provider_name = ?",
                properties.environment().name(), properties.externalAccountId(), market.providerName());
    }
}
