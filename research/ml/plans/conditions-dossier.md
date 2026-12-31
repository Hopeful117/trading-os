# Dossier for the hypotheses of Story 0321

You propose hypotheses about the EUR/USD and GBP/USD spot market. Quantitative research will judge them. You judge nothing.

## The forecast to improve

`RANGE_4H_V1` gives, at the end of each hour, the distance between the high and the low of the next four hours. It already uses
the hour of the day (UTC), the ATR of 14 hours, the range of the last 24 hours and the average range of the last 120. It is
reliable in ordinary conditions. Windows that hold a major economic release are not part of this question.

## What was already learned here

- No simple entry rule showed an advantage after costs, and a model that filtered their trades did not help.
- Pullbacks, aligned trends, nearby levels and breakouts gave no useful effect on the direction. After a breakout, and near
  the high or low of the previous day or week, the next hours were about 4 % wider than usual.
- Releases (US inflation and jobs, Fed, ECB, Bank of England, UK inflation) widen the range strongly. Before US jobs and Fed
  decisions, the four hours before are calmer. Nothing was shown on the direction.

## Your answer

20 different hypotheses: "when these facts are true, the real range is at least 10 % WIDER (or NARROWER) than the forecast
says". Use one or two facts of the list below, all true together. A useful hypothesis is one that the forecast does not
already know. Each needs a short mechanism. Put ideas that need other facts in "wishlist". They will not be tested.

Answer with JSON only:

```json
{"hypotheses": [{"id": "H01", "facts": ["FRIDAY"], "claim": "NARROWER", "mechanism": "..."}], "wishlist": ["..."]}
```

## Facts

- `MONDAY`: the trading day is a Monday (a trading day starts at 17:00 in New York)
- `TUESDAY`: the trading day is a Tuesday
- `WEDNESDAY`: the trading day is a Wednesday
- `THURSDAY`: the trading day is a Thursday
- `FRIDAY`: the trading day is a Friday
- `MONTH_END`: one of the last two weekdays of the month
- `MONTH_START`: one of the first two weekdays of the month
- `QUARTER_END`: one of the last five weekdays of March, June, September or December
- `YEAR_END`: from 20 December to 3 January
- `US_HOLIDAY`: a federal holiday of the United States
- `DAY_BEFORE_US_HOLIDAY`: the last weekday before a federal holiday of the United States
- `CLOCKS_APART`: the weeks when New York and London are not five hours apart
- `ASIA`: the window starts from 00:00 to 06:59 in London
- `LONDON_MORNING`: the window starts from 07:00 to 11:59 in London
- `NEW_YORK_MORNING`: the window starts from 08:00 to 11:59 in New York
- `NEW_YORK_AFTERNOON`: the window starts from 12:00 to 16:59 in New York
- `LAST_4H_WIDE`: the range of the last 4 hours is in the top 20 % of the last 480 hours
- `LAST_4H_CALM`: the range of the last 4 hours is in the bottom 20 % of the last 480 hours
- `LAST_DAY_WIDE`: the range of the last 24 hours is in the top 25 % of the last 480 hours
- `LAST_DAY_QUIET`: the range of the last 24 hours is in the bottom 25 % of the last 480 hours
- `LARGE_LAST_HOUR`: the range of the last hour is more than 2 ATR of 14 hours
- `STRONG_MOVE_24H`: the price moved more than 4 ATR in 24 hours, up or down
- `BROKE_THE_DAY`: the last close is outside the prices of the 24 hours before it
- `NEAR_DAY_LEVEL`: the price is within 1 ATR of the high or low of the previous trading day
- `NEAR_WEEK_LEVEL`: the price is within 1 ATR of the high or low of the previous week
- `OTHER_PAIR_WIDE`: LAST_4H_WIDE is true on the other pair
- `OTHER_PAIR_CALM`: LAST_4H_CALM is true on the other pair
- `PAIRS_DIVERGE`: in 24 hours one pair rose and the other fell, each by more than 1 ATR
- `RELEASE_JUST_PASSED`: a major release of this pair came out in the last 4 hours
- `RELEASE_YESTERDAY`: a major release of this pair came out 4 to 28 hours ago
- `RELEASE_COMING`: a major release of this pair comes 4 to 28 hours after the start
- `FED_JUST_PASSED`: a decision of the Fed came out in the last 24 hours
- `FED_COMING`: a decision of the Fed comes 4 to 28 hours after the start
