#!/usr/bin/env python3
"""Deterministically assemble route_issue terminal output from routing artifacts."""

from __future__ import annotations

import argparse
import hashlib
import json
import runpy
import sys
from pathlib import Path
from typing import Any

_COMMON = runpy.run_path(str(Path(__file__).with_name("route_issue_common.py")))


def _source_text(signals: dict[str, Any], source_id: str) -> str:
    sources = signals.get("sources")
    if not isinstance(sources, list):
        return ""
    for source in sources:
        if isinstance(source, dict) and source.get("id") == source_id:
            text = source.get("text")
            return text if isinstance(text, str) else ""
    return ""


def _build_delegated_prompt(signals: dict[str, Any]) -> str:
    title = _source_text(signals, "title").strip()
    description = _source_text(signals, "description").strip()
    parts: list[str] = []
    if title:
        parts.append(title)
    if description:
        parts.append(description)
    return "\n".join(parts).strip()


def _build_proposed_payload(
    routing: dict[str, Any], signals: dict[str, Any]
) -> dict[str, Any]:
    route = routing.get("route")
    payload: dict[str, Any] = {
        "prompt": _build_delegated_prompt(signals),
        "repo": routing.get("repo"),
    }
    raw_assignee_email = signals.get("issue_assignee_email")
    assignee_email = (
        raw_assignee_email
        if isinstance(raw_assignee_email, str) and raw_assignee_email
        else "pr-bot@faire.com"
    )
    payload["assigneeEmail"] = assignee_email
    if route == "PLAN_AND_CREATE_STACK":
        payload["graphite"] = True
    return payload


def build_terminal_output(
    routing: dict[str, Any],
    signals: dict[str, Any],
    *,
    workflow_input: dict[str, Any],
    artifact_reference: str,
    has_stable_identity: bool,
) -> dict[str, Any]:
    route = routing.get("route")
    open_questions = routing.get("openQuestions") or []
    may_spawn = bool(routing.get("maySpawn"))
    if open_questions and routing.get("mayAskHuman") is True:
        outcome = "CLARIFY"
    elif route is None:
        outcome = "BLOCKED"
    elif may_spawn and has_stable_identity:
        outcome = "SPAWN"
    else:
        outcome = "PROPOSED"

    task_token = workflow_input.get("samurai_task_token")
    idempotence_key = None
    if outcome == "SPAWN" and isinstance(task_token, str) and task_token:
        key_material = json.dumps(
            {
                "version": 1,
                "taskToken": task_token,
                "route": route,
                "action": routing.get("action"),
                "repo": routing.get("repo"),
                "targetType": routing.get("targetType"),
                "targetId": routing.get("targetId"),
                "entryTargetType": routing.get("entryTargetType"),
                "entryTargetId": routing.get("entryTargetId"),
            },
            sort_keys=True,
            separators=(",", ":"),
        )
        digest = hashlib.sha256(key_material.encode()).hexdigest()
        idempotence_key = f"route-issue:v1:{digest}"

    proposed_payload = _build_proposed_payload(routing, signals)
    if idempotence_key:
        proposed_payload["idempotenceKey"] = idempotence_key

    return {
        "version": 1,
        "outcome": outcome,
        "route": route,
        "reason": routing.get("reason"),
        "proposedSamuraiPayload": proposed_payload,
        "questionRequest": None,
        "artifactReference": artifact_reference,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--routing", required=True, type=Path)
    parser.add_argument("--signals", required=True, type=Path)
    parser.add_argument("--workflow-input", required=True, type=Path)
    parser.add_argument("--artifact-reference", required=True)
    parser.add_argument("--has-stable-identity", required=True)
    args = parser.parse_args(argv)

    try:
        routing = _COMMON["load_json_object"](args.routing)
        signals = _COMMON["load_json_object"](args.signals)
        workflow_input = _COMMON["load_json_object"](args.workflow_input)
    except (OSError, json.JSONDecodeError, ValueError) as error:
        print(f"Unable to read routing artifacts: {error}", file=sys.stderr)
        return 1

    has_stable_identity = args.has_stable_identity.strip().lower() in {"true", "1"}
    _COMMON["emit_json"](
        build_terminal_output(
            routing,
            signals,
            workflow_input=workflow_input,
            artifact_reference=args.artifact_reference,
            has_stable_identity=has_stable_identity,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
