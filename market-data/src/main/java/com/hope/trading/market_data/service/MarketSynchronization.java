package com.hope.trading.market_data.service;

import com.hope.trading.market_data.helper.MarketProvider;
import com.hope.trading.market_data.model.Market;

import java.util.List;

public interface MarketSynchronization {
    void synchronizeMarkets();

    /** Only one provider, with its markets as they are kept. */
    List<Market> synchronizeMarkets(MarketProvider provider);
}
