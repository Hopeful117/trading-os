package com.hope.trading.trading_core.risk.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerProvider;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.port.RequiredMarginPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BrokerRequiredMarginClientTest {
    private static final Instant NOW = Instant.parse("2026-09-19T10:00:00Z");

    @Test
    void rejectsStaleTechnicalFactsBeforeRequestingMargin() {
        BrokerAccount broker = BrokerAccount.create(UUID.randomUUID(), BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "live", NOW);
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        when(brokers.findById(broker.id())).thenReturn(Optional.of(broker));
        when(capabilities.get(broker.id(), "BTC/USD")).thenReturn(new BrokerTechnicalCapabilities(
                broker.id(), "KRAKEN", "BTC/USD", 1, NOW.minus(Duration.ofMinutes(6)),
                 List.of("MARKET"), List.of(BigDecimal.ONE), List.of(BigDecimal.ONE)));

        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(broker.id(), "BTC/USD", "LONG",
                BigDecimal.ONE, new BigDecimal("100"), NOW))).isEmpty();
        verifyNoInteractions(margin);
    }

    @Test
    void rejectsUnavailableTechnicalFactsBeforeRequestingMargin() {
        BrokerAccount broker = BrokerAccount.create(UUID.randomUUID(), BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "live", NOW);
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        when(brokers.findById(broker.id())).thenReturn(Optional.of(broker));
        when(capabilities.get(broker.id(), "BTC/USD")).thenReturn(null);

        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(broker.id(), "BTC/USD", "LONG",
                BigDecimal.ONE, new BigDecimal("100"), NOW))).isEmpty();
        verifyNoInteractions(margin);
    }

    @Test
    void acceptsAMarginReusedByTheBrokerServiceUpToItsReuseLimit() {
        BrokerAccount broker = BrokerAccount.create(UUID.randomUUID(), BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "live", NOW);
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        when(brokers.findById(broker.id())).thenReturn(Optional.of(broker));
        when(capabilities.get(broker.id(), "EUR/USD")).thenReturn(new BrokerTechnicalCapabilities(
                broker.id(), "CTRADER", "EUR/USD", 1, NOW, List.of("MARKET"), List.of(), List.of()));
        when(margin.preview(eq(broker.id()), any())).thenReturn(new BrokerMarginPreview(
                broker.id(), "EUR/USD", new BigDecimal("100"), "USD", "CTRADER:EXPECTED_MARGIN", 1,
                NOW.minusSeconds(285)));

        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers,
                mock(AccountRepository.class), Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(broker.id(), "EUR/USD", "LONG",
                BigDecimal.ONE, new BigDecimal("1.1"), NOW))).isPresent();
    }

    @Test
    void rejectsStaleMarginPreviewWithoutReturningARequiredMarginFact() {
        BrokerAccount broker = BrokerAccount.create(UUID.randomUUID(), BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "live", NOW);
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        when(brokers.findById(broker.id())).thenReturn(Optional.of(broker));
        when(capabilities.get(broker.id(), "BTC/USD")).thenReturn(new BrokerTechnicalCapabilities(
                broker.id(), "KRAKEN", "BTC/USD", 1, NOW.minusSeconds(30),
                 List.of("MARKET"), List.of(BigDecimal.ONE), List.of(BigDecimal.ONE)));
        when(margin.preview(eq(broker.id()), any())).thenReturn(new BrokerMarginPreview(
                broker.id(), "BTC/USD", new BigDecimal("100"), "USD", "KRAKEN:MARGIN_PREVIEW", 1,
                NOW.minus(Duration.ofMinutes(6))));

        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(broker.id(), "BTC/USD", "SHORT",
                BigDecimal.ONE, new BigDecimal("100"), NOW))).isEmpty();
    }

    @Test
    void rejectsMissingPriceBeforeCallingBrokerFacts() {
        BrokerAccount broker = BrokerAccount.create(UUID.randomUUID(), BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "live", NOW);
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(broker.id(), "BTC/USD", "LONG",
                BigDecimal.ONE, null, NOW))).isEmpty();
        verifyNoInteractions(brokers, capabilities, margin);
    }

    @Test
    void doesNotUsePaperProviderPreviewForAuthorization() {
        UUID owner = UUID.randomUUID();
        BrokerAccount broker = BrokerAccount.create(owner, BrokerProvider.KRAKEN, ExecutionMode.PAPER, "paper", NOW);
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        when(brokers.findById(broker.id())).thenReturn(Optional.of(broker));
        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        Optional<RequiredMarginPort.Fact> result = client.resolve(new RequiredMarginPort.Request(broker.id(), "BTC/USD", "LONG",
                new BigDecimal("2"), new BigDecimal("100"), NOW));
        verifyNoInteractions(capabilities, margin);
        assertThat(result).isEmpty();
    }

    @Test
    void rejectsPreviewWithMismatchedIdentityOrMissingProvenance() {
        BrokerAccount broker = BrokerAccount.create(UUID.randomUUID(), BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "live", NOW);
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        when(brokers.findById(broker.id())).thenReturn(Optional.of(broker));
        when(capabilities.get(broker.id(), "BTC/USD")).thenReturn(new BrokerTechnicalCapabilities(
                broker.id(), "KRAKEN", "BTC/USD", 1, NOW,
                 List.of("MARKET"), List.of(BigDecimal.ONE), List.of(BigDecimal.ONE)));
        when(margin.preview(eq(broker.id()), any())).thenReturn(new BrokerMarginPreview(
                UUID.randomUUID(), "ETH/USD", new BigDecimal("100"), "", "", 1, NOW));

        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(broker.id(), "BTC/USD", "LONG",
                BigDecimal.ONE, new BigDecimal("100"), NOW))).isEmpty();
    }

    @Test
    void acceptsMarginPreviewWhenProviderDoesNotExposeLeverageLevels() {
        BrokerAccount broker = BrokerAccount.create(UUID.randomUUID(), BrokerProvider.KRAKEN,
                ExecutionMode.LIVE, "live", NOW);
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        when(brokers.findById(broker.id())).thenReturn(Optional.of(broker));
        when(capabilities.get(broker.id(), "EUR/USD")).thenReturn(new BrokerTechnicalCapabilities(
                broker.id(), "CTRADER", "EUR/USD", 1, NOW,
                List.of("MARKET"), List.of(), List.of()));
        when(margin.preview(eq(broker.id()), any())).thenReturn(new BrokerMarginPreview(
                broker.id(), "EUR/USD", new BigDecimal("100"), "USD", "CTRADER:MARGIN_PREVIEW", 1, NOW));

        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(broker.id(), "EUR/USD", "LONG",
                BigDecimal.ONE, new BigDecimal("100"), NOW))).isPresent();
        verify(margin).preview(eq(broker.id()), any());
    }

    @Test
    void rejectsInvalidRequestBeforeCallingBroker() {
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(UUID.randomUUID(), "BTC/USD", "LONG",
                BigDecimal.ZERO, new BigDecimal("100"), NOW))).isEmpty();
        verifyNoInteractions(brokers, capabilities, margin);
    }

    @Test
    void rejectsUnknownDirectionBeforeCallingBroker() {
        BrokerAccountRepository brokers = mock(BrokerAccountRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        BrokerMarginFeignClient margin = mock(BrokerMarginFeignClient.class);
        BrokerTechnicalCapabilitiesFeignClient capabilities = mock(BrokerTechnicalCapabilitiesFeignClient.class);
        BrokerRequiredMarginClient client = new BrokerRequiredMarginClient(margin, capabilities, brokers, accounts,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

        assertThat(client.resolve(new RequiredMarginPort.Request(UUID.randomUUID(), "BTC/USD", "SHORTSELL",
                BigDecimal.ONE, new BigDecimal("100"), NOW))).isEmpty();
        verifyNoInteractions(brokers, capabilities, margin);
    }
}
