package com.hope.trading.market_intelligence.adapter.marketdata;

import com.hope.trading.market_intelligence.domain.trendcontext.*;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Component
public class TrendContextInputMapper {
    private static final String SOURCE_ID = "sourceId";

    public TrendContextAssessmentInput map(
            Map<TrendContextRole, List<OhlcResponse>> responsesByRole,
            TrendContextProfile profile,
            Instant assessmentAt,
            Instant cutOffAt,
            String ruleVersion
    ) {
        return map(responsesByRole, profile, assessmentAt, cutOffAt, ruleVersion, false);
    }

    /** Like {@code map}, but a timeframe without candles is kept as an empty one instead of being refused. */
    public TrendContextAssessmentInput mapAvailable(
            Map<TrendContextRole, List<OhlcResponse>> responsesByRole,
            TrendContextProfile profile,
            Instant assessmentAt,
            Instant cutOffAt,
            String ruleVersion
    ) {
        return map(responsesByRole, profile, assessmentAt, cutOffAt, ruleVersion, true);
    }

    private TrendContextAssessmentInput map(
            Map<TrendContextRole, List<OhlcResponse>> responsesByRole,
            TrendContextProfile profile,
            Instant assessmentAt,
            Instant cutOffAt,
            String ruleVersion,
            boolean keepEmptyRoles
    ) {
        Objects.requireNonNull(responsesByRole, "responsesByRole is required");
        Objects.requireNonNull(profile, "profile is required");
        Objects.requireNonNull(assessmentAt, "assessmentAt is required");
        Objects.requireNonNull(cutOffAt, "cutOffAt is required");
        Objects.requireNonNull(ruleVersion, "ruleVersion is required");

        UUID marketId = null;
        String provider = null;
        String symbol = null;
        EnumMap<TrendContextRole, TrendContextRoleSeries> roleSeries =
                new EnumMap<>(TrendContextRole.class);

        for (TrendContextRole role : TrendContextRole.values()) {
            if (keepEmptyRoles && isEmpty(responsesByRole.get(role))) {
                continue;
            }
            MappingState state = new MappingState(marketId, provider, symbol);
            RoleMappingResult mapping = mapRoleIfPresent(
                    role, responsesByRole.get(role), profile.roles().get(role),
                    state, assessmentAt, cutOffAt);
            if (mapping == null) {
                continue;
            }
            marketId = mapping.marketId();
            provider = mapping.provider();
            symbol = mapping.symbol();
            roleSeries.put(role, mapping.series());
        }

        if (marketId == null || provider == null || symbol == null) {
            throw new IllegalArgumentException("No Trend Context market evidence supplied");
        }
        SourceIdentity identity = new SourceIdentity(marketId, provider, symbol);
        if (keepEmptyRoles) {
            for (TrendContextRoleDefinition definition : profile.roles().values()) {
                roleSeries.computeIfAbsent(definition.role(), role -> emptySeries(
                        definition, identity, assessmentAt, cutOffAt));
            }
        }
        return TrendContextAssessmentInput.accept(new TrendContextAssessmentInput.Values(
                marketId, provider, symbol, assessmentAt, cutOffAt,
                profile, ruleVersion, roleSeries));
    }

    private static boolean isEmpty(List<OhlcResponse> responses) {
        return responses == null || responses.isEmpty();
    }

    private static TrendContextRoleSeries emptySeries(TrendContextRoleDefinition definition,
            SourceIdentity identity, Instant assessmentAt, Instant cutOffAt) {
        return TrendContextRoleSeries.of(new TrendContextRoleSeries.Values(
                definition.role(), definition.interval(), List.of(), List.of(), List.of(),
                new TrendContextSourceReference(
                        "market-data", identity.provider(), identity.marketId(), identity.symbol(),
                        definition.role(), definition.interval(), null, null, null, assessmentAt,
                        "market-data:" + identity.provider() + ":" + identity.symbol() + ":"
                                + definition.interval(), ""),
                new TrendContextFreshness(definition.intervalDuration(), null, null, assessmentAt,
                        assessmentAt, true, false),
                cutOffAt));
    }

    private RoleMappingResult mapRoleIfPresent(TrendContextRole role,
            List<OhlcResponse> responses, TrendContextRoleDefinition definition,
            MappingState state, Instant assessmentAt,
            Instant cutOffAt) {
        if (responses == null || responses.isEmpty()) {
            if (definition != null && definition.required()) {
                throw new IllegalArgumentException("Missing required role: " + role);
            }
            return null;
        }
        if (definition == null) {
            throw new IllegalArgumentException("Role is not configured: " + role);
        }
        SourceIdentity identity = validateResponses(role, responses, definition,
                state.marketId(), state.provider(), state.symbol());
        RoleMapping mapping = mapRole(
                role, responses, definition, responseMarketId(responses), assessmentAt, cutOffAt);
        return new RoleMappingResult(mapping.series(), identity.marketId(), identity.provider(), identity.symbol());
    }

    private SourceIdentity validateResponses(TrendContextRole role, List<OhlcResponse> responses,
            TrendContextRoleDefinition definition, UUID marketId, String provider, String symbol) {
        UUID resolvedMarketId = marketId;
        String resolvedProvider = provider;
        String resolvedSymbol = symbol;
        for (OhlcResponse response : responses) {
            if (!definition.interval().equals(normalize(response.interval()))) {
                throw new IllegalArgumentException("Role interval mismatch: " + role);
            }
            if (resolvedMarketId == null) {
                resolvedMarketId = response.marketId();
            }
            if (resolvedProvider == null) {
                resolvedProvider = response.provider();
            }
            if (resolvedSymbol == null) {
                resolvedSymbol = response.symbol();
            }
            if (!Objects.equals(resolvedMarketId, response.marketId())
                    || !Objects.equals(resolvedProvider, response.provider())
                    || !Objects.equals(resolvedSymbol, response.symbol())) {
                throw new IllegalArgumentException("Market source identity mismatch");
            }
        }
        return new SourceIdentity(resolvedMarketId, resolvedProvider, resolvedSymbol);
    }

    private RoleMapping mapRole(
            TrendContextRole role,
            List<OhlcResponse> responses,
            TrendContextRoleDefinition definition,
            UUID marketId,
            Instant assessmentAt,
            Instant cutOffAt
    ) {
        List<OhlcResponse> sorted = responses.stream()
                .sorted(Comparator.comparing(OhlcResponse::openTime)
                        .thenComparing(OhlcResponse::closeTime)
                        .thenComparing(value -> required(value.sourceId(), SOURCE_ID)))
                .toList();
        List<OhlcResponse> deduplicated = new ArrayList<>();
        for (OhlcResponse response : sorted) {
            OhlcResponse previous = deduplicated.stream()
                    .filter(value -> value.openTime().equals(response.openTime()))
                    .findFirst().orElse(null);
            if (previous == null) {
                deduplicated.add(response);
            } else if (!sameEvidence(previous, response)) {
                throw new IllegalArgumentException(
                        "Conflicting OHLC duplicate at " + response.openTime());
            }
        }

        List<TrendContextCandle> candles = deduplicated.stream()
                .map(this::toCandle)
                .toList();
        List<String> exclusions = new ArrayList<>();
        List<TrendContextGapFinding> gaps = new ArrayList<>();
        for (TrendContextCandle candle : candles) {
            if (candle.synthetic()) {
                exclusions.add(candle.sourceId() + ":SYNTHETIC_DATA_EXCLUDED");
                gaps.add(new TrendContextGapFinding(
                        role, "SYNTHETIC_DATA_EXCLUDED", candle.openTime(),
                        candle.closeTime(), "Synthetic normalized candle excluded"));
            }
            if (!candle.closed()) {
                exclusions.add(candle.sourceId() + ":OPEN_CANDLE_EXCLUDED");
            }
            if (candle.closeTime().isAfter(cutOffAt)) {
                exclusions.add(candle.sourceId() + ":CUTOFF_EXCLUDED");
            }
        }
        TrendContextSourceReference source = sourceReference(role, definition, marketId, candles);
        List<TrendContextCandle> eligible = candles.stream()
                .filter(value -> value.closed() && !value.synthetic()
                        && !value.closeTime().isAfter(cutOffAt))
                .toList();
        TrendContextFreshness freshness = new TrendContextFreshness(
                definition.intervalDuration(),
                eligible.stream().map(TrendContextCandle::closeTime)
                        .max(Comparator.naturalOrder()).orElse(null),
                candles.stream().map(TrendContextCandle::sourceOccurredAt)
                        .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null),
                candles.stream().map(TrendContextCandle::fetchedAt)
                        .max(Comparator.naturalOrder()).orElseThrow(),
                assessmentAt,
                true,
                !eligible.isEmpty());
        return new RoleMapping(TrendContextRoleSeries.of(new TrendContextRoleSeries.Values(
                role, definition.interval(), candles, exclusions, gaps,
                source, freshness, cutOffAt)));
    }

    private TrendContextCandle toCandle(OhlcResponse response) {
        return new TrendContextCandle(
                required(response.provider(), "provider"),
                required(response.symbol(), "symbol"),
                normalize(response.interval()),
                Objects.requireNonNull(response.openTime(), "openTime is required"),
                Objects.requireNonNull(response.closeTime(), "closeTime is required"),
                response.open(), response.high(), response.low(), response.close(),
                response.volume(), response.closed(), response.synthetic(),
                required(response.sourceId(), SOURCE_ID), response.occurredAt(),
                Objects.requireNonNull(response.fetchedAt(), "fetchedAt is required"),
                response.observationId(), response.capturedAt(), response.knownAt(),
                response.observationFingerprint(), response.normalizationVersion(), response.origin());
    }

    private TrendContextSourceReference sourceReference(
            TrendContextRole role,
            TrendContextRoleDefinition definition,
            UUID marketId,
            List<TrendContextCandle> candles
    ) {
        TrendContextCandle first = candles.getFirst();
        TrendContextCandle last = candles.getLast();
        return new TrendContextSourceReference(
                "market-data", first.provider(), marketId, first.symbol(),
                role, definition.interval(), first.openTime(), last.openTime(),
                candles.stream().map(TrendContextCandle::sourceOccurredAt)
                        .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null),
                candles.stream().map(TrendContextCandle::fetchedAt)
                        .max(Comparator.naturalOrder()).orElseThrow(),
                "market-data:" + first.provider() + ":" + first.symbol() + ":" + definition.interval(),
                "");
    }

    private UUID responseMarketId(List<OhlcResponse> responses) {
        return Objects.requireNonNull(responses.getFirst().marketId(), "marketId is required");
    }

    private boolean sameEvidence(OhlcResponse first, OhlcResponse second) {
        return Objects.equals(first.marketId(), second.marketId())
                && Objects.equals(first.provider(), second.provider())
                && Objects.equals(first.symbol(), second.symbol())
                && Objects.equals(first.interval(), second.interval())
                && Objects.equals(first.openTime(), second.openTime())
                && Objects.equals(first.closeTime(), second.closeTime())
                && Objects.equals(first.open(), second.open())
                && Objects.equals(first.high(), second.high())
                && Objects.equals(first.low(), second.low())
                && Objects.equals(first.close(), second.close())
                && Objects.equals(first.volume(), second.volume())
                && Objects.equals(first.vwap(), second.vwap())
                && Objects.equals(first.trades(), second.trades())
                && first.closed() == second.closed()
                && first.synthetic() == second.synthetic()
                && Objects.equals(first.occurredAt(), second.occurredAt())
                && Objects.equals(required(first.sourceId(), SOURCE_ID),
                        required(second.sourceId(), SOURCE_ID))
                && Objects.equals(first.fetchedAt(), second.fetchedAt())
                && Objects.equals(first.observationId(), second.observationId())
                && Objects.equals(first.capturedAt(), second.capturedAt())
                && Objects.equals(first.knownAt(), second.knownAt())
                && Objects.equals(first.observationFingerprint(), second.observationFingerprint())
                && Objects.equals(first.normalizationVersion(), second.normalizationVersion())
                && Objects.equals(first.origin(), second.origin())
                && Objects.equals(normalize(first.interval()), normalize(second.interval()));
    }

    private static String normalize(String value) {
        return required(value, "interval").toUpperCase();
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field + " is required");
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value.trim();
    }

    private record RoleMapping(TrendContextRoleSeries series) {
    }

    private record RoleMappingResult(TrendContextRoleSeries series, UUID marketId,
                                     String provider, String symbol) {
    }

    private record SourceIdentity(UUID marketId, String provider, String symbol) {
    }

    private record MappingState(UUID marketId, String provider, String symbol) {
    }
}
