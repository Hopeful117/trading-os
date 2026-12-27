package com.hope.trading.market_data.ctrader.authentication;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CTraderAuthorizationControllerTest {
    private final CTraderAuthorizationService service = mock(CTraderAuthorizationService.class);
    private final CTraderAuthorizationController controller =
            new CTraderAuthorizationController(service, "http://localhost:17085/");

    @Test
    void redirectsCallbackToTheWebApplication() {
        var completed = controller.callback("code", "state", null);
        assertThat(completed.getStatusCode().value()).isEqualTo(303);
        assertThat(completed.getHeaders().getLocation())
                .hasToString("http://localhost:17085/accounts?ctrader=market-data-completed");

        when(service.callback("code", "bad-state", null))
                .thenThrow(new CTraderAuthorizationException("invalid state"));
        var failed = controller.callback("code", "bad-state", null);
        assertThat(failed.getStatusCode().value()).isEqualTo(303);
        assertThat(failed.getHeaders().getLocation())
                .hasToString("http://localhost:17085/accounts?ctrader=market-data-failed");
    }
}
