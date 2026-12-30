package com.hope.trading.market_data.ctrader;

import com.hope.trading.market_data.ctrader.CTraderAccountMarkets.AvailableMarket;
import com.hope.trading.market_data.helper.InstrumentProductType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** With cTrader on, as in the real installation, so that the wiring of its services is checked too. */
@SpringBootTest(properties = {"ctrader.market-data.enabled=true", "ctrader.market-data.environment=DEMO",
        "ctrader.market-data.token-encryption.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ctrader.market-data.token-encryption.key-version=v1", "trading-os.web-base-url=http://localhost",
        "spring.datasource.url=jdbc:h2:mem:market_data_ctrader;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;INIT=SET TIME ZONE 'UTC'"})
@ActiveProfiles("test")
class CTraderMarketsControllerTest {
    private static final String PATH = "/api/v1/ctrader/markets";

    @Autowired
    private CTraderMarketsController controller;
    @MockitoBean
    private CTraderAccountMarkets markets;

    @Test
    void listsTheMarketsAndExplainsARefusal() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new com.hope.trading.market_data.exception.MarketDataExceptionHandler()).build();
        when(markets.available()).thenReturn(List.of(new AvailableMarket("USDJPY", "USD/JPY", "Yen")));
        mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$[0].providerName").value("USDJPY"));

        when(markets.add("USDJPY", InstrumentProductType.CFD)).thenThrow(
                new CTraderMarketRefusedException(503, "CTRADER_MARKETS_UNAVAILABLE", "down"));
        mvc.perform(post(PATH).contentType("application/json")
                        .content("{\"providerName\":\"USDJPY\",\"productType\":\"CFD\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.nextStep").value("RETRY_LATER"));
    }
}
