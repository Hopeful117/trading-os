import json

from app.message_format import NOTES, SERIES, expand, render


def candle(minute: int, symbol: str = "EUR/USD", volume=716) -> dict:
    return {"symbol": symbol, "openTime": f"2026-12-29T20:{minute:02d}:00Z", "open": 1.06245, "high": 1.06249,
            "low": 1.06238, "close": 1.06243, "volume": volume, "vwap": None}


def payload(candles: list) -> dict:
    return {"sections": {"TREND_CONTEXT": {"payload": {"responsesByRole": {"TRIGGER": candles}}},
                         "HISTORICAL_OHLC": {"payload": {"candles": candles},
                                             "provenance": {"sourceReference": "c:EUR/USD,c:EUR/USD,c:EUR/USD"}}},
            "evidence": ["a", "b"]}


def test_every_value_can_be_read_back():
    original = payload([candle(minute) for minute in range(0, 45, 15)])

    message, notes = render(original)

    assert expand(json.loads(message)) == original
    assert notes == list(NOTES.values())
    assert len(message) < len(json.dumps(original)) / 1.5


def test_candles_which_differ_on_a_shared_field_stay_correct():
    # 1, 1.0 and true are equal in Python: none of them may be said once for the others.
    original = payload([candle(0, volume=1), candle(15, "GBP/USD", volume=1.0), candle(30, volume=True)])

    message, _ = render(original)
    series = json.loads(message)["sections"]["HISTORICAL_OHLC"]["payload"]["candles"][SERIES]

    assert {"symbol", "volume"} <= set(series["columns"])
    assert json.dumps(expand(json.loads(message)), sort_keys=True) == json.dumps(original, sort_keys=True)


def test_other_lists_and_different_references_are_left_as_they_are():
    original = {"findings": [{"text": "a"}, {"text": "a"}], "one": [candle(0)],
                "sourceReference": "c:EUR/USD,c:GBP/USD"}

    message, notes = render(original)

    assert json.loads(message) == original
    assert notes == []
