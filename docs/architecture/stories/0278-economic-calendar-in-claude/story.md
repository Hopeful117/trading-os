# Story 0278: Read the Economic Calendar in Claude

**Status:** Approved and merged on 2026-12-29 (PR 356), waiting for the installation and the real trial
**Primary modules:** `news-service`, `market-intelligence`, `mcp-adapter`
**Baseline:** `main` at `ce7c28d6`, the merge of PR 355 (Story 0277)

## Goal

Before a plan, Claude can say which American, European and British announcements are coming for a market, and when. It uses
Trading OS instead of a web search. It always says which currencies are not covered.

## Context

This is increment 4 of the list in Story 0277. It comes before increment 3, more cTrader markets, because that one needs the
real account. This Story does not. The human engineer asked for a source for the euro before the development.

## Problem

Found by reading the code at the baseline and the public documentation of the provider. Nothing was run.

1. **Claude has no access to the calendar.** Trading OS already reads it every 15 minutes and shows it on the site. The MCP
   adapter has no tool for it.
2. **The existing public read hides an old or empty calendar.** `/api/v1/news/events` answers "available" with an empty list
   when the last read is too old or never happened. Claude could then say that nothing is planned, which would be false.
3. **An announcement that moved can appear twice.** The documentation of the provider lists no identifier. Trading OS then
   builds one that includes the time, so the old time stays in the database after a change.
4. **The calendar covers American announcements only.** For EUR/USD, a decision of the ECB is not in it.
5. **The News Service accepts one calendar only.** Its age and its covered currencies are not known for each source.

## Choice of the Source

Checked on 2026-12-29 from the public pages of each source. No real answer of an API was read.

| Source | Euro area | Forecasts | Price | Result |
|---|---|---|---|---|
| [biquote](https://biquote.io/guides/economic-calendar-api.html) | Yes, and the United Kingdom | Yes, when published | Free, without a key | **Chosen** |
| [ECB](https://www.ecb.europa.eu/press/calendars/mgcgc/html/index.SG.html) | Dates of its decisions only | No | Free | Used to check. No file for programs was found |
| [Eurostat](https://ec.europa.eu/eurostat/web/products-eurostat-news/w/wdn-20231115-1) | Its statistics, without the ECB | No | Free, calendar file | Not enough alone |
| [Finance Calendar](https://www.financecalendar.com/api/reference/) | Yes | Paid plans only | Free for 10 answers a day | Too limited when free |
| [FXMacroData, EODHD, FMP](https://dev.to/kevin_menesesgonzlez/best-economic-calendar-apis-for-forex-traders-in-2026-tested-3am8) | Yes | Not checked | About 30 to 60 a month | Paid |

The [terms of biquote](https://biquote.io/terms.html) allow this use without a key. They also give no guarantee, and the service
can stop at any time. biquote does not name the origin of its data. This is why each source stays separate and replaceable, why
an unavailable source is always named, and why the decisions of the ECB are compared with its official dates.

## Scope

- Add biquote as a second calendar in the News Service, for the euro area and the United Kingdom. XOOMAR stays the source for
  the United States, so that an American announcement does not appear twice.
- Read it with the same rhythm as XOOMAR. A setting turns it off.
- Know the last read and the covered currencies of each source separately.
- Add one tool, `read_economic_calendar`, for one to ten markets and the next one to seven days (two by default).
- For each announcement, return:

| Fact | Rule |
|---|---|
| Name, agency and period | As given by the provider |
| Time | In UTC, with the number of minutes before or since the announcement. When only the day is known, say so and give no time |
| Importance | High, medium or low, as given by the provider |
| Values | Previous value, forecast and published value, with the unit. The American source has no forecast |
| Markets | The markets of the request that have this currency |

- Also return the announcements of the last 24 hours, because their published value can explain a recent move.
- For each market, name the next announcement of high importance.
- **Always return the limit:** the covered currencies, and for each market the currencies that are not covered.
- For each source, return when it was last read. If it is too old, never read, or not available, say so, return none of its
  announcements, and count its currencies as not covered. The other source still answers.
- Return only the announcements present in the last read of their source, so that an old time does not stay.
- Return the name of the source of each announcement, and its attribution.
- Low importance is counted, and listed only on request, to keep the answer short.

## Out of Scope

- Other countries, such as Japan or Canada. No configured market needs them today.
- American forecasts. XOOMAR says that this field is always empty.
- Financial news articles, and any prediction of the effect of an announcement on the price.
- Blocking a plan. The existing rule of the opportunities, 30 minutes before and 15 minutes after, still uses the American
  announcements only. Adding the euro there would refuse more plans, so it is a separate decision.
- The page of the site and the existing public read. They keep the American calendar, and the faults 2 and 3 are only
  corrected for the new tool.

## Decision Included in This Story

- **One new read for agents:** `GET /api/v1/intelligence/economic-calendar`. It returns public data only, and needs no
  account or grant, like `read_market`. Agents still have no access to the News Service.
- **One new outside service:** the News Service calls biquote.io, with the countries and the dates only. Nothing about the
  trader, the accounts or the positions is sent.
- **No announcement is never "no risk".** The answer says "no known announcement", never that the way is clear.
- **Gold and indices** are not currencies. For XAU/USD and US30, the answer looks at the dollar and does not present gold or
  the index as an uncovered currency.

## Acceptance Criteria

- [ ] For EUR/USD, Claude gets the coming American and European announcements with one call.
- [ ] The coming decisions of the ECB have the dates of its official calendar.
- [x] When biquote does not answer, the American announcements are still returned, and the euro is named as not covered.
- [x] A market with a currency outside the two sources names it as not covered.
- [x] An announcement with only a day never shows an hour.
- [x] A calendar that is too old, never read or unavailable is never presented as an empty calendar.
- [x] An announcement that changed time appears once, at its new time.
- [x] An announcement without a known currency is reported as such, and is not silently removed.
- [ ] The American times and values are the same as on the economic calendar page of the site.
- [x] XAU/USD and US30 get the announcements in dollars, without a wrong uncovered currency.
- [x] A market that cannot be read does not prevent the others from being returned.
- [x] An agent still cannot call the News Service or the other analysis endpoints.
- [x] The operation writes nothing, and the scan, the opportunities and the page of the site do not change.

## Constraints

- The selection of the announcements stays in the services. The MCP adapter only passes the result on (ADR-089).
- Market Intelligence calls the News Service through its internal, authenticated path, as it does today.
- The providers are called only by the reading jobs, never by the tool.
- One setting turns biquote on or off. The development needed no migration (see Implementation Notes).
- No Gateway route is expected.

## Relevant ADRs

`ADR-020`, `ADR-036`, `ADR-089`, `ADR-090`, `ADR-108`

## Repository Analysis

- **Existing base.** `NewsCatalogService` already knows the age of the last read and the covered currencies. Its context for
  the scan has a fixed window of 24 hours before and 48 hours after. A separate internal read is added beside it.
- **Period available.** The job reads one day back and seven days ahead by default, hence the limit of seven days.
- **Last read.** All the announcements of one read have the same reading time. This makes it possible to ignore the old ones.
- **Currencies of a market.** They come from its base and quote assets in Market Data, as for the scan.
- **Two sources.** The existing reads take all the announcements of the database. They must be limited to the American source,
  or the European ones would appear in the scan and on the site without a decision.
- **Countries.** The euro is made of the code `EU` and of the large countries, such as Germany and France. The documentation
  confirms `EU` and `GB`. The codes of the others must be read from the list of the service.
- **Moved announcements.** biquote gives a new identifier to an announcement that moved. The rule of the last read covers it.
- **Attribution.** XOOMAR asks for it, and the settings of the News Service already contain it.

## Validation

- Tests of the News Service, Market Intelligence and the MCP adapter, including the agent allow-list.
- After installation: compare the American part with the calendar page of the site, and the European part with the official
  dates of the ECB and one publication of Eurostat.

## Implementation Notes

- **In memory.** The News Service keeps only the last read of each source, in memory, for this tool. An old time cannot stay,
  an empty calendar is not confused with one that was never read, and no migration is needed. After a restart, a source is
  "not read" until its first read, which is asked for at the start.
- **Scan and site.** They keep the stored American calendar. biquote is not written in the database, so they do not change.
- **Countries.** biquote is asked for EU, DE, FR, IT, ES and GB, if its own list has them. The euro is covered only with EU.
  The answer gives the countries read.
- **Complete or nothing.** When one country fails, the read of biquote fails. The last read is used until it is 35 minutes old.
- **Only the day known.** biquote says it. For XOOMAR, a time of midnight UTC is taken as a day without an hour. This is an
  assumption, because its documentation does not speak of this case.
- **Values.** They are not converted. biquote gives a unit and a multiplier, such as "job, thousands". Its examples do not show
  clearly if the value already includes the multiplier, so the trial must check it.
- **Setting.** `NEWS_BIQUOTE_ENABLED` is on by default in `docker-compose.yml`.
- **Not run yet.** The two sources could not be reached from the development environment. The tests of biquote follow its public
  documentation. The three unticked criteria wait for the trial after installation.

## Next Increments

| Order | Increment | State |
|---|---|---|
| 1 | Compare several markets | Story 0276 |
| 2 | Day and week references | Story 0277 |
| 3 | More cTrader markets | The code can be prepared now. The names and contracts need the real account |
| 4 | Economic calendar in Claude | This Story |
| 5 | Euro announcements in the opportunities and on the site | To decide after the trial |
| 6 | Watch while the trader is away | To write |
| 7 | On the site | To write |
