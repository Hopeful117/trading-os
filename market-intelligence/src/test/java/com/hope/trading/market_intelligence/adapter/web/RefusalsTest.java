package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.tradeplan.PlanningFailureReason;
import com.hope.trading.market_intelligence.domain.thesis.MarketThesisState;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class RefusalsTest {
    /** A call that raises or answers a refusal: its arguments hold the code. */
    private static final Pattern REFUSAL_CALL = Pattern.compile(
            "(?:new (\\w+Exception)|\\b(?:failure|refused|invalid|conflict|challenge|notFound|unavailable|body))\\s*\\(");
    private static final Pattern CODE = Pattern.compile("\"([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+)\"");
    /** Reasons kept inside a result or a report: they are not refusals of a request. */
    private static final Set<String> INTERNAL_FILES = Set.of("ExecutionEngine.java", "Ml01DukascopyPreparation.java",
            "Ml01HistDataPreparation.java", "TradePlanOriginContextResolver.java");
    /** Exceptions without a refusal code. */
    private static final Set<String> INTERNAL = Set.of("IllegalStateException", "IllegalArgumentException");

    @Test
    void everyRefusalCodeOfTheSourcesHasASentenceAndANextStep() throws IOException {
        Map<String, String> missing = new TreeMap<>();
        int found = 0;
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")
                    && !INTERNAL_FILES.contains(path.getFileName().toString())).toList()) {
                String source = Files.readString(file);
                Matcher call = REFUSAL_CALL.matcher(source);
                while (call.find()) {
                    if (call.group(1) != null && INTERNAL.contains(call.group(1))) continue;
                    Matcher code = CODE.matcher(arguments(source, call.end()));
                    while (code.find()) {
                        found++;
                        if (!Refusals.knows(code.group(1))) {
                            missing.put(code.group(1), file.getFileName().toString());
                        }
                    }
                }
            }
        }
        assertThat(found).as("the scan still finds the refusals").isGreaterThan(100);
        assertThat(missing).as("add these codes to Refusals").isEmpty();
    }

    @Test
    void theReasonsTakenFromAListAreKnown() {
        assertThat(Arrays.stream(PlanningFailureReason.values()).map(Enum::name)).allMatch(Refusals::knows);
        assertThat(Arrays.stream(MarketThesisState.values())
                .filter(state -> state != MarketThesisState.CANDIDATE)
                .map(state -> "MARKET_THESIS_PREPARATION_BLOCKED_" + state)).allMatch(Refusals::knows);
    }

    @Test
    void anUnknownReasonIsShownWithItsCode() {
        assertThat(Refusals.sentence("SOMETHING_NEW")).contains("sans donner de raison connue", "SOMETHING_NEW");
        assertThat(Refusals.nextStep("SOMETHING_NEW", 409)).isEqualTo(NextStep.ACT_FIRST);
        assertThat(Refusals.nextStep("SOMETHING_NEW", 503)).isEqualTo(NextStep.RETRY_LATER);
    }

    private static String arguments(String source, int start) {
        int depth = 1;
        int end = start;
        boolean quoted = false;
        while (depth > 0 && end < source.length()) {
            char character = source.charAt(end);
            if (quoted && character == '\\') end++;
            else if (character == '"') quoted = !quoted;
            else if (!quoted && character == '(') depth++;
            else if (!quoted && character == ')') depth--;
            end++;
        }
        return source.substring(start, Math.min(end, source.length()));
    }
}
