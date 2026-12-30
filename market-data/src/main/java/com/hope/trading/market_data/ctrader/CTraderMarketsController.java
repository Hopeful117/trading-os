package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.CTraderAccountMarkets.AvailableMarket;
import com.hope.trading.market_data.dto.MarketResponse;
import com.hope.trading.market_data.helper.InstrumentProductType;
import com.hope.trading.market_data.helper.MarketMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The Gateway opens these addresses to a signed-in trader only, never to an agent (Story 0310, ADR-118). */
@RestController
@RequestMapping("/api/v1/ctrader/markets")
@ConditionalOnProperty(name = "ctrader.market-data.enabled", havingValue = "true")
public class CTraderMarketsController {
    public record NewMarket(String providerName, InstrumentProductType productType) { }

    private final CTraderAccountMarkets markets;
    private final MarketMapper mapper;

    public CTraderMarketsController(CTraderAccountMarkets markets, MarketMapper mapper) {
        this.markets = markets;
        this.mapper = mapper;
    }

    @GetMapping
    public ResponseEntity<List<AvailableMarket>> available() {
        return ResponseEntity.ok(markets.available());
    }

    @PostMapping
    public ResponseEntity<MarketResponse> add(@RequestBody NewMarket market) {
        return ResponseEntity.ok(mapper.toDto(markets.add(market.providerName(), market.productType())));
    }
}
