package com.hope.trading.trading_core.risk.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.risk.application.RiskEvaluationException;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Response;
import com.hope.trading.trading_core.risk.application.TradePlanRiskEvaluationService;
import com.hope.trading.trading_core.security.AgentPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;

class TradePlanRiskEvaluationControllerTest {
    private final TradePlanRiskEvaluationService service = mock(TradePlanRiskEvaluationService.class);
    private final TradePlanRiskEvaluationController controller =
            new TradePlanRiskEvaluationController(service, Clock.systemUTC());
    private final UUID owner = UUID.randomUUID();
    private final UUID plan = UUID.randomUUID();

    @Test
    void latestReadsTheStoredResultOfTheSignedInUserAndEvaluatesNothing() {
        Response stored = new Response(UUID.randomUUID(), plan, 2, UUID.randomUUID(), "COMPLETED", "APPROVED", true,
                List.of(), List.of(), Map.of(), Instant.now(), null);
        when(service.latest(owner, plan, 2)).thenReturn(Optional.of(stored));

        assertThat(controller.latest(plan, 2, human()).getBody()).isEqualTo(stored);
        verify(service, never()).evaluate(any());
    }

    @Test
    void latestHasNoContentWhenThisVersionWasNotEvaluated() {
        when(service.latest(owner, plan, 1)).thenReturn(Optional.empty());

        assertThat(controller.latest(plan, 1, human()).getStatusCode().value()).isEqualTo(204);
    }

    @Test
    void latestIsRefusedToAnAgent() {
        var agent = new TestingAuthenticationToken(mock(AgentPrincipal.class), null);

        assertThatThrownBy(() -> controller.latest(plan, 2, agent)).isInstanceOf(RiskEvaluationException.class);
        verifyNoInteractions(service);
    }

    private TestingAuthenticationToken human() {
        UserDto user = mock(UserDto.class);
        when(user.getUserId()).thenReturn(owner);
        return new TestingAuthenticationToken(user, null);
    }
}
