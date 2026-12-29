package com.hope.trading.trading_core.ideaoverlap;

import com.hope.trading.trading_core.dashboard.model.OpenPositionDashboardView;
import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.ideaoverlap.IdeaOverlap.*;
import com.hope.trading.trading_core.ideaoverlap.MarketLinksClient.LinkTo;
import com.hope.trading.trading_core.ideaoverlap.MarketLinksClient.LinksToMarket;
import com.hope.trading.trading_core.market_data.apiClient.MarketDataClient;
import com.hope.trading.trading_core.market_data.dto.MarketResponse;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Compares an idea with the open positions. It refuses no idea and changes no risk rule (Story 0282). */
@Service
@RequiredArgsConstructor
@Slf4j
public class IdeaOverlapService {
    /** Market Intelligence reads ten markets at most, the one of the idea included. */
    static final int MAX_OTHER_MARKETS = 9;
    private static final Set<String> METALS = Set.of("XAU", "XAG", "XPT", "XPD");
    /** Apart from a few regional currencies, the codes that start with X are metals, funds or tests. */
    private static final Set<String> CURRENCIES = Currency.getAvailableCurrencies().stream()
            .map(Currency::getCurrencyCode)
            .filter(code -> !code.startsWith("X") || Set.of("XAF", "XCD", "XOF", "XPF").contains(code))
            .collect(Collectors.toUnmodifiableSet());

    private final MarketDataClient marketData;
    private final MarketLinksClient marketLinks;

    public IdeaOverlap check(UUID marketId, Direction direction, List<OpenPositionDashboardView> openPositions,
                             Instant positionsObservedAt) {
        Map<UUID, MarketResponse> markets = marketData.findAll().stream()
                .collect(Collectors.toMap(MarketResponse::getMarketId, Function.identity(), (first, second) -> first));
        MarketResponse ideaMarket = markets.get(marketId);
        if (ideaMarket == null) throw new IdeaMarketNotFoundException();

        // The broker does not always give the opening time: these positions keep the order of the account, at the end.
        List<OpenPositionDashboardView> positions = openPositions.stream()
                .sorted(Comparator.comparing(OpenPositionDashboardView::openedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        List<UUID> others = positions.stream()
                .filter(position -> direction(position) != null)
                .map(OpenPositionDashboardView::marketId)
                .filter(other -> other != null && !other.equals(marketId))
                .distinct().toList();
        List<UUID> asked = others.stream().limit(MAX_OTHER_MARKETS).toList();
        LinksToMarket links = links(marketId, asked);

        return new IdeaOverlap(positionsObservedAt, new Idea(marketId, ideaMarket.getSymbol(), direction),
                links == null ? null : links.linkedFrom(),
                positions.stream().map(position -> overlap(position, marketId, direction, asked, links, markets)).toList(),
                assets(ideaMarket, direction, positions, markets));
    }

    /** Null when no link is needed, or when the links cannot be read. */
    private LinksToMarket links(UUID marketId, List<UUID> others) {
        if (others.isEmpty()) return null;
        try {
            return marketLinks.linksTo(marketId, others);
        } catch (RuntimeException exception) {
            log.warn("Idea overlap could not read the market links errorType={}", exception.getClass().getSimpleName());
            return null;
        }
    }

    private static PositionOverlap overlap(OpenPositionDashboardView position, UUID ideaMarketId, Direction idea,
                                           List<UUID> asked, LinksToMarket links, Map<UUID, MarketResponse> markets) {
        Direction direction = direction(position);
        if (direction == null) return unknown(position, null, "POSITION_DIRECTION_UNKNOWN", null);
        if (position.marketId() == null) return unknown(position, direction, "MARKET_NOT_FOUND", position.symbol());
        if (position.marketId().equals(ideaMarketId)) {
            return result(position, direction, direction == idea
                    ? Result.SAME_MARKET_SAME_DIRECTION : Result.SAME_MARKET_OPPOSITE_DIRECTION, null, null);
        }
        if (!asked.contains(position.marketId())) return unknown(position, direction, "TOO_MANY_MARKETS", null);
        LinkTo link = links == null || links.links() == null ? null : links.links().stream()
                .filter(candidate -> position.marketId().equals(candidate.marketId())).findFirst().orElse(null);
        if (link == null) return unknown(position, direction, "LINKS_UNAVAILABLE", null);
        if (link.value() == null) {
            MarketResponse problem = markets.get(link.problemMarketId());
            return unknown(position, direction, link.reason(), problem == null ? null : problem.getSymbol());
        }
        if (!link.linked()) return result(position, direction, Result.NO_STRONG_LINK, link.value(), link.days());
        // Two buys on markets that move together repeat one move. So do a buy and a sell on opposite markets.
        boolean sameWay = (direction == idea) == (link.value().signum() > 0);
        return result(position, direction, sameWay ? Result.SAME_WAY : Result.OPPOSITE_WAY, link.value(), link.days());
    }

    private static PositionOverlap result(OpenPositionDashboardView position, Direction direction, Result result,
                                          BigDecimal link, Integer days) {
        return new PositionOverlap(position.positionId(), position.marketId(), position.symbol(), direction,
                position.openedAt(), result, link, days, null, null);
    }

    private static PositionOverlap unknown(OpenPositionDashboardView position, Direction direction, String reason,
                                           String problemMarket) {
        return new PositionOverlap(position.positionId(), position.marketId(), position.symbol(), direction,
                position.openedAt(), Result.UNKNOWN, null, null, reason, problemMarket);
    }

    /** A position without a quantity has no proven direction. */
    private static Direction direction(OpenPositionDashboardView position) {
        if (position.side() == null || position.quantity() == null || position.quantity().signum() == 0) return null;
        return position.side() == TradeType.BUY ? Direction.LONG : Direction.SHORT;
    }

    private static List<AssetFlow> assets(MarketResponse ideaMarket, Direction ideaDirection,
                                          List<OpenPositionDashboardView> positions,
                                          Map<UUID, MarketResponse> markets) {
        Map<String, Flow> idea = flows(ideaMarket, ideaDirection);
        Map<String, Integer> buying = new HashMap<>();
        Map<String, Integer> selling = new HashMap<>();
        Set<String> assets = new LinkedHashSet<>(idea.keySet());
        for (OpenPositionDashboardView position : positions) {
            MarketResponse market = markets.get(position.marketId());
            Direction direction = direction(position);
            if (market == null || direction == null) continue;
            flows(market, direction).forEach((asset, flow) -> {
                assets.add(asset);
                (flow == Flow.BUYS ? buying : selling).merge(asset, 1, Integer::sum);
            });
        }
        return assets.stream().map(asset -> new AssetFlow(asset, kind(asset), idea.get(asset),
                buying.getOrDefault(asset, 0), selling.getOrDefault(asset, 0))).toList();
    }

    private static Map<String, Flow> flows(MarketResponse market, Direction direction) {
        Map<String, Flow> flows = new LinkedHashMap<>();
        String base = normalized(market.getBaseAsset());
        if (base.isEmpty()) base = normalized(market.getSymbol());
        flows.put(base, direction == Direction.LONG ? Flow.BUYS : Flow.SELLS);
        String quote = normalized(market.getQuoteAsset());
        // The currency of an index CFD is only the one of its gains: the position does not sell it.
        boolean exchanged = kind(base) != AssetKind.OTHER || market.getProductType() != InstrumentProductType.CFD;
        if (exchanged && !quote.isEmpty()) {
            flows.put(quote, direction == Direction.LONG ? Flow.SELLS : Flow.BUYS);
        }
        return flows;
    }

    private static AssetKind kind(String asset) {
        if (METALS.contains(asset)) return AssetKind.METAL;
        return CURRENCIES.contains(asset) ? AssetKind.CURRENCY : AssetKind.OTHER;
    }

    private static String normalized(String asset) {
        return asset == null ? "" : asset.trim().toUpperCase(Locale.ROOT);
    }
}
