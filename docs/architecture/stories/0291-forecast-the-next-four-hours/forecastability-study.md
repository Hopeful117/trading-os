# What Can Be Forecast on EUR/USD and GBP/USD

**Date:** 2026-12-30. Exploratory study for Story 0291. It proves no gain, and it changes no strategy status.

## Data

Dukascopy 1-minute BID prices already downloaded by Story 0228, from October 2025 to July 2026. August and September 2026 were not
opened, because ADR-097 keeps the end of this period for ML-01. Hours with fewer than 30 minutes of prices are left out, and a
window is used only when at least 95 % of its minutes exist, which removes the weekends.

## Method

- Each hour, a forecast uses only the past. The model is calculated again each month (each week for the second table), and a
  training window must be finished before the first forecast.
- "Gain" is the reduction of the pinball loss for the values 10, 50, 80 and 90 %. Zero means no better than the simple rule.
- The intervals (95 %) come from a resampling of blocks of five trading days, because neighbouring hours are not independent.

## Range Between the High and the Low

Forecasts from January to July 2026 for 4 hours, and from January to July for 24 hours, starting with three months of training.

| Market | Duration | Gain over the usual range of the hour | Gain over the ATR alone | Real frequency for 10 / 50 / 80 / 90 % |
|---|---|---|---|---|
| EUR/USD | 4 h | 15 % [8 ; 22] | 25 % [21 ; 29] | 12 / 52 / 77 / 87 |
| GBP/USD | 4 h | 12 % [7 ; 17] | 30 % [26 ; 34] | 11 / 51 / 79 / 88 |
| EUR/USD | 24 h | 10 % [0 ; 18] | 3 % [-6 ; 12] | 12 / 45 / 75 / 87 |
| GBP/USD | 24 h | 3 % [0 ; 7] | 12 % [7 ; 17] | 11 / 54 / 79 / 87 |

The median error of the 4-hour forecast is about 26 % of the real range. It is a range of possible sizes, not a precise number.

## How Much History Is Needed (4 Hours)

Forecasts from April 6 to July 31, 2026. The simple rule uses the same history as the model.

| History | EUR/USD gain | GBP/USD gain | Real frequency for 80 % |
|---|---|---|---|
| 30 days | 5 % [2 ; 8] | 6 % [2 ; 11] | 79 / 80 |
| 42 days (about 700 candles) | 7 % [3 ; 12] | 7 % [2 ; 13] | 79 / 80 |
| 90 days | 10 % [4 ; 16] | 9 % [4 ; 15] | 80 / 82 |
| 180 days | 7 % [2 ; 13] | 8 % [4 ; 13] | 79 / 82 |

With 700 candles the gain is real but modest: about 7 %.

## Target Before Stop Within 24 Hours

Stops of 10, 20 and 30 pips, targets of 10 to 60 pips, buy and sell, at each hour. Forecasts from March to July 2026.

- The stated chances were close to reality. On EUR/USD, when the model said 34 %, it happened 36 % of the time.
- The gain over the past frequency of the same stop and target is almost nothing: 0.8 % [0.1 ; 1.4] on EUR/USD, and 0.0 %
  [-0.1 ; 0.2] on GBP/USD.
- Adding the trend did not help: -0.9 % [-2.1 ; 0.4] and -0.1 % [-0.4 ; 0.1].

## Direction

The trend is a simple rule here, with moving averages on 1 hour and about 4 hours. It is not the trend of `read_market`.

| Stop / target | Market | With the trend | Against it | Difference, 95 % |
|---|---|---|---|---|
| 20 / 20 pips | EUR/USD | 46 % | 51 % | [-20 ; +9] points |
| 20 / 20 pips | GBP/USD | 48 % | 52 % | [-12 ; +6] points |
| 30 / 60 pips | EUR/USD | 12 % | 16 % | [-15 ; +4] points |
| 30 / 60 pips | GBP/USD | 20 % | 24 % | [-15 ; +5] points |

The intervals include zero. This period shows no advantage, in either direction.

## Limits

- Ten months and two linked markets. Gold, indices and the other pairs were not measured.
- BID prices only. The spread and the costs are not included.
- Several questions were tried on the same data, so the results must be confirmed on new prices. This is the final check of the Story.
- The situations of `compare_markets` were not measured: each one is too rare in ten months.
