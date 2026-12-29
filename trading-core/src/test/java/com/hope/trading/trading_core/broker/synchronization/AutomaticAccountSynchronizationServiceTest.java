package com.hope.trading.trading_core.broker.synchronization;

import com.hope.trading.trading_core.broker.service.BrokerSynchronizationService;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountService;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerConnectionStatus;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.execution.infrastructure.persistence.JpaBrokerOrderRepository;
import feign.FeignException;
import feign.Request;
import feign.Response;
import com.hope.trading.trading_core.positionclose.infrastructure.persistence.JpaPositionCloseCommandRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AutomaticAccountSynchronizationServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");

    private final BrokerAccountRepository brokerAccounts = mock(BrokerAccountRepository.class);
    private final AutomaticSynchronizationAttemptRepository attempts =
            mock(AutomaticSynchronizationAttemptRepository.class);
    private final JpaBrokerOrderRepository orders = mock(JpaBrokerOrderRepository.class);
    private final JpaPositionCloseCommandRepository closes = mock(JpaPositionCloseCommandRepository.class);
    private final BrokerSynchronizationService synchronization = mock(BrokerSynchronizationService.class);
    private final Map<UUID, AutomaticSynchronizationAttempt> stored = new HashMap<>();
    private final MovableClock clock = new MovableClock();
    private final UUID ownerId = UUID.randomUUID();
    private final BrokerAccount account = BrokerAccount.importConnected(UUID.randomUUID(), ownerId,
            BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE, "FTMO", "50056451",
            NOW.minus(Duration.ofDays(1)));

    @BeforeEach
    void setUp() {
        when(brokerAccounts.findSynchronizedAccounts(BrokerAccountService.CTRADER_PROVIDER, ExecutionMode.LIVE,
                BrokerConnectionStatus.CONNECTED)).thenReturn(List.of(account));
        when(brokerAccounts.findAllByOwnerIdOrderByCreatedAtDesc(ownerId)).thenReturn(List.of(account));
        when(attempts.findById(account.id())).thenAnswer(call -> Optional.ofNullable(stored.get(account.id())));
        when(attempts.save(any())).thenAnswer(call -> {
            stored.put(account.id(), call.getArgument(0));
            return call.getArgument(0);
        });
        when(orders.findLatestAcknowledgement(account.id())).thenReturn(Optional.empty());
        account.markSynchronized(NOW);
    }

    @Test
    void synchronizesForTheOwnerWhenTheIntervalHasPassed() {
        succeed();
        clock.advance(Duration.ofMinutes(29));
        service(true).synchronizeDueAccounts();
        verifyNoInteractions(synchronization);

        clock.advance(Duration.ofMinutes(1));
        service(true).synchronizeDueAccounts();
        service(true).synchronizeDueAccounts();

        verify(synchronization, times(1)).synchronizeAutomatically(ownerId, account.id());
        assertThat(status()).extracting(AutomaticSynchronizationStatus::state,
                        AutomaticSynchronizationStatus::reason, AutomaticSynchronizationStatus::nextSynchronizationAt)
                .containsExactly("ACTIVE", null, clock.instant().plus(Duration.ofMinutes(30)));
    }

    @Test
    void doesNotRepeatAFailureBeforeTheNextScheduledTimeEvenAfterARestart() {
        fail(new IllegalStateException("broker unavailable"));
        clock.advance(Duration.ofMinutes(30));
        service(true).synchronizeDueAccounts();
        assertThat(status().reason()).isEqualTo("LAST_ATTEMPT_FAILED");

        clock.advance(Duration.ofMinutes(29));
        service(true).synchronizeDueAccounts();
        verify(synchronization, times(1)).synchronizeAutomatically(any(), any());

        clock.advance(Duration.ofMinutes(1));
        service(true).synchronizeDueAccounts();
        verify(synchronization, times(2)).synchronizeAutomatically(any(), any());
    }

    @Test
    void readsTheAccountShortlyAfterAnAcceptedOrder() {
        succeed();
        clock.advance(Duration.ofMinutes(5));
        when(orders.findLatestAcknowledgement(account.id())).thenReturn(Optional.of(clock.instant()));
        service(true).synchronizeDueAccounts();
        verifyNoInteractions(synchronization);

        clock.advance(Duration.ofSeconds(10));
        service(true).synchronizeDueAccounts();
        clock.advance(Duration.ofMinutes(3));
        service(true).synchronizeDueAccounts();

        verify(synchronization, times(1)).synchronizeAutomatically(ownerId, account.id());
    }

    @Test
    void readsTheAccountShortlyAfterAnAcceptedClose() {
        succeed();
        clock.advance(Duration.ofMinutes(4));
        when(orders.findLatestAcknowledgement(account.id())).thenReturn(Optional.of(NOW.minus(Duration.ofHours(1))));
        when(closes.findLatestAcceptance(account.id())).thenReturn(Optional.of(clock.instant()));
        service(true).synchronizeDueAccounts();
        verifyNoInteractions(synchronization);

        clock.advance(Duration.ofSeconds(10));
        service(true).synchronizeDueAccounts();
        clock.advance(Duration.ofMinutes(3));
        service(true).synchronizeDueAccounts();

        verify(synchronization, times(1)).synchronizeAutomatically(ownerId, account.id());
    }

    @Test
    void waitsForTheMinimumDelayWhenTheAccountWasReadJustBeforeTheOrder() {
        succeed();
        clock.advance(Duration.ofSeconds(20));
        when(orders.findLatestAcknowledgement(account.id())).thenReturn(Optional.of(clock.instant()));
        clock.advance(Duration.ofSeconds(100));
        service(true).synchronizeDueAccounts();
        verifyNoInteractions(synchronization);

        clock.advance(Duration.ofSeconds(10));
        service(true).synchronizeDueAccounts();
        verify(synchronization).synchronizeAutomatically(ownerId, account.id());
    }

    @Test
    void saysThatTheAccountDoesNotShowTheOrderYet() {
        succeed();
        clock.advance(Duration.ofSeconds(7));
        Instant acceptedAt = clock.instant();
        when(orders.findLatestAcknowledgement(account.id())).thenReturn(Optional.of(acceptedAt));
        assertThat(status().pendingReading()).isEqualTo(new AutomaticSynchronizationStatus.PendingReading(
                AutomaticSynchronizationStatus.Cause.ORDER, acceptedAt, NOW.plus(Duration.ofSeconds(130))));

        clock.advance(Duration.ofSeconds(123));
        service(true).synchronizeDueAccounts();
        assertThat(status().pendingReading()).isNull();

        when(closes.findLatestAcceptance(account.id())).thenReturn(Optional.of(clock.instant().plusSeconds(1)));
        assertThat(status().pendingReading().cause()).isEqualTo(AutomaticSynchronizationStatus.Cause.CLOSE);
        assertThat(service(false).statuses(ownerId).getFirst().pendingReading().expectedAt()).isNull();
    }

    @Test
    void stillSaysItWhenTheReadingAfterTheOrderFailed() {
        fail(refusal("BROKER_SNAPSHOT_DEFERRED"));
        clock.advance(Duration.ofMinutes(5));
        when(orders.findLatestAcknowledgement(account.id())).thenReturn(Optional.of(clock.instant()));
        clock.advance(Duration.ofSeconds(10));
        service(true).synchronizeDueAccounts();

        assertThat(status().pendingReading().expectedAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(30)));
    }

    @Test
    void aShortReadingAfterTheOrderIsEnough() {
        succeed();
        clock.advance(Duration.ofMinutes(5));
        when(orders.findLatestAcknowledgement(account.id())).thenReturn(Optional.of(clock.instant()));
        clock.advance(Duration.ofSeconds(10));
        service(true).synchronizeDueAccounts();

        assertThat(status().pendingReading()).isNull();
    }

    @Test
    void doesNotRepeatARefusedReadingOfAnOrder() {
        fail(refusal("BROKER_SNAPSHOT_DEFERRED"));
        clock.advance(Duration.ofMinutes(5));
        when(orders.findLatestAcknowledgement(account.id())).thenReturn(Optional.of(clock.instant()));
        for (int check = 0; check < 20; check++) {
            clock.advance(Duration.ofSeconds(15));
            service(true).synchronizeDueAccounts();
        }
        verify(synchronization, times(1)).synchronizeAutomatically(any(), any());
    }

    @Test
    void pausesUntilTheAccountIsConnectedAgain() {
        fail(refusal("BROKER_AUTHORIZATION_REQUIRED"));
        clock.advance(Duration.ofMinutes(30));
        service(true).synchronizeDueAccounts();
        clock.advance(Duration.ofHours(5));
        service(true).synchronizeDueAccounts();
        verify(synchronization, times(1)).synchronizeAutomatically(any(), any());
        assertThat(status()).extracting(AutomaticSynchronizationStatus::state,
                        AutomaticSynchronizationStatus::reason, AutomaticSynchronizationStatus::nextSynchronizationAt)
                .containsExactly("PAUSED", "AUTHORIZATION_REQUIRED", null);

        account.markPendingValidation(clock.instant());
        account.markConnected(new com.hope.trading.trading_core.brokeraccount.domain.CredentialReference(
                UUID.randomUUID()), "50056451", clock.instant());
        service(true).synchronizeDueAccounts();
        verify(synchronization, times(2)).synchronizeAutomatically(any(), any());
    }

    @Test
    void showsThatTheDailyLimitIsReached() {
        fail(refusal("BROKER_AUTOMATIC_LIMIT_REACHED"));
        clock.advance(Duration.ofMinutes(30));
        service(true).synchronizeDueAccounts();

        assertThat(status()).extracting(AutomaticSynchronizationStatus::state, AutomaticSynchronizationStatus::reason)
                .containsExactly("PAUSED", "DAILY_LIMIT_REACHED");
    }

    @Test
    void theSettingStopsEverything() {
        clock.advance(Duration.ofHours(2));
        service(false).synchronizeDueAccounts();

        verifyNoInteractions(synchronization);
        assertThat(service(false).statuses(ownerId).getFirst().state()).isEqualTo("DISABLED");
    }

    private void succeed() {
        doAnswer(call -> {
            account.markSynchronized(clock.instant());
            return null;
        }).when(synchronization).synchronizeAutomatically(any(), any());
    }

    private void fail(RuntimeException failure) {
        doThrow(failure).when(synchronization).synchronizeAutomatically(any(), any());
    }

    private AutomaticSynchronizationStatus status() {
        return service(true).statuses(ownerId).getFirst();
    }

    /** A new instance for every call, as after a restart. */
    private AutomaticAccountSynchronizationService service(boolean enabled) {
        return new AutomaticAccountSynchronizationService(brokerAccounts, attempts, orders, closes, synchronization,
                new AutomaticSynchronizationProperties(enabled, Duration.ofMinutes(30), Duration.ofSeconds(10),
                        Duration.ofSeconds(130)), clock);
    }

    static FeignException refusal(String code) {
        return FeignException.errorStatus("snapshot", Response.builder()
                .request(Request.create(Request.HttpMethod.GET, "/snapshot", Map.of(), new byte[0],
                        StandardCharsets.UTF_8, null))
                .status(409).reason("conflict").headers(Map.of())
                .body("{\"code\":\"" + code + "\",\"message\":\"refused\"}", StandardCharsets.UTF_8).build());
    }

    private static final class MovableClock extends Clock {
        private Instant instant = NOW;

        void advance(Duration duration) { instant = instant.plus(duration); }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant; }
    }
}
