package com.hope.trading.market_intelligence.application.reading;

import com.hope.trading.market_intelligence.application.reading.MarketLinks.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * The ranking of the currencies and the links between markets. The moves are logarithms: a rise and the opposite fall
 * have the same size, so the order of the names in a pair does not change the result.
 */
final class MarketLinksCalculator {
    static final BigDecimal LINKED_FROM = new BigDecimal("0.7");
    static final int LINK_DAYS = 60;
    static final int MINIMUM_LINK_DAYS = 40;
    static final int MINIMUM_CURRENCIES = 3;
    static final List<Integer> PERIODS = List.of(1, 5, 20);
    private static final String DOLLAR = "USD";

    private MarketLinksCalculator() { }

    /** The closes of the finished days. The price is absent when nothing is more recent than the last close. */
    record Series(String name, String base, String quote, NavigableMap<LocalDate, Double> closes,
                  Double price, Instant priceAt) { }

    static Ranking ranking(List<Series> markets) {
        Map<String, Series> pairs = new LinkedHashMap<>();
        List<LeftOut> leftOut = new ArrayList<>();
        for (Series market : markets) {
            String other = DOLLAR.equals(market.base()) ? market.quote() : market.base();
            if (!Currencies.isCurrency(market.base()) || !Currencies.isCurrency(market.quote())
                    || market.base().equals(market.quote())) {
                leftOut.add(new LeftOut(market.name(), LeftOutReason.NOT_A_CURRENCY_PAIR));
            } else if (!DOLLAR.equals(market.base()) && !DOLLAR.equals(market.quote())) {
                leftOut.add(new LeftOut(market.name(), LeftOutReason.NO_DOLLAR_IN_THE_PAIR));
            } else if (pairs.putIfAbsent(other, market) != null) {
                leftOut.add(new LeftOut(market.name(), LeftOutReason.CURRENCY_ALREADY_READ));
            }
        }
        List<String> used = pairs.values().stream().map(Series::name).toList();
        if (pairs.size() + 1 < MINIMUM_CURRENCIES) {
            return new Ranking(RankingProblem.NOT_ENOUGH_CURRENCIES, null, null, used, leftOut, List.of());
        }
        boolean now = pairs.values().stream().allMatch(pair -> pair.price() != null);
        List<LocalDate> days = commonDays(pairs.values());
        int longest = PERIODS.getLast() + (now ? 0 : 1);
        if (days.size() < longest) {
            return new Ranking(RankingProblem.NOT_ENOUGH_DAYS, null, null, used, leftOut, List.of());
        }
        List<Period> periods = new ArrayList<>();
        for (int length : PERIODS) {
            LocalDate since = days.get(days.size() - length - (now ? 0 : 1));
            Map<String, Double> againstDollar = new LinkedHashMap<>();
            againstDollar.put(DOLLAR, 0.0);
            pairs.forEach((currency, pair) -> {
                double end = now ? pair.price() : pair.closes().get(days.getLast());
                double move = Math.log(end / pair.closes().get(since));
                againstDollar.put(currency, DOLLAR.equals(pair.quote()) ? move : -move);
            });
            periods.add(new Period(length, since, againstTheOthers(againstDollar)));
        }
        Instant oldest = now ? pairs.values().stream().map(Series::priceAt).min(Comparator.naturalOrder()).orElseThrow()
                : null;
        return new Ranking(null, now ? PeriodEnd.NOW : PeriodEnd.LAST_FINISHED_DAY, oldest, used, leftOut, periods);
    }

    private static List<CurrencyChange> againstTheOthers(Map<String, Double> moves) {
        double sum = moves.values().stream().mapToDouble(Double::doubleValue).sum();
        return moves.entrySet().stream().map(entry -> {
            double others = (sum - entry.getValue()) / (moves.size() - 1);
            return new CurrencyChange(entry.getKey(), rounded(Math.expm1(entry.getValue() - others) * 100));
        }).sorted(Comparator.comparing(CurrencyChange::changePercent).reversed()
                .thenComparing(CurrencyChange::currency)).toList();
    }

    static void link(Series first, Series second, List<Link> links, List<NotLinked> notCalculated) {
        List<LocalDate> days = commonDays(List.of(first, second));
        days = days.subList(Math.max(0, days.size() - LINK_DAYS - 1), days.size());
        int moves = Math.max(0, days.size() - 1);
        if (moves < MINIMUM_LINK_DAYS) {
            notCalculated.add(new NotLinked(first.name(), second.name(), moves, NotLinkedReason.NOT_ENOUGH_COMMON_DAYS));
            return;
        }
        double[] a = moves(first, days);
        double[] b = moves(second, days);
        double meanA = Arrays.stream(a).average().orElseThrow();
        double meanB = Arrays.stream(b).average().orElseThrow();
        double together = 0;
        double squaresA = 0;
        double squaresB = 0;
        for (int index = 0; index < moves; index++) {
            together += (a[index] - meanA) * (b[index] - meanB);
            squaresA += (a[index] - meanA) * (a[index] - meanA);
            squaresB += (b[index] - meanB) * (b[index] - meanB);
        }
        if (squaresA == 0 || squaresB == 0) {
            notCalculated.add(new NotLinked(first.name(), second.name(), moves, NotLinkedReason.NO_MOVE));
            return;
        }
        BigDecimal value = rounded(together / Math.sqrt(squaresA * squaresB));
        links.add(new Link(first.name(), second.name(), value, moves, value.abs().compareTo(LINKED_FROM) >= 0));
    }

    private static double[] moves(Series market, List<LocalDate> days) {
        double[] moves = new double[days.size() - 1];
        for (int index = 0; index < moves.length; index++) {
            moves[index] = Math.log(market.closes().get(days.get(index + 1)) / market.closes().get(days.get(index)));
        }
        return moves;
    }

    private static List<LocalDate> commonDays(Collection<Series> markets) {
        NavigableSet<LocalDate> days = null;
        for (Series market : markets) {
            if (days == null) days = new TreeSet<>(market.closes().keySet());
            else days.retainAll(market.closes().keySet());
        }
        return days == null ? List.of() : List.copyOf(days);
    }

    private static BigDecimal rounded(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}
