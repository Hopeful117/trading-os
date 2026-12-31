package com.hope.trading.market_intelligence.application.research;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort;
import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort.Answer;
import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort.Condition;
import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort.Draft;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConditionDiscoveryCommandTest {
    private static final List<String> FACTS = List.of("MONDAY", "ASIA");
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final AtomicInteger calls = new AtomicInteger();

    @TempDir
    Path folder;

    private ConditionDiscoveryCommand command(String model, Condition... conditions) {
        ConditionDiscoveryPort port = question -> {
            calls.incrementAndGet();
            return new Answer(question.executionId(), "openai_chatgpt", model, "EXTERNAL_MODEL", "v1", "Propose.",
                    Instant.EPOCH, Instant.EPOCH, new Draft(List.of(conditions), List.of("another fact")), null);
        };
        return new ConditionDiscoveryCommand(mapper, port, null);
    }

    private static Condition condition(String id, String claim, String... facts) {
        return new Condition(id, List.of(facts), claim, "why");
    }

    private List<String> files() throws IOException {
        try (Stream<Path> found = Files.list(folder)) {
            return found.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void writesTheAnswerWithItsProvenanceAndAsksOnce() throws IOException {
        Path output = folder.resolve("llm.json");
        var command = command("gpt", condition("H1", "WIDER", "MONDAY"), condition("H2", "NARROWER", "MONDAY", "ASIA"));

        command.discover("dossier", FACTS, 2, "gpt", output);

        var file = mapper.readTree(output.toFile());
        assertEquals(2, file.get("hypotheses").size());
        assertEquals("gpt", file.at("/provenance/model").asText());
        assertEquals(64, file.at("/provenance/contextDigest").asText().length());
        assertThrows(IllegalStateException.class, () -> command.discover("dossier", FACTS, 2, "gpt", output));
        assertEquals(1, calls.get());
    }

    @Test
    void keepsARefusedAnswerBesideAndNeverAsTheResult() throws IOException {
        Path output = folder.resolve("llm.json");
        List<ConditionDiscoveryCommand> refused = List.of(
                command("other", condition("H1", "WIDER", "MONDAY")),
                command("gpt", condition("H1", "WIDER", "SUNDAY")),
                command("gpt", condition("H1", "UP", "MONDAY")),
                command("gpt"));

        for (var command : refused) {
            assertThrows(IllegalStateException.class, () -> command.discover("dossier", FACTS, 1, "gpt", output));
        }

        assertFalse(Files.exists(output));
        assertEquals(4, files().size());
    }

    @Test
    void recordsAFailedCall() throws IOException {
        ConditionDiscoveryPort port = question -> {
            throw new IllegalStateException("unreachable");
        };
        var command = new ConditionDiscoveryCommand(mapper, port, null);

        assertThrows(IllegalStateException.class,
                () -> command.discover("dossier", FACTS, 1, "gpt", folder.resolve("llm.json")));

        assertEquals(1, files().size());
    }
}
