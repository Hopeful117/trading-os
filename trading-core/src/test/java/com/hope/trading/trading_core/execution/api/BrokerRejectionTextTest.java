package com.hope.trading.trading_core.execution.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class BrokerRejectionTextTest {
    @Test
    void aKnownReasonIsSaidInFrench() {
        assertThat(BrokerRejectionText.ofAttempt("CTRADER_REFUSED_NOT_ENOUGH_MONEY"))
                .isEqualTo("La marge disponible du compte ne suffit pas pour cet ordre.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CTRADER_BELOW_MIN_VOLUME", "CTRADER_ABOVE_MAX_VOLUME", "CTRADER_INVALID_QUANTITY"})
    void aRefusedQuantityIsNamed(String code) {
        assertThat(BrokerRejectionText.sentence(code)).contains("quantité");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CTRADER_INVALID_STOP_LOSS_DIRECTION", "CTRADER_BELOW_MIN_TAKE_PROFIT_DISTANCE"})
    void aRefusedProtectionIsNamed(String code) {
        assertThat(BrokerRejectionText.sentence(code)).contains("stop loss");
    }

    @Test
    void anUnknownReasonIsShownAsUnknownWithItsCode() {
        assertThat(BrokerRejectionText.ofAttempt("CTRADER_REFUSED_SOMETHING"))
                .isEqualTo("Raison inconnue de Trading OS (code CTRADER_REFUSED_SOMETHING).");
    }

    @ParameterizedTest
    @ValueSource(strings = {"TIMEOUT", "OUTCOME_UNKNOWN"})
    void aLostAnswerIsNeverARejection(String code) {
        assertThat(BrokerRejectionText.ofAttempt(code)).contains("inconnu", "Vérifiez");
    }

    @Test
    void anAcceptedOrderHasNoReason() {
        assertThat(BrokerRejectionText.ofAttempt("ACKNOWLEDGED")).isNull();
        assertThat(BrokerRejectionText.ofAttempt(null)).isNull();
    }
}
