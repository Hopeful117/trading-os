# Story 0279: Read Ten cTrader Markets

**Status:** Approved on 2026-12-29, Part A merged (PR 357), Part B waits for the real account
**Primary modules:** `market-data`, configuration
**Baseline:** `main` at `786b4804`, the merge of PR 356 (Story 0278)

## Goal

Claude can compare ten cTrader markets instead of a few, and look for ideas in currencies, gold and indices. The trader
always knows which markets can only be read, and which ones can also receive a plan.

## Context

This is increment 3 of the list in Story 0278. The human engineer chose it on 2026-12-29.

It has two parts. **Part A** is developed now and changes nothing by itself. **Part B** needs the real account, and is done
with the trader after the final walkthrough of V1.

## Problem

Found by reading the code at the baseline. Nothing was run.

1. **Four markets are configured, and two are switched off.** In `docker-compose.yml`, GBP/USD and gold have no product type
   by default, so they are left out unless the local settings give one.
2. **A wrong name is silent.** When a configured name does not exist on the account, the market is missing and nothing says it.
3. **Only one contract can be configured.** The settings have one place, used by EUR/USD. The other markets cannot receive a
   plan, even with a known contract.
4. **Indices cannot receive a plan today.** The financial contract accepts only three-letter codes, and "US30" has four
   characters. The order side also looks for "US30/USD", while the account calls it "US30.cash".

## Proposed Markets

Ten is the limit of `compare_markets`. The names of the account are assumptions, apart from the four that are already
configured. They are confirmed in Part B.

| Market | Name to confirm | Today | After Part B |
|---|---|---|---|
| EUR/USD | `EURUSD` | Read and plan | Read and plan |
| GBP/USD | `GBPUSD` | Configured, off by default | Read and plan |
| Gold, XAU/USD | `XAUUSD` | Configured, off by default | Read and plan |
| AUD/USD | `AUDUSD` | Absent | Read and plan |
| USD/JPY | `USDJPY` | Absent | Read. Plan if the conversion of the yen is proven |
| EUR/GBP | `EURGBP` | Absent | Read. Plan if the conversion of the pound is proven |
| Dow Jones, US30 | `US30.cash` | Read only | Read only |
| Nasdaq, US100 | `US100.cash` | Absent | Read only |
| S&P 500, US500 | `US500.cash` | Absent | Read only |
| DAX, GER40 | `GER40.cash` | Absent | Read only |

**Why these markets.** They are well known and cover three families. The economic calendar covers the dollar, the euro and
the pound. For AUD/USD and USD/JPY, it covers the dollar only, and says so. The four indices often move together, so four
similar situations are not four separate ideas.

## Scope

**Part A, now**

- Add the six new markets to the configuration, switched off until their name and product type are confirmed.
- Use one clear setting for each market: name on the account, name in Trading OS and product type.
- Accept one contract for each market, with the same checks as today: account, environment, name, source, version and date.
- At each reading of the catalogue, write in the log each configured market that is not found, not classified or without a
  contract. For a name that is not found, give the similar names of the account.
- Keep the present behaviour: a market without an accepted contract can be read, and a plan on it is refused.

**Part B, with the account, after the final walkthrough of V1**

1. Compare the ten names with the list of the account, and correct them.
2. For each market, read its description, currencies, units, lot size and minimum volume. The read exists already.
3. The trader confirms the product type of each market, then the market is switched on.
4. For GBP/USD, gold and AUD/USD, compare the value of one move with the one that cTrader shows. The trader then accepts the
   contract. USD/JPY and EUR/GBP also need the check of the conversion into the currency of the account.
5. Measure the duration of `compare_markets` with ten markets.

## Out of Scope

- Plans and orders on indices. They change the financial contract and the names of the orders, so they need their own Story.
- Shares, crypto, oil and other raw materials.
- Any real or demo order, and any change of the risk rules.
- A choice of markets on the site.

## Decision Included in This Story

- **The ten markets** of the table. The list can be changed before the approval, and later in the settings.
- **Nothing is assumed to be a CFD.** ADR-081 asks for an explicit product type for each market. The new markets stay off until
  the trader confirms it with the facts of the account.
- **No contract is accepted from a guess.** A wrong multiplier would give a wrong risk. The code never derives a contract from
  the name of the market or from another market.

## Acceptance Criteria

Part A:

- [x] After an update without a new setting, the same markets are available as before.
- [x] Each of the ten markets can be switched on with settings only, without changing the code.
- [x] A configured name that is absent from the account is written in the log with similar names, and does not stop the others.
- [x] Two markets can each have their own accepted contract.
- [x] A contract for another account, environment or name is never used.
- [x] A market without a contract can be read and compared, and a plan on it is refused with a clear reason.
- [x] The EUR/USD contract stays exactly the same.

Part B:

- [ ] The ten names, or their replacements, are confirmed on the account.
- [ ] Claude compares the ten markets, and the duration is noted.
- [ ] For each accepted contract, the calculated value of one move is the one of cTrader.

## Constraints

- No secret and no new account number in the repository.
- Provider names stay in the cTrader adapter and its configuration (ADR-077).
- Respect the limit of cTrader: 5 requests for past prices per second and per connection.
- No migration and no new right for agents.

## Relevant ADRs

`ADR-077`, `ADR-081`, `ADR-082`, `ADR-090`

## Repository Analysis

- **Catalogue.** `CTraderMarketData` keeps only the names that have a mapping, and ignores the others without a message. It
  already logs a missing product type.
- **Contracts.** The code already reads a list of contracts. Only the settings are limited to one.
- **Conversion.** For a profit in yen or pounds, Market Data looks for a recent price between that currency and the currency
  of the account. This price may be missing, and the plan is then refused.
- **Time limit.** Ten markets need about 40 requests for candles, and `compare_markets` stops after 25 seconds. The markets not
  read are named, and a second call completes them. The real duration is unknown.
- **Broker Service.** Its list of supported instruments also needs the markets that can receive a plan.
- **Names.** A [public list of FTMO instruments](https://propvator.com/blog/ftmo-instruments/) contains the ten markets,
  without the exact names on cTrader. The ending `.cash` comes from the market `US30.cash` that is already configured.

## Implementation Notes

**One setting for each market:** `name on the account|MARKET/CURRENCY|product type`

- `CTRADER_MARKET_DATA_MARKET_AUDUSD=AUDUSD|AUD/USD` is known but off.
- `CTRADER_MARKET_DATA_MARKET_AUDUSD=AUDUSD|AUD/USD|CFD` is on.

The ten variables end with `EURUSD`, `GBPUSD`, `XAUUSD`, `US30`, `AUDUSD`, `USDJPY`, `EURGBP`, `US100`, `US500` and `GER40`.
The first four are empty by default, so the older settings of these markets still apply. A new setting replaces the older one
of the same market.

**One contract for each market:**
`account|DEMO or LIVE|name on the account|MARKET/CURRENCY|product type|multiplier|version|date of acceptance|ACCEPTED`

- The variables are `CTRADER_MARKET_DATA_CONTRACT_` followed by `GBPUSD`, `XAUUSD`, `AUDUSD`, `USDJPY` or `EURGBP`. They are
  empty by default. EUR/USD keeps its present settings, and indices have none.
- An accepted contract holds a product type, so it also switches its market on, as it does today for EUR/USD.
- A setting that is incomplete or appears twice stops the start of Market Data, and the message shows the expected format.

**In the log:** `CTRADER_MARKET_CONFIGURATION` gives one line for each configured market, at the first reading of the
catalogue and after each change. The state is `READY`, `READ_ONLY_WITHOUT_CONTRACT`, `OFF_NOT_CLASSIFIED_OR_REJECTED` or
`NAME_NOT_FOUND` with up to ten similar names.

**Also changed:** a market with invalid volume limits is now left out alone. Before, it stopped the reading of the whole
catalogue.

**For Part B:** a market that can receive a plan must also be added to `CTRADER_SUPPORTED_INSTRUMENTS` of Broker Service.

**Refusal of a plan without a contract:** this code is in Trading Core and did not change. Its existing test is
`InstrumentFinancialContractMapperTest`.

## Validation

- Part A: tests of Market Data, and of Broker Service if its list changes, with several markets and contracts, and with
  unknown names.
- Result of Part A: 500 tests of Market Data were run. 499 passed, and `OrderBookRetentionPersistenceTest` needs Docker, so
  it is run by the CI. Nothing was tried on the real account.
- Part B: done with the trader in the built-in browser of the Claude app, and written in this Story.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 1 | Compare several markets | Story 0276, merged |
| 2 | Day and week references | Story 0277, merged |
| 3 | More cTrader markets | This Story |
| 4 | Economic calendar in Claude | Story 0278, merged |
| 5 | Plans on indices | To write, if the trader needs it |
| 6 | Watch while the trader is away | To write |
| 7 | On the site | To write |
