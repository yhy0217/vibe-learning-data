#!/usr/bin/env python3
"""Validate and merge normalized source material with compact LLM extraction."""

from __future__ import annotations

import argparse
import json
import runpy
import sys
from collections.abc import Mapping
from pathlib import Path
from typing import Any

_COMMON = runpy.run_path(str(Path(__file__).with_name("route_issue_common.py")))
_SCORER = runpy.run_path(str(Path(__file__).with_name("route_issue_scorer.py")))
SIGNAL_TYPES: dict[str, type | tuple[type, ...]] = _SCORER["SIGNAL_TYPES"]
ROUTES: set[str] = _SCORER["ROUTES"]
SOURCE_KINDS = {"UNTRUSTED_ISSUE", "UNTRUSTED_TOOL", "TRUSTED_CALLER"}
EXTRACTION_KEYS = {
    "version",
    "repo",
    "repo_source_id",
    "repo_quote",
    "signals",
}
SOURCE_MATERIAL_KEYS = frozenset(
    {
        "version",
        "target",
        "source",
        "issue_assignee_email",
        "status",
        "fetch_complete",
        "parent_project_id",
        "labels",
        "project_issues",
        "sources",
    }
)


def _invalid_source_material_signals(reason: str) -> dict[str, Any]:
    return {
        "version": 1,
        "target": {"id": "unresolved", "name": ""},
        "status": "",
        "fetch_complete": True,
        "parent_project_id": None,
        "labels": [],
        "project_issues": [],
        "sources": [
            {"id": "title", "kind": "UNTRUSTED_ISSUE", "text": ""},
            {"id": "description", "kind": "UNTRUSTED_ISSUE", "text": ""},
        ],
        "asked_human": False,
        "repo": None,
        "repo_source_id": None,
        "repo_quote": None,
        "signals": [],
        "extraction_valid": False,
        "extraction_error": f"Source material validation failed: {reason}",
    }


def _safe_failed_extraction_signals(
    source_material: Mapping[str, Any],
    reason: str,
    *,
    mark_extraction_invalid: bool = True,
) -> dict[str, Any]:
    source_texts = _validate_sources(source_material)
    safe_source_material = {
        key: value
        for key, value in source_material.items()
        if key in SOURCE_MATERIAL_KEYS
    }
    safe_source_material["sources"] = [
        source
        for source in source_material["sources"]
        if isinstance(source, Mapping) and source.get("id") in source_texts
    ]
    safe_source_material.update(
        {
            "asked_human": False,
            "repo": None,
            "repo_source_id": None,
            "repo_quote": None,
            "signals": [],
        }
    )
    if mark_extraction_invalid:
        safe_source_material["extraction_valid"] = False
        safe_source_material["extraction_error"] = reason
    return safe_source_material


def _validate_sources(source_material: Mapping[str, Any]) -> dict[str, str]:
    sources = source_material.get("sources")
    if not isinstance(sources, list):
        raise ValueError("source_material.sources must be a list")
    source_texts: dict[str, str] = {}
    for index, source in enumerate(sources):
        if not isinstance(source, Mapping):
            raise ValueError(f"source_material.sources[{index}] must be an object")
        source_id = source.get("id")
        kind = source.get("kind")
        text = source.get("text")
        if not isinstance(source_id, str) or not source_id:
            raise ValueError(f"source_material.sources[{index}].id must be non-empty")
        if source_id in source_texts:
            raise ValueError(f"source_material source id {source_id!r} is duplicated")
        if kind not in SOURCE_KINDS:
            raise ValueError(f"source_material source {source_id!r} has invalid kind")
        if not isinstance(text, str):
            raise ValueError(
                f"source_material source {source_id!r}.text must be a string"
            )
        source_texts[source_id] = text
    missing = {"title", "description"} - source_texts.keys()
    if missing:
        raise ValueError(f"source_material.sources must include {sorted(missing)}")
    return source_texts


def validate_source_material(source_material: Mapping[str, Any]) -> None:
    _validate_sources(source_material)
    if source_material.get("version") != 1:
        raise ValueError("source_material.version must be 1")
    target = source_material.get("target")
    if not isinstance(target, Mapping):
        raise ValueError("source_material.target must be an object")
    if not isinstance(target.get("id"), str) or not target["id"].strip():
        raise ValueError("source_material.target.id must be non-empty")
    if not isinstance(source_material.get("fetch_complete"), bool):
        raise ValueError("source_material.fetch_complete must be a boolean")
    if not isinstance(source_material.get("labels", []), list):
        raise ValueError("source_material.labels must be a list")
    if not isinstance(source_material.get("project_issues", []), list):
        raise ValueError("source_material.project_issues must be a list")


def with_trusted_caller_context(
    source_material: Mapping[str, Any], workflow_input: Mapping[str, Any]
) -> dict[str, Any]:
    merged = dict(source_material)
    sources = list(source_material.get("sources") or [])
    caller_context = workflow_input.get("caller_context")
    if isinstance(caller_context, str) and caller_context:
        sources.append(
            {"id": "caller_context", "kind": "TRUSTED_CALLER", "text": caller_context}
        )
    merged["sources"] = sources
    return merged


def prepare_source_material_for_extraction(
    source_material: Mapping[str, Any],
    workflow_input: Mapping[str, Any] | None = None,
) -> dict[str, Any]:
    """Apply deterministic source stamps before extraction validation or merge."""
    prepared = _COMMON["stamp_labels_source"](source_material)
    if workflow_input is not None:
        prepared = with_trusted_caller_context(prepared, workflow_input)
    return prepared


def merge_signals(
    source_material: Mapping[str, Any],
    extraction: Mapping[str, Any],
) -> dict[str, Any]:
    source_material = _COMMON["stamp_labels_source"](source_material)
    source_texts = _validate_sources(source_material)
    unexpected = set(extraction) - EXTRACTION_KEYS
    if unexpected:
        raise ValueError(f"extraction contains forbidden fields: {sorted(unexpected)}")
    if extraction.get("version") != 1:
        raise ValueError("extraction.version must be 1")
    signals = extraction.get("signals")
    if not isinstance(signals, list):
        raise ValueError("extraction.signals must be a list")
    seen_kinds: set[str] = set()
    for index, signal in enumerate(signals):
        if not isinstance(signal, Mapping):
            raise ValueError(f"extraction.signals[{index}] must be an object")
        source_id = signal.get("source_id")
        quote = signal.get("quote")
        if source_id not in source_texts:
            raise ValueError(
                f"extraction.signals[{index}] references unknown source {source_id!r}"
            )
        if not isinstance(quote, str) or quote not in source_texts[source_id]:
            raise ValueError(
                f"extraction.signals[{index}].quote is not grounded in source {source_id!r}"
            )
        kind = signal.get("kind")
        if kind not in SIGNAL_TYPES:
            raise ValueError(f"extraction.signals[{index}].kind is not recognized")
        if kind in seen_kinds:
            raise ValueError(f"extraction.signals[{index}].kind duplicates {kind!r}")
        seen_kinds.add(kind)
        expected_type = SIGNAL_TYPES[kind]
        if not isinstance(signal.get("value"), expected_type):
            raise ValueError(f"extraction.signals[{index}].value has the wrong type")
        if kind == "explicit_route" and signal["value"] not in ROUTES:
            raise ValueError(
                f"extraction.signals[{index}].value is not a supported route"
            )

    repo = extraction.get("repo")
    repo_source_id = extraction.get("repo_source_id")
    repo_quote = extraction.get("repo_quote")
    if repo is None:
        if repo_source_id is not None or repo_quote is not None:
            raise ValueError("repo evidence fields must be null when repo is null")
    else:
        if not isinstance(repo, str) or not repo:
            raise ValueError("extraction.repo must be null or a non-empty string")
        if repo_source_id not in source_texts:
            raise ValueError("repo_source_id must reference normalized source material")
        if (
            not isinstance(repo_quote, str)
            or repo_quote not in source_texts[repo_source_id]
        ):
            raise ValueError("repo_quote must be an exact substring of its source")

    merged = dict(source_material)
    merged.update(
        {
            "asked_human": False,
            "repo": repo,
            "repo_source_id": repo_source_id,
            "repo_quote": repo_quote,
            "signals": list(signals),
            "extraction_valid": True,
            "extraction_error": None,
        }
    )
    return _COMMON["strip_ungrounded_repo"](merged)


def merge_or_fail_closed(
    source_material: Mapping[str, Any],
    extraction: Mapping[str, Any],
    *,
    extraction_load_error: str | None = None,
) -> dict[str, Any]:
    try:
        validate_source_material(source_material)
    except ValueError as error:
        return _invalid_source_material_signals(str(error))
    if source_material.get("fetch_complete") is False:
        return _safe_failed_extraction_signals(
            source_material,
            "Extraction ignored because target fetch is incomplete.",
            mark_extraction_invalid=False,
        )
    if extraction_load_error:
        return _safe_failed_extraction_signals(
            source_material,
            f"Extraction validation failed after fallback: {extraction_load_error}",
        )
    try:
        return merge_signals(source_material, extraction)
    except ValueError as error:
        return _safe_failed_extraction_signals(
            source_material,
            f"Extraction validation failed after fallback: {error}",
        )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-material", required=True, type=Path)
    parser.add_argument("--extraction", required=True, type=Path)
    parser.add_argument("--signals", required=True, type=Path)
    parser.add_argument("--workflow-input", type=Path)
    args = parser.parse_args(argv)
    try:
        try:
            source_material = _COMMON["load_json_object"](args.source_material)
        except (OSError, json.JSONDecodeError, ValueError) as error:
            merged = _invalid_source_material_signals(str(error))
        else:
            if args.workflow_input:
                workflow_input = _COMMON["load_json_object"](args.workflow_input)
                source_material = prepare_source_material_for_extraction(
                    source_material, workflow_input
                )
            else:
                source_material = prepare_source_material_for_extraction(
                    source_material
                )
            extraction_load_error = None
            if source_material.get("fetch_complete") is False:
                extraction = {}
            else:
                try:
                    extraction = _COMMON["load_json_object"](args.extraction)
                except (OSError, json.JSONDecodeError, ValueError) as error:
                    extraction = {}
                    extraction_load_error = str(error)
            merged = merge_or_fail_closed(
                source_material,
                extraction,
                extraction_load_error=extraction_load_error,
            )
        _COMMON["atomic_write_json"](args.signals, merged)
    except (OSError, json.JSONDecodeError, ValueError) as error:
        print(str(error), file=sys.stderr)
        return 1
    _COMMON["emit_json"]({"merged": True, "signal_count": len(merged["signals"])})
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
