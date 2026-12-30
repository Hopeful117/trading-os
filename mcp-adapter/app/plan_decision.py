"""A form in which the trader accepts or rejects one Trade Plan (ADR-104).

Only the trader's answer to the form reaches Trading OS. The model starts the form, but the tool
has no argument for the decision, and nothing here can create or authorize an execution.
"""

from __future__ import annotations

import json
from datetime import datetime, timezone
from typing import Annotated, Any, Literal
from uuid import UUID

import anyio
from mcp.server.mcpserver import (
    AcceptedElicitation,
    CancelledElicitation,
    Context,
    DeclinedElicitation,
    Elicit,
    ElicitationResult,
    Resolve,
)
from mcp_types.version import is_version_at_least
from pydantic import BaseModel, Field

from app.client import NEXT_ACTIONS, GatewayClientError, client_from_environment, web_url

# Accepting can also synchronize the account and evaluate the risk.
DECISION_TIMEOUT_SECONDS = 90.0
_THESIS_LIMIT = 600
_ACCEPT = "Accepter ce plan"


class PlanDecision(BaseModel):
    decision: Annotated[Literal["Accepter ce plan", "Rejeter ce plan"] | None,
                        Field(title="Ta décision", description="Sans choix, rien n'est enregistré.")] = None


class NotAsked(BaseModel):
    """The form could not be shown."""

    code: str
    message: str
    next_step: str | None = None


def _plan_url(plan_id: UUID | str, version: int) -> str:
    return f"{web_url()}/trade-planning/plans/{plan_id}/versions/{version}"


def _open_form(broker_account_id: UUID, trade_plan_id: UUID, trade_plan_version: int,
               ctx: Context) -> dict[str, Any] | NotAsked:
    if not _supports_forms(ctx):
        return NotAsked(code="FORM_NOT_SUPPORTED", message="Cette application ne peut pas afficher de formulaire. "
                                                            "Décide sur la page du plan.", next_step="ACT_FIRST")
    try:
        return json.loads(client_from_environment().post(
            f"/api/v1/agent/trade-plans/{trade_plan_id}/versions/{trade_plan_version}/decision-forms",
            {"brokerAccountId": str(broker_account_id)},
            f"trade-plan-decision-form:{trade_plan_id}:{trade_plan_version}",
        ))
    except GatewayClientError as error:
        return NotAsked(code=error.code, message=str(error), next_step=error.next_step)


async def _ask(form: Annotated[dict[str, Any] | NotAsked, Resolve(_open_form)],
               ctx: Context) -> Elicit[PlanDecision] | Any:
    if isinstance(form, NotAsked):
        return form
    message = _message(form)
    if ctx.protocol_version is not None and is_version_at_least(ctx.protocol_version, "2026-07-28"):
        # The client returns the answer in a new call. A form that expired meanwhile is replaced,
        # and the deadline in its text makes the client ask again instead of reusing the answer.
        return Elicit(message, PlanDecision)
    remaining = (_instant(form["answerBefore"]) - datetime.now(timezone.utc)).total_seconds()
    with anyio.move_on_after(max(remaining, 0)):
        try:
            return await ctx.elicit(message, PlanDecision)
        except ValueError:
            return DeclinedElicitation()
    return CancelledElicitation()


async def decide_trade_plan(
    broker_account_id: Annotated[UUID, Field(description="Authorized broker-account UUID of the plan.")],
    trade_plan_id: Annotated[UUID, Field(description="Trade Plan UUID the trader decides on.")],
    trade_plan_version: Annotated[int, Field(ge=1, description="Immutable Trade Plan version.")],
    form: Annotated[dict[str, Any] | NotAsked, Resolve(_open_form)],
    answer: Annotated[ElicitationResult[PlanDecision], Resolve(_ask)],
) -> str:
    """Show the trader a form to accept or reject one proposed Trade Plan, then evaluate its risk if accepted.

    Tell the trader before calling: the form closes after 4 minutes. This never places an order.
    Without an explicit choice nothing is recorded; call again only when the trader asks for it.
    Quote the `detail` of each risk reason or warning as it is: it holds the measured value and the limit.
    """
    plan_url = _plan_url(trade_plan_id, trade_plan_version)
    if isinstance(form, NotAsked):
        return _nothing_recorded(form.code, form.message, plan_url, form.next_step)
    if isinstance(answer, AcceptedElicitation) and isinstance(
            answer.data, AcceptedElicitation | DeclinedElicitation | CancelledElicitation):
        answer = answer.data
    choice = answer.data.decision if isinstance(answer, AcceptedElicitation) else None
    if choice is None:
        return _nothing_recorded("NO_ANSWER", "Aucun choix n'a été fait. Rien n'est enregistré.", plan_url)

    def submit() -> str:
        return client_from_environment().post(
            f"/api/v1/agent/trade-plan-decision-forms/{form['formId']}/decision",
            {"decision": "ACCEPT" if choice == _ACCEPT else "REJECT"},
            f"trade-plan-decision:{form['formId']}", timeout_seconds=DECISION_TIMEOUT_SECONDS,
        )

    try:
        result = json.loads(await anyio.to_thread.run_sync(submit))
    except GatewayClientError as error:
        if error.status is None or error.status >= 500:
            return json.dumps({
                "recorded": "UNKNOWN", "code": error.code, "planUrl": plan_url,
                "message": "La réponse a été envoyée mais son résultat est inconnu. "
                           "Vérifie la page du plan avant de recommencer.",
                "nextStep": "CHECK_OUTCOME", "nextAction": NEXT_ACTIONS["CHECK_OUTCOME"],
            })
        return _nothing_recorded(error.code, str(error), plan_url, error.next_step)
    return json.dumps({"recorded": True, **result,
                       "planUrl": _plan_url(result["tradePlanId"], result["tradePlanVersion"])})


def _nothing_recorded(code: str, message: str, plan_url: str, next_step: str | None = None) -> str:
    advice = {"nextStep": next_step, "nextAction": NEXT_ACTIONS[next_step]} if next_step else {}
    return json.dumps({"recorded": False, "code": code, "message": message, "planUrl": plan_url, **advice})


def _supports_forms(ctx: Context) -> bool:
    capabilities = ctx.client_capabilities
    elicitation = capabilities.elicitation if capabilities is not None else None
    return elicitation is not None and (elicitation.form is not None or elicitation.url is None)


def _message(form: dict[str, Any]) -> str:
    plan = form["content"]
    currency = _plain(plan["currency"])
    mode = "réel (broker)" if plan["executionMode"] == "LIVE" else "simulation locale"
    entry = _plain(plan["entryType"]) + (f" à {plan['entryPrice']}" if plan["entryPrice"] else "")
    thesis = _plain(plan["thesis"])
    if len(thesis) > _THESIS_LIMIT:
        thesis = thesis[:_THESIS_LIMIT] + " […] (texte complet sur la page du plan)"
    return "\n".join([
        "Accepter ou rejeter ce plan. Accepter calcule le risque et ne passe aucun ordre.",
        "",
        *([f"Préparé par l'agent {_plain(plan['preparedBy'])}, pas saisi par toi"] if plan.get("preparedBy") else []),
        f"Compte : {_plain(plan['accountName'])} ({_plain(plan['externalAccountId'])}), mode {mode}",
        f"Marché : {_plain(plan['instrument'])} ({_plain(plan['productType'])})",
        f"Sens : {_plain(plan['direction'])}",
        f"Entrée : {entry}",
        *([f"Prix limite d'entrée : {plan['entryPriceLimit']} (aucun ordre au-delà)"]
          if plan.get("entryPriceLimit") else []),
        f"Quantité : {plan['quantity']}",
        f"Stop loss : {plan['stopLoss']}",
        f"Take profit : {', '.join(plan['takeProfits']) or 'aucun'}",
        f"Risque prévu : {plan['monetaryRisk']} {currency} (rendement/risque {plan['riskReward']})",
        f"Le plan expire le {_local(plan['planExpiresAt'])}",
        f"Raison du plan ({_plain(plan['origin'])}), texte non vérifié : « {thesis} »",
        "",
        f"Réponds avant {_local(form['answerBefore'])}.",
    ])


def _plain(value: object) -> str:
    """One line of visible characters that cannot close the quotation marks around it."""
    text = "".join(char if char.isprintable() else " " for char in str(value or "non renseigné"))
    return " ".join(text.replace("«", "‹").replace("»", "›").split())


def _instant(value: str) -> datetime:
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def _local(value: str) -> str:
    return _instant(value).astimezone().strftime("%d/%m/%Y à %H:%M:%S (%Z)")
