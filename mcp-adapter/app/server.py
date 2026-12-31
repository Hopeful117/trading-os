from __future__ import annotations

import json
from datetime import datetime, timezone
from typing import Annotated, Literal
from uuid import UUID, uuid4

from mcp.server import MCPServer
from pydantic import AwareDatetime, Field

from app.client import GatewayClientError, client_from_environment, web_url
from app.plan_decision import decide_trade_plan
from app.plan_preparation import (PREPARATION_TIMEOUT_SECONDS, Price, RiskAmount, plain_number,
                                  prepare_trade_plan)


mcp = MCPServer("trading-os-research")

# The price and the candles of three timeframes may all have to come from the broker.
MARKET_READING_TIMEOUT = 30.0
# Trading OS answers after 25 seconds at most, with the markets it could read.
MARKET_COMPARISON_TIMEOUT = 40.0
# The positions are read first, then the markets, which can take as long as a comparison.
OPEN_POSITIONS_TIMEOUT = 60.0


def _safe_get(path: str, params: dict[str, object] | None = None, **options: float) -> str:
    try:
        return client_from_environment().get(path, params, **options)
    except GatewayClientError as error:
        return json.dumps(error.as_dict())


def _safe_post(path: str, payload: dict[str, object], idempotency_key: str) -> str:
    try:
        return client_from_environment().post(path, payload, idempotency_key)
    except GatewayClientError as error:
        return json.dumps(error.as_dict())


def _order_error(error: GatewayClientError) -> GatewayClientError:
    """Without a clear refusal, the order may have reached the broker (ADR-108)."""
    lost = error.status is None or error.status < 400 or error.status >= 500 or error.status == 408
    unexplained_conflict = error.status == 409 and error.next_step is None
    if not lost and not unexplained_conflict:
        return error
    return GatewayClientError(
        "Le résultat de l'ordre est inconnu : il a peut-être été envoyé au broker. "
        "Vérifie-le avant toute autre action.",
        code=error.code, status=error.status, correlation_id=error.correlation_id, next_step="CHECK_OUTCOME",
        next_action="Read get_trade_execution_authorization_status, then get_trade_execution_status when it gives "
                    "an execution. Never send this request again before the outcome is known.",
        reasons=error.reasons)


@mcp.tool()
def list_markets(
    instrument: Annotated[str | None, Field(description="Optional canonical or provider instrument filter.")] = None,
) -> str:
    """List canonical markets through the public Trading OS Gateway."""
    return _safe_get(
        "/api/v1/markets", {"instrument": instrument} if instrument is not None else None
    )


@mcp.tool()
def get_active_scan(scan_id: Annotated[UUID, Field(description="Trading OS active scan UUID.")]) -> str:
    """Read an authorized active-scan projection without starting or changing a scan."""
    return _safe_get(f"/api/v1/intelligence/scans/{scan_id}")


@mcp.tool()
def start_market_scan(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID used for scan context.")],
    objective: Annotated[str, Field(min_length=1, max_length=500, description="Bounded scan objective.")],
    market_ids: Annotated[list[UUID], Field(min_length=1, max_length=50, description="Explicit canonical market UUIDs to scan.")],
    idempotency_key: Annotated[str, Field(min_length=1, max_length=200, description="Stable key reused only when retrying the same scan request.")],
    tradeability_evidence_profile: Annotated[
        Literal["UNSUPPORTED", "FOREX_QUOTE_BASIC", "LEVEL_II_REQUIRED"],
        Field(description="Explicit tradeability evidence contract for the scan."),
    ] = "FOREX_QUOTE_BASIC",
) -> str:
    """Start an authorized Market Intelligence scan; this never creates a Trade Plan or executes an order."""
    if len(set(market_ids)) != len(market_ids):
        raise ValueError("market_ids must contain distinct UUIDs")
    try:
        account = json.loads(client_from_environment().get(
            f"/api/v1/agent/broker-accounts/{broker_account_id}/trading-account"))
    except GatewayClientError as error:
        return json.dumps(error.as_dict())
    trading_account_id = account.get("accountId")
    if not isinstance(trading_account_id, str):
        raise ValueError("Authorized broker account has no Trading OS account")
    return _safe_post(
        "/api/v1/intelligence/scans",
        {
            "accountId": trading_account_id,
            "brokerAccountId": str(broker_account_id),
            "objective": objective,
            "requestedMarketIds": [str(value) for value in market_ids],
            "scopeMode": "SELECTED",
            "tradeabilityEvidenceProfile": tradeability_evidence_profile,
        },
        idempotency_key,
    )


@mcp.tool()
def compare_markets(
    market_ids: Annotated[list[UUID], Field(min_length=1, max_length=10,
                                            description="Trading OS market UUIDs, from list_markets.")],
) -> str:
    """Compare several markets and say which ones are in a known situation, and why. Use it when the trader looks for
    an idea, then read_market on the market they pick. It creates and stores nothing.

    The situations are a pullback in a trend, an aligned trend, a near level, a break of structure and a near high or
    low of the previous day or week. They sort what to look at. Nobody measured whether they come before a gain:
    never present them as a signal, a ranking or a probability. The order of the markets has no meaning. Tell the
    trader the warnings, and that nothing stands out when it is the case. For the markets not read because of
    TIME_LIMIT, call again with the same list. Two markets can have the same symbol: name them with their productType,
    from list_markets. A break of structure ends when a candle closes back across its level; before that, compare the
    level with the price, and say it when the price is already back on the other side."""
    return _safe_get("/api/v1/intelligence/market-comparison",
                     {"marketIds": [str(market_id) for market_id in market_ids]},
                     timeout_seconds=MARKET_COMPARISON_TIMEOUT)


@mcp.tool()
def read_market_links(
    market_ids: Annotated[list[UUID], Field(min_length=2, max_length=10,
                                            description="Trading OS market UUIDs, from list_markets.")],
) -> str:
    """Say which currency is strong or weak, and which markets move together. Use it to choose where to look, and to
    tell the trader when two ideas are nearly the same one. It creates and stores nothing.

    currencies ranks each currency against the average of the others over the current day, 5 days and 20 days, from the
    strongest. It needs three currencies: give all the pairs with the dollar. With a problem, give the reason and no
    ranking of your own. When until is LAST_FINISHED_DAY, the current day is not included: say so. links go from -1,
    opposite moves, to 1, moves together, over the last 60 days; linked marks 0.7 or more in either direction. Two
    buys on linked markets, or a buy and a sell on opposite ones, repeat one risk. A link can change at any time.
    These are facts calculated from past prices, and nobody measured whether they come before a gain: never present
    them as a signal, or as advice to buy the strong currency and sell the weak one. It does not read the positions of
    the account: check_idea_overlap does. For the markets not read because of TIME_LIMIT, call again with the same list."""
    return _safe_get("/api/v1/intelligence/market-links",
                     {"marketIds": [str(market_id) for market_id in market_ids]},
                     timeout_seconds=MARKET_COMPARISON_TIMEOUT)


@mcp.tool()
def read_market_watch(
    since: Annotated[AwareDatetime | None, Field(description="Start of the period, with its time zone. The last 24 "
                                                             "hours by default, 30 days at most.")] = None,
) -> str:
    """Read what appeared on the watched markets while the trader was away. Trading OS makes the comparison of
    compare_markets at regular times and keeps the new situations. This tool starts no reading and changes nothing.

    When on is false, no market is watched: the trader chooses them on the page "Marchés" of the site.
    Otherwise tell the newSituations, then the notWatched periods of each market: in these periods a situation may have
    come and gone unseen, so never say that nothing happened. OLD_OR_MISSING_DATA is normal when the market is closed. Without a
    reason, Trading OS was not running. A situation with endedAt is over. alreadyPresent was there before the period.
    Nobody measured whether these situations come before a gain: never present them as a signal, a ranking or a
    probability. Prices may have moved since: use read_market before any idea. Give times in the trader's time zone.
    For the next question without repetition, use until as since."""
    params = {"since": since.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")} if since else None
    return _safe_get("/api/v1/intelligence/market-watch", params)


@mcp.tool()
def read_market(
    market_id: Annotated[UUID, Field(description="Trading OS market UUID, from list_markets.")],
) -> str:
    """Read trend, price levels and usual move size of one market on several timeframes. Use it before proposing a
    stop loss or targets. It also gives the previous and current day and week, and the part of a usual daily range
    already used; the day is the one of the provider's chart, not the risk day of an account. These are
    facts calculated from past prices: not a signal, a probability or a sign that a trade is good. Check each timeframe's
    status and the source and age of the reference price, and tell the trader what is old or missing. A level's distance is positive above the reference price."""
    return _safe_get(f"/api/v1/intelligence/market-readings/{market_id}", timeout_seconds=MARKET_READING_TIMEOUT)


@mcp.tool()
def forecast_range(
    market_id: Annotated[UUID, Field(description="Trading OS market UUID, from list_markets.")],
) -> str:
    """Forecast how far one market can move in the next four hours: the distance between its high and its low. Use it
    when the trader asks how much a market can still move, or if a target is realistic within a few hours.

    It never says if the price will rise or fall. levels gives the distance not exceeded 10, 50, 80 and 90 times out of
    100, beside usualRange, the same for this hour of the day over the last weeks. medianAgainstUsualPercent under 100
    means calmer than usual, over 100 more active. A move in one direction is at most this distance: a target further
    than the value for 90 needs a rare move, but a nearer target is not likely for that reason. Never give the chance
    of a target or of a stop, and never present it as a signal or a reason to trade. Always tell the trackRecord: with
    NOT_VERIFIED_YET, say that nothing is proven on this market yet; with NOT_BETTER_THAN_USUAL_RANGE, say that the
    usual range is as good. seen near the stated number means that the chances were right.

    The values never include announcements, so read announcements first and say it before any value. ANNOUNCEMENT: name
    each one with its time, and say that the values are very likely too narrow; with measured, give its figures, for
    example "8 times out of 10 held only 26 to 32 times out of 100 with such an announcement in the past"; without
    measured, say that the effect was not measured on this market. UNKNOWN: say that the calendar could not be read or
    does not cover uncoveredCurrencies, never that there is no announcement. NONE_KNOWN: none of the six followed
    announcements is known in these four hours, which is not the absence of risk. otherHighImportance lists other
    important announcements, whose effect was not measured. trackRecord.byAnnouncement gives the past results apart for
    each state. Give the start and the end in the trader's time zone.
    With a refusal, give its reason and no forecast of your own."""
    return _safe_get(f"/api/v1/intelligence/range-forecasts/{market_id}", timeout_seconds=MARKET_READING_TIMEOUT)


@mcp.tool()
def check_trade_idea(
    market_id: Annotated[UUID, Field(description="Trading OS market UUID, from list_markets.")],
    direction: Annotated[Literal["LONG", "SHORT"], Field(description="Direction of the idea.")],
    entry_type: Annotated[Literal["MARKET", "LIMIT"], Field(description="Order type.")],
    stop_loss: Annotated[Price, Field(description="Stop-loss price.")],
    targets: Annotated[list[Price], Field(min_length=1, max_length=5, description="Target prices.")],
    entry_price: Annotated[Price | None, Field(description="Required for LIMIT, forbidden for MARKET.")] = None,
    idea_from: Annotated[Literal["TRADER", "CLAUDE", "MARKET_INTELLIGENCE"], Field(
        description="Who had this idea: CLAUDE when you proposed it yourself, MARKET_INTELLIGENCE when it comes from "
                    "get_trade_ideas, TRADER otherwise.")] = "TRADER",
) -> str:
    """Compare a stop loss and targets with the market before prepare_trade_plan. It creates no plan and no order.

    Trading OS keeps the idea to measure later what happened next, for read_checked_ideas. idea_from says who had it: if
    you proposed the direction and the prices, it is CLAUDE, also when the trader agreed. If it is not clear, ask or use
    TRADER. An idea of MARKET_INTELLIGENCE is already kept by the service, so its check is not kept.
    When the trader decides to prepare a plan from this idea, give the returned ideaId to prepare_trade_plan.
    Never check an idea only to fill this record, and never choose the origin from the expected result.

    It returns the distances in price and in ATR, the price levels before the stop and before each target, the
    reward against the risk, the spread, the trend, the highs and lows of the previous day and week on the way, and
    the range the day would have if each target were reached, in percent of a usual day. A target can also be reached
    on a later day. Present them as facts calculated from past prices: they give
    no verdict, so never say that a trade is good because of them.
    chancesInFourHours gives the chance out of 100 that the stop and each target are touched in about four hours. Say
    it as "46 times out of 100", with its trackRecord: until it is verified on this market, say so. Never say which
    price is touched first, never compare the chances as if they were the chances to win or lose. The chances never
    include announcements: its announcements block says if one falls in these four hours. With ANNOUNCEMENT, say it
    with its time before the chances, and that they are very likely too low (measured figures are about the range of
    forecast_range, not about these chances). With UNKNOWN, say that announcements could not be checked, never that
    there is none. A limit order only has the chance of its entry. When missingReason is present,
    say why there is no chance and give none of your own. Tell the trader the source and
    the age of the current price, what is old or missing, and that commissions and overnight fees are not included.
    No level in the way means none in the few candles of that timeframe; older levels are not known. The Trade Plan
    shows the ratio of its first target only.

    spreadAhead is the open hour of the next 24 with the widest usual spread. When its warning is true, always tell the
    trader, with the hour in their time zone, that the spread alone can come close to the stop or reach it if the trade is
    still open then. Say how many days were measured. FEW_DAYS_MEASURED means that the numbers are fragile. UNKNOWN,
    or fewer measuredHours than openHours, means that a wide spread may not be known: never call it a small one."""
    params: dict[str, object] = {"direction": direction, "entryType": entry_type,
                                 "stopLoss": plain_number(stop_loss),
                                 "targets": [plain_number(target) for target in targets]}
    if idea_from != "MARKET_INTELLIGENCE":
        params["origin"] = idea_from
    if entry_price is not None:
        params["entryPrice"] = plain_number(entry_price)
    return _safe_get(f"/api/v1/intelligence/market-readings/{market_id}/trade-idea", params,
                     timeout_seconds=MARKET_READING_TIMEOUT)


@mcp.tool()
def read_checked_ideas(
    since: Annotated[AwareDatetime | None, Field(description="Start of the period, with its time zone. The last 30 "
                                                             "days by default.")] = None,
) -> str:
    """Read the ideas checked with check_trade_idea and what happened next, also for those that never became a trade.
    It changes nothing.

    The result is in R: 1 R is the amount risked, so -1 is a loss at the stop. An idea lasts 24 hours at most, ends before
    the weekend, and uses its first target only. It is measured about 30 minutes after its end: without a result, say
    that it is waiting. NOT_MEASURABLE is not a loss: give its reason. A revised idea was replaced within an hour and
    does not count. These are not executed trades and not money. The spread of the check is counted, but commissions,
    overnight fees and wider spreads later are not: a sale kept during the daily pause can look better than it was.
    Without averageR, too few ideas are finished: give the list, calculate no average or success rate yourself and
    never compare the trader with Claude. With averageR, say how many ideas it covers and that luck is still possible.
    Never use it as a reason to take a trade."""
    params = {"since": since.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")} if since else None
    return _safe_get("/api/v1/intelligence/checked-ideas", params)


@mcp.tool()
def get_trade_ideas() -> str:
    """Read the trade ideas that Market Intelligence itself proposes, with what happened to the past ones. Use it when the
    trader asks for an idea or for something to trade. It changes nothing.

    The ideas come from the fixed rules of the service, never from you. No open idea is a normal answer: say so with the
    reason in lastLooks, and do not replace it with an idea of your own. NOT_WATCHED means that the market is not in the
    watched markets, so the rule never looks at it. NOT_LOOKED_YET means that the service started less than an hour ago.

    With each idea, always say that the rule is not proven, and give its pastTest: the average after costs in R, where 1 R
    is the amount risked, and its interval from lowR to highR. An interval with zero inside means that luck can explain
    the average. Give the real results only as numbers, without an average of your own when averageR is absent. Explain
    the idea with its facts, and never add a chance to win. Never call it a recommendation.

    A next in lastLooks is announced before it happens: an idea only exists if the candle of one hour ending at
    candleClosesAt closes above buyAbove or below sellBelow. It is not an idea yet and not a signal: a price that passes
    a level and comes back gives nothing, and the stop and the target are only known after the close. Never suggest a
    pending order at these prices: the rule was tested on closes, not on touches. Without next, say nothing is announced
    for the next hour, which is the usual case.

    context is what was around the idea when it was given. It did not choose the idea and is no verdict: never use it to
    add or remove confidence, and never say that an idea is better because of it. A missing key was not read, so say
    nothing about it. highImportanceAnnouncements counts the announcements before endsAt, and currenciesNotCovered
    above zero means the calendar does not cover all of the market: never call a day calm from it. trendFourHours and
    trendOneHour are 1 with the idea, -1 against it, 0 without a trend. The chances are out of 100 for about four hours;
    with chancesTrackRecord 0 they are not verified yet, and with -1 not better than usual. Read
    read_economic_calendar for the announcements themselves.

    An open idea was given at proposedAt for a market order at entryPrice, and the price has moved since. The state open is
    checked once an hour, so the stop or the target may already be reached. Before the trader uses it, run
    check_trade_idea with its market, direction, stop and target: say how far the price is from entryPrice, and what is left
    until endsAt. Use idea_from MARKET_INTELLIGENCE there, and give the ideaId of this list to prepare_trade_plan. Give the times in the trader's time zone. Only the trader
    decides."""
    return _safe_get("/api/v1/intelligence/trade-ideas")


@mcp.tool()
def read_economic_calendar(
    market_ids: Annotated[list[UUID], Field(min_length=1, max_length=10,
                                            description="Trading OS market UUIDs, from list_markets.")],
    days: Annotated[int, Field(ge=1, le=7, description="How many days ahead to read.")] = 2,
    include_low: Annotated[bool, Field(description="Also list the announcements of low importance.")] = False,
) -> str:
    """Read the economic announcements that concern some markets: the last 24 hours and the next days. Use it before
    prepare_trade_plan, instead of a web search. It creates and stores nothing.

    First read the sources and the uncoveredCurrencies of each market, and always tell the trader which currencies
    are not covered and which source is STALE or NOT_READ. Without an announcement, say that no announcement is known
    for the covered currencies, never that there is no risk. Times are in UTC: give them in the trader's time zone.
    When scheduledAt is null, only the day is known, so give no hour. The American source has no forecast. Values and
    units are given as the source writes them. withoutKnownCurrency lists announcements that may concern any market.
    Do not predict the effect of an announcement on the price. Name the source of the data."""
    return _safe_get("/api/v1/intelligence/economic-calendar",
                     {"marketIds": [str(market_id) for market_id in market_ids], "days": days,
                      "includeLow": str(include_low).lower()})


@mcp.tool()
def get_market_thesis(
    market_id: Annotated[UUID, Field(description="Trading OS market UUID.")],
    instrument: Annotated[str, Field(description="Canonical instrument identifier.")],
    direction: Annotated[
        Literal["LONG", "SHORT", "NONE"],
        Field(description="Market Thesis direction."),
    ],
) -> str:
    """Read the latest deterministic Market Thesis for a market."""
    return _safe_get(
        "/api/v1/intelligence/market-theses/latest",
        {"marketId": str(market_id), "instrument": instrument, "direction": direction},
    )


@mcp.tool()
def get_opportunities(
    instrument: Annotated[str | None, Field(description="Optional instrument filter.")] = None,
    active_only: Annotated[bool, Field(description="Return only ACTIVE opportunities.")] = True,
    limit: Annotated[int, Field(ge=1, le=50, description="Maximum result page size.")] = 20,
) -> str:
    """Read trader-facing opportunities without creating plans or executing trades."""
    if limit < 1 or limit > 50:
        raise ValueError("limit must be between 1 and 50")
    params = {
        "instrument": instrument,
        "activeOnly": active_only,
        "page": 0,
        "size": limit,
        "sort": "createdAt",
        "direction": "desc",
    }
    return _safe_get(
        "/api/v1/opportunities", {key: value for key, value in params.items() if value is not None}
    )


@mcp.tool()
def get_opportunity(
    opportunity_id: Annotated[UUID, Field(description="Trading OS opportunity UUID.")],
) -> str:
    """Read one opportunity with its supporting thesis and evidence."""
    return _safe_get(f"/api/v1/opportunities/{opportunity_id}")


@mcp.tool()
def create_trade_plan_from_opportunity(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
    opportunity_id: Annotated[UUID, Field(description="Existing Trading OS opportunity UUID.")],
    opportunity_version: Annotated[int, Field(ge=1, description="Immutable opportunity version.")],
    idempotency_key: Annotated[str, Field(min_length=1, max_length=200,
                                          description="Stable key reused only when retrying the same request.")],
) -> str:
    """Create a Trade Plan from an existing opportunity; Trading Core owns planning and risk preflight."""
    return _safe_post(
        f"/api/v1/agent/trade-plans/opportunities/{opportunity_id}",
        {"brokerAccountId": str(broker_account_id), "opportunityVersion": opportunity_version},
        idempotency_key,
    )


@mcp.tool()
def list_authorized_accounts() -> str:
    """List only broker accounts explicitly granted to this agent."""
    return _safe_get("/api/v1/agent/broker-accounts")


@mcp.tool()
def get_authorized_account(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
) -> str:
    """Read one broker account explicitly granted to this agent."""
    return _safe_get(f"/api/v1/agent/broker-accounts/{broker_account_id}")


@mcp.tool()
def get_authorized_account_status(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
) -> str:
    """Read synchronization/read-only status for an authorized broker account."""
    return _safe_get(
        f"/api/v1/agent/broker-accounts/{broker_account_id}/read-only-status"
    )


@mcp.tool()
def get_authorized_account_reconciliation(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
) -> str:
    """Read provider-vs-local reconciliation for an explicitly authorized broker account."""
    return _safe_get(
        f"/api/v1/agent/broker-accounts/{broker_account_id}/reconciliation"
    )


@mcp.tool()
def get_authorized_positions(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
) -> str:
    """Read positions for a broker account explicitly granted to this agent."""
    return _safe_get(
        f"/api/v1/agent/broker-accounts/{broker_account_id}/positions"
    )


@mcp.tool()
def check_idea_overlap(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
    market_id: Annotated[UUID, Field(description="Trading OS market UUID of the idea, from list_markets.")],
    direction: Annotated[Literal["LONG", "SHORT"], Field(description="LONG to buy, SHORT to sell.")],
) -> str:
    """Say whether an idea repeats a position that is already open on the account. Use it before preparing a plan.
    It needs the permission to read the positions of the account. It creates, changes and refuses nothing.

    For each position: the same market, SAME_WAY when both gain on the same move, OPPOSITE_WAY when one gains while the
    other loses, or NO_STRONG_LINK. Trading OS already combined the directions: never do it again from the link.
    UNKNOWN is not an absence of link: give its reason. For TIME_LIMIT or LINKS_UNAVAILABLE, call again.
    assets says what the idea and the positions buy and sell; a position with MARKET_NOT_FOUND is not counted there,
    and the quote currency of an index is left out. Tell the trader the time positionsObservedAt in their time zone:
    a position opened or closed since is not seen. Plans that are not open are not read either. A link comes from the
    last 60 days and can change at any time. This is information for the trader, who decides: never present it as a
    refusal, a risk evaluation, or an advice to open or close a position."""
    return _safe_get(f"/api/v1/agent/broker-accounts/{broker_account_id}/idea-overlap",
                     {"marketId": str(market_id), "direction": direction},
                     timeout_seconds=OPEN_POSITIONS_TIMEOUT)


@mcp.tool()
def compare_plan_sizes(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
    market_id: Annotated[UUID, Field(description="Trading OS market UUID of a CFD, from list_markets.")],
    direction: Annotated[Literal["LONG", "SHORT"], Field(description="LONG to buy, SHORT to sell.")],
    entry_type: Annotated[Literal["MARKET", "LIMIT"], Field(description="Order type.")],
    stop_losses: Annotated[list[Price], Field(min_length=1, max_length=5,
                                              description="Possible stop-loss prices to compare.")],
    targets: Annotated[list[Price] | None, Field(max_length=5, description="Target prices.")] = None,
    risk_amount: Annotated[RiskAmount | None, Field(
        description="Amount the trader accepts to lose at the stop loss, in the account currency. Only an amount "
                    "the trader stated: never choose or suggest it. Leave it out when they gave none.")] = None,
    entry_price: Annotated[Price | None, Field(description="Required for LIMIT, forbidden for MARKET.")] = None,
) -> str:
    """Compare one to five stop losses on one account before prepare_trade_plan: the quantity, the risk, the gain at
    each target, and what the account allows. It creates and stores nothing, and needs the permission to prepare plans.

    The values come from the calculation of prepare_trade_plan. The price can move before the plan, so the quantity of
    a market order can differ a little: say so. Quantities are in units of the base asset, not in lots, and money is in
    the currency of the account. Without risk_amount there is no quantity to use: largestQuantity is a limit, never a
    suggestion. A stop with a refusal has its reason in French; the others stay valid. The maximums are for one
    position alone. notIncluded lists what is left out: fees are not in the gains, and the open positions, the loss of
    the day and the total loss are not counted, so the official risk evaluation can still reject the plan. Tell the
    trader. Place a stop from the levels of read_market and the discussion, and never move it to get a larger quantity.
    A larger ratio does not make a trade better: give the facts and let the trader choose."""
    params: dict[str, object] = {"marketId": str(market_id), "direction": direction, "entryType": entry_type,
                                 "stopLosses": [plain_number(stop) for stop in stop_losses]}
    if targets:
        params["targets"] = [plain_number(target) for target in targets]
    if risk_amount is not None:
        params["riskAmount"] = plain_number(risk_amount)
    if entry_price is not None:
        params["entryPrice"] = plain_number(entry_price)
    return _safe_get(f"/api/v1/agent/broker-accounts/{broker_account_id}/plan-sizes", params,
                     timeout_seconds=PREPARATION_TIMEOUT_SECONDS)


@mcp.tool()
def follow_positions(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
) -> str:
    """Compare the open positions of one account with their markets. Use it when the trader asks where the positions
    are. It needs the permission to read the positions of the account. It creates, changes and closes nothing.

    For each position: the price at which it would close now, the move since the entry (positive is a gain), the
    distance to the stop loss and to the target, the ratio of what remains, the levels on the way and the trend. Tell the
    trader first a stop loss that is MISSING, then one that is PASSED: with PASSED, for the stop or the target, the
    position may already be closed, so say it is to be checked in the broker. UNKNOWN means that the broker data does not
    say, never that there is none. With a reason, the market could not be read; for TIME_LIMIT, call again. Give the time
    positionsObservedAt and the age of a price in the trader's time zone: a LAST_CLOSED_CANDLE is not a live price.
    announcements lists the next 24 hours without those of low importance. With a problem or uncoveredCurrencies, never
    say that nothing is due. Commission, overnight fees and slippage are not included. These are facts: never turn them
    into an advice to close, to hold or to move a stop loss. The trader decides."""
    return _safe_get(f"/api/v1/agent/broker-accounts/{broker_account_id}/position-follow-up",
                     timeout_seconds=OPEN_POSITIONS_TIMEOUT)


@mcp.tool()
def get_authorized_trade_plan(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
    trade_plan_id: Annotated[UUID, Field(description="Trade Plan UUID to inspect.")],
    trade_plan_version: Annotated[int, Field(ge=1, description="Immutable Trade Plan version.")],
) -> str:
    """Read one Trade Plan within an explicitly authorized broker-account scope."""
    return _safe_get(
        f"/api/v1/agent/trade-plans/{trade_plan_id}/versions/{trade_plan_version}",
        {"accountId": str(broker_account_id)},
    )


@mcp.tool()
def evaluate_authorized_trade_plan_risk(
    trade_plan_id: Annotated[UUID, Field(description="Trade Plan UUID to evaluate.")],
    trade_plan_version: Annotated[int, Field(ge=1, description="Immutable Trade Plan version.")],
    idempotency_key: Annotated[str | None, Field(min_length=1, max_length=160,
                                                  description="Unique key for a genuinely new evaluation; reuse it only when retrying the same request.")] = None,
) -> str:
    """Request deterministic pre-trade risk evaluation using this agent's account-scoped grant."""
    key = idempotency_key or f"trade-plan-risk:{trade_plan_id}:{trade_plan_version}:{uuid4()}"
    return _safe_post(
        f"/api/v1/agent/trade-plan-risk-evaluations/{trade_plan_id}/versions/{trade_plan_version}",
        {}, key,
    )


@mcp.tool()
def request_trade_plan_approval(
    trade_plan_id: Annotated[UUID, Field(description="Trade Plan UUID to submit for human approval.")],
    trade_plan_version: Annotated[int, Field(ge=1, description="Immutable Trade Plan version.")],
    risk_evaluation_id: Annotated[UUID, Field(description="Approved pre-trade risk evaluation UUID.")],
) -> str:
    """Create a short-lived, single-use human approval challenge; this never executes a trade."""
    response = _safe_post(
        "/api/v1/agent/trade-plan-approvals",
        {"tradePlanId": str(trade_plan_id), "tradePlanVersion": trade_plan_version,
         "riskEvaluationId": str(risk_evaluation_id)},
        f"trade-plan-approval:{trade_plan_id}:{trade_plan_version}:{risk_evaluation_id}",
    )
    payload = json.loads(response)
    if "error" in payload:
        return response
    challenge_id = payload.get("challengeId")
    if not isinstance(challenge_id, str):
        raise ValueError("Gateway returned an invalid approval challenge")
    payload["approvalUrl"] = f"{web_url()}/trade-plan-approvals/{challenge_id}"
    return json.dumps(payload)


@mcp.tool()
def get_trade_plan_approval_status(
    challenge_id: Annotated[UUID, Field(description="Human approval challenge UUID.")],
) -> str:
    """Read the status of a human approval challenge; it does not approve or execute anything."""
    return _safe_get(f"/api/v1/agent/trade-plan-approvals/{challenge_id}")


@mcp.tool()
def request_trade_execution_authorization(
    trade_plan_id: Annotated[UUID, Field(description="Immutable Trading OS Trade Plan UUID.")],
    trade_plan_version: Annotated[int, Field(ge=1, description="Immutable Trade Plan version.")],
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
    risk_evaluation_id: Annotated[UUID, Field(description="Approved pre-trade Risk evaluation UUID.")],
    execution_idempotency_key: Annotated[str, Field(min_length=1, max_length=200,
                                                     description="Stable key reused only for the same exact operation.")],
) -> str:
    """Request human authorization for one exact TradePlan execution; it never executes an order."""
    return _safe_post(
        "/api/v1/agent/execution-authorizations",
        {"tradePlanId": str(trade_plan_id), "tradePlanVersion": trade_plan_version,
         "brokerAccountId": str(broker_account_id), "riskEvaluationId": str(risk_evaluation_id),
         "executionIdempotencyKey": execution_idempotency_key},
        f"execution-authorization:{execution_idempotency_key}",
    )


@mcp.tool()
def get_trade_execution_authorization_status(
    authorization_id: Annotated[UUID, Field(description="Execution authorization UUID.")],
) -> str:
    """Read one agent-owned execution authorization without authorizing or executing it."""
    return _safe_get(f"/api/v1/agent/execution-authorizations/{authorization_id}")


@mcp.tool()
def execute_human_authorized_trade(
    authorization_id: Annotated[UUID, Field(description="Approved execution authorization UUID.")],
    execution_idempotency_key: Annotated[str, Field(min_length=1, max_length=200,
                                                     description="The exact key bound to the human authorization.")],
) -> str:
    """Continue one approved exact authorization through Trading Core; never accepts order parameters."""
    try:
        return client_from_environment().post(
            f"/api/v1/agent/execution-authorizations/{authorization_id}/continue", {}, execution_idempotency_key)
    except GatewayClientError as error:
        return json.dumps(_order_error(error).as_dict())


@mcp.tool()
def get_trade_execution_status(
    execution_id: Annotated[UUID, Field(description="Trading OS ExecutionIntent UUID.")],
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
) -> str:
    """Read a scoped execution status after human-authorized continuation."""
    return _safe_get(
        f"/api/v1/agent/executions/{execution_id}", {"brokerAccountId": str(broker_account_id)}
    )


@mcp.tool()
def request_account_synchronization(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
) -> str:
    """Create a pending, human-approval-required account synchronization request."""
    return _safe_post(
        "/api/v1/agent/operation-requests",
        {"operationType": "ACCOUNT_SYNCHRONIZATION", "resourceType": "BROKER_ACCOUNT", "resourceId": str(broker_account_id)},
        f"account-sync-request:{broker_account_id}",
    )


@mcp.tool()
def get_agent_operation_status(
    request_id: Annotated[UUID, Field(description="Agent operation request UUID.")],
) -> str:
    """Read the status of an operation requested by this agent."""
    return _safe_get(f"/api/v1/agent/operation-requests/{request_id}")


@mcp.tool()
def execute_approved_agent_operation(
    request_id: Annotated[UUID, Field(description="Approved agent operation request UUID.")],
) -> str:
    """Execute one approved operation; POST failures are never retried."""
    return _safe_post(
        f"/api/v1/agent/operation-requests/{request_id}/execute", {}, f"agent-operation-execute:{request_id}"
    )


@mcp.tool()
def start_market_research(
    scope_id: Annotated[UUID, Field(description="Explicit Trading OS research-scope UUID.")],
    market_ids: Annotated[list[UUID], Field(min_length=1, max_length=2, description="One or two canonical market UUIDs, depending on objective type.")],
    objective: Annotated[str, Field(min_length=1, max_length=500, description="Bounded research objective.")],
    depth: Annotated[Literal["STANDARD", "DEEP"], Field(description="Research depth budget.")] = "STANDARD",
    objective_type: Annotated[
        Literal["COMPARATIVE_MARKET_RESEARCH", "SINGLE_MARKET_HYPOTHESIS_DISCOVERY"],
        Field(description="Typed bounded research objective."),
    ] = "COMPARATIVE_MARKET_RESEARCH",
    timeframe: Annotated[str | None, Field(max_length=32, description="Required for single-market discovery.")] = None,
    horizon: Annotated[str | None, Field(max_length=32, description="ISO-8601 duration, required for single-market discovery.")] = None,
    cutoff_start: Annotated[str | None, Field(max_length=40, description="Inclusive UTC ISO-8601 cutoff.")] = None,
    cutoff_end: Annotated[str | None, Field(max_length=40, description="Exclusive UTC ISO-8601 cutoff.")] = None,
    provider: Annotated[str | None, Field(max_length=64, description="Optional canonical provider constraint.")] = None,
    product_type: Annotated[str | None, Field(max_length=64, description="Optional canonical product constraint.")] = None,
    idempotency_key: Annotated[str, Field(min_length=1, max_length=200, description="Stable key reused for retries.")] = "",
) -> str:
    """Start a bounded Trading OS-owned research workflow; this never authorizes a trade."""
    if len(set(market_ids)) != len(market_ids):
        raise ValueError("market_ids must contain distinct UUIDs")
    if objective_type == "COMPARATIVE_MARKET_RESEARCH" and len(market_ids) != 2:
        raise ValueError("comparative research requires exactly two distinct UUIDs")
    if objective_type == "SINGLE_MARKET_HYPOTHESIS_DISCOVERY":
        if len(market_ids) != 1:
            raise ValueError("single-market discovery requires exactly one UUID")
        if not all((timeframe, horizon, cutoff_start, cutoff_end)):
            raise ValueError("single-market discovery requires timeframe, horizon and cutoff bounds")
        if timeframe not in {"ONE_MINUTE", "FIVE_MINUTES", "FIFTEEN_MINUTES", "THIRTY_MINUTES", "ONE_HOUR", "FOUR_HOURS", "ONE_DAY"}:
            raise ValueError("unsupported timeframe")
        if not horizon.startswith("P"):
            raise ValueError("horizon must be an ISO-8601 duration")
        try:
            start = datetime.fromisoformat(cutoff_start.replace("Z", "+00:00"))
            end = datetime.fromisoformat(cutoff_end.replace("Z", "+00:00"))
        except ValueError as error:
            raise ValueError("cutoff bounds must be ISO-8601 timestamps") from error
        if start.tzinfo is None or end.tzinfo is None:
            raise ValueError("cutoff bounds must include a timezone")
        if start.utcoffset() != timezone.utc.utcoffset(start) or end.utcoffset() != timezone.utc.utcoffset(end):
            raise ValueError("cutoff bounds must be UTC")
        if not start < end or end > datetime.now(timezone.utc):
            raise ValueError("cutoff bounds must be ordered and not future-dated")
    if not idempotency_key.strip():
        raise ValueError("idempotency_key is required and must be reused for retries")
    return _safe_post(
        "/api/v1/intelligence/research",
        {
            "scopeId": str(scope_id),
            "marketIds": [str(value) for value in market_ids],
            "objective": objective,
            "depth": depth,
            "objectiveType": objective_type,
            "timeframe": timeframe,
            "horizon": horizon,
            "cutoffStart": cutoff_start,
            "cutoffEnd": cutoff_end,
            "provider": provider,
            "productType": product_type,
        },
        idempotency_key,
    )


@mcp.tool()
def get_research_status(
    research_id: Annotated[UUID, Field(description="Trading OS research UUID.")],
) -> str:
    """Read the status of an owned Trading OS research workflow."""
    return _safe_get(f"/api/v1/intelligence/research/{research_id}")


@mcp.tool()
def get_research_report(
    research_id: Annotated[UUID, Field(description="Trading OS research UUID.")],
) -> str:
    """Read the structured advisory research report without any execution authority."""
    return _safe_get(f"/api/v1/intelligence/research/{research_id}/report")


@mcp.tool()
def inspect_historical_research_readiness(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID.")],
    market_ids: Annotated[list[UUID], Field(min_length=1, max_length=2, description="One or two canonical market UUIDs in the authorized account universe.")],
    cutoff_start: Annotated[str, Field(min_length=1, max_length=40, description="Inclusive UTC ISO-8601 evaluation cutoff.")],
    cutoff_end: Annotated[str, Field(min_length=1, max_length=40, description="Exclusive UTC ISO-8601 evaluation cutoff.")],
    dataset_profile: Annotated[str, Field(min_length=1, max_length=128, description="Bounded dataset profile/version.")],
    max_observations: Annotated[int, Field(ge=1, le=100_000, description="Maximum observations to inspect.")] = 10_000,
) -> str:
    """Inspect deterministic historical readiness through the public Gateway."""
    if len(market_ids) not in {1, 2} or len(set(market_ids)) != len(market_ids):
        raise ValueError("market_ids must contain one or two distinct UUIDs")
    return _safe_post(
        "/api/v1/intelligence/research/readiness",
        {
            "brokerAccountId": str(broker_account_id),
            "marketIds": [str(value) for value in market_ids],
            "cutoffStart": cutoff_start,
            "cutoffEnd": cutoff_end,
            "datasetProfile": dataset_profile,
            "maxObservations": max_observations,
        },
        f"research-readiness:{broker_account_id}:{cutoff_start}:{cutoff_end}:{dataset_profile}",
    )


@mcp.tool()
def request_historical_dataset_export(
    scope_id: Annotated[UUID, Field(description="Explicit Trading OS historical research-scope UUID.")],
    population: Annotated[dict[str, object], Field(description="Validated ResearchPopulationSpec JSON object.")],
    max_rows: Annotated[int, Field(ge=1, le=100_000, description="Maximum exported rows.")] = 100_000,
    max_bytes: Annotated[int, Field(ge=1, le=100 * 1024 * 1024, description="Maximum exported bytes.")] = 100 * 1024 * 1024,
    max_duration_seconds: Annotated[int, Field(ge=1, le=3600, description="Maximum export duration in seconds.")] = 900,
    idempotency_key: Annotated[str, Field(min_length=1, max_length=200, description="Stable key reused for retries.")] = "",
) -> str:
    """Request a bounded offline dataset export; the dataset is not returned by MCP."""
    if not idempotency_key.strip():
        raise ValueError("idempotency_key is required and must be reused for retries")
    if not isinstance(population, dict) or len(population) > 32:
        raise ValueError("population must be a bounded object")
    return _safe_post(
        f"/api/v1/intelligence/research/{scope_id}/exports",
        {"population": population, "maxRows": max_rows, "maxBytes": max_bytes,
         "maxDurationSeconds": max_duration_seconds},
        idempotency_key,
    )


@mcp.tool()
def get_historical_dataset_export_status(
    export_id: Annotated[UUID, Field(description="Historical dataset export job UUID.")],
) -> str:
    """Read authorized export lifecycle and artifact metadata without filesystem paths or dataset rows."""
    return _safe_get(f"/api/v1/intelligence/research/exports/{export_id}")


mcp.tool()(decide_trade_plan)
mcp.tool()(prepare_trade_plan)


def main() -> None:
    mcp.run()


if __name__ == "__main__":
    main()
