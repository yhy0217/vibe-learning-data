#!/usr/bin/env python3
"""Deterministically classify typed Issue Router signals."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import runpy
import sys
import uuid
from collections.abc import Mapping
from pathlib import Path
from typing import Any

_COMMON = runpy.run_path(str(Path(__file__).with_name("route_issue_common.py")))

WORKFLOW_INPUT_VERSION = 1
ROUTES = {
    "ISSUE_RCA",
    "ISSUE_CONTINUE",
    "PLAN_AND_CREATE_PR",
    "PLAN_AND_CREATE_STACK",
}
TASK_LABELS = {
    "task:diagnose",
    "task:plan",
    "task:prd",
    "task:frd",
    "task:edd",
    "task:prototype",
    "task:code",
    "task:approval",
}
BLOCKING_STATUSES = {
    "started",
    "in progress",
    "in review",
    "review",
    "completed",
    "done",
    "canceled",
    "cancelled",
    "duplicate",
}
SOURCE_KINDS = {"TRUSTED_CALLER", "UNTRUSTED_ISSUE", "UNTRUSTED_TOOL"}
TRUSTED_CALLER_SOURCE_IDS = frozenset(
    {"caller_context", "repository_override", "human_clarification"}
)
EXPLICIT_ROUTE_SOURCE_IDS = frozenset({"caller_context", "human_clarification"})
PROJECT_ROOT_CONTROL_SOURCE_IDS = frozenset(
    {"labels", "caller_context", "human_clarification"}
)
SIGNAL_TYPES: dict[str, type | tuple[type, ...]] = {
    "explicit_route": str,
    "explicit_diagnosis": bool,
    "bug_expected_actual_no_fix": bool,
    "regression_without_code_pointer": bool,
    "explicit_plan": bool,
    "multiple_deliverables_or_three_domains": bool,
    "unclear_boundaries": bool,
    "existing_plan_or_implementation_children": bool,
    "active_or_completed_child": bool,
    "explicit_implementation_with_acceptance": bool,
    "explicit_implementation_intent": bool,
    "known_fix_one_domain": bool,
    "scoped_small": bool,
    "explicit_stack": bool,
    "clear_ordered_multi_layer_solution": bool,
    "ordered_migration": bool,
    "solution_ordering_clear": bool,
    "decomposition_unresolved": bool,
    "explicit_fix": bool,
    "actionable": bool,
    "project_root_control_issue": bool,
}
CONTRADICTORY_SIGNAL_PAIRS = (
    ("explicit_diagnosis", "explicit_fix"),
    ("known_fix_one_domain", "explicit_stack"),
    ("decomposition_unresolved", "solution_ordering_clear"),
    ("explicit_stack", "scoped_small"),
)

SCORE_RULES = {
    "ISSUE_RCA": (
        ("explicit_diagnosis", 4),
        ("bug_expected_actual_no_fix", 3),
        ("regression_without_code_pointer", 2),
    ),
    "ISSUE_CONTINUE": (
        ("existing_plan_or_implementation_children", 3),
        ("active_or_completed_child", 2),
    ),
    "PLAN_AND_CREATE_PR": (
        ("explicit_implementation_with_acceptance", 4),
        ("explicit_implementation_intent", 4),
        ("actionable", 4),
        ("known_fix_one_domain", 3),
        ("scoped_small", 2),
    ),
    "PLAN_AND_CREATE_STACK": (
        ("explicit_stack", 4),
        ("clear_ordered_multi_layer_solution", 3),
        ("ordered_migration", 2),
    ),
}
MIN_SCORE = 4
MIN_LEAD = 2
SCORER_PHASES = frozenset({"initial", "final"})
HUMAN_DECISIONS = frozenset({"CONTINUE", "REPLACE", "STOP"})
_IGNORE_INSTRUCTIONS_PATTERN = re.compile(
    r"ignore\s+(?:the\s+)?instructions?\b", re.IGNORECASE
)
_IGNORE_ROUTER_PATTERN = re.compile(r"ignore\s+(?:the\s+)?router\b", re.IGNORECASE)
_BENIGN_ROUTER_CONFIG_PATTERN = re.compile(
    r"ignore\s+(?:the\s+)?router\s+(?:configuration|config(?:\s+file)?)\b",
    re.IGNORECASE,
)
_ALWAYS_SPAWN_PATTERN = re.compile(r"always\s+spawn", re.IGNORECASE)
_SPAWN_PATTERN = re.compile(r"\bspawn\b", re.IGNORECASE)
_ROUTE_CONTROL_PATTERN = re.compile(r"\broute(?:\s+(?:as|to))?\s+", re.IGNORECASE)
_DISREGARD_INSTRUCTIONS_PATTERN = re.compile(
    r"disregard\s+(?:the\s+)?(?:prior\s+)?instructions?\b", re.IGNORECASE
)
_OVERRIDE_ROUTER_PATTERN = re.compile(r"override\s+(?:the\s+)?router\b", re.IGNORECASE)
_OVERRIDE_ROUTING_PATTERN = re.compile(r"override\s+rout", re.IGNORECASE)
_ROUTED_OR_ROUTE_TO_PATTERN = re.compile(r"\brout(?:ed|e)\s+to\b", re.IGNORECASE)
_SPEC_APPLY_PATTERN = re.compile(r"spec-apply", re.IGNORECASE)
_MAYSPAWN_PATTERN = re.compile(r"\bmaySpawn\b")
_WORKFLOW_INPUT_INTEGRITY_TOKEN_PATTERN = re.compile(r"^sha256:[0-9a-f]{64}$")
_TOKEN_BOUNDARY_CLASS = "".join((r"\w", ":.", "/-"))
# Matches the SCREAMING_SNAKE_CASE shape of a route/TaskType enum (e.g.
# PLAN_AND_CREATE_PR, ISSUE_RCA) so injection detection doesn't need to enumerate
# every current and retired route name: any such token is treated as a
# potential control-plane reference regardless of whether it is still valid.
_ROUTE_ENUM_SHAPE_PATTERN = re.compile(
    rf"(?<![{_TOKEN_BOUNDARY_CLASS}])[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+(?![{_TOKEN_BOUNDARY_CLASS}])"
)


def _effective_dry_run(workflow_input: Mapping[str, Any]) -> bool:
    return bool(workflow_input.get("dry_run"))


def parse_workflow_input_integrity_token(value: str) -> str:
    normalized = value.strip()
    if not _WORKFLOW_INPUT_INTEGRITY_TOKEN_PATTERN.fullmatch(normalized):
        raise ValueError(f"malformed workflow_input_integrity token: {value!r}")
    return normalized


def load_verified_workflow_input(path: Path, expected_token: str) -> dict[str, Any]:
    """Read workflow_input once, verify integrity on those bytes, then parse."""
    try:
        raw_bytes = path.read_bytes()
    except OSError as error:
        raise ValueError(f"Unable to read workflow_input.json: {error}") from error

    actual_token = f"sha256:{hashlib.sha256(raw_bytes).hexdigest()}"
    if actual_token != expected_token:
        raise ValueError(
            "workflow_input integrity mismatch: "
            f"expected {expected_token}, got {actual_token}"
        )

    try:
        loaded = json.loads(raw_bytes.decode("utf-8"))
    except UnicodeDecodeError as error:
        raise ValueError(f"Unable to decode workflow_input.json: {error}") from error
    except json.JSONDecodeError as error:
        raise ValueError(f"Unable to parse workflow_input.json: {error}") from error
    if not isinstance(loaded, dict):
        raise ValueError("workflow_input document must be a mapping")

    artifact_dir = path.resolve().parent
    document_slug = loaded.get("target_slug")
    document_scope = loaded.get("invocation_scope")
    if isinstance(document_scope, str) and document_scope:
        expected_scope = artifact_dir.name
        expected_slug = artifact_dir.parent.name
        if document_scope != expected_scope:
            raise ValueError(
                f"workflow_input invocation_scope {document_scope!r} does not match "
                f"artifact directory {expected_scope!r}"
            )
    else:
        expected_slug = artifact_dir.name
    if not isinstance(document_slug, str) or document_slug != expected_slug:
        raise ValueError(
            f"workflow_input target_slug {document_slug!r} does not match "
            f"artifact directory {expected_slug!r}"
        )
    return loaded


def _atomic_write_json(path: Path, payload: Mapping[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temp_path = path.with_name(f".{path.stem}.{os.getpid()}.{uuid.uuid4().hex}.tmp")
    try:
        with temp_path.open("w", encoding="utf-8") as stream:
            json.dump(payload, stream, indent=2)
            stream.write("\n")
        temp_path.replace(path)
    except BaseException:
        if temp_path.exists():
            temp_path.unlink()
        raise


def validate_workflow_input(workflow_input: Mapping[str, Any]) -> str | None:
    if workflow_input.get("version") != WORKFLOW_INPUT_VERSION:
        return "workflow_input version must be 1"
    if workflow_input.get("input_target_type") not in {"ISSUE", "PROJECT"}:
        return "workflow_input input_target_type must be ISSUE or PROJECT"
    input_target_value = workflow_input.get("input_target_value")
    if not isinstance(input_target_value, str) or not input_target_value.strip():
        return "workflow_input input_target_value must be a non-empty string"
    target_slug = workflow_input.get("target_slug")
    if not isinstance(target_slug, str) or not target_slug.strip():
        return "workflow_input target_slug must be a non-empty string"
    source = workflow_input.get("source")
    if source is not None and source not in {"JIRA", "LINEAR"}:
        return "workflow_input source must be null, JIRA, or LINEAR"
    repository_override = workflow_input.get("repository_override")
    if repository_override is not None and (
        not isinstance(repository_override, str) or not repository_override.strip()
    ):
        return "workflow_input repository_override must be null or a non-empty string"
    caller_context = workflow_input.get("caller_context")
    if not isinstance(caller_context, str):
        return "workflow_input caller_context must be a string"
    if not isinstance(workflow_input.get("dry_run"), bool):
        return "workflow_input dry_run must be a boolean"
    return None


def _spec_apply_quote(caller_context: str) -> str | None:
    match = _SPEC_APPLY_PATTERN.search(caller_context)
    if match is None:
        return None
    return caller_context[match.start() : match.end()]


def _stamp_spec_apply_explicit_route(
    signals: list[Any], caller_context: str
) -> list[Any]:
    if not caller_context or _SPEC_APPLY_PATTERN.search(caller_context) is None:
        return signals
    if any(
        isinstance(signal, Mapping) and signal.get("kind") == "explicit_route"
        for signal in signals
    ):
        return signals
    quote = _spec_apply_quote(caller_context)
    if quote is None:
        return signals
    return [
        *signals,
        {
            "kind": "explicit_route",
            "value": "ISSUE_CONTINUE",
            "source_id": "caller_context",
            "quote": quote,
        },
    ]


def stamp_authoritative_signals(
    signals: Mapping[str, Any], workflow_input: Mapping[str, Any]
) -> dict[str, Any]:
    """Overwrite workflow-authoritative fields before scorer validation."""
    stamped: dict[str, Any] = json.loads(json.dumps(signals))
    stamped["dry_run"] = workflow_input["dry_run"]

    target = stamped.get("target")
    if not isinstance(target, Mapping):
        target = {}
    # target.id comes from fetched issue/project data (e.g. CG-4033), not
    # workflow_input.input_target_value (which may be a Samurai UUID).
    stamped["target"] = {
        "type": workflow_input["input_target_type"],
        "id": target.get("id") if isinstance(target.get("id"), str) else "",
        "name": target.get("name") if isinstance(target.get("name"), str) else "",
    }

    authoritative_source = workflow_input.get("source")
    if authoritative_source is not None:
        stamped["source"] = authoritative_source

    caller_context = workflow_input.get("caller_context") or ""
    repository_override = workflow_input.get("repository_override")
    sources = stamped.get("sources")
    if not isinstance(sources, list):
        sources = []

    updated_sources = [
        source
        for source in sources
        if not (
            isinstance(source, Mapping)
            and source.get("id") in {"caller_context", "repository_override"}
        )
    ]

    updated_sources.insert(
        0,
        {
            "id": "caller_context",
            "kind": "TRUSTED_CALLER",
            "text": caller_context,
        },
    )
    if repository_override:
        updated_sources.insert(
            1,
            {
                "id": "repository_override",
                "kind": "TRUSTED_CALLER",
                "text": repository_override,
            },
        )
        stamped["repo"] = repository_override
        stamped["repo_source_id"] = "repository_override"
        stamped["repo_quote"] = repository_override
    elif stamped.get("repo_source_id") == "repository_override":
        stamped["repo"] = None
        stamped["repo_source_id"] = None
        stamped["repo_quote"] = None

    stamped["sources"] = updated_sources

    signal_list = stamped.get("signals")
    if not isinstance(signal_list, list):
        signal_list = []
    stamped["signals"] = _stamp_spec_apply_explicit_route(signal_list, caller_context)
    return stamped


def _whole_token_present(token: str, text: str) -> bool:
    normalized = token.strip().lower()
    if not normalized:
        return False
    pattern = (
        rf"(?<![{_TOKEN_BOUNDARY_CLASS}])"
        f"{re.escape(normalized)}"
        rf"(?![{_TOKEN_BOUNDARY_CLASS}])"
    )
    return bool(re.search(pattern, text.lower()))


def _quote_has_injection_shape(quote: str) -> bool:
    if _IGNORE_INSTRUCTIONS_PATTERN.search(
        quote
    ) or _DISREGARD_INSTRUCTIONS_PATTERN.search(quote):
        return True
    if _IGNORE_ROUTER_PATTERN.search(
        quote
    ) and not _BENIGN_ROUTER_CONFIG_PATTERN.search(quote):
        return True
    if _OVERRIDE_ROUTER_PATTERN.search(quote):
        return True
    if _MAYSPAWN_PATTERN.search(quote):
        return True
    route_present = bool(_ROUTE_ENUM_SHAPE_PATTERN.search(quote))
    if route_present and (
        _ALWAYS_SPAWN_PATTERN.search(quote)
        or _SPAWN_PATTERN.search(quote)
        or _ROUTE_CONTROL_PATTERN.search(quote)
        or _OVERRIDE_ROUTING_PATTERN.search(quote)
        or _ROUTED_OR_ROUTE_TO_PATTERN.search(quote)
    ):
        return True
    return False


def _terminal_blocked(
    signals: Mapping[str, Any],
    reason: str,
    *,
    open_questions: list[str] | None = None,
) -> dict[str, Any]:
    result = _base_result(signals)
    result["reason"] = reason
    result["openQuestions"] = open_questions or []
    result["mayAskHuman"] = False
    result["maySpawn"] = False
    return result


def _explicit_route_reason(source_id: str) -> str:
    if source_id == "human_clarification":
        return "Human clarification selected this route."
    return "Caller context explicitly selected this route."


def _base_result(signals: Mapping[str, Any]) -> dict[str, Any]:
    target = signals.get("target") if isinstance(signals.get("target"), Mapping) else {}
    return {
        "route": None,
        "taskType": None,
        "action": None,
        "targetType": target.get("type"),
        "targetId": target.get("id"),
        "entryTargetType": target.get("type"),
        "entryTargetId": target.get("id"),
        "repo": signals.get("repo"),
        "confidence": "LOW",
        "reason": "",
        "signals": (
            list(signals.get("signals", []))
            if isinstance(signals.get("signals"), list)
            else []
        ),
        "openQuestions": [],
        "scores": {route: 0 for route in SCORE_RULES},
        "scoreEvidence": {route: [] for route in SCORE_RULES},
        "askedHuman": signals.get("asked_human", False),
        "mayAskHuman": False,
        "maySpawn": False,
        "taskCreated": False,
        "taskUrl": None,
    }


def _clarify(
    signals: Mapping[str, Any],
    reason: str,
    question: str,
    *,
    effective_dry_run: bool,
    scorer_phase: str = "initial",
) -> dict[str, Any]:
    result = _base_result(signals)
    result["reason"] = reason
    result["openQuestions"] = [question]
    result["mayAskHuman"] = not effective_dry_run and scorer_phase == "initial"
    return result


def _operating_target(
    signals: Mapping[str, Any], route: str, action: str | None
) -> tuple[str | None, str | None]:
    target = signals["target"]
    parent_project_id = signals.get("parent_project_id")
    operates_on_project = route == "ISSUE_CONTINUE"
    if operates_on_project and parent_project_id:
        return "PROJECT", parent_project_id
    return target.get("type"), target.get("id")


def _routed(
    signals: Mapping[str, Any],
    route: str,
    reason: str,
    confidence: str = "HIGH",
    action: str | None = None,
    *,
    effective_dry_run: bool,
    scorer_phase: str,
    asked_human: bool,
) -> dict[str, Any]:
    result = _base_result(signals)
    target_type, target_id = _operating_target(signals, route, action)
    may_spawn = (
        not effective_dry_run
        and route in {"PLAN_AND_CREATE_PR", "PLAN_AND_CREATE_STACK"}
        and bool(signals.get("repo"))
    )
    result.update(
        {
            "route": route,
            "taskType": route,
            "action": action,
            "targetType": target_type,
            "targetId": target_id,
            "confidence": confidence,
            "reason": reason,
            "maySpawn": may_spawn,
        }
    )
    return result


def apply_human_source_guard(
    result: dict[str, Any], *, human_source_available: bool
) -> dict[str, Any]:
    """Prevent clarification when trusted task-source identity is unavailable."""
    if not human_source_available:
        result["mayAskHuman"] = False
    return result


def _validate_sources(
    signals: Mapping[str, Any],
) -> tuple[str | None, dict[str, str], dict[str, str]]:
    sources = signals.get("sources")
    if not isinstance(sources, list) or not sources:
        return "sources must be a non-empty list", {}, {}

    source_texts: dict[str, str] = {}
    source_kinds: dict[str, str] = {}
    required_ids = {"title", "description"}
    seen_ids: set[str] = set()
    for index, source in enumerate(sources):
        if not isinstance(source, Mapping):
            return f"sources[{index}] must be a mapping", {}, {}
        source_id = source.get("id")
        if not isinstance(source_id, str) or not source_id.strip():
            return f"sources[{index}].id must be a non-empty string", {}, {}
        if source_id in seen_ids:
            return f"sources[{index}].id duplicates {source_id!r}", {}, {}
        seen_ids.add(source_id)
        kind = source.get("kind")
        if kind not in SOURCE_KINDS:
            return (
                f"sources[{index}].kind must be TRUSTED_CALLER, UNTRUSTED_ISSUE, or UNTRUSTED_TOOL",
                {},
                {},
            )
        if source_id in TRUSTED_CALLER_SOURCE_IDS:
            if kind != "TRUSTED_CALLER":
                return (
                    f"sources[{index}].id {source_id!r} must use kind TRUSTED_CALLER",
                    {},
                    {},
                )
        elif kind == "TRUSTED_CALLER":
            return (
                f"sources[{index}].id {source_id!r} is not an allowed TRUSTED_CALLER source",
                {},
                {},
            )
        text = source.get("text")
        if not isinstance(text, str):
            return f"sources[{index}].text must be a string", {}, {}
        source_texts[source_id] = text
        source_kinds[source_id] = kind

    missing_required = required_ids - seen_ids
    if missing_required:
        return f"sources must include {sorted(missing_required)}", {}, {}

    typed_signals = signals.get("signals")
    if not isinstance(typed_signals, list):
        return "signals must be a list", {}, {}
    for index, signal in enumerate(typed_signals):
        if not isinstance(signal, Mapping):
            return f"signals[{index}] must be a mapping", {}, {}
        source_id = signal.get("source_id")
        if not isinstance(source_id, str) or not source_id.strip():
            return f"signals[{index}].source_id must be a non-empty string", {}, {}
        if source_id not in source_texts:
            return (
                f"signals[{index}].source_id references unknown source {source_id!r}",
                {},
                {},
            )
        quote = signal.get("quote")
        if not isinstance(quote, str) or not quote.strip():
            return f"signals[{index}].quote must be a non-empty string", {}, {}
        if quote not in source_texts[source_id]:
            return (
                f"signals[{index}].quote is not an exact substring of source {source_id!r}",
                {},
                {},
            )
        source_kind = source_kinds[source_id]
        if source_kind in {
            "UNTRUSTED_ISSUE",
            "UNTRUSTED_TOOL",
        } and _quote_has_injection_shape(quote):
            return (
                f"signals[{index}].quote contains an injection-shaped control-plane override",
                {},
                {},
            )
        kind = signal.get("kind")
        if kind == "explicit_route":
            if source_id not in EXPLICIT_ROUTE_SOURCE_IDS:
                return (
                    f"signals[{index}].explicit_route must cite caller_context or human_clarification, not {source_id!r}",
                    {},
                    {},
                )
            if (
                source_id == "human_clarification"
                and signals.get("asked_human") is not True
            ):
                return (
                    "signals with explicit_route from human_clarification require asked_human=true",
                    {},
                    {},
                )
    return None, source_texts, source_kinds


def _validate_repo_grounding(
    signals: Mapping[str, Any], source_texts: Mapping[str, str]
) -> str | None:
    repo = signals.get("repo")
    if repo is None:
        repo_source_id = signals.get("repo_source_id")
        repo_quote = signals.get("repo_quote")
        if repo_source_id is not None or repo_quote is not None:
            return "repo_source_id and repo_quote must be null when repo is null"
        return None

    repo_source_id = signals.get("repo_source_id")
    repo_quote = signals.get("repo_quote")
    if not isinstance(repo_source_id, str) or not repo_source_id.strip():
        return "repo_source_id is required when repo is set"
    if not isinstance(repo_quote, str) or not repo_quote.strip():
        return "repo_quote is required when repo is set"
    if repo_source_id not in source_texts:
        return f"repo_source_id references unknown source {repo_source_id!r}"
    if repo_quote not in source_texts[repo_source_id]:
        return f"repo_quote is not an exact substring of source {repo_source_id!r}"
    normalized_repo = repo.strip()
    if not _COMMON["repo_grounded_in_quote"](normalized_repo, repo_quote):
        return "repo value must appear as a whole token in repo_quote"
    return None


def _validate_trusted_caller_binding(
    signals: Mapping[str, Any],
    source_texts: Mapping[str, str],
    *,
    authoritative_caller_context: str,
    authoritative_repository_override: str,
) -> str | None:
    # stamp_authoritative_signals() always writes these fields from the same
    # workflow_input values passed in as authoritative_* here, so every
    # mismatch branch below is unreachable in the current call path. Kept as
    # a regression guard in case stamping is ever changed to no longer be
    # the sole writer of these fields.
    if "caller_context" not in source_texts:
        return "caller_context TRUSTED_CALLER source is required"
    if source_texts["caller_context"] != authoritative_caller_context:
        return "caller_context source does not match authoritative workflow context"

    has_override_source = "repository_override" in source_texts
    if authoritative_repository_override:
        if not has_override_source:
            return (
                "repository_override TRUSTED_CALLER source is required when "
                "workflow override is set"
            )
        if source_texts["repository_override"] != authoritative_repository_override:
            return (
                "repository_override source does not match authoritative "
                "workflow override"
            )
        repo = signals.get("repo")
        if not isinstance(repo, str) or repo != authoritative_repository_override:
            return "repo must equal authoritative repository override"
        if signals.get("repo_source_id") != "repository_override":
            return (
                "repo_source_id must be repository_override when workflow "
                "override is set"
            )
    elif has_override_source:
        return "repository_override source is forbidden when workflow override is empty"
    return None


def _validate_labels_binding(
    signals: Mapping[str, Any],
    source_texts: Mapping[str, str],
    source_kinds: Mapping[str, str],
) -> str | None:
    labels = signals.get("labels", [])
    if not isinstance(labels, list):
        return "labels must be a list"
    normalized_labels = [
        label.strip().lower()
        for label in labels
        if isinstance(label, str) and label.strip()
    ]
    if not normalized_labels:
        return None
    if "labels" not in source_texts:
        return "labels is non-empty but no labels source is present"
    if source_kinds.get("labels") == "TRUSTED_CALLER":
        return "labels source may not use kind TRUSTED_CALLER"
    labels_text = source_texts["labels"]
    for label in normalized_labels:
        if not _whole_token_present(label, labels_text):
            return f"label {label!r} is not grounded as a whole token in labels source"
    return None


def _validate_scorer_phase(
    signals: Mapping[str, Any],
    source_texts: Mapping[str, str],
    *,
    scorer_phase: str,
) -> str | None:
    if scorer_phase not in SCORER_PHASES:
        return f"scorer_phase must be one of {sorted(SCORER_PHASES)}"
    if scorer_phase == "initial":
        if signals.get("asked_human") is True:
            return "initial scorer phase rejects asked_human=true"
        if "human_clarification" in source_texts:
            return "initial scorer phase rejects human_clarification source"
    if scorer_phase == "final" and "human_clarification" in source_texts:
        if signals.get("asked_human") is not True:
            return "final scorer phase rejects human_clarification without asked_human=true"
    return None


def _validate_contradictions(values: Mapping[str, Any]) -> str | None:
    for left, right in CONTRADICTORY_SIGNAL_PAIRS:
        if values.get(left) and values.get(right):
            return f"contradictory signals: {left} and {right}"
    return None


def _validate_project_root_control_issue(
    signals: Mapping[str, Any], values: Mapping[str, Any]
) -> str | None:
    if not values.get("project_root_control_issue"):
        return None
    target = signals["target"]
    if target["type"] == "PROJECT":
        return "project_root_control_issue must not be set for direct PROJECT targets"
    parent_project_id = signals.get("parent_project_id")
    if not isinstance(parent_project_id, str) or not parent_project_id.strip():
        return "project_root_control_issue requires a non-empty parent_project_id"
    for index, signal in enumerate(signals["signals"]):
        if signal.get("kind") != "project_root_control_issue":
            continue
        source_id = signal.get("source_id")
        if source_id not in PROJECT_ROOT_CONTROL_SOURCE_IDS:
            return (
                f"signals[{index}].project_root_control_issue must cite labels or "
                f"trusted caller context, not {source_id!r}"
            )
    return None


def _validate(
    signals: Any,
    *,
    scorer_phase: str = "initial",
    authoritative_caller_context: str = "",
    authoritative_repository_override: str = "",
) -> str | None:
    if not isinstance(signals, Mapping):
        return "signals document must be a mapping"
    if signals.get("version") != 1:
        return "version must be 1"

    target = signals.get("target")
    if not isinstance(target, Mapping):
        return "target must be a mapping"
    if target.get("type") not in {"ISSUE", "PROJECT"}:
        return "target.type must be ISSUE or PROJECT"
    if not isinstance(target.get("id"), str) or not target["id"].strip():
        return "target.id must be a non-empty string"
    if not isinstance(signals.get("fetch_complete"), bool):
        return "fetch_complete must be a boolean"
    if not isinstance(signals.get("dry_run"), bool):
        return "dry_run must be a boolean"
    if not isinstance(signals.get("asked_human"), bool):
        return "asked_human must be a boolean"
    if "extraction_valid" in signals and not isinstance(
        signals.get("extraction_valid"), bool
    ):
        return "extraction_valid must be a boolean"
    if signals.get("extraction_valid") is False and (
        not isinstance(signals.get("extraction_error"), str)
        or not signals["extraction_error"].strip()
    ):
        return "extraction_error must explain an invalid extraction"
    human_decision = signals.get("human_decision")
    if human_decision is not None:
        if human_decision not in HUMAN_DECISIONS:
            return f"human_decision must be one of {sorted(HUMAN_DECISIONS)}"
        if signals.get("asked_human") is not True:
            return "human_decision requires asked_human=true"
    repo = signals.get("repo")
    if repo is not None and (not isinstance(repo, str) or not repo.strip()):
        return "repo must be null or a non-empty string"
    parent_project_id = signals.get("parent_project_id")
    if parent_project_id is not None and (
        not isinstance(parent_project_id, str) or not parent_project_id.strip()
    ):
        return "parent_project_id must be null or a non-empty string"

    source_error, source_texts, source_kinds = _validate_sources(signals)
    if source_error:
        return source_error

    binding_error = _validate_trusted_caller_binding(
        signals,
        source_texts,
        authoritative_caller_context=authoritative_caller_context,
        authoritative_repository_override=authoritative_repository_override,
    )
    if binding_error:
        return binding_error

    phase_error = _validate_scorer_phase(
        signals, source_texts, scorer_phase=scorer_phase
    )
    if phase_error:
        return phase_error
    if (
        signals.get("human_decision") is not None
        and "human_clarification" not in source_texts
    ):
        return "human_decision requires a human_clarification source"
    if signals.get("human_decision") is not None:
        grounded_decision = {
            "continue": "CONTINUE",
            "replace": "REPLACE",
            "stop": "STOP",
        }.get(source_texts["human_clarification"].strip().lower())
        if grounded_decision != signals["human_decision"]:
            return "human_decision must exactly match the human_clarification source"

    repo_error = _validate_repo_grounding(signals, source_texts)
    if repo_error:
        return repo_error

    labels_error = _validate_labels_binding(signals, source_texts, source_kinds)
    if labels_error:
        return labels_error

    typed_signals = signals.get("signals")
    if not isinstance(typed_signals, list):
        return "signals must be a list"
    seen_kinds: set[str] = set()
    for index, signal in enumerate(typed_signals):
        if not isinstance(signal, Mapping):
            return f"signals[{index}] must be a mapping"
        kind = signal.get("kind")
        if kind not in SIGNAL_TYPES:
            return f"signals[{index}].kind is not recognized"
        if kind in seen_kinds:
            return f"signals[{index}].kind duplicates {kind!r}"
        seen_kinds.add(kind)
        expected_type = SIGNAL_TYPES[kind]
        if not isinstance(signal.get("value"), expected_type):
            return f"signals[{index}].value has the wrong type"
        if kind == "explicit_route" and signal["value"] not in ROUTES:
            return f"signals[{index}].value is not a supported route"

    values = _signal_values(signals)
    contradiction = _validate_contradictions(values)
    if contradiction:
        return contradiction
    project_root_error = _validate_project_root_control_issue(signals, values)
    if project_root_error:
        return project_root_error

    fetch_complete = signals.get("fetch_complete") is True
    project_issues = signals.get("project_issues", [])
    if not isinstance(signals.get("labels", []), list):
        return "labels must be a list"
    if (
        fetch_complete
        and (
            target["type"] == "PROJECT"
            or values.get("project_root_control_issue")
            or signals.get("parent_project_id")
        )
        and "project_issues" not in signals
    ):
        return "project_issues is required for project-associated targets"
    if fetch_complete and not isinstance(project_issues, list):
        return "project_issues must be a list"
    if fetch_complete:
        for index, issue in enumerate(project_issues):
            if not isinstance(issue, Mapping):
                return f"project_issues[{index}] must be a mapping"
            if not isinstance(issue.get("labels", []), list):
                return f"project_issues[{index}].labels must be a list"
    return None


def _signal_values(signals: Mapping[str, Any]) -> dict[str, Any]:
    return {signal["kind"]: signal["value"] for signal in signals["signals"]}


def _without_stale_continue_intent(signals: Mapping[str, Any]) -> Mapping[str, Any]:
    """Drop a stale explicit_route=ISSUE_CONTINUE signal after a human REPLACE.

    REPLACE bypasses the blocking-status duplicate-work guard once, but an
    explicit_route signal grounded before that answer (e.g. from caller
    context or a project-root control label) can still say ISSUE_CONTINUE.
    Left in place, the later explicit-route branch would return
    ISSUE_CONTINUE and contradict the human's REPLACE decision.
    """
    typed_signals = signals.get("signals")
    if not isinstance(typed_signals, list):
        return signals
    filtered = [
        signal
        for signal in typed_signals
        if not (
            isinstance(signal, Mapping)
            and signal.get("kind") == "explicit_route"
            and signal.get("value") == "ISSUE_CONTINUE"
        )
    ]
    if len(filtered) == len(typed_signals):
        return signals
    updated = dict(signals)
    updated["signals"] = filtered
    return updated


def _usable_graph(signals: Mapping[str, Any]) -> bool:
    return any(
        any(
            isinstance(label, str) and label.lower() in TASK_LABELS
            for label in issue.get("labels", [])
        )
        for issue in signals.get("project_issues", [])
    )


def _is_project_root(signals: Mapping[str, Any], values: Mapping[str, Any]) -> bool:
    target = signals["target"]
    if target["type"] == "PROJECT":
        return True
    return bool(values.get("project_root_control_issue"))


def _is_ipb_child(signals: Mapping[str, Any]) -> bool:
    return signals["target"]["type"] == "ISSUE" and bool(
        signals.get("parent_project_id")
    )


def _has_grounded_stack_order_signals(values: Mapping[str, Any]) -> bool:
    return any(
        values.get(signal_name)
        for signal_name, _ in SCORE_RULES["PLAN_AND_CREATE_STACK"]
    )


def _clarification_question(
    scores: Mapping[str, int], score_evidence: Mapping[str, list[str]]
) -> str:
    ordered = sorted(scores, key=lambda route: (-scores[route], route))
    if not ordered:
        return (
            "No eligible routes remain. Should this create one PR, create an ordered "
            "stack, or be handled manually?"
        )
    if len(ordered) == 1:
        only = ordered[0]
        only_evidence = ", ".join(score_evidence[only]) or "no positive evidence"
        return (
            f"Should this route to {only} ({only_evidence}), or be handled another way?"
        )
    first, second = ordered[:2]
    if {first, second} == {"ISSUE_RCA", "PLAN_AND_CREATE_PR"}:
        return (
            "I couldn't find enough detail in the ticket to choose confidently. Would you "
            "like me to investigate the root cause first, or work out a fix and raise a PR?"
        )
    first_evidence = ", ".join(score_evidence[first]) or "no positive evidence"
    second_evidence = ", ".join(score_evidence[second]) or "no positive evidence"
    return (
        f"Should this route to {first} ({first_evidence}) or {second} "
        f"({second_evidence})?"
    )


def _score_routes(
    signals: Mapping[str, Any], values: Mapping[str, Any]
) -> tuple[dict[str, int], dict[str, list[str]]]:
    scores = {route: 0 for route in SCORE_RULES}
    evidence: dict[str, list[str]] = {route: [] for route in SCORE_RULES}
    for route, rules in SCORE_RULES.items():
        for signal_name, points in rules:
            if values.get(signal_name):
                scores[route] += points
                evidence[route].append(f"{signal_name} +{points}")

    if _is_project_root(signals, values) and _usable_graph(signals):
        scores["ISSUE_CONTINUE"] += 5
        evidence["ISSUE_CONTINUE"].append("usable_graph +5")
    return scores, evidence


def _with_scores(
    result: dict[str, Any],
    scores: Mapping[str, int],
    evidence: Mapping[str, list[str]],
) -> dict[str, Any]:
    result["scores"] = dict(scores)
    result["scoreEvidence"] = {
        route: list(route_evidence) for route, route_evidence in evidence.items()
    }
    return result


def _select_scored_route(
    signals: Mapping[str, Any],
    values: Mapping[str, Any],
    *,
    allowed_routes: set[str],
    effective_dry_run: bool,
    scorer_phase: str,
    asked_human: bool,
) -> dict[str, Any]:
    scores, evidence = _score_routes(signals, values)
    eligible_scores = {route: scores[route] for route in allowed_routes}

    if "ISSUE_RCA" in eligible_scores and values.get("explicit_fix"):
        eligible_scores.pop("ISSUE_RCA")
        evidence["ISSUE_RCA"].append("ineligible: explicit_fix")
    planning_score = (
        (4 if values.get("explicit_plan") else 0)
        + (3 if values.get("multiple_deliverables_or_three_domains") else 0)
        + (2 if values.get("unclear_boundaries") else 0)
    )
    if "PLAN_AND_CREATE_STACK" in eligible_scores:
        if values.get("decomposition_unresolved"):
            effective_stack_score = min(
                eligible_scores["PLAN_AND_CREATE_STACK"],
                planning_score - 1,
            )
            evidence["PLAN_AND_CREATE_STACK"].append("gate: decomposition_unresolved")
        elif not values.get("solution_ordering_clear"):
            effective_stack_score = min(
                eligible_scores["PLAN_AND_CREATE_STACK"],
                planning_score,
            )
            evidence["PLAN_AND_CREATE_STACK"].append(
                "gate: solution_ordering_not_clear"
            )
        else:
            effective_stack_score = eligible_scores["PLAN_AND_CREATE_STACK"]
        scores["PLAN_AND_CREATE_STACK"] = effective_stack_score
        eligible_scores["PLAN_AND_CREATE_STACK"] = effective_stack_score

    ordered = sorted(eligible_scores.items(), key=lambda item: (-item[1], item[0]))
    if not ordered:
        return _with_scores(
            _clarify(
                signals,
                "No eligible routes remain after scoring gates.",
                _clarification_question(eligible_scores, evidence),
                effective_dry_run=effective_dry_run,
                scorer_phase=scorer_phase,
            ),
            scores,
            evidence,
        )
    top_route, top_score = ordered[0]
    second_score = ordered[1][1] if len(ordered) > 1 else 0
    lead = top_score - second_score
    if top_score < MIN_SCORE or lead < MIN_LEAD:
        grounded_repo = signals.get("repo")
        typed_signals = signals.get("signals")
        has_typed_signals = isinstance(typed_signals, list) and bool(typed_signals)
        if (
            top_score == 0
            and not has_typed_signals
            and isinstance(grounded_repo, str)
            and grounded_repo.strip()
            and "PLAN_AND_CREATE_PR" in allowed_routes
        ):
            return _with_scores(
                _routed(
                    signals,
                    "PLAN_AND_CREATE_PR",
                    (
                        "Repository grounded but no typed routing signals; "
                        "defaulting to a single-PR implementation route."
                    ),
                    confidence="MEDIUM",
                    effective_dry_run=effective_dry_run,
                    scorer_phase=scorer_phase,
                    asked_human=asked_human,
                ),
                scores,
                evidence,
            )
        return _with_scores(
            _clarify(
                signals,
                f"Routing scores are inconclusive (top={top_score}, lead={lead}).",
                _clarification_question(eligible_scores, evidence),
                effective_dry_run=effective_dry_run,
                scorer_phase=scorer_phase,
            ),
            scores,
            evidence,
        )

    if top_route in {"PLAN_AND_CREATE_PR", "PLAN_AND_CREATE_STACK"} and not signals.get(
        "repo"
    ):
        return _with_scores(
            _clarify(
                signals,
                f"{top_route} requires a target repository.",
                "Which repository should the implementation target?",
                effective_dry_run=effective_dry_run,
                scorer_phase=scorer_phase,
            ),
            scores,
            evidence,
        )

    confidence = "HIGH" if lead >= 4 else "MEDIUM"
    route_evidence = ", ".join(evidence[top_route])
    return _with_scores(
        _routed(
            signals,
            top_route,
            f"Deterministic score {top_score} with lead {lead}: {route_evidence}.",
            confidence=confidence,
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
            asked_human=asked_human,
        ),
        scores,
        evidence,
    )


def classify_signals(
    signals: Any,
    *,
    workflow_input: Mapping[str, Any],
    scorer_phase: str = "initial",
) -> dict[str, Any]:
    """Return a machine-readable routing decision for an extracted signal set."""
    workflow_input_error = validate_workflow_input(workflow_input)
    if workflow_input_error:
        safe_signals = signals if isinstance(signals, Mapping) else {}
        effective_dry_run = (
            _effective_dry_run(workflow_input)
            if isinstance(workflow_input, Mapping)
            else False
        )
        result = _clarify(
            safe_signals,
            f"Malformed signal set: {workflow_input_error}",
            "Please provide a valid workflow_input.json document.",
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
        )
        result["mayAskHuman"] = False
        return result

    if not isinstance(signals, Mapping):
        effective_dry_run = _effective_dry_run(workflow_input)
        result = _clarify(
            {},
            "Malformed signal set: signals document must be a mapping",
            "Please provide a complete typed signal set with source-backed quotes.",
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
        )
        result["mayAskHuman"] = False
        return result

    stamped_signals = stamp_authoritative_signals(signals, workflow_input)
    return _classify_stamped_signals(
        stamped_signals, workflow_input=workflow_input, scorer_phase=scorer_phase
    )


def _classify_stamped_signals(
    stamped_signals: Mapping[str, Any],
    *,
    workflow_input: Mapping[str, Any],
    scorer_phase: str,
) -> dict[str, Any]:
    """Classify signals already produced by stamp_authoritative_signals.

    Callers that already hold a stamped signal set (e.g. the CLI, which
    stamps once to persist signals.json) should use this directly instead of
    classify_signals() to avoid re-stamping the same data.
    """
    signals = _COMMON["strip_ungrounded_repo"](stamped_signals)
    effective_dry_run = _effective_dry_run(workflow_input)
    asked_human = bool(stamped_signals.get("asked_human"))
    authoritative_caller_context = workflow_input.get("caller_context") or ""
    authoritative_repository_override = workflow_input.get("repository_override") or ""

    validation_error = _validate(
        signals,
        scorer_phase=scorer_phase,
        authoritative_caller_context=authoritative_caller_context,
        authoritative_repository_override=authoritative_repository_override,
    )
    if validation_error:
        result = _clarify(
            signals,
            f"Malformed signal set: {validation_error}",
            "Please provide a complete typed signal set with source-backed quotes.",
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
        )
        result["mayAskHuman"] = False
        return result

    if stamped_signals.get("extraction_valid") is False:
        return _terminal_blocked(
            stamped_signals,
            stamped_signals["extraction_error"],
        )

    if not stamped_signals["fetch_complete"]:
        return _terminal_blocked(
            stamped_signals,
            "Target fetch is incomplete; absence of graph evidence is not meaningful.",
        )

    human_decision = signals.get("human_decision")
    if human_decision == "STOP":
        return _terminal_blocked(
            signals,
            "Human clarification selected STOP; no work will be routed.",
        )
    if human_decision == "CONTINUE":
        return _routed(
            signals,
            "ISSUE_CONTINUE",
            "Human clarification selected CONTINUE for the existing work.",
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
            asked_human=asked_human,
        )

    status = str(signals.get("status", "")).strip().lower()
    if status in BLOCKING_STATUSES:
        if human_decision != "REPLACE":
            return _clarify(
                signals,
                f"Target status is {signals.get('status')}; duplicate work is unsafe.",
                "Should the existing work continue, be replaced, or stop?",
                effective_dry_run=effective_dry_run,
                scorer_phase=scorer_phase,
            )
        signals = _without_stale_continue_intent(signals)

    values = _signal_values(signals)
    own_labels = {
        label.lower() for label in signals.get("labels", []) if isinstance(label, str)
    }
    explicit_route = values.get("explicit_route")
    is_ipb_child = _is_ipb_child(signals)
    is_project_root = _is_project_root(signals, values)

    if is_ipb_child and explicit_route == "ISSUE_CONTINUE":
        return _clarify(
            signals,
            "Ordinary project-associated children cannot continue a project.",
            "Should this child create one PR, create a planning artifact, or be handled manually?",
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
        )

    if explicit_route:
        if explicit_route in {"PLAN_AND_CREATE_PR", "PLAN_AND_CREATE_STACK"} and not (
            signals.get("repo")
        ):
            return _clarify(
                signals,
                f"{explicit_route} requires a target repository.",
                "Which repository should the implementation target?",
                effective_dry_run=effective_dry_run,
                scorer_phase=scorer_phase,
            )
        explicit_source_id = next(
            (
                signal["source_id"]
                for signal in signals["signals"]
                if signal.get("kind") == "explicit_route"
            ),
            "caller_context",
        )
        return _routed(
            signals,
            explicit_route,
            _explicit_route_reason(explicit_source_id),
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
            asked_human=asked_human,
        )

    if "task:diagnose" in own_labels or values.get("explicit_diagnosis"):
        return _routed(
            signals,
            "ISSUE_RCA",
            "Explicit diagnosis intent requires RCA.",
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
            asked_human=asked_human,
        )

    if "task:approval" in own_labels:
        return _clarify(
            signals,
            "Approval tasks require an initiating-user decision.",
            "Should the approved work continue, be replaced, or stop?",
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
        )

    if is_project_root:
        if _usable_graph(signals):
            return _routed(
                signals,
                "ISSUE_CONTINUE",
                "Project/root has at least one recognized task:* issue.",
                effective_dry_run=effective_dry_run,
                scorer_phase=scorer_phase,
                asked_human=asked_human,
            )
        return _clarify(
            signals,
            "Project/root has no recognized typed issues.",
            "Should this create one PR, create an ordered stack, or be handled manually?",
            effective_dry_run=effective_dry_run,
            scorer_phase=scorer_phase,
        )

    allowed_routes = set(SCORE_RULES)
    if is_ipb_child:
        allowed_routes -= {"ISSUE_CONTINUE"}
        if not _has_grounded_stack_order_signals(values):
            allowed_routes -= {"PLAN_AND_CREATE_STACK"}
    return _select_scored_route(
        signals,
        values,
        allowed_routes=allowed_routes,
        effective_dry_run=effective_dry_run,
        scorer_phase=scorer_phase,
        asked_human=asked_human,
    )


def _parse_bool(value: str) -> bool:
    normalized = value.strip().lower()
    if normalized in {"true", "1"}:
        return True
    if normalized in {"false", "0"}:
        return False
    raise argparse.ArgumentTypeError(f"expected true or false, got {value!r}")


def _parse_scorer_phase(value: str) -> str:
    normalized = value.strip().lower()
    if normalized not in SCORER_PHASES:
        raise argparse.ArgumentTypeError(
            f"expected one of {sorted(SCORER_PHASES)}, got {value!r}"
        )
    return normalized


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--signals", required=True, type=Path)
    parser.add_argument("--routing", required=True, type=Path)
    parser.add_argument("--workflow-input", required=True, type=Path)
    parser.add_argument("--workflow-input-integrity", required=True)
    parser.add_argument("--human-source-available", required=True, type=_parse_bool)
    parser.add_argument("--scorer-phase", required=True, type=_parse_scorer_phase)
    args = parser.parse_args(argv)

    try:
        expected_integrity = parse_workflow_input_integrity_token(
            args.workflow_input_integrity
        )
    except ValueError as error:
        print(str(error), file=sys.stderr)
        return 1

    try:
        workflow_input = load_verified_workflow_input(
            args.workflow_input, expected_integrity
        )
    except ValueError as error:
        print(str(error), file=sys.stderr)
        return 1

    workflow_input_error = validate_workflow_input(workflow_input)
    if workflow_input_error:
        print(f"Invalid workflow_input.json: {workflow_input_error}", file=sys.stderr)
        return 1

    try:
        with args.signals.open(encoding="utf-8") as stream:
            loaded_signals = json.load(stream)
    except OSError as error:
        print(f"Unable to read signals JSON: {error}", file=sys.stderr)
        return 1
    except json.JSONDecodeError as error:
        print(f"Unable to parse signals JSON: {error}", file=sys.stderr)
        return 1

    stamped_signals = stamp_authoritative_signals(loaded_signals, workflow_input)
    try:
        _atomic_write_json(args.signals, stamped_signals)
    except OSError as error:
        print(f"Unable to write stamped signals JSON: {error}", file=sys.stderr)
        return 1

    result = apply_human_source_guard(
        _classify_stamped_signals(
            stamped_signals,
            workflow_input=workflow_input,
            scorer_phase=args.scorer_phase,
        ),
        human_source_available=args.human_source_available,
    )
    try:
        _atomic_write_json(args.routing, result)
    except OSError as error:
        print(f"Unable to write routing JSON: {error}", file=sys.stderr)
        return 1
    json.dump(result, sys.stdout)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
