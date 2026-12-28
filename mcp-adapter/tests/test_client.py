from __future__ import annotations

import json

import httpx
import pytest

from app.client import (
    NEXT_ACTIONS,
    AgentTokenProvider,
    AuthorityBinding,
    StaticTokenProvider,
    TradingOsClient,
    authority_binding_path,
    client_from_environment,
    current_authority_binding,
    load_authority_binding,
    persist_authority_binding,
    validate_authority_binding,
)


def test_client_requires_agent_credential(monkeypatch, tmp_path):
    monkeypatch.delenv("TRADING_OS_AGENT_CREDENTIAL", raising=False)
    monkeypatch.setenv("TRADING_OS_AGENT_CREDENTIAL_FILE", str(tmp_path / "missing"))

    with pytest.raises(RuntimeError, match="TRADING_OS_AGENT_CREDENTIAL is required"):
        client_from_environment()


def test_authority_binding_is_atomic_owner_only_and_contains_no_secret(monkeypatch, tmp_path):
    binding_path = tmp_path / "binding.json"
    monkeypatch.setenv("TRADING_OS_AGENT_AUTHORITY_FILE", str(binding_path))
    binding = AuthorityBinding(1, "https://gateway.example/api", "issuer-1", "audience-1")

    persist_authority_binding(binding)

    assert load_authority_binding() == binding
    assert binding_path.stat().st_mode & 0o777 == 0o600
    assert "credential" not in binding_path.read_text(encoding="utf-8")


def test_authority_binding_rejects_environment_mismatch(monkeypatch, tmp_path):
    monkeypatch.setenv("TRADING_OS_AGENT_AUTHORITY_FILE", str(tmp_path / "binding.json"))
    persist_authority_binding(AuthorityBinding(1, "https://other.example", None, None))

    with pytest.raises(RuntimeError, match="different Trading OS authentication authority") as error:
        validate_authority_binding("https://gateway.example")

    assert error.value.code == "ENVIRONMENT_MISMATCH"


def test_legacy_authority_binding_is_missing_until_successful_exchange(monkeypatch, tmp_path):
    monkeypatch.setenv("TRADING_OS_AGENT_AUTHORITY_FILE", str(tmp_path / "binding.json"))

    assert validate_authority_binding("https://gateway.example") is False
    assert authority_binding_path().exists() is False


def test_authority_binding_includes_optional_server_metadata(monkeypatch, tmp_path):
    monkeypatch.setenv("TRADING_OS_AGENT_AUTHORITY_FILE", str(tmp_path / "binding.json"))
    monkeypatch.setenv("TRADING_OS_AGENT_JWT_ISSUER", "issuer-1")
    monkeypatch.setenv("TRADING_OS_AGENT_JWT_AUDIENCE", "audience-1")

    binding = current_authority_binding("https://gateway.example")

    assert binding.jwt_issuer == "issuer-1"
    assert binding.jwt_audience == "audience-1"


def test_client_from_environment_reuses_process_client(monkeypatch):
    monkeypatch.setenv("TRADING_OS_AGENT_CREDENTIAL", "opaque-credential")

    first = client_from_environment()
    second = client_from_environment()

    assert first is second


def test_client_uses_gateway_jwt(monkeypatch):
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["authorization"] = request.headers["authorization"]
        captured["path"] = request.url.path
        return httpx.Response(200, json={"markets": []}, request=request)

    class Stream:
        def __enter__(self):
            self.response = httpx.MockTransport(handler).handle_request(
                httpx.Request(
                    "GET",
                    "http://127.0.0.1/api/v1/markets",
                    headers={"Authorization": "Bearer test-token"},
                )
            )
            return self.response

        def __exit__(self, *args):
            return False

    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    result = TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token")).get("/api/v1/markets")

    assert json.loads(result) == {"markets": []}
    assert captured == {"authorization": "Bearer test-token", "path": "/api/v1/markets"}


def test_agent_token_provider_exchanges_and_caches_credential(monkeypatch):
    calls = []

    class Stream:
        def __enter__(self):
            calls.append((self.args, self.kwargs))
            return httpx.Response(
                200,
                json={"accessToken": "agent-token", "expiresIn": 300},
                request=httpx.Request("POST", "http://127.0.0.1"),
            )

        def __exit__(self, *args):
            return False

    def stream(*args, **kwargs):
        value = Stream()
        value.args = args
        value.kwargs = kwargs
        return value

    monkeypatch.setattr(httpx, "stream", stream)
    provider = AgentTokenProvider("http://127.0.0.1", "opaque-credential", 10, 1024)

    assert provider.token() == "agent-token"
    assert provider.token() == "agent-token"
    assert len(calls) == 1
    assert calls[0][1]["json"] == {"credential": "opaque-credential"}


def test_client_reauthenticates_once_after_unauthorized(monkeypatch):
    class Provider:
        def __init__(self):
            self.tokens = iter(["expired-token", "fresh-token"])
            self.invalidations = 0

        def token(self):
            return next(self.tokens)

        def invalidate(self):
            self.invalidations += 1

    provider = Provider()
    responses = iter([
        httpx.Response(401, content=b"{}", request=httpx.Request("GET", "http://127.0.0.1")),
        httpx.Response(200, content=b"{}", request=httpx.Request("GET", "http://127.0.0.1")),
    ])
    seen = []

    class Stream:
        def __enter__(self):
            seen.append(self.request_headers)
            return next(responses)

        def __exit__(self, *args):
            return False

    def stream(*args, **kwargs):
        stream_obj = Stream()
        stream_obj.request_headers = kwargs["headers"]
        return stream_obj

    monkeypatch.setattr(httpx, "stream", stream)
    assert TradingOsClient("http://127.0.0.1", provider).get("/api/v1/markets") == "{}"
    assert [headers["Authorization"] for headers in seen] == [
        "Bearer expired-token", "Bearer fresh-token"
    ]
    assert provider.invalidations == 1


def test_client_does_not_replay_post_after_unauthorized(monkeypatch):
    calls = []

    class Stream:
        def __enter__(self):
            calls.append(1)
            return httpx.Response(
                401, content=b"{}", request=httpx.Request("POST", "http://127.0.0.1")
            )

        def __exit__(self, *args):
            return False

    provider = StaticTokenProvider("agent-token")
    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    with pytest.raises(RuntimeError, match="sans donner de raison") as error:
        TradingOsClient("http://127.0.0.1", provider).post(
            "/api/v1/agent/broker-accounts/synchronize", {}, "sync-1"
        )

    assert error.value.code == "HTTP_401"
    assert error.value.status == 401
    assert len(calls) == 1


def test_client_rejects_plain_http_for_remote_gateway():
    client = TradingOsClient("http://gateway.internal", StaticTokenProvider("test-token"))

    try:
        client.get("/api/v1/markets")
    except RuntimeError as error:
        assert str(error) == "TRADING_OS_GATEWAY_URL must use HTTPS outside localhost"
    else:
        raise AssertionError("remote plain HTTP must be rejected")


def test_client_rejects_oversized_response(monkeypatch):
    class Stream:
        def __enter__(self):
            return httpx.Response(
                200,
                content=b"{}",
                request=httpx.Request("GET", "http://127.0.0.1"),
            )

        def __exit__(self, *args):
            return False

    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    try:
        TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token"), max_response_bytes=1).get(
            "/api/v1/markets"
        )
    except RuntimeError as error:
        assert str(error) == "Gateway response exceeds the configured MCP response limit"
    else:
        raise AssertionError("oversized response must be rejected")


def test_client_rejects_oversized_post_response(monkeypatch):
    class Stream:
        def __enter__(self):
            return httpx.Response(
                200,
                content=b"{}",
                request=httpx.Request("POST", "http://127.0.0.1"),
            )

        def __exit__(self, *args):
            return False

    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    with pytest.raises(RuntimeError, match="configured MCP response limit"):
        TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token"), max_response_bytes=1).post(
            "/api/v1/intelligence/research", {}, "research-key"
        )


def test_client_http_error_does_not_include_jwt(monkeypatch):
    request = httpx.Request("GET", "https://gateway.internal/api/v1/markets")
    response = httpx.Response(401, request=request, text="token must not leak")
    class Stream:
        def __enter__(self):
            return response

        def __exit__(self, *args):
            return False

    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    try:
        TradingOsClient("https://gateway.internal", StaticTokenProvider("secret-jwt")).get("/api/v1/markets")
    except RuntimeError as error:
        assert "secret-jwt" not in str(error)
        assert "token must not leak" not in str(error)
        assert error.code == "HTTP_401"
        assert error.status == 401
    else:
        raise AssertionError("HTTP error must be raised")


def test_client_rejects_invalid_json(monkeypatch):
    class Stream:
        def __enter__(self):
            return httpx.Response(
                200,
                content=b"not-json",
                request=httpx.Request("GET", "http://127.0.0.1"),
            )

        def __exit__(self, *args):
            return False

    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    try:
        TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token")).get("/api/v1/markets")
    except RuntimeError as error:
        assert str(error) == "Gateway returned invalid JSON"
    else:
        raise AssertionError("invalid JSON must be rejected")


@pytest.mark.parametrize("status_code", [403, 404, 500, 502])
def test_client_sanitizes_gateway_status_errors(monkeypatch, status_code):
    class Stream:
        def __enter__(self):
            return httpx.Response(
                status_code,
                content=b'{"secret":"must not escape"}',
                request=httpx.Request("GET", "http://127.0.0.1"),
            )

        def __exit__(self, *args):
            return False

    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    with pytest.raises(RuntimeError, match="sans donner de raison") as error:
        TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token")).get("/api/v1/markets")

    assert "must not escape" not in str(error.value)
    assert error.value.status == status_code
    assert error.value.code == f"HTTP_{status_code}"
    assert error.value.retryable is (status_code == 502)


def test_client_sanitizes_timeout(monkeypatch):
    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: (_ for _ in ()).throw(
        httpx.TimeoutException("secret timeout details")
    ))

    with pytest.raises(RuntimeError, match="pas répondu à temps"):
        TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token")).get("/api/v1/markets")


def test_client_sanitizes_network_failure(monkeypatch):
    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: (_ for _ in ()).throw(
        httpx.ConnectError("secret network details")
    ))

    with pytest.raises(RuntimeError, match="injoignable"):
        TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token")).get("/api/v1/markets")


def test_client_preserves_valid_json_text(monkeypatch):
    body = b'{"amount":1.2300,"label":"quoted value"}'

    class Stream:
        def __enter__(self):
            return httpx.Response(
                200,
                content=body,
                request=httpx.Request("GET", "http://127.0.0.1"),
            )

        def __exit__(self, *args):
            return False

    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())

    assert TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token")).get("/api/v1/markets") == body.decode()


def _refusal(monkeypatch, status, body):
    response = httpx.Response(status, json=body, request=httpx.Request("GET", "http://127.0.0.1"))

    class Stream:
        def __enter__(self):
            return response

        def __exit__(self, *args):
            return False

    monkeypatch.setattr(httpx, "stream", lambda *args, **kwargs: Stream())
    with pytest.raises(RuntimeError) as error:
        TradingOsClient("http://127.0.0.1", StaticTokenProvider("test-token")).get("/api/v1/markets")
    return error.value.as_dict()["error"]


@pytest.mark.parametrize("field", ["detail", "message", "error"])
def test_client_gives_the_reason_of_the_service(monkeypatch, field):
    error = _refusal(monkeypatch, 409, {"code": "PLAN_CLOSED", field: "Ce plan est fermé."})

    assert error["message"] == "Ce plan est fermé."
    assert error["code"] == "PLAN_CLOSED"
    assert error["nextStep"] is None
    assert error["retryable"] is False


@pytest.mark.parametrize("next_step, retryable", [
    ("CORRECT_REQUEST", False), ("RETRY_LATER", True), ("ACT_FIRST", False), ("CHECK_OUTCOME", False),
])
def test_client_gives_the_next_step_of_the_service(monkeypatch, next_step, retryable):
    error = _refusal(monkeypatch, 409, {"code": "BROKER_SNAPSHOT_DEFERRED", "detail": "Raison.", "nextStep": next_step})

    assert error["nextStep"] == next_step
    assert error["retryable"] is retryable
    assert error["nextAction"] == NEXT_ACTIONS[next_step]


def test_client_keeps_the_technical_message_beside_the_sentence(monkeypatch):
    error = _refusal(
        monkeypatch,
        422,
        {"code": "INVALID_PLAN", "detail": "Le plan est incomplet.", "message": "stopLoss must be below entry"},
    )

    assert error["message"] == "Le plan est incomplet."
    assert error["technicalMessage"] == "stopLoss must be below entry"


def test_client_does_not_take_the_status_name_for_a_reason(monkeypatch):
    error = _refusal(monkeypatch, 404, {"status": 404, "error": "Not Found", "path": "/private"})

    assert error["message"] == "Trading OS a refusé la demande sans donner de raison (HTTP 404)."
    assert error["code"] == "HTTP_404"


def test_client_keeps_the_exceeded_limits_of_a_risk_refusal_and_nothing_else(monkeypatch):
    sentence = "Valeur totale des positions : 213,5 % du capital, limite 200 %"
    error = _refusal(monkeypatch, 422, {
        "code": "RISK_PREFLIGHT_REJECTED", "message": "Refusé.", "secret": "must not escape",
        "reasons": [{"code": "MAX_EXPOSURE", "detail": sentence, "metrics": {"current": 2.135, "maximum": 2},
                     "secret": "must not escape"}],
    })

    assert error["reasons"] == [
        {"code": "MAX_EXPOSURE", "detail": sentence, "metrics": {"current": 2.135, "maximum": 2}}]
    assert "must not escape" not in str(error)
