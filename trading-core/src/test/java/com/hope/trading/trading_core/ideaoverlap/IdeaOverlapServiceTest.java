package com.hope.trading.trading_core.ideaoverlap;

import com.hope.trading.trading_core.dashboard.model.OpenPositionDashboardView;
import com.hope.trading.trading_core.helper.TradeType;
import com.hope.trading.trading_core.ideaoverlap.IdeaOverlap.*;
import com.hope.trading.trading_core.ideaoverlap.MarketLinksClient.*;
import com.hope.trading.trading_core.market_data.apiClient.MarketDataClient;
import com.hope.trading.trading_core.market_data.dto.MarketResponse;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class IdeaOverlapServiceTest {
    private static final Instant OBSERVED = Instant.parse("2026-12-29T10:00:00Z");

    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final MarketLinksClient marketLinks = mock(MarketLinksClient.class);
    private final IdeaOverlapService service = new IdeaOverlapService(marketData, marketLinks);
    private final List<MarketResponse> catalogue = new ArrayList<>();
    private final UUID euro = market("EUR/USD", "EUR", "USD");
    private final UUID pound = market("GBP/USD", "GBP", "USD");
    private final UUID franc = market("USD/CHF", "USD", "CHF");

    @Test
    void twoBuysOnLinkedMarketsGoTheSameWay() {
        links(link(euro, "0.8"));

        IdeaOverlap overlap = check(pound, Direction.LONG, position(euro, TradeType.BUY));

        assertThat(overlap.positionsObservedAt()).isEqualTo(OBSERVED);
        assertThat(overlap.idea()).isEqualTo(new Idea(pound, "GBP/USD", Direction.LONG));
        assertThat(overlap.linkedFrom()).isEqualByComparingTo("0.7");
        assertThat(overlap.positions()).containsExactly(new PositionOverlap("EUR/USD BUY", euro, "EUR/USD",
                Direction.LONG, null, Result.SAME_WAY, new BigDecimal("0.8"), 60, null, null));
    }

    @Test
    void combinesTheDirectionsWithTheSignOfTheLink() {
        links(link(euro, "0.8"), link(franc, "-0.9"));

        assertThat(results(Direction.LONG, TradeType.BUY)).containsExactly(Result.SAME_WAY, Result.OPPOSITE_WAY);
        assertThat(results(Direction.LONG, TradeType.SELL)).containsExactly(Result.OPPOSITE_WAY, Result.SAME_WAY);
        assertThat(results(Direction.SHORT, TradeType.BUY)).containsExactly(Result.OPPOSITE_WAY, Result.SAME_WAY);
        assertThat(results(Direction.SHORT, TradeType.SELL)).containsExactly(Result.SAME_WAY, Result.OPPOSITE_WAY);
    }

    @Test
    void recognisesTheSameMarketWithoutALink() {
        IdeaOverlap overlap = check(euro, Direction.SHORT,
                position(euro, TradeType.SELL), position(euro, TradeType.BUY));

        assertThat(overlap.positions()).extracting(PositionOverlap::result)
                .containsExactly(Result.SAME_MARKET_SAME_DIRECTION, Result.SAME_MARKET_OPPOSITE_DIRECTION);
        verifyNoInteractions(marketLinks);
    }

    @Test
    void givesTheValueOfAWeakLinkAndTheReasonOfAMissingOne() {
        UUID index = market("US30", "US30", "USD");
        links(new LinkTo(euro, new BigDecimal("0.4"), 60, false, null, null),
                new LinkTo(franc, null, null, false, "NOT_ENOUGH_COMMON_DAYS", null),
                new LinkTo(index, null, null, false, "OLD_DATA", index));

        List<PositionOverlap> positions = check(pound, Direction.LONG, position(euro, TradeType.BUY),
                position(franc, TradeType.BUY), position(index, TradeType.BUY)).positions();

        assertThat(positions).extracting(PositionOverlap::result, PositionOverlap::link, PositionOverlap::reason,
                PositionOverlap::problemMarket).containsExactly(
                tuple(Result.NO_STRONG_LINK, new BigDecimal("0.4"), null, null),
                tuple(Result.UNKNOWN, null, "NOT_ENOUGH_COMMON_DAYS", null),
                tuple(Result.UNKNOWN, null, "OLD_DATA", "US30"));
    }

    @Test
    void keepsThePositionsAndTheCurrenciesWhenTheLinksCannotBeRead() {
        when(marketLinks.linksTo(any(), any())).thenThrow(new IllegalStateException("down"));

        IdeaOverlap overlap = check(pound, Direction.LONG,
                position(euro, TradeType.BUY), position(pound, TradeType.BUY));

        assertThat(overlap.positions()).extracting(PositionOverlap::result, PositionOverlap::reason).containsExactly(
                tuple(Result.UNKNOWN, "LINKS_UNAVAILABLE"), tuple(Result.SAME_MARKET_SAME_DIRECTION, null));
        assertThat(overlap.assets()).contains(new AssetFlow("USD", AssetKind.CURRENCY, Flow.SELLS, 0, 2));
    }

    @Test
    void saysWhatTheIdeaAndThePositionsBuyAndSell() {
        UUID gold = market("XAU/USD", "XAU", "USD");
        UUID index = market("US30", "US30", "USD");
        links();

        List<AssetFlow> assets = check(pound, Direction.LONG, position(euro, TradeType.SELL),
                position(franc, TradeType.SELL), position(gold, TradeType.BUY),
                position(index, TradeType.SELL)).assets();

        assertThat(assets).containsExactly(
                new AssetFlow("GBP", AssetKind.CURRENCY, Flow.BUYS, 0, 0),
                // Bought with EUR/USD, sold with USD/CHF and gold. The index only gives its gains in dollars.
                new AssetFlow("USD", AssetKind.CURRENCY, Flow.SELLS, 1, 2),
                new AssetFlow("EUR", AssetKind.CURRENCY, null, 0, 1),
                new AssetFlow("CHF", AssetKind.CURRENCY, null, 1, 0),
                new AssetFlow("XAU", AssetKind.METAL, null, 1, 0),
                new AssetFlow("US30", AssetKind.OTHER, null, 0, 1));
    }

    @Test
    void anAccountWithoutAPositionGivesAnEmptyList() {
        IdeaOverlap overlap = check(euro, Direction.LONG);

        assertThat(overlap.positions()).isEmpty();
        assertThat(overlap.assets()).extracting(AssetFlow::asset).containsExactly("EUR", "USD");
        verifyNoInteractions(marketLinks);
    }

    @Test
    void namesThePositionsThatCannotBeCompared() {
        OpenPositionDashboardView withoutMarket = view("1", null, "GER40", TradeType.BUY, BigDecimal.ONE, null);
        OpenPositionDashboardView withoutQuantity = view("2", euro, "EUR/USD", TradeType.BUY, null, null);

        assertThat(check(pound, Direction.LONG, withoutMarket, withoutQuantity).positions())
                .extracting(PositionOverlap::result, PositionOverlap::reason, PositionOverlap::direction)
                .containsExactly(tuple(Result.UNKNOWN, "MARKET_NOT_FOUND", Direction.LONG),
                        tuple(Result.UNKNOWN, "POSITION_DIRECTION_UNKNOWN", null));
        verifyNoInteractions(marketLinks);
    }

    @Test
    void readsTheLinksOfTheNineMostRecentMarketsOnly() {
        List<OpenPositionDashboardView> positions = new ArrayList<>();
        for (int index = 0; index < 11; index++) {
            String name = "M" + index;
            positions.add(view(name, market(name, name, "USD"), name, TradeType.BUY, BigDecimal.ONE,
                    index == 0 ? null : OBSERVED.plusSeconds(index)));
        }
        when(marketLinks.linksTo(any(), any())).thenAnswer(call -> new LinksToMarket(pound, new BigDecimal("0.7"),
                call.<List<UUID>>getArgument(1).stream().map(id -> link(id, "0.9")).toList()));

        List<PositionOverlap> result = check(pound, Direction.LONG,
                positions.toArray(OpenPositionDashboardView[]::new)).positions();

        verify(marketLinks).linksTo(eq(pound), argThat(asked -> asked.size() == 9));
        assertThat(result.subList(0, 9)).allMatch(position -> position.result() == Result.SAME_WAY);
        assertThat(result.subList(9, 11)).extracting(PositionOverlap::positionId, PositionOverlap::reason)
                .containsExactly(tuple("M1", "TOO_MANY_MARKETS"), tuple("M0", "TOO_MANY_MARKETS"));
    }

    @Test
    void refusesAnUnknownMarket() {
        assertThatThrownBy(() -> check(UUID.randomUUID(), Direction.LONG))
                .isInstanceOf(IdeaMarketNotFoundException.class);
    }

    private List<Result> results(Direction direction, TradeType side) {
        return check(pound, direction, position(euro, side), position(franc, side)).positions().stream()
                .map(PositionOverlap::result).toList();
    }

    private IdeaOverlap check(UUID idea, Direction direction, OpenPositionDashboardView... positions) {
        when(marketData.findAll()).thenReturn(catalogue);
        return service.check(idea, direction, List.of(positions), OBSERVED);
    }

    private void links(LinkTo... links) {
        when(marketLinks.linksTo(eq(pound), any()))
                .thenReturn(new LinksToMarket(pound, new BigDecimal("0.7"), List.of(links)));
    }

    private static LinkTo link(UUID marketId, String value) {
        return new LinkTo(marketId, new BigDecimal(value), 60, true, null, null);
    }

    private UUID market(String symbol, String base, String quote) {
        UUID marketId = UUID.randomUUID();
        catalogue.add(MarketResponse.builder().marketId(marketId).symbol(symbol).baseAsset(base).quoteAsset(quote)
                .productType(InstrumentProductType.CFD).build());
        return marketId;
    }

    private OpenPositionDashboardView position(UUID marketId, TradeType side) {
        String symbol = catalogue.stream().filter(market -> market.getMarketId().equals(marketId))
                .findFirst().orElseThrow().getSymbol();
        return view(symbol + " " + side, marketId, symbol, side, BigDecimal.ONE, null);
    }

    private static OpenPositionDashboardView view(String id, UUID marketId, String symbol, TradeType side,
                                                  BigDecimal quantity, Instant openedAt) {
        return new OpenPositionDashboardView(id, null, marketId, symbol, side, quantity, null, null, null, null,
                null, null, null, null, null, null, null, false, openedAt, null, OBSERVED, null, null, null);
    }
}
