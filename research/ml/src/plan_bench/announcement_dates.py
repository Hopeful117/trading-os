"""Build the list of past release times from the pages of the publishers (Story 0317).

    python -m plan_bench.announcement_dates --pages DIR --out plans/announcements.csv

DIR holds the downloaded pages: cpi.txt and jobs.txt (ALFRED, releases 10 and 50), fomc2020.html and fomc.html,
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
FED_UNSCHEDULED = {"20200303", "20200315", "20200323", "20200331", "20200827", "20250822"}
# Published at another hour than noon in 2020, not confirmed from a page of the Bank: left out.
BOE_UNCERTAIN = {"2020-05-07", "2020-08-06", "2020-11-05"}
BOE_URL = "https://www.bankofengland.co.uk/-/media/boe/files/monetary-policy-summary-and-minutes/mpcvoting.xlsx"


def alfred(path: Path, keep: str) -> list[str]:
    """ALFRED also lists the yearly revisions: the CPI release is the last date of its month, employment the first."""
    days = re.findall(r"^\s*(20\d\d-\d\d-\d\d)\s*$", path.read_text(), re.M)
    found = pd.Series(sorted(set(day for day in days if START <= day < END)))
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


def releases(pages: Path) -> pd.DataFrame:
    lines = []

    def add(category: str, day: str, clock: str, zone: str, source: str) -> None:
        if START <= day < END:
            moment = pd.Timestamp(f"{day} {clock}", tz=zone).tz_convert("UTC")
            lines.append((category, moment.strftime("%Y-%m-%dT%H:%M:%SZ"), source))

    for category, name, release, keep in (("US_CPI", "cpi", 10, "last"), ("US_JOBS", "jobs", 50, "first")):
        for day in alfred(pages / f"{name}.txt", keep):
            add(category, day, "08:30", "America/New_York", ALFRED.format(release))
    statements = set()
    for name in ("fomc2020.html", "fomc.html"):
        statements |= set(re.findall(r"/newsevents/pressreleases/monetary(\d{8})a\.htm", (pages / name).read_text()))
    for day in sorted(statements - FED_UNSCHEDULED):
        add("FED", f"{day[:4]}-{day[4:6]}-{day[6:]}", "14:00", "America/New_York",
            f"https://www.federalreserve.gov/newsevents/pressreleases/monetary{day}a.htm")
    for year in range(2020, 2027):
        links = re.findall(r'href="(/press/pr/date/\d{4}/html/ecb\.mp(\d{6})[^"]*\.en\.html)"',
                           (pages / f"ecb{year}.html").read_text())
        for link, day in sorted(set(links), key=lambda found: found[1]):
            date = f"20{day[:2]}-{day[2:4]}-{day[4:]}"
            # The ECB publishes 30 minutes later since July 2022.
            add("ECB", date, "14:15" if date >= "2022-07-21" else "13:45", "Europe/Berlin",
                "https://www.ecb.europa.eu" + link)
    for day in bank_of_england(pages / "mpc.xlsx"):
        if day not in BOE_UNCERTAIN:
            add("BOE", day, "12:00", "Europe/London", BOE_URL)
    for line in (pages / "ukcpi.txt").read_text().splitlines():
        parts = line.split()
        if len(parts) >= 2 and "/" in parts[1]:
            add("UK_CPI", parts[1].replace("/", "-"), "07:00", "Europe/London",
                f"https://www.ons.gov.uk/economy/inflationandpriceindices/bulletins/consumerpriceinflation/{parts[0]}")
    table = pd.DataFrame(lines, columns=["category", "release_utc", "source"])
    return table.drop_duplicates(["category", "release_utc"]).sort_values(["release_utc", "category"])


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="announcement_dates", description=__doc__.splitlines()[0])
    parser.add_argument("--pages", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    options = parser.parse_args(argv)
    table = releases(options.pages)
    table.to_csv(options.out, index=False)
    print(table.groupby(["category", table.release_utc.str[:4]]).size().unstack().to_string())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
