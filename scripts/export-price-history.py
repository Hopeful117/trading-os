#!/usr/bin/env python3
"""Export the closed candles of one market between two dates to a new CSV file.

Read-only: it asks the local Market Data service, which reads the provider. It stores nothing in Trading OS.

    ./scripts/export-price-history.py --market <uuid> --from 2026-08-01 --to 2026-12-30 --out eurusd.csv
"""
import argparse
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path
from uuid import UUID

INTERVALS = {"FIFTEEN_MINUTES": 15, "ONE_HOUR": 60, "FOUR_HOURS": 240, "ONE_DAY": 1440}
MAX_CANDLES = 720
PAUSE_SECONDS = 1.0
LONG_GAP = timedelta(hours=3)


def utc(text):
    value = datetime.fromisoformat(text)
    return value.replace(tzinfo=timezone.utc) if value.tzinfo is None else value.astimezone(timezone.utc)


def moment(value):
    """The service writes a time as ISO text or as seconds since 1970."""
    return datetime.fromtimestamp(value, timezone.utc) if isinstance(value, (int, float)) else utc(value)


def iso(value):
    return value.strftime("%Y-%m-%dT%H:%M:%SZ")


def read(base, market, interval, start, end):
    query = urllib.parse.urlencode({"interval": interval, "fromInclusive": iso(start), "toExclusive": iso(end)})
    with urllib.request.urlopen(f"{base}/api/v1/markets/{market}/ohlc/range?{query}", timeout=60) as response:
        return json.load(response, parse_float=str)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--market", type=UUID, required=True, help="Trading OS market UUID")
    parser.add_argument("--from", dest="start", type=utc, required=True, help="first date, included, in UTC")
    parser.add_argument("--to", dest="end", type=utc, required=True, help="last date, excluded, in UTC")
    parser.add_argument("--interval", choices=INTERVALS, default="ONE_HOUR")
    parser.add_argument("--out", type=Path, required=True, help="new CSV file; an existing file is never replaced")
    parser.add_argument("--base-url", default="http://127.0.0.1:17083", help="local Market Data service")
    options = parser.parse_args()
    if options.start >= options.end:
        parser.error("--from must be before --to")
    if options.out.exists():
        parser.error(f"{options.out} already exists")

    step = timedelta(minutes=INTERVALS[options.interval]) * MAX_CANDLES
    candles, start = {}, options.start
    while start < options.end:
        end = min(start + step, options.end)
        try:
            page = read(options.base_url, options.market, options.interval, start, end)
        except urllib.error.HTTPError as error:
            sys.exit(f"Refused from {iso(start)} to {iso(end)}: HTTP {error.code} {error.read(300).decode(errors='replace')}")
        except OSError as error:
            sys.exit(f"No answer from {iso(start)} to {iso(end)}: {error}")
        for candle in page:
            candles[moment(candle["openTime"])] = candle
        print(f"{iso(start)} to {iso(end)}: {len(page)} candles")
        # The service only returns candles closed at the end of a page: the next page overlaps by one candle.
        start = end - timedelta(minutes=INTERVALS[options.interval]) if end < options.end else end
        if start < options.end:
            time.sleep(PAUSE_SECONDS)
    if not candles:
        sys.exit("The provider returned no candle for this period. No file was written.")

    times = sorted(candles)
    with options.out.open("x", encoding="utf-8") as output:
        output.write("timestamp,open,high,low,close,volume\n")
        for opened in times:
            candle = candles[opened]
            output.write(",".join([iso(opened), *(str(candle[name]) for name in ("open", "high", "low", "close")),
                                   str(candle.get("volume") or 0)]) + "\n")
    print(f"{len(times)} candles from {iso(times[0])} to {iso(times[-1])} in {options.out}")
    for before, after in zip(times, times[1:]):
        if after - before > max(LONG_GAP, timedelta(minutes=INTERVALS[options.interval])):
            print(f"No candle between {iso(before)} and {iso(after)}")


if __name__ == "__main__":
    main()
