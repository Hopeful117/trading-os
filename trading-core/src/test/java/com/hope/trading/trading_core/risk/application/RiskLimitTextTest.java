package com.hope.trading.trading_core.risk.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Reason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RiskLimitTextTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "MAX_EXPOSURE|2.135|2|Valeur totale des positions : 213,5 % du capital, limite 200 %",
            "MAX_POSITION_RISK|0.012345|0.01|Perte par position : 1,23 % du solde, limite 1 %",
            "DAILY_DRAWDOWN|0.05|0.050|Perte par jour : 5 % du solde de début de journée, limite 5 % atteinte",
            "MAX_TOTAL_DRAWDOWN|0.11|0.1|Perte totale : 11 % du solde de départ, limite 10 %"})
    void givesTheNameTheMeasuredValueAndTheLimit(String rule, BigDecimal current, BigDecimal maximum, String text) {
        assertThat(reason(rule, current, maximum).detail()).isEqualTo(text);
    }

    @Test
    void roundingNeverShowsAValueAboveTheLimitAsEqualToIt() {
        assertThat(reason("MAX_EXPOSURE", new BigDecimal("2.00000412"), new BigDecimal("2")).detail())
                .isEqualTo("Valeur totale des positions : 200,0004 % du capital, limite 200 %");
        // Rounded to two decimals, 1.996 % would jump over a limit of 1.995 % the other way too.
        assertThat(reason("MAX_POSITION_RISK", new BigDecimal("0.0199504"), new BigDecimal("0.0199503")).detail())
                .contains("2 % du solde, limite 1,99503 %");
    }

    @Test
    void inventsNothingWithoutValuesOrForAnUnknownRule() {
        assertThat(new Reason("MAX_EXPOSURE", "1", "BLOCKING", "EQUITY_REQUIRED_FOR_EXPOSURE", Map.of()).detail())
                .isNull();
        assertThat(reason("OTHER_RULE", BigDecimal.TWO, BigDecimal.ONE).detail()).isNull();
        assertThat(new Reason(null, null, "BLOCKING", "message", Map.of()).detail()).isNull();
        assertThat(RiskLimitText.name("OTHER_RULE")).isEqualTo("OTHER_RULE");
    }

    @Test
    void anEvaluationStoredBeforeTheSentenceExistedIsReadableToo() throws Exception {
        Reason older = mapper.readValue("""
                {"code":"MAX_EXPOSURE","ruleVersion":"1","severity":"BLOCKING","message":"maximum-exposure",
                 "metrics":{"current":2.135,"maximum":2,"exceeded":0.135}}""", Reason.class);
        String expected = "Valeur totale des positions : 213,5 % du capital, limite 200 %";

        assertThat(older.detail()).isEqualTo(expected);
        String written = mapper.writeValueAsString(older);
        assertThat(mapper.readTree(written).get("detail").asText()).isEqualTo(expected);
        // The stored sentence is ignored: only the values count.
        assertThat(mapper.readValue(written.replace("213,5", "1"), Reason.class).detail()).isEqualTo(expected);
    }

    private static Reason reason(String rule, BigDecimal current, BigDecimal maximum) {
        return new Reason(rule, "1", "BLOCKING", "code", Map.of("current", current, "maximum", maximum));
    }
}
