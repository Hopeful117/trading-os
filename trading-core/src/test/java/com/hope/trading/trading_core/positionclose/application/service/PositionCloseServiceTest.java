package com.hope.trading.trading_core.positionclose.application.service;

import com.hope.trading.trading_core.helper.TradeStatus;
import com.hope.trading.trading_core.model.Trade;
import com.hope.trading.trading_core.positionclose.application.port.BrokerPositionClosePort;
import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseCommand;
import com.hope.trading.trading_core.positionclose.domain.model.PositionCloseStatus;
import com.hope.trading.trading_core.positionclose.domain.repository.PositionCloseCommandRepositoryPort;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;
import com.hope.trading.trading_core.positionclose.domain.model.ReconciliationCloseResult;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PositionCloseServiceTest {

    @Mock
    private PositionCloseCommandRepositoryPort repository;
    @Mock
    private BrokerPositionClosePort brokerPort;
    @Mock
    private AccountRepository accounts;

    private PositionCloseService service;

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID ACCOUNT_ID = UUID.randomUUID();
    private static final UUID BROKER_ACCOUNT_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new PositionCloseService(repository, brokerPort, accounts,
                TransactionOperations.withoutTransaction());
        User owner = new User();
        owner.setUserId(USER_ID);
        lenient().when(accounts.findById(ACCOUNT_ID)).thenReturn(Optional.of(Account.builder()
                .accountId(ACCOUNT_ID).brokerAccountId(BROKER_ACCOUNT_ID).user(owner).build()));
    }

    @Test
    void closeReturnsExistingCommandForSameIdempotencyKey() {
        PositionCloseCommand existing = new PositionCloseCommand(
                UUID.randomUUID(), ACCOUNT_ID, BROKER_ACCOUNT_ID, "ref", "scope", "key-1",
                PositionCloseStatus.SUBMITTED, null, null, null,
                Instant.now(), Instant.now(), 0);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        PositionCloseCommand result = service.close(USER_ID, ACCOUNT_ID, "ref", "key-1");
        assertSame(existing, result);
        verifyNoInteractions(brokerPort);
    }

    @Test
    void closeResolvesAndSubmitsSuccessfully() {
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.empty());
        when(brokerPort.resolveTarget(BROKER_ACCOUNT_ID, "ref"))
                .thenReturn(new BrokerPositionClosePort.ResolveTargetResponse(BROKER_ACCOUNT_ID, "scope-1"));
        when(repository.findActiveForPosition(BROKER_ACCOUNT_ID, "ref", "scope-1"))
                .thenReturn(List.of());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(brokerPort.executeClose(BROKER_ACCOUNT_ID, "scope-1", null, "key-1"))
                .thenReturn(new BrokerPositionClosePort.BrokerCloseResponse("ACKNOWLEDGED", "ext-123", "corr-1", "ACKNOWLEDGED", null));

        PositionCloseCommand result = service.close(USER_ID, ACCOUNT_ID, "ref", "key-1");
        assertEquals(PositionCloseStatus.ACKNOWLEDGED, result.status);
        assertEquals("ext-123", result.externalOrderId);
        verify(repository, times(3)).save(any());
    }

    @Test
    void closeTransitionsToUnknownOnBrokerFailure() {
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.empty());
        when(brokerPort.resolveTarget(BROKER_ACCOUNT_ID, "ref"))
                .thenReturn(new BrokerPositionClosePort.ResolveTargetResponse(BROKER_ACCOUNT_ID, "scope-1"));
        when(repository.findActiveForPosition(BROKER_ACCOUNT_ID, "ref", "scope-1"))
                .thenReturn(List.of());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(brokerPort.executeClose(BROKER_ACCOUNT_ID, "scope-1", null, "key-1"))
                .thenThrow(new RuntimeException("Connection refused"));

        PositionCloseCommand result = service.close(USER_ID, ACCOUNT_ID, "ref", "key-1");
        assertEquals(PositionCloseStatus.UNKNOWN, result.status);
        assertEquals("RUNTIME", result.failureReason);
    }

    @Test
    void theSynchronizationEndsOnlyTheClosesItProves() {
        Account account = Account.builder().accountId(ACCOUNT_ID).brokerAccountId(BROKER_ACCOUNT_ID).build();
        account.setTrades(new java.util.ArrayList<>(List.of(trade("closed", TradeStatus.CLOSED),
                trade("no-deal", TradeStatus.OPEN), trade("still-listed", TradeStatus.CLOSED),
                trade("in-flight", TradeStatus.CLOSED))));
        when(accounts.findByBrokerAccountId(BROKER_ACCOUNT_ID)).thenReturn(Optional.of(account));
        when(repository.findActiveByAccountId(ACCOUNT_ID)).thenReturn(List.of(
                command("closed", PositionCloseStatus.ACKNOWLEDGED),
                command("no-deal", PositionCloseStatus.ACKNOWLEDGED),
                command("still-listed", PositionCloseStatus.ACKNOWLEDGED),
                command("in-flight", PositionCloseStatus.SUBMITTED)));

        service.endConfirmedCloses(BROKER_ACCOUNT_ID, java.util.Set.of("still-listed"));

        var saved = org.mockito.ArgumentCaptor.forClass(PositionCloseCommand.class);
        verify(repository).save(saved.capture());
        assertEquals("closed", saved.getValue().brokerPositionReference);
        assertEquals(PositionCloseStatus.CLOSED, saved.getValue().status);
        verifyNoInteractions(brokerPort);
    }

    private static Trade trade(String reference, TradeStatus status) {
        return Trade.builder().brokerPositionReference(reference).tradeStatus(status).build();
    }

    private static PositionCloseCommand command(String reference, PositionCloseStatus status) {
        return new PositionCloseCommand(UUID.randomUUID(), ACCOUNT_ID, BROKER_ACCOUNT_ID, reference,
                "scope-" + reference, "key-" + reference, status, null, null, null, Instant.now(), Instant.now(), 0);
    }

    @Test
    void closeRejectsWhenActiveCommandExistsForScope() {
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.empty());
        when(brokerPort.resolveTarget(BROKER_ACCOUNT_ID, "ref"))
                .thenReturn(new BrokerPositionClosePort.ResolveTargetResponse(BROKER_ACCOUNT_ID, "scope-1"));
        PositionCloseCommand activeCmd = new PositionCloseCommand(
                UUID.randomUUID(), ACCOUNT_ID, BROKER_ACCOUNT_ID, "ref", "scope-1", "key-0",
                PositionCloseStatus.SUBMITTED, null, null, null,
                Instant.now(), Instant.now(), 0);
        when(repository.findActiveForPosition(BROKER_ACCOUNT_ID, "ref", "scope-1"))
                .thenReturn(List.of(activeCmd));

        assertThrows(PositionCloseConflictException.class, () ->
                service.close(USER_ID, ACCOUNT_ID, "ref", "key-1"));
    }

    @Test
    void closeHandlesRejectedOutcome() {
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.empty());
        when(brokerPort.resolveTarget(BROKER_ACCOUNT_ID, "ref"))
                .thenReturn(new BrokerPositionClosePort.ResolveTargetResponse(BROKER_ACCOUNT_ID, "scope-1"));
        when(repository.findActiveForPosition(BROKER_ACCOUNT_ID, "ref", "scope-1"))
                .thenReturn(List.of());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(brokerPort.executeClose(BROKER_ACCOUNT_ID, "scope-1", null, "key-1"))
                .thenReturn(new BrokerPositionClosePort.BrokerCloseResponse("REJECTED", null, null, "REJECTED", "INSUFFICIENT_FUNDS"));

        PositionCloseCommand result = service.close(USER_ID, ACCOUNT_ID, "ref", "key-1");
        assertEquals(PositionCloseStatus.REJECTED, result.status);
        assertEquals("INSUFFICIENT_FUNDS", result.failureReason);
    }

    @Test
    void reconcileSuccessfulExposureAbsent() {
        PositionCloseCommand cmd = new PositionCloseCommand(
                UUID.randomUUID(), ACCOUNT_ID, BROKER_ACCOUNT_ID, "ref", "scope-1",
                null, null, "key-1", PositionCloseStatus.ACKNOWLEDGED, null, "ext-1", null,
                Instant.now(), Instant.now(), 0);
        when(repository.findById(cmd.id)).thenReturn(Optional.of(cmd));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(brokerPort.reconcileClose(BROKER_ACCOUNT_ID, "scope-1", "key-1", null))
                .thenReturn(new BrokerPositionClosePort.BrokerReconcileResponse("EXPOSURE_CONFIRMED_ABSENT", "EXPOSURE_CONFIRMED_ABSENT"));

        PositionCloseCommand result = service.reconcile(USER_ID, cmd.id);
        assertEquals(PositionCloseStatus.CLOSED, result.status);
    }

    @Test
    void reconcileRejectsUnauthorizedUser() {
        PositionCloseCommand cmd = new PositionCloseCommand(
                UUID.randomUUID(), ACCOUNT_ID, BROKER_ACCOUNT_ID, "ref", "scope-1",
                null, null, "key-1", PositionCloseStatus.ACKNOWLEDGED, null, "ext-1", null,
                Instant.now(), Instant.now(), 0);
        when(repository.findById(cmd.id)).thenReturn(Optional.of(cmd));

        assertRefused("POSITION_NOT_OWNED", () -> service.reconcile(UUID.randomUUID(), cmd.id));
    }

    @Test
    void reconcileRejectsNonReconcilableCommand() {
        PositionCloseCommand cmd = new PositionCloseCommand(
                UUID.randomUUID(), ACCOUNT_ID, BROKER_ACCOUNT_ID, "ref", "scope-1",
                null, null, "key-1", PositionCloseStatus.SUBMITTED, null, null, null,
                Instant.now(), Instant.now(), 0);
        when(repository.findById(cmd.id)).thenReturn(Optional.of(cmd));

        assertThrows(PositionCloseConflictException.class, () ->
                service.reconcile(USER_ID, cmd.id));
    }

    @Test
    void reconcileCommandNotFound() {
        UUID cmdId = UUID.randomUUID();
        when(repository.findById(cmdId)).thenReturn(Optional.empty());
        assertRefused("POSITION_CLOSE_NOT_FOUND", () -> service.reconcile(USER_ID, cmdId));
    }

    @Test
    void anotherUserCanNeitherCloseNorListNorReuseAKey() {
        UUID stranger = UUID.randomUUID();

        assertRefused("POSITION_NOT_OWNED", () -> service.close(stranger, ACCOUNT_ID, "ref", "key-1"));
        assertRefused("POSITION_NOT_OWNED", () -> service.findUnfinished(stranger, ACCOUNT_ID));
        verifyNoInteractions(brokerPort, repository);
    }

    @Test
    void aKeyOfAnotherCloseIsRefused() {
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(new PositionCloseCommand(
                UUID.randomUUID(), UUID.randomUUID(), BROKER_ACCOUNT_ID, "ref", "scope", "key-1",
                PositionCloseStatus.CLOSED, null, null, null, Instant.now(), Instant.now(), 0)));

        assertRefused("IDEMPOTENCY_KEY_CONFLICT", () -> service.close(USER_ID, ACCOUNT_ID, "ref", "key-1"));
        verifyNoInteractions(brokerPort);
    }

    @Test
    void saysThatNothingWasSentWhenThePositionCannotBeRead() {
        when(brokerPort.resolveTarget(BROKER_ACCOUNT_ID, "ref")).thenThrow(new IllegalStateException("timeout"));

        assertRefused("POSITION_CLOSE_NOT_SENT", () -> service.close(USER_ID, ACCOUNT_ID, "ref", "key-1"));
        verify(brokerPort, never()).executeClose(any(), any(), any(), any());
        verify(repository, never()).save(any());
    }

    @Test
    void aFailedCheckLeavesTheResultUnknown() {
        PositionCloseCommand cmd = new PositionCloseCommand(
                UUID.randomUUID(), ACCOUNT_ID, BROKER_ACCOUNT_ID, "ref", "scope-1",
                null, null, "key-1", PositionCloseStatus.UNKNOWN, null, null, null,
                Instant.now(), Instant.now(), 0);
        when(repository.findById(cmd.id)).thenReturn(Optional.of(cmd));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(brokerPort.reconcileClose(BROKER_ACCOUNT_ID, "scope-1", "key-1", null))
                .thenThrow(new IllegalStateException("timeout"));

        PositionCloseCommand result = service.reconcile(USER_ID, cmd.id);

        assertEquals(PositionCloseStatus.UNKNOWN, result.status);
        assertEquals(ReconciliationCloseResult.RECONCILIATION_INCONCLUSIVE, result.reconciliationResult);
    }

    private static void assertRefused(String code, org.junit.jupiter.api.function.Executable request) {
        assertEquals(code, assertThrows(PositionCloseRefusedException.class, request).code());
    }
}
