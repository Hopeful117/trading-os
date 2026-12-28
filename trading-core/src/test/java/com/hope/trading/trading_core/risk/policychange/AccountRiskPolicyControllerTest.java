package com.hope.trading.trading_core.risk.policychange;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hope.trading.trading_core.dto.UserDto;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AccountRiskPolicyControllerTest {
    private final AccountRiskPolicyService service = mock(AccountRiskPolicyService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AccountRiskPolicyController(service))
            .setControllerAdvice(new AccountRiskPolicyExceptionHandler()).build();
    private final UUID owner = UUID.randomUUID();
    private final UUID account = UUID.randomUUID();
    private final String changes = "/api/v1/broker-accounts/" + account + "/risk-policy/changes";

    @Test
    void passesTheAuthenticatedTraderToTheChange() throws Exception {
        mvc.perform(post(changes).principal(as(UserDto.builder().userId(owner).build()))
                .contentType(MediaType.APPLICATION_JSON).content(body("Limits suited to CFDs", true)))
                .andExpect(status().isOk());
        verify(service).change(eq(owner), eq(account), any());
    }

    @Test
    void refusesAChangeWithoutConfirmationOrReason() throws Exception {
        for (String body : new String[] {body("Limits", false), body(" ", true), "{}"}) {
            mvc.perform(post(changes).principal(as(UserDto.builder().userId(owner).build()))
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_RISK_POLICY_CHANGE"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void refusesAPrincipalThatIsNotTheTrader() throws Exception {
        mvc.perform(get("/api/v1/broker-accounts/" + account + "/risk-policy").principal(as("agent")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("HUMAN_AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(service);
    }

    @Test
    void namesTheReasonOfARefusal() throws Exception {
        when(service.change(any(), any(), any())).thenThrow(new AccountRiskPolicyException(HttpStatus.CONFLICT,
                "RISK_POLICY_SET_BY_CHALLENGE", "The active challenge of this account sets its risk policy"));
        mvc.perform(post(changes).principal(as(UserDto.builder().userId(owner).build()))
                .contentType(MediaType.APPLICATION_JSON).content(body("Limits", true)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RISK_POLICY_SET_BY_CHALLENGE"));
    }

    private static UsernamePasswordAuthenticationToken as(Object principal) {
        return new UsernamePasswordAuthenticationToken(principal, null);
    }

    private static String body(String reason, boolean confirmed) {
        String policy = "{\"profileId\":\"%s\",\"semanticVersion\":\"1.0.0\"}";
        return ("{\"expectedCurrent\":" + policy + ",\"newPolicy\":" + policy
                + ",\"reason\":\"%s\",\"confirmed\":%s}")
                .formatted(UUID.randomUUID(), UUID.randomUUID(), reason, confirmed);
    }
}
