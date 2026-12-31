"""Build the list of past release times from the pages of the publishers (Story 0317).

    python -m plan_bench.announcement_dates --pages DIR --out plans/announcements.csv
    python -m plan_bench.announcement_dates --pages DIR --from 2016-01-01 --to 2020-04-01 \\
        --out plans/announcements-2016-2020.csv

DIR holds the downloaded pages: cpi.txt and jobs.txt (ALFRED, releases 10 and 50), fomc*.html,
ecb<year>.html (index_include), mpc.xlsx (Bank of England voting history) and ukcpi.txt, one line "edition date status"
for each ONS bulletin.
"""
from __future__ import annotations

import argparse
import re
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

import pandas as pd

START, END = "2020-04-01", "2026-07-01"
ALFRED = "https://alfred.stlouisfed.org/release/downloaddates?rid={}&ff=txt"
# Statements that were not scheduled rate decisions.
FED_UNSCHEDULED = {"20200303", "20200315", "20200323", "20200331", "20200827", "20250822", "20191011"}
# Published at another hour than noon in 2020, not confirmed from a page of the Bank: left out.
BOE_UNCERTAIN = {"2020-05-07", "2020-08-06", "2020-11-05"}
# Decisions of March 2020 taken between two scheduled meetings.
BOE_UNSCHEDULED = {"2020-03-10", "2020-03-11", "2020-03-19"}
# The ONS published at 09:30 until it moved to 07:00.
ONS_EARLY_FROM = "2020-03-25"
BOE_URL = "https://www.bankofengland.co.uk/-/media/boe/files/monetary-policy-summary-and-minutes/mpcvoting.xlsx"


def alfred(path: Path, keep: str, start: str = START, end: str = END) -> list[str]:
    """ALFRED also lists the yearly revisions: the CPI release is the last date of its month, employment the first."""
    days = re.findall(r"^\s*(20\d\d-\d\d-\d\d)\s*$", path.read_text(), re.M)
    found = pd.Series(sorted(set(day for day in days if start <= day < end)))
    months = found.groupby(found.str[:7])
    return list(months.max() if keep == "last" else months.min())


def bank_of_england(path: Path) -> list[str]:
    space = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
    with zipfile.ZipFile(path) as book:
        sheet = ET.fromstring(book.read("xl/worksheets/sheet1.xml"))
    days = []
    for cell in sheet.iter(space + "c"):
        value = cell.find(space + "v")
        if re.fullmatch(r"B\d+", cell.get("r")) and cell.get("t") is None and value is not None \
                and float(value.text) > 40000:
            days.append((pd.Timestamp("1899-12-30") + pd.Timedelta(days=int(float(value.text)))).date().isoformat())
    return days


def releases(pages: Path, start: str = START, end: str = END) -> pd.DataFrame:
    lines = []

    def add(category: str, day: str, clock: str, zone: str, source: str) -> None:
        if start <= day < end:
            moment = pd.Timestamp(f"{day} {clock}", tz=zone).tz_convert("UTC")
            lines.append((category, moment.strftime("%Y-%m-%dT%H:%M:%SZ"), source))

    for category, name, release, keep in (("US_CPI", "cpi", 10, "last"), ("US_JOBS", "jobs", 50, "first")):
        for day in alfred(pages / f"{name}.txt", keep, start, end):
            add(category, day, "08:30", "America/New_York", ALFRED.format(release))
    statements = set()
    for page in sorted(pages.glob("fomc*.html")):
        statements |= set(re.findall(r"/newsevents/pressreleases/monetary(\d{8})a\.htm", page.read_text()))
    for day in sorted(statements - FED_UNSCHEDULED):
        add("FED", f"{day[:4]}-{day[4:6]}-{day[6:]}", "14:00", "America/New_York",
            f"https://www.federalreserve.gov/newsevents/pressreleases/monetary{day}a.htm")
    for page in sorted(pages.glob("ecb*.html")):
        # Until early 2017 the decisions have no address of their own: they are recognised by their title.
        links = re.findall(r'href="(/press/pr/date/\d{4}/html/ecb\.mp(\d{6})[^"]*\.en\.html)"', page.read_text())
        links += re.findall(r'href="(/press/pr/date/\d{4}/html/pr(\d{6})\.en\.html)"\s*>Monetary policy decisions<',
                            page.read_text(), re.I)
        for link, day in sorted(set(links), key=lambda found: found[1]):
            date = f"20{day[:2]}-{day[2:4]}-{day[4:]}"
            # The ECB publishes 30 minutes later since July 2022.
            add("ECB", date, "14:15" if date >= "2022-07-21" else "13:45", "Europe/Berlin",
                "https://www.ecb.europa.eu" + link)
    for day in bank_of_england(pages / "mpc.xlsx"):
        if day not in BOE_UNCERTAIN | BOE_UNSCHEDULED:
            add("BOE", day, "12:00", "Europe/London", BOE_URL)
    for line in (pages / "ukcpi.txt").read_text().splitlines():
        parts = line.split()
        if len(parts) >= 2 and "/" in parts[1]:
            day = parts[1].replace("/", "-")
            add("UK_CPI", day, "09:30" if day < ONS_EARLY_FROM else "07:00", "Europe/London",
                f"https://www.ons.gov.uk/economy/inflationandpriceindices/bulletins/consumerpriceinflation/{parts[0]}")
    table = pd.DataFrame(lines, columns=["category", "release_utc", "source"])
    return table.drop_duplicates(["category", "release_utc"]).sort_values(["release_utc", "category"])


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="announcement_dates", description=__doc__.splitlines()[0])
    parser.add_argument("--pages", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--from", dest="start", default=START)
    parser.add_argument("--to", dest="end", default=END)
    options = parser.parse_args(argv)
    table = releases(options.pages, options.start, options.end)
    table.to_csv(options.out, index=False)
    print(table.groupby(["category", table.release_utc.str[:4]]).size().unstack().to_string())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
