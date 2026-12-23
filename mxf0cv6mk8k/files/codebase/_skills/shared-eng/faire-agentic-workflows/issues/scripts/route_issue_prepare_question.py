#!/usr/bin/env python3
"""Build a structured questionRequest for root-level samurai_internal:ask_question."""

from __future__ import annotations

import argparse
import json
import re
import runpy
import sys
from pathlib import Path
from typing import Any

_COMMON = runpy.run_path(str(Path(__file__).with_name("route_issue_common.py")))
_ROUTE_NAMES = (
    "ISSUE_RCA",
    "ISSUE_CONTINUE",
    "PLAN_AND_CREATE_PR",
    "PLAN_AND_CREATE_STACK",
)
_ROUTE_LABELS = {
    "ISSUE_RCA": "Investigate root cause",
    "ISSUE_CONTINUE": "Continue project",
    "PLAN_AND_CREATE_PR": "Create one PR",
    "PLAN_AND_CREATE_STACK": "Create ordered stack",
}
_REPOSITORIES = ("backend", "frontend", "ios", "android", "datascience")
_RCA_PR_PATTERN = re.compile(
    r"investigate the root cause first, or work out a fix",
    re.IGNORECASE,
)
_ROUTE_OR_PATTERN = re.compile(
    r"should this route to ([A-Z_]+).+ or ([A-Z_]+)",
    re.IGNORECASE | re.DOTALL,
)
_REPO_ROUTES = frozenset({"PLAN_AND_CREATE_PR", "PLAN_AND_CREATE_STACK"})


def _route_option(route: str, *, label: str | None = None) -> dict[str, str]:
    return {
        "key": route.lower(),
        "label": label or _ROUTE_LABELS.get(route, route),
        "description": f"Route to {route}.",
        "code_hint": route,
    }


def _route_options_collecting_repo(
    route: str, *, label: str | None = None, repo_known: bool
) -> list[dict[str, str]]:
    """Options for a route that also needs a repository before it can spawn.

    V0 allows only one human clarification round-trip, so when the route
    requires a repo and none is grounded yet, the repo choice must be
    collected alongside the route in this same question instead of asking
    a second (unreachable) repository question later.
    """
    if repo_known or route not in _REPO_ROUTES:
        return [_route_option(route, label=label)]
    route_label = label or _ROUTE_LABELS.get(route, route)
    return [
        {
            "key": f"{route.lower()}_{repo}",
            "label": f"{route_label} ({repo})",
            "description": f"Route to {route} targeting the {repo} repository.",
            "code_hint": route,
        }
        for repo in _REPOSITORIES
    ]


def _header_for_question(question: str) -> str:
    if _RCA_PR_PATTERN.search(question):
        return "Route choice"
    if _COMMON["REPO_QUESTION_PATTERN"].search(question):
        return "Repository"
    if _COMMON["CONTINUE_QUESTION_PATTERN"].search(question):
        return "Decision"
    return "Route issue"


def _options_for_question(
    question: str, routing: dict[str, Any]
) -> list[dict[str, str]]:
    if _RCA_PR_PATTERN.search(question):
        repo_known = bool(routing.get("repo"))
        return [
            _route_option("ISSUE_RCA"),
            *_route_options_collecting_repo(
                "PLAN_AND_CREATE_PR", label="Fix and raise PR", repo_known=repo_known
            ),
        ]

    if _COMMON["REPO_QUESTION_PATTERN"].search(question):
        return [
            {
                "key": f"repo_{repo}",
                "label": repo,
                "description": f"Target the {repo} repository.",
                "code_hint": repo,
            }
            for repo in _REPOSITORIES
        ]

    if _COMMON["CONTINUE_QUESTION_PATTERN"].search(question):
        return [
            {
                "key": key,
                "label": label,
                "description": description,
                "code_hint": key,
            }
            for key, label, description in (
                ("continue", "Continue", "Proceed with existing work."),
                ("replace", "Replace", "Replace or restart the work."),
                ("stop", "Stop", "Halt without spawning."),
            )
        ]

    match = _ROUTE_OR_PATTERN.search(question)
    if match:
        repo_known = bool(routing.get("repo"))
        options = [
            option
            for route in (match.group(1).upper(), match.group(2).upper())
            if route in _ROUTE_NAMES
            for option in _route_options_collecting_repo(route, repo_known=repo_known)
        ]
        if options:
            return options

    scores = routing.get("scores")
    if isinstance(scores, dict):
        ordered = sorted(
            (
                (route, score)
                for route, score in scores.items()
                if isinstance(score, int) and score > 0
            ),
            key=lambda item: (-item[1], item[0]),
        )[:2]
        if len(ordered) >= 2:
            repo_known = bool(routing.get("repo"))
            return [
                option
                for route, _ in ordered
                for option in _route_options_collecting_repo(
                    route, repo_known=repo_known
                )
            ]

    return [
        {
            "key": "freeform",
            "label": "I'll reply with details",
            "description": "Provide a freeform answer instead of a preset option.",
            "code_hint": "freeform",
        }
    ]


def build_question_request(routing: dict[str, Any]) -> dict[str, Any] | None:
    if not routing.get("mayAskHuman"):
        return None
    open_questions = routing.get("openQuestions")
    if not isinstance(open_questions, list) or not open_questions:
        return None
    question = open_questions[0]
    if not isinstance(question, str) or not question.strip():
        return None

    header = _header_for_question(question)
    return {
        "question": question,
        "title": header,
        "header": header,
        "options": _options_for_question(question, routing),
        "multiSelect": False,
        "answerMode": "SINGLE_SELECT",
        "context": routing.get("reason") or "",
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--routing", required=True, type=Path)
    args = parser.parse_args(argv)

    try:
        routing = _COMMON["load_json_object"](args.routing)
    except (OSError, json.JSONDecodeError, ValueError) as error:
        print(f"Unable to read routing JSON: {error}", file=sys.stderr)
        return 1

    question_request = build_question_request(routing)
    if question_request is None:
        print(
            "questionRequest unavailable: mayAskHuman=false or openQuestions empty",
            file=sys.stderr,
        )
        return 1

    _COMMON["emit_json"](
        {
            "outcome": "CLARIFY",
            "route": routing.get("route"),
            "reason": routing.get("reason"),
            "questionRequest": question_request,
        }
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
