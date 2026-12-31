package com.hope.trading.market_intelligence.application.research;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort;
import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort.Answer;
import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort.Condition;
import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort.Question;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One call of Story 0321: the context is a file written before, the answer is checked and written once. The context
 * holds no price. Every call leaves a file, also a refused or failed one.
 */
@Component
@ConditionalOnProperty(name = "research.conditions.discovery.enabled", havingValue = "true")
@Order(Integer.MAX_VALUE)
public final class ConditionDiscoveryCommand implements ApplicationRunner {
    private static final Set<String> CLAIMS = Set.of("WIDER", "NARROWER");

    private final ObjectMapper mapper;
    private final ConditionDiscoveryPort port;
    private final ConfigurableApplicationContext context;

    public ConditionDiscoveryCommand(ObjectMapper mapper, ConditionDiscoveryPort port,
                                     ConfigurableApplicationContext context) {
        this.mapper = mapper;
        this.port = port;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments arguments) throws Exception {
        JsonNode facts = mapper.readTree(path(arguments, "facts").toFile());
        List<String> names = List.of(mapper.treeToValue(facts.required("facts"), String[].class));
        discover(Files.readString(path(arguments, "dossier")), names, facts.required("count").asInt(),
                option(arguments, "model"), path(arguments, "output"));
        SpringApplication.exit(context, () -> 0);
    }

    void discover(String dossier, List<String> facts, int count, String model, Path output) throws IOException {
        if (Files.exists(output)) {
            throw new IllegalStateException("the hypotheses already exist, and are asked once: " + output);
        }
        Question question = new Question(UUID.randomUUID(), dossier, facts, count);
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("executionId", question.executionId());
        record.put("contextDigest", digest(dossier));
        record.put("facts", facts);
        Answer answer;
        try {
            answer = port.discover(question);
        } catch (RuntimeException error) {
            record.put("failure", error.getClass().getSimpleName() + ": " + error.getMessage());
            write(beside(output, question), record);
            throw error;
        }
        record.put("provider", answer.provider());
        record.put("model", answer.model());
        record.put("classification", answer.classification());
        record.put("contractVersion", answer.contractVersion());
        record.put("instruction", answer.instruction());
        record.put("invocationAt", answer.invocationAt());
        record.put("completionAt", answer.completionAt());
        String refusal = answer.refusal() != null ? answer.refusal() : refusal(answer, question, model);

        Map<String, Object> file = new LinkedHashMap<>();
        file.put("hypotheses", answer.draft().hypotheses());
        file.put("wishlist", answer.draft().wishlist());
        file.put("provenance", record);
        if (refusal != null) {
            record.put("refusal", refusal);
            write(beside(output, question), file);
            throw new IllegalStateException("answer refused: " + refusal);
        }
        write(output, file);
    }

    /** The AI Engine checks first. Java checks again, because it keeps the authority on what is recorded. */
    private static String refusal(Answer answer, Question question, String model) {
        if (!model.equals(answer.model())) {
            return "the model is " + answer.model() + " and not " + model;
        }
        if (answer.draft().hypotheses().size() != question.count()) {
            return "wrong number of hypotheses";
        }
        Set<String> seen = new HashSet<>();
        Set<String> identifiers = new HashSet<>();
        for (Condition item : answer.draft().hypotheses()) {
            Set<String> facts = new HashSet<>(item.facts());
            if (facts.isEmpty() || facts.size() > 2 || facts.size() != item.facts().size()
                    || !question.facts().containsAll(facts) || !CLAIMS.contains(item.claim())
                    || item.mechanism() == null || item.mechanism().isBlank()) {
                return "invalid hypothesis " + item.id();
            }
            if (!identifiers.add(item.id())
                    || !seen.add(facts.stream().sorted().toList() + item.claim())) {
                return "the same hypothesis or identifier twice: " + item.id();
            }
        }
        return null;
    }

    private void write(Path path, Object value) throws IOException {
        Files.writeString(path, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(value) + "\n");
    }

    private static Path beside(Path output, Question question) {
        return output.resolveSibling(output.getFileName() + ".refused-" + question.executionId() + ".json");
    }

    private static String digest(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Path path(ApplicationArguments arguments, String name) {
        return Path.of(option(arguments, name));
    }

    private static String option(ApplicationArguments arguments, String name) {
        String option = "research.conditions.discovery." + name;
        List<String> values = arguments.getOptionValues(option);
        if (values == null || values.size() != 1 || values.getFirst().isBlank()) {
            throw new IllegalArgumentException("required option: --" + option + "=<value>");
        }
        return values.getFirst();
    }
}
