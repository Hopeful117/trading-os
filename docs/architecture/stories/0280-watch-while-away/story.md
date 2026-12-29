# Story 0280: Watch the Markets While the Trader Is Away

**Status:** Approved on 2026-12-29, merged on 2026-12-29 (PR 358), waiting for the installation and the real trial
**Primary modules:** `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `d233afbf`, the merge of PR 357 (Story 0279, Part A)

## Goal

Trading OS compares the chosen markets at regular times and remembers when a new situation appears. When the trader comes
back, they ask Claude: "What happened while I was away?" Claude can also ask this by itself each hour, and tell the trader.

## Context

This is increment 6 of the list in Story 0279. The human engineer chose it on 2026-12-29.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **Nothing looks when the trader is not there.** `compare_markets` works only when someone calls it, and it forgets the
   answer. It cannot say what is new.
2. **The existing monitoring does not fit.** `PassiveScanRun` is off by default. Its candidates come from
   `LEGACY_OHLC_TREND`, a strategy that is not validated and accepts almost any price change.
3. **No message exists.** ADR-102 leaves notifications out.

## How It Works for the Trader

1. The trader writes the list of markets to watch in the settings. The list is empty by default, so the watch is off.
2. Every 15 minutes, Trading OS makes the same comparison as `compare_markets` and keeps what is new.
3. In Claude, a new tool, `read_market_watch`, gives what appeared since a chosen time.
4. If the trader wants a message, they create a scheduled task in the Claude app, for example each hour on weekdays. It
   calls the tool, and speaks only if something is new. The Story gives the text of this task.

**The limit to know:** Trading OS and the scheduled task run on the computer of the trader. The computer must be on and
awake. If it was asleep, the answer names the period without a reading, and nothing is guessed for that period.

## Scope

- One regular reading of one to ten markets, with a setting for the list and one for the interval (15 minutes by default,
  5 minutes at least).
- The situations and warnings of `compare_markets`, calculated by the same code, without a new rule on the market.
- A record of each new situation: market, situation, timeframes, direction, level, price, time of appearance, and time of
  disappearance when it is known.
- A record of the readings, to know which periods and markets were not read.
- One read for the trader and for Claude: the new situations since a time, those still present, and the periods without a
  reading. By default, it covers the last 24 hours.
- Records are deleted after 30 days.

**What counts as new**

| Case | Result |
|---|---|
| The situation was absent at the last reading, and is present now | New |
| Same type, but another direction or another level | New |
| It was already present | Not repeated |
| It disappears, then comes back in less than 4 hours | Not new. A price that moves around a limit would repeat it all day |
| The market could not be read, or its data is old | Nothing changes, and the market is listed as not read |
| First reading of a market | The situations are kept as the starting point, not as new |

## Out of Scope

- A message on the phone, by e-mail or on the site. See "Decisions".
- A score, a ranking, a probability, or a signal to buy or sell.
- An observation, an opportunity, a plan, an order, and any account data.
- Following a price chosen by the trader, or an open position.
- New rules or limits for the situations. If the real trial shows that 0.5 ATR is too wide, it is changed in the comparison.

## Decisions Included in This Story

- **The rules of the two tables,** including the interval of 15 minutes and the pause of 4 hours. They are choices, not
  measured.
- **The message goes through the Claude app.** Nothing leaves for a new service, and no new password is needed. A phone
  service such as [ntfy](https://docs.ntfy.sh/faq/) would reach the trader anywhere, but its public server would receive the
  messages, and ADR-102 would have to change. It can be a later Story.
- **A separate record from `PassiveScanRun`.** ADR-102 makes that run the way to monitor markets, but it starts an analysis
  and can create opportunities. This watch only keeps facts. The difference is written in a short new ADR, which the human
  engineer accepts with the PR.
- **One new read for agents,** under the same conditions as `compare_markets`.

## Acceptance Criteria

- [x] Without a setting, nothing runs and no price is requested.
- [x] With a list of markets, a new situation is recorded once, with its facts and its time.
- [x] Each line of the table "What counts as new" has a test.
- [x] After a restart, the situations already present are not announced again.
- [x] One market that cannot be read does not prevent the others from being recorded.
- [x] Two readings never run at the same time, and a reading that is late is not made up for.
- [x] The answer names the periods and the markets that were not read. It never says "nothing new" for a period without a
      reading.
- [x] The facts are those of `compare_markets` for the same candles.
- [x] No analysis, observation, opportunity, plan or order is created.
- [x] An agent can read the watch, but cannot start it, stop it or change its list.
- [x] Records older than 30 days are deleted.
- [ ] With the real markets, the trader finds in the answer the situations that they see on the cTrader charts.

## Constraints

- One calculation of the situations, in Market Intelligence. The MCP adapter only passes the result on (ADR-089).
- Respect the limit of cTrader: 5 requests for past prices per second and per connection. The watch must not slow down a
  reading asked by the trader.
- One migration in Market Intelligence. No secret, no new Gateway permission and no account data.

## Relevant ADRs

`ADR-033`, `ADR-089`, `ADR-090`, `ADR-102`, `ADR-110`

## Repository Analysis

- **Comparison.** `MarketComparisonService` stores nothing and stops after 25 seconds, because someone waits for the answer.
  The watch does not have this limit, so it uses the same rules with its own duration.
- **Identity of a situation.** The comparison already returns the type, the timeframes, the direction, and the level with
  its date. This is enough to recognise the same situation at the next reading.
- **Database.** Market Intelligence has its own database, and its last migration is `V33`.
- **Claude app.** [Its documentation](https://code.claude.com/docs/en/desktop-scheduled-tasks) says that a local task can use
  the MCP servers of the computer, runs only when the app is open and the computer is awake, and makes one catch-up run after
  a sleep. Its forms allow one run per hour at most. Each run uses the Claude plan of the trader.
- **Unknown.** How many situations appear each day with ten markets. If they are too many, the watch becomes noise. The real
  trial of `compare_markets` gives the first answer.

## Implementation Notes

**Settings of Market Intelligence**

- `MARKET_WATCH_MARKETS=EUR/USD,XAU/USD` gives the names of Trading OS. Empty means off. Ten at most.
  When the provider has the same name as a CFD and as a spot market, the CFD is watched, because plans use CFDs.
- `MARKET_WATCH_INTERVAL=PT15M` is the time between two readings. A value under 5 minutes stops the start.
- `MARKET_WATCH_PROVIDER=CTRADER` is the source of the markets.

**Read:** `GET /api/v1/intelligence/market-watch?since=...`, and the MCP tool `read_market_watch`.

- `newSituations` gives the 50 most recent, with the number left out. `alreadyPresent` gives those that were there before.
- `absentAt` and `appearedAt` give the period of the appearance. `lastSeenAt` and `endedAt` give the period of the end.
- `notWatched` gives the periods without a full reading, with their reasons. One reading left out is already a period.
  On a closed market, the reason is `OLD_OR_MISSING_DATA`.
- `until` is five seconds before the question. Used as the next `since`, it repeats nothing and loses nothing.

**Choices made in the code**

- When only some timeframes can be read, the situations that need the others do not change.
- After a long stop, a situation that is still there is not announced again.
- The first reading starts one minute after Market Intelligence.

**Text of the scheduled task.** Create it in a local session of the Claude app, in an empty folder, each hour on weekdays:

> Lis le fichier `derniere-lecture.txt` de ce dossier s'il existe. Appelle `read_market_watch` avec cette heure dans
> `since`, ou sans `since` si le fichier n'existe pas. S'il y a de nouvelles situations, donne-moi pour chacune le marché, la
> situation, le niveau et l'heure de Paris, puis les périodes sans lecture. Sinon, réponds en une ligne et cite aussi les
> périodes sans lecture. Ne présente rien comme un signal et ne prépare aucun plan. Écris ensuite la valeur de `until` dans
> `derniere-lecture.txt`.

The first run asks for the permission to use the tool and to write the file. Whether the Claude app shows a notification at the
end of each run was not checked: this is part of the real trial.

## Validation

- Tests of Market Intelligence with a controlled clock, tests of the migration, and tests of the MCP adapter, including the
  agent allow-list.
- Result: 1,271 tests of Market Intelligence were run. 1,269 passed, and the two others need Docker, so they are run by the
  CI. The tests of the MCP adapter passed. The migration and the store were also tested on a local PostgreSQL 16.
- After installation: one day with the real markets, the number of new situations, and a comparison with the cTrader charts.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 3 | More cTrader markets | Story 0279, Part A merged, Part B on the real account |
| 5 | Plans on indices | To write, if the trader needs it |
| 6 | Watch while the trader is away | This Story |
| 7 | On the site | To write |
| 8 | A message on the phone | To write, if the message of the Claude app is not enough |
