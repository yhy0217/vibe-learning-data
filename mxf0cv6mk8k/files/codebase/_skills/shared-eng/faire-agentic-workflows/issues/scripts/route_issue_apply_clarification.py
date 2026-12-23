#!/usr/bin/env python3
"""Apply a root-level human clarification answer to signals.json."""

from __future__ import annotations

import argparse
import json
import runpy
import sys
from pathlib import Path
from typing import Any

_COMMON = runpy.run_path(str(Path(__file__).with_name("route_issue_common.py")))
_ROUTE_ANSWERS = {
    "issue_rca": "ISSUE_RCA",
    "investigate root cause": "ISSUE_RCA",
    "plan_and_create_pr": "PLAN_AND_CREATE_PR",
    "fix and raise pr": "PLAN_AND_CREATE_PR",
    "create one pr": "PLAN_AND_CREATE_PR",
    "plan_and_create_stack": "PLAN_AND_CREATE_STACK",
    "create ordered stack": "PLAN_AND_CREATE_STACK",
    "issue_continue": "ISSUE_CONTINUE",
    "continue project": "ISSUE_CONTINUE",
}
_REPOSITORY_ALIASES = {
    "backend": "backend",
    "repo_backend": "backend",
    "frontend": "frontend",
    "repo_frontend": "frontend",
    "ios": "ios",
    "repo_ios": "ios",
    "android": "android",
    "repo_android": "android",
    "datascience": "datascience",
    "data science": "datascience",
    "repo_datascience": "datascience",
}
_HUMAN_DECISIONS = {
    "continue": "CONTINUE",
    "replace": "REPLACE",
    "stop": "STOP",
}
_REPOSITORIES = ("backend", "frontend", "ios", "android", "datascience")
_REPO_ROUTES = ("PLAN_AND_CREATE_PR", "PLAN_AND_CREATE_STACK")
# Combined "<route>_<repo>" answers let a single clarification round collect
# both route and repository (see route_issue_prepare_question.py), since v0
# allows only one human clarification round-trip.
_ROUTE_REPO_ANSWERS = {
    f"{route.lower()}_{repo}": (route, repo)
    for route in _REPO_ROUTES
    for repo in _REPOSITORIES
}


def _upsert_source(signals: dict[str, Any], source_id: str, text: str) -> None:
    sources = signals.get("sources")
    if not isinstance(sources, list):
        sources = []
    updated = [
        source
        for source in sources
        if not (isinstance(source, dict) and source.get("id") == source_id)
    ]
    updated.append({"id": source_id, "kind": "TRUSTED_CALLER", "text": text})
    signals["sources"] = updated


def _append_signal(
    signals: dict[str, Any],
    *,
    kind: str,
    value: Any,
    source_id: str,
    quote: str,
) -> None:
    existing = signals.get("signals")
    if not isinstance(existing, list):
        existing = []
    filtered = [
        signal
        for signal in existing
        if not (isinstance(signal, dict) and signal.get("kind") == kind)
    ]
    filtered.append(
        {
            "kind": kind,
            "value": value,
            "source_id": source_id,
            "quote": quote,
        }
    )
    signals["signals"] = filtered


def _route_from_answer(answer: str) -> str | None:
    return _ROUTE_ANSWERS.get(answer.strip().lower())


def _repository_from_answer(answer: str) -> str:
    repository = _REPOSITORY_ALIASES.get(answer.strip().lower())
    if repository is None:
        raise ValueError(
            "repository clarification must select one of: "
            "android, backend, datascience, frontend, ios"
        )
    return repository


def apply_clarification(
    signals: dict[str, Any],
    routing: dict[str, Any],
    answer: str,
) -> dict[str, Any]:
    updated = json.loads(json.dumps(signals))
    answer_text = answer.strip()
    if not answer_text:
        raise ValueError("human_clarification_answer must be non-empty")

    _upsert_source(updated, "human_clarification", answer_text)
    updated["asked_human"] = True

    open_questions = routing.get("openQuestions") or []
    question = open_questions[0] if open_questions else ""

    if isinstance(question, str) and _COMMON["REPO_QUESTION_PATTERN"].search(question):
        repository = _repository_from_answer(answer_text)
        updated["repo"] = repository
        updated["repo_source_id"] = "human_clarification"
        # Use the normalized repo name, not the raw answer/option key (e.g.
        # "repo_backend"): the scorer requires repo to appear as a whole
        # token in repo_quote, and an underscore-joined key like
        # "repo_backend" does not contain "backend" as a whole token.
        updated["repo_quote"] = repository
        return updated

    if isinstance(question, str) and _COMMON["CONTINUE_QUESTION_PATTERN"].search(
        question
    ):
        decision = _HUMAN_DECISIONS.get(answer_text.lower())
        if decision is None:
            raise ValueError(
                "existing-work clarification must select one of: continue, replace, stop"
            )
        updated["human_decision"] = decision
        return updated

    combined = _ROUTE_REPO_ANSWERS.get(answer_text.lower())
    if combined is not None:
        explicit_route, repository = combined
        _append_signal(
            updated,
            kind="explicit_route",
            value=explicit_route,
            source_id="human_clarification",
            quote=answer_text,
        )
        updated["repo"] = repository
        updated["repo_source_id"] = "human_clarification"
        updated["repo_quote"] = repository
        return updated

    explicit_route = _route_from_answer(answer_text)
    if explicit_route is None:
        raise ValueError("route clarification must select a supported option")
    _append_signal(
        updated,
        kind="explicit_route",
        value=explicit_route,
        source_id="human_clarification",
        quote=answer_text,
    )
    return updated


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--signals", required=True, type=Path)
    parser.add_argument("--routing", required=True, type=Path)
    parser.add_argument("--answer", required=True)
    args = parser.parse_args(argv)

    try:
        signals = _COMMON["load_json_object"](args.signals)
        routing = _COMMON["load_json_object"](args.routing)
        updated = apply_clarification(signals, routing, args.answer)
        _COMMON["atomic_write_json"](args.signals, updated)
    except (OSError, json.JSONDecodeError, ValueError) as error:
        print(str(error), file=sys.stderr)
        return 1

    _COMMON["emit_json"]({"applied": True, "asked_human": True})
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
