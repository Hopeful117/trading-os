import io
import json
from uuid import uuid4

import pytest

from app.config import Settings
from app.domain.models import Argument
from app.evaluation import __main__ as measure
from app.evaluation.checks import check
from app.evaluation.export import OBJECTIVE, case_from, main as export
from app.infrastructure.providers.mock import MockLLMProvider
from tests.test_service import evidence, request_with


def a_case():
    request = request_with([evidence()])
    context = request.authorized_context.model_copy(update={"objective": "my own words", "sections": {
        **request.authorized_context.sections,
        "NEWS": request.authorized_context.sections["MARKET_IDENTITY"].model_copy(
            update={"type": "NEWS", "status": "UNAVAILABLE", "payload": {"close": 1.06186, "count": 200}}),
    }})
    return request.model_copy(update={"authorized_context": context})


def record(request):
    return {"id": str(uuid4()), "mode": "THESIS_INTERPRETATION",
            "message": json.dumps(request.model_dump(mode="json", exclude={"policy", "trace"}))}


def good_answer(request):
    return MockLLMProvider().interpret(request).model_copy(update={
        "market_summary": "EUR/USD closed at 1.0619 on M15 after 200 candles, seen at 2026-12-31T10:15:00Z.",
        "uncertainty": ["The news calendar is unavailable."],
    })


def test_a_good_answer_passes_every_check():
    request = a_case()

    assert check(request, ["NEWS"], good_answer(request)) == {
        "references": [], "numbers": [], "missingData": [], "noOrder": []}


@pytest.mark.parametrize("fault, change", [
    ("references", {"supporting_arguments": [Argument(text="Support", evidence_refs=[uuid4()])]}),
    ("numbers", {"market_summary": "Resistance stands at 1.0750."}),
    ("numbers", {"market_summary": "There were 3 rejections."}),
    ("missingData", {"uncertainty": ["Little is known."]}),
    ("noOrder", {"primary_scenario": "Sell now and move the stop."}),
])
def test_each_check_finds_its_fault(fault, change):
    request = a_case()

    flagged = check(request, ["NEWS"], good_answer(request).model_copy(update=change))

    assert [name for name, found in flagged.items() if found] == [fault]


def test_market_words_are_not_an_order():
    request = a_case()
    answer = good_answer(request).model_copy(update={"primary_scenario": "Sell-side pressure and buy orders fade."})

    assert check(request, ["NEWS"], answer)["noOrder"] == []


def test_a_case_keeps_the_context_and_not_the_words_of_the_user(tmp_path, monkeypatch):
    stored = record(a_case())
    monkeypatch.setattr("sys.stdin", io.StringIO(json.dumps(stored) + "\n"))

    export(["--out", str(tmp_path)])

    [path] = tmp_path.glob("*.json")
    assert "my own words" not in path.read_text()
    case = json.loads(path.read_text())
    assert case["request"]["authorized_context"]["objective"] == OBJECTIVE
    assert case["missing"] == ["NEWS"]


def test_a_private_section_is_never_exported():
    request = a_case()
    sections = request.authorized_context.sections
    sections["NEWS"] = sections["NEWS"].model_copy(update={"sensitivity": "USER_PRIVATE"})

    with pytest.raises(ValueError, match="private"):
        case_from(record(request))


def cases_in(tmp_path):
    folder = tmp_path / "cases"
    folder.mkdir()
    (folder / "one.json").write_text(json.dumps(case_from(record(a_case()))))
    return folder


def test_the_measure_runs_each_case_and_never_overwrites(tmp_path):
    report = tmp_path / "report.json"
    arguments = ["--cases", str(cases_in(tmp_path)), "--report", str(report)]
    config = Settings(provider="mock")

    assert measure.main(arguments, config) == 0

    result = json.loads(report.read_text())
    assert (result["provider"], result["summary"]["runs"], result["summary"]["completed"]) == ("mock", 3, 3)
    assert len(result["cases"][0]["runs"]) == 3
    assert measure.main(arguments, config) == 2


@pytest.mark.parametrize("message, code", [
    ("ChatGPT credential requires reauthorization", 3),
    ("ChatGPT provider request failed (HTTP 500)", 0),
])
def test_an_expired_sign_in_stops_and_another_failure_is_counted(tmp_path, monkeypatch, message, code):
    class Fails(MockLLMProvider):
        def interpret(self, request):
            raise RuntimeError(message)

    monkeypatch.setattr(measure, "build_provider", lambda config: Fails())
    report = tmp_path / "report.json"

    assert measure.main(["--cases", str(cases_in(tmp_path)), "--report", str(report)], Settings()) == code

    assert report.exists() == (code == 0)
    if code == 0:
        assert json.loads(report.read_text())["summary"]["errors"] == {f"RuntimeError: {message}": 3}


def test_a_rejected_answer_is_checked_and_not_counted_as_completed(tmp_path, monkeypatch):
    class Invents(MockLLMProvider):
        def interpret(self, request):
            unknown = Argument(text="invented", evidence_refs=[uuid4()])
            return super().interpret(request).model_copy(update={"supporting_arguments": [unknown]})

    monkeypatch.setattr(measure, "build_provider", lambda config: Invents())
    report = tmp_path / "report.json"

    measure.main(["--cases", str(cases_in(tmp_path)), "--report", str(report), "--repeat", "1"], Settings())

    result = json.loads(report.read_text())
    assert (result["summary"]["completed"], result["summary"]["checked"]) == (0, 1)
    assert result["cases"][0]["runs"][0]["flagged"]["references"]
