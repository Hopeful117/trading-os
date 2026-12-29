package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.adapter.marketdata.*;
import com.hope.trading.market_intelligence.application.reading.MarketLinks.*;
import com.hope.trading.market_intelligence.application.reading.MarketLinksCalculator.Series;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Says which currency leads and which markets move together (Story 0281). It creates and stores nothing. */
@Service
public class MarketLinksService {
    private static final Logger log = LoggerFactory.getLogger(MarketLinksService.class);
    static final int MIN_MARKETS = 2;
    static final int MAX_MARKETS = 10;
    /** Longer than a weekend with a holiday. */
    private static final Duration MAX_AGE = Duration.ofDays(4);
    private static final Duration HALF_DAY = Duration.ofHours(12);

    private final MarketDataClient marketData;
    private final MarketReadingService readings;
    private final DailyCandles daily;
    private final Clock clock;
    private final Duration timeLimit;

    @Autowired
    public MarketLinksService(MarketDataClient marketData, MarketReadingService readings, DailyCandles daily,
                              Clock clock) {
        this(marketData, readings, daily, clock, MarketsInTime.TIME_LIMIT);
    }

    MarketLinksService(MarketDataClient marketData, MarketReadingService readings, DailyCandles daily, Clock clock,
                       Duration timeLimit) {
        this.marketData = marketData;
        this.readings = readings;
        this.daily = daily;
        this.clock = clock;
        this.timeLimit = timeLimit;
    }

    private record Outcome(Series series, NotReadReason failure) { }

    public MarketLinks read(List<UUID> requested) {
        List<UUID> marketIds = requested.stream().distinct().toList();
        if (marketIds.size() < MIN_MARKETS || marketIds.size() > MAX_MARKETS) {
            throw new IllegalArgumentException(
                    "Between " + MIN_MARKETS + " and " + MAX_MARKETS + " markets are required");
        }
        Map<UUID, MarketResponse> found = catalogue(marketIds);
        Map<UUID, String> names = names(found.values());
        List<UUID> known = marketIds.stream().filter(found::containsKey).toList();
        Map<UUID, Outcome> outcomes = MarketsInTime.read("market-links", known, timeLimit, () -> {
            Map<UUID, MarketPriceSnapshotResponse> prices = MarketsInTime.prices(readings, known);
            return marketId -> outcome(found.get(marketId), names.get(marketId), prices.get(marketId));
        });

        List<Market> markets = new ArrayList<>();
        List<Series> series = new ArrayList<>();
        List<NotRead> notRead = new ArrayList<>();
        for (UUID marketId : marketIds) {
            Outcome outcome = outcomes.get(marketId);
            if (outcome != null && outcome.failure() == null) {
                series.add(outcome.series());
                markets.add(new Market(marketId, names.get(marketId), outcome.series().closes().lastKey()));
            } else {
                notRead.add(new NotRead(marketId, names.get(marketId),
                        problem(found.containsKey(marketId), outcome)));
            }
        }
        List<Link> links = new ArrayList<>();
        List<NotLinked> notCalculated = new ArrayList<>();
        for (int first = 0; first < series.size(); first++) {
            for (int second = first + 1; second < series.size(); second++) {
                MarketLinksCalculator.link(series.get(first), series.get(second), links, notCalculated);
            }
        }
        links.sort(Comparator.comparing((Link link) -> link.value().abs()).reversed());
        return new MarketLinks(clock.instant(), new Rules(MarketLinksCalculator.LINKED_FROM,
                MarketLinksCalculator.LINK_DAYS, MarketLinksCalculator.MINIMUM_LINK_DAYS,
                MarketLinksCalculator.MINIMUM_CURRENCIES, false),
                markets, MarketLinksCalculator.ranking(series), links, notCalculated, notRead);
    }

    /** The links of one market with the others, by identifier: two markets can have the same name (Story 0282). */
    public LinksToMarket readLinksTo(UUID marketId, List<UUID> requested) {
        List<UUID> others = requested.stream().distinct().filter(other -> !other.equals(marketId)).toList();
        if (others.isEmpty() || others.size() >= MAX_MARKETS) {
            throw new IllegalArgumentException("Between 1 and " + (MAX_MARKETS - 1) + " other markets are required");
        }
        List<UUID> marketIds = new ArrayList<>(others);
        marketIds.addFirst(marketId);
        Map<UUID, MarketResponse> found = catalogue(marketIds);
        // The links need the finished days only, not the prices of now.
        Map<UUID, Outcome> outcomes = MarketsInTime.read("market-links",
                marketIds.stream().filter(found::containsKey).toList(), timeLimit,
                () -> id -> outcome(found.get(id), id.toString(), null));

        Outcome market = outcomes.get(marketId);
        NotReadReason marketProblem = problem(found.containsKey(marketId), market);
        List<LinksToMarket.LinkTo> links = others.stream().map(other -> {
            if (marketProblem != null) return LinksToMarket.LinkTo.missing(other, marketProblem.name(), marketId);
            NotReadReason problem = problem(found.containsKey(other), outcomes.get(other));
            if (problem != null) return LinksToMarket.LinkTo.missing(other, problem.name(), other);
            List<Link> calculated = new ArrayList<>();
            List<NotLinked> notCalculated = new ArrayList<>();
            MarketLinksCalculator.link(market.series(), outcomes.get(other).series(), calculated, notCalculated);
            if (calculated.isEmpty()) {
                return LinksToMarket.LinkTo.missing(other, notCalculated.getFirst().reason().name(), null);
            }
            Link link = calculated.getFirst();
            return new LinksToMarket.LinkTo(other, link.value(), link.days(), link.linked(), null, null);
        }).toList();
        return new LinksToMarket(marketId, MarketLinksCalculator.LINKED_FROM, links);
    }

    private static NotReadReason problem(boolean known, Outcome outcome) {
        if (!known) return NotReadReason.UNKNOWN_MARKET;
        return outcome == null ? NotReadReason.TIME_LIMIT : outcome.failure();
    }

    private Map<UUID, MarketResponse> catalogue(List<UUID> marketIds) {
        try {
            return marketData.findMarketsByIds(marketIds).stream()
                    .collect(Collectors.toMap(MarketResponse::marketId, market -> market, (first, second) -> first));
        } catch (RuntimeException exception) {
            log.warn("Market links could not read the catalogue errorType={}", exception.getClass().getSimpleName());
            throw new MarketReadingException("MARKET_READING_UNAVAILABLE", "The markets cannot be read", 503);
        }
    }

    /** The same market can come from two providers, or from one provider as two products. */
    private static Map<UUID, String> names(Collection<MarketResponse> markets) {
        return markets.stream().collect(Collectors.toMap(MarketResponse::marketId, market -> {
            List<MarketResponse> same = markets.stream()
                    .filter(other -> other.symbol().equals(market.symbol())).toList();
            if (same.size() == 1) return market.symbol();
            boolean twoProducts = market.productType() != null
                    && same.stream().filter(other -> other.provider().equals(market.provider())).count() > 1;
            return market.symbol() + " (" + market.provider() + (twoProducts ? ", " + market.productType() : "") + ")";
        }));
    }

    private Outcome outcome(MarketResponse market, String name, MarketPriceSnapshotResponse snapshot) {
        List<OhlcResponse> candles;
        try {
            candles = daily.finished(market.marketId());
        } catch (RuntimeException exception) {
            log.warn("Market links could not read market={} errorType={} message={}",
                    market.marketId(), exception.getClass().getSimpleName(), exception.getMessage());
            return new Outcome(null, NotReadReason.CANDLES_UNAVAILABLE);
        }
        if (candles.isEmpty()) return new Outcome(null, NotReadReason.CANDLES_UNAVAILABLE);
        Instant lastClose = candles.getLast().closeTime();
        if (lastClose.plus(MAX_AGE).isBefore(clock.instant())) return new Outcome(null, NotReadReason.OLD_DATA);

        NavigableMap<LocalDate, Double> closes = new TreeMap<>();
        // The middle of a day gives its date: a candle that opens on Sunday evening is the one of Monday.
        candles.forEach(candle -> closes.put(
                candle.openTime().plus(HALF_DAY).atZone(ZoneOffset.UTC).toLocalDate(), candle.close().doubleValue()));
        BigDecimal price = snapshot == null || snapshot.occurredAt() == null
                || !snapshot.occurredAt().isAfter(lastClose) ? null : price(snapshot);
        return new Outcome(new Series(name, Currencies.normalized(market.baseAsset()),
                Currencies.normalized(market.quoteAsset()), closes, price == null ? null : price.doubleValue(),
                price == null ? null : snapshot.occurredAt()), null);
    }

    /** The middle of the quote is steadier than the last price, which can be old on a quiet market. */
    private static BigDecimal price(MarketPriceSnapshotResponse snapshot) {
        if (positive(snapshot.bid()) && positive(snapshot.ask())) {
            return snapshot.bid().add(snapshot.ask()).divide(BigDecimal.valueOf(2));
        }
        return positive(snapshot.lastPrice()) ? snapshot.lastPrice() : null;
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }
}
