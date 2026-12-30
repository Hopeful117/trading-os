"""Every attempt, also a failed one. Lines are only added."""
from __future__ import annotations

import json
from pathlib import Path


class Journal:
    def __init__(self, path: str | Path):
        self.path = Path(path)
        lines = self.path.read_text(encoding="utf-8").splitlines() if self.path.exists() else []
        self.entries = [json.loads(line) for line in lines if line.strip()]

    def tried(self) -> set[str]:
        return {rule["id"] for entry in self.entries if entry["kind"] in ("RUN", "FILTER")
                for rule in entry["rules"]}

    def judged(self) -> set[str]:
        return {entry["rule"]["id"] for entry in self.entries if entry["kind"] == "FINAL_CHECK"}

    def deserves_final_check(self, rule_id: str) -> bool:
        """The latest run counts."""
        verdicts = [rule["verdict"] for entry in self.entries if entry["kind"] == "RUN"
                    for rule in entry["rules"] if rule["id"] == rule_id]
        return bool(verdicts) and verdicts[-1] == "WORTH_A_FINAL_CHECK"

    def add(self, entry: dict) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        with self.path.open("a", encoding="utf-8") as output:
            output.write(json.dumps(entry, sort_keys=True) + "\n")
        self.entries.append(entry)
