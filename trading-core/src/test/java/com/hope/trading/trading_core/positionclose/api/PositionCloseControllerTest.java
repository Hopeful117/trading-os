package com.hope.trading.trading_core.positionclose.api;

import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.positionclose.api.dto.PositionCloseRequest;
import com.hope.trading.trading_core.positionclose.api.dto.PositionCloseResponse;
import com.hope.trading.trading_core.positionclose.application.service.PositionCloseService;
import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseCommand;
import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseStatus;
import com.hope.trading.trading_core.positionclose.domain.model.ReconciliationCloseResult;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PositionCloseControllerTest {

    private static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ACCOUNT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID COMMAND_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-09-05T12:00:00Z");

    private final PositionCloseService service = mock(PositionCloseService.class);
    private final PositionCloseController controller = new PositionCloseController(service);

    @Test
    void close_returns202WithCorrectBody() {
        PositionCloseCommand command = new PositionCloseCommand(
                COMMAND_ID, ACCOUNT_ID, UUID.randomUUID(),
                "BTC-POS-1", "scope-1", "idemp-1", PositionCloseStatus.SUBMITTED,
                null, null, null, NOW, NOW, 0);

        when(service.close(USER_ID, ACCOUNT_ID, "BTC-POS-1", null, "idemp-1")).thenReturn(command);

        ResponseEntity<PositionCloseResponse> response = controller.close(
                ACCOUNT_ID, "idemp-1", new PositionCloseRequest("BTC-POS-1"), authentication());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().commandId()).isEqualTo(COMMAND_ID.toString());
        assertThat(response.getBody().status()).isEqualTo("SUBMITTED");
        assertThat(response.getBody().externalOrderId()).isNull();
        assertThat(response.getBody().failureReason()).isNull();
        assertThat(response.getBody().resolvedMutationScope()).isEqualTo("scope-1");
        assertThat(response.getBody().reconciliationResult()).isNull();

        verify(service).close(USER_ID, ACCOUNT_ID, "BTC-POS-1", null, "idemp-1");
    }

    @Test
    void close_propagatesPartialQuantityToService() {
        PositionCloseCommand command = new PositionCloseCommand(
                COMMAND_ID, ACCOUNT_ID, UUID.randomUUID(),
                "BTC-POS-1", "scope-1", "idemp-1", PositionCloseStatus.SUBMITTED,
                null, null, null, NOW, NOW, 0);
        BigDecimal closeQuantity = new BigDecimal("0.25");
        when(service.close(USER_ID, ACCOUNT_ID, "BTC-POS-1", closeQuantity, "idemp-1")).thenReturn(command);

        ResponseEntity<PositionCloseResponse> response = controller.close(
                ACCOUNT_ID, "idemp-1", new PositionCloseRequest("BTC-POS-1", null, closeQuantity), authentication());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(service).close(USER_ID, ACCOUNT_ID, "BTC-POS-1", closeQuantity, "idemp-1");
    }

    @Test
    void reconcile_returns200WithCorrectBody() {
        PositionCloseCommand command = new PositionCloseCommand(
                COMMAND_ID, ACCOUNT_ID, UUID.randomUUID(),
                "ETH-POS-2", "scope-2", "idemp-2", PositionCloseStatus.CLOSED,
                ReconciliationCloseResult.EXPOSURE_CONFIRMED_ABSENT, "ext-order-99",
                null, NOW, NOW, 5);

        when(service.reconcile(USER_ID, COMMAND_ID)).thenReturn(command);

        ResponseEntity<PositionCloseResponse> response =
                controller.reconcile(ACCOUNT_ID, COMMAND_ID, authentication());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().commandId()).isEqualTo(COMMAND_ID.toString());
        assertThat(response.getBody().status()).isEqualTo("CLOSED");
        assertThat(response.getBody().externalOrderId()).isEqualTo("ext-order-99");
        assertThat(response.getBody().failureReason()).isNull();
        assertThat(response.getBody().resolvedMutationScope()).isEqualTo("scope-2");
        assertThat(response.getBody().reconciliationResult()).isEqualTo("EXPOSURE_CONFIRMED_ABSENT");

        verify(service).reconcile(USER_ID, COMMAND_ID);
    }

    @Test
    void unfinishedClosesNameThePositionAndTheTimeOfTheRequest() {
        when(service.findUnfinished(USER_ID, ACCOUNT_ID)).thenReturn(java.util.List.of(new PositionCloseCommand(
                COMMAND_ID, ACCOUNT_ID, UUID.randomUUID(), "42", "scope", "idemp-1", PositionCloseStatus.UNKNOWN,
                null, null, "TIMEOUT", NOW, NOW, 0)));

        var response = controller.unfinished(ACCOUNT_ID, authentication());

        assertThat(response.getBody()).singleElement().satisfies(close -> {
            assertThat(close.brokerPositionReference()).isEqualTo("42");
            assertThat(close.requestedAt()).isEqualTo(NOW);
            assertThat(close.status()).isEqualTo("UNKNOWN");
        });
    }

    @Test
    void aCloseRefusedBecauseExecutionIsDisabledSaysWhereToClose() {
        when(service.close(USER_ID, ACCOUNT_ID, "42", null, "idemp-1")).thenReturn(new PositionCloseCommand(
                COMMAND_ID, ACCOUNT_ID, UUID.randomUUID(), "42", "scope", "idemp-1", PositionCloseStatus.REJECTED,
                null, null, "CTRADER_EXECUTION_IS_DISABLED_BY_SAFETY_POLICY", NOW, NOW, 0));

        var response = controller.close(ACCOUNT_ID, "idemp-1", new PositionCloseRequest("42"), authentication());

        assertThat(response.getBody().failureDetail())
                .contains("Aucun ordre n’a été envoyé.").endsWith("Fermez la position dans cTrader.");
    }

    @Test
    void toResponse_throwsIllegalStateExceptionForMalformedObject() {
        Object malformedObject = new Object();

        assertThatThrownBy(() -> {
            java.lang.reflect.Method toResponseMethod =
                    PositionCloseController.class.getDeclaredMethod("toResponse", Object.class);
            toResponseMethod.setAccessible(true);
            toResponseMethod.invoke(controller, malformedObject);
        }).isInstanceOf(java.lang.reflect.InvocationTargetException.class)
                .satisfies(throwable -> {
                    assertThat(throwable.getCause())
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("Failed to extract command response");
                });
    }

    @Test
    void concurrentCloseIsMappedToConflictResponse() {
        ResponseEntity<java.util.Map<String, Object>> response = controller.concurrentPaperExit(
                mock(ObjectOptimisticLockingFailureException.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).containsEntry("code", "POSITION_CLOSE_CONFLICT")
                .containsEntry("nextStep", "CHECK_OUTCOME");
    }

    @Test
    void aSecondCloseRequestAsksToCheckTheFirstOne() {
        var response = controller.closeInProgress(
                new com.hope.trading.trading_core.positionclose.application.service.PositionCloseConflictException("active"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).containsEntry("code", "POSITION_CLOSE_IN_PROGRESS")
                .containsEntry("nextStep", "CHECK_OUTCOME");
    }

    @Test
    void aRefusedPaperCloseGivesASentenceAndKeepsItsCode() {
        var response = controller.paperExitFailure(
                new com.hope.trading.trading_core.positionclose.application.service.PaperExitService.PaperExitException("POSITION_ALREADY_CLOSED"));

        assertThat(response.getBody()).containsEntry("message", "POSITION_ALREADY_CLOSED")
                .containsEntry("detail", "Cette position est déjà fermée.");
    }

    private Authentication authentication() {
        Authentication auth = mock(Authentication.class);
        UserDto userDto = new UserDto();
        userDto.setUserId(USER_ID);
        when(auth.getPrincipal()).thenReturn(userDto);
        return auth;
    }
}
