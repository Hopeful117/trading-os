# Trading OS MCP Adapter

Local MCP adapter for OpenCode and compatible MCP clients. It exposes direct
application reads and a separately bounded Trading OS-owned research lifecycle.

## Scope

The adapter runs over stdio and calls only public Trading OS Gateway contracts.
It exposes two capability families.

Direct application tools:

- `list_markets`
- `get_active_scan`
- `start_market_scan`
- `compare_markets`
- `read_market_watch`
- `read_market_links`
- `forecast_range`
- `check_idea_overlap`
- `compare_plan_sizes`
- `follow_positions`
- `read_market`
- `check_trade_idea`
- `read_checked_ideas`
- `get_trade_ideas`
- `get_market_thesis`
- `get_opportunities`
- `list_authorized_accounts`
- `get_authorized_account`
- `get_authorized_account_status`
- `get_authorized_positions`
- `prepare_trade_plan`
- `decide_trade_plan`

Specialized research tools:

- `start_market_research`
- `get_research_status`
- `get_research_report`
- `inspect_historical_research_readiness`
- `request_historical_dataset_export`
- `get_historical_dataset_export_status`

`prepare_trade_plan` creates one proposed Trade Plan on a CFD market from a
discussion with the trader (ADR-105). It has no field for the current price or the
planned risk: Trading OS reads the first and calculates the second, and returns the
stored values with the link to the plan page. It takes either a `quantity` or a
`risk_amount`, the amount the trader accepts to lose at the stop loss (ADR-106).
With an amount, Trading OS calculates the quantity, rounds it down, and refuses the
request when the market minimum or a limit of the account makes it impossible. For a `MARKET`
entry, `entry_price_limit` holds the last price the trader accepts (ADR-116): beyond it, Trading OS
sends no order and the plan is finished. The agent never chooses this price. `idea_id` links the plan
to the idea it comes from (ADR-119): the identifier is in the answer of `check_trade_idea` and `get_trade_ideas`, and it
can never be added after the plan exists. The plan is marked as prepared by the
agent. The tool accepts nothing and places no order. It needs the `plans:create`
permission on the exact broker account and a stable `idempotency_key`.

`compare_plan_sizes` compares one to five stop losses on one account before a plan exists (Story 0287).
For each one it gives the largest quantity the account allows and, with the amount the trader
accepts to lose, the quantity, the planned risk and the gain at each target. The values come from the
calculation of `prepare_trade_plan`. It needs the same `plans:create` grant, and it stores nothing.

`decide_trade_plan` shows the trader a form in which they accept or reject one
proposed Trade Plan (ADR-104). The tool has no argument for the decision: only
the answer to the form is sent. Without a choice, after 4 minutes, or when the
client cannot show forms, nothing is recorded and the tool returns the link to the
plan page. After an acceptance, Trading Core evaluates the risk. The tool never
creates or authorizes an execution. It needs the
`trade-plan-decision:submit-confirmed` permission on the plan's broker account,
which the trader grants in the Agents page. `TRADING_OS_WEB_URL` sets the address
used in links; its default is `http://localhost:17085`. To open the links from another computer, set the
address of the machine on its private network, such as `http://100.64.0.10:17085` with Tailscale. A
public address needs HTTPS.

`compare_markets` reads one to ten markets and says which ones are in a known situation,
and why (Story 0276): a pullback in a trend, an aligned trend, a near level or a break of
structure. The situations sort what to look at; they were not measured on past results.
It needs no scan, account or grant, and it stores nothing.
The highs and lows of the previous day and week count as levels too (Story 0277). They come
from the daily candles of the provider, and `read_market` and `check_trade_idea` use them
as well, with the usual daily range.

`read_market_watch` says which of these situations appeared since a chosen time, 24 hours by
default (Story 0280, ADR-110). Market Intelligence makes the comparison every 15 minutes for the
markets that the trader chose on the page "Marchés" of the site (Stories 0309 and 0316). It is off by default. When a
name exists as a CFD and as a spot market, the CFD is watched. The answer also names the periods without a reading. The tool cannot start, stop or change the watch.

`read_market_links` ranks the currencies from the strongest to the weakest over the current day,
5 days and 20 days, and says which of two to ten markets moved together over the last 60 days
(Story 0281). The ranking uses the pairs with the dollar and needs three currencies. It stores
nothing and does not read the positions of the account.

`forecast_range` says how far one market can move in the next four hours, from high to low, with
its chances (Story 0291, ADR-113). It gives no direction. Each hour, Market Intelligence keeps one
forecast for each watched market, then compares it with what happened; the answer
shows these results. A market that is not watched has a forecast without results. The values never
include economic announcements: the `announcements` block says if one falls in the four hours, or
if the calendar could not be checked (Story 0319).

`check_idea_overlap` compares an idea, a market and a direction, with the open positions of one
account (Story 0282). It says which positions are on the same market or gain on the same move, and
what the idea and the positions buy and sell. It needs the `positions:read` grant on the account.
It informs only: it refuses no plan and changes no risk rule.

`follow_positions` compares the open positions of one account with their markets (Story 0283): the
distance to the stop loss and to the target, the levels on the way, the trend on each timeframe, and
the announcements of the next 24 hours. It needs the `positions:read` grant on the account. It gives
facts and no advice, and it closes or changes nothing.

`read_economic_calendar` lists the announcements of the last 24 hours and of the next one to
seven days for one to ten markets (Story 0278). The American ones come from XOOMAR, those of the
euro area and the United Kingdom from biquote. The answer names the state of each source and the
currencies that no source covers. No announcement never means no risk.

`read_market` returns one reading of a market, calculated when it is asked (Story 0274):
the trend, the nearest price levels and the ATR on each timeframe, with their distance
from the reference price. It needs no scan, account or grant, and it stores nothing.
It gives facts calculated from past prices, not a trading signal. A timeframe that is
old or missing is marked as such.

`check_trade_idea` compares an entry, a stop loss and one to five targets with that
reading before a plan exists (Story 0275): distances in price and in ATR, price levels
in the way, reward against risk, spread and trend. It also gives the chance that the stop
and each target are touched in about four hours, with its verified results (Story 0293).
It names the open hour of the next 24 with the widest usual spread, and warns when this
spread is at least half of the stop distance (Story 0295). It gives no verdict and no
direction, needs no account or grant, and creates no plan. Trading OS keeps the idea with
its author, the trader or Claude (Story 0297, ADR-114).

`read_checked_ideas` lists these ideas with what happened next, in R, also when they never
became a trade. It gives an average for each author only after 30 finished ideas.

`get_trade_ideas` reads the ideas that Market Intelligence itself proposes (Story 0302, ADR-115). Three
minutes after each hour, its rules look at the finished candles of EUR/USD and GBP/USD, when these
markets are watched. Each idea has an entry, a stop and a target, and is followed
until its end. No rule is proven, and an empty answer is normal.

`start_market_scan` starts an account-scoped Market Intelligence scan through the
public Gateway using an explicit bounded list of canonical market IDs. It
requires a stable `idempotency_key`, and never creates a Trade Plan or executes
an order. Poll the returned scan ID with `get_active_scan`.

`get_active_scan` reads an already-created, Gateway-authorized active-scan
projection.

`start_market_research` submits an explicit research-scope request to the public
Gateway. Comparative research uses exactly two markets; the typed
`SINGLE_MARKET_HYPOTHESIS_DISCOVERY` objective uses exactly one market and
requires bounded timeframe, horizon and cutoff fields. A human owner creates and
grants the exact scope before the agent call. The Java Market Intelligence
workflow owns authorization, deterministic evidence assembly, lifecycle
persistence and report generation.
The client must supply a stable `idempotency_key` and reuse it for retries.
Poll the returned research ID with `get_research_status`, then retrieve the
persisted report with `get_research_report`.

`inspect_historical_research_readiness` returns bounded deterministic evidence,
provenance, cutoff and population diagnostics for an explicitly granted
historical research scope. It does not return arbitrary historical rows.

`request_historical_dataset_export` submits a bounded, idempotent export request
using the existing Java dataset contract. The dataset is written to the
server-controlled Market Intelligence export boundary; MCP returns only the
job identifier and lifecycle metadata. Use
`get_historical_dataset_export_status` to retrieve authorized status, checksum,
dataset version and validation metadata. No absolute filesystem path or dataset
rows are returned.

Before using the historical tools, an authorized human administrator must use
the existing Trading OS agent-management flow to create an owner-scoped
two-market research scope with explicit historical limits, then create separate
active grants for `research:inspect` and, when required, `research:export` on
that exact scope. Existing agents are not granted these permissions
automatically. Do not edit database permissions or place credentials in MCP
configuration.

The account tools call the dedicated `/api/v1/agent/**` Trading Core boundary.
Trading Core filters account collections before building the response and
requires an exact, active `AgentGrant` for every broker-account resource.
Positions are scoped to the same broker-account grant and never accept an owner
or delegated-actor parameter from MCP.

The adapter cannot create Trade Plans, evaluate Risk, modify positions, place
orders, call cTrader, call providers directly, access internal service
endpoints, invoke the AI Engine directly or submit technical analysis
executions. Research output is advisory and never authorizes a trade.

## Install and Test

```bash
cd mcp-adapter
python3 -m venv .venv
.venv/bin/pip install -e '.[test]'
.venv/bin/pytest
```

## Configuration

```text
TRADING_OS_GATEWAY_URL=http://127.0.0.1:17080
TRADING_OS_AGENT_CREDENTIAL=<opaque agent credential>
TRADING_OS_AGENT_JWT_ISSUER=<optional deployment-provided issuer>
TRADING_OS_AGENT_JWT_AUDIENCE=<optional deployment-provided audience>
TRADING_OS_HTTP_TIMEOUT_SECONDS=10
TRADING_OS_MAX_RESPONSE_BYTES=262144
```

`TRADING_OS_AGENT_CREDENTIAL` is exchanged through the public
`POST /api/v1/agents/token` Gateway contract. The resulting short-lived agent
token is shared by the tools for the lifetime of the MCP process, kept only in
process memory, refreshed once after an HTTP 401, and
never returned by a tool. Human JWTs are deliberately not accepted by this
adapter. Remote Gateway URLs must use HTTPS.

## Direct Launch (diagnostics)

```bash
TRADING_OS_GATEWAY_URL=http://127.0.0.1:17080 \
TRADING_OS_AGENT_CREDENTIAL="<credential only for local diagnostics>" \
.venv/bin/trading-os-mcp
```

The direct process uses local stdio and does not listen on a TCP port. Normal
OpenCode usage should use the bridge below instead of this diagnostic launch.

## OpenCode

The repository includes `.opencode/opencode.json`, which starts the local bridge
automatically as an OpenCode local MCP server. Restart OpenCode after installing
the adapter so it loads this configuration.

The bridge listens only on `127.0.0.1:17891` and exposes a short-lived pairing
challenge to the authenticated Trading OS web application. The Agents page
issues the credential and sends it directly to the bridge; it is never rendered
or copied by the user. The bridge validates the credential through the Gateway,
stores the opaque credential in an owner-only file under `~/.config/trading-os`
and exposes the existing read-only MCP tools. A separate owner-only
`mcp-agent-credential.binding.json` record stores only the normalized Gateway
authority and optional configured issuer/audience metadata. It never stores a
credential, digest or JWT. A legacy credential without this record is bound
only after a successful trusted exchange; a mismatch fails closed and requires
explicit human recovery. Gateway validation still applies on every request.

For installations without the repository configuration, the equivalent local
server registration is:

```text
opencode mcp add trading-os
# local command: .venv/bin/python -m app.bridge
# working directory: <repository>/mcp-adapter
```

The bridge process requires no credential environment variable. Its local
pairing endpoint accepts only configured browser origins and each challenge is
single-use with a short expiry.

Configure only the Gateway and bridge settings:

```bash
export TRADING_OS_GATEWAY_URL=http://127.0.0.1:17080
export TRADING_OS_MCP_BRIDGE_PORT=17891
# Optional, when supplied by the deployment's Gateway/Trading Core authority.
export TRADING_OS_AGENT_JWT_ISSUER=<deployment issuer>
export TRADING_OS_AGENT_JWT_AUDIENCE=<deployment audience>
```

The MCP server is named `trading-os-research`. The adapter does not persist
access tokens, research state or reports. The opaque agent credential is
persisted only in the owner-only local credential file so a fresh OpenCode
bridge can recover the existing pairing.

Do not place a real credential or token in repository configuration. Starting an
active market scan requires an explicit `scans:run` grant on the selected broker
account. Execution, broker
credentials, grant administration and internal service calls are not exposed.
Remote MCP HTTP transport, MCP OAuth and external cTrader MCP servers are not
implemented or authorized.
