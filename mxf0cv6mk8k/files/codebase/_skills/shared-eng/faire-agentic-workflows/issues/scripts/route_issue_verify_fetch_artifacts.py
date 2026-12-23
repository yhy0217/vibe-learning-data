#!/usr/bin/env python3
"""Verify fetch_source_material wrote required artifact JSON files."""

from __future__ import annotations

import argparse
import json
import runpy
import sys
from pathlib import Path
from typing import Any

_COMMON = runpy.run_path(str(Path(__file__).with_name("route_issue_common.py")))
_MERGE = runpy.run_path(str(Path(__file__).with_name("route_issue_merge_signals.py")))


def _source_ids(sources: list[Any]) -> set[str]:
    ids: set[str] = set()
    for source in sources:
        if isinstance(source, dict) and isinstance(source.get("id"), str):
            ids.add(source["id"])
    return ids


def assess_source_material(source_material: dict[str, Any]) -> str | None:
    """Return a failure reason, or None when source_material satisfies the contract."""
    if "fetch_complete" not in source_material:
        return "source_material.json missing required key 'fetch_complete'"
    if not isinstance(source_material["fetch_complete"], bool):
        return "source_material.json key 'fetch_complete' must be a bool"

    if "sources" not in source_material:
        return "source_material.json missing required key 'sources'"
    sources = source_material["sources"]
    if not isinstance(sources, list):
        return "source_material.json key 'sources' must be a list"
    if source_material["fetch_complete"] and not sources:
        return (
            "source_material.json key 'sources' must be non-empty when "
            "fetch_complete is true"
        )

    if not source_material["fetch_complete"]:
        return None

    if "version" not in source_material:
        return "source_material.json missing required key 'version' when fetch_complete is true"

    target = source_material.get("target")
    if not isinstance(target, dict):
        return "source_material.json key 'target' must be an object when fetch_complete is true"
    if not isinstance(target.get("id"), str) or not target.get("id"):
        return "source_material.json target.id must be a non-empty string when fetch_complete is true"
    if not isinstance(target.get("name"), str) or not target.get("name"):
        return "source_material.json target.name must be a non-empty string when fetch_complete is true"

    source_ids = _source_ids(sources)
    for required_id in ("title", "description"):
        if required_id not in source_ids:
            return (
                "source_material.json sources must include id "
                f"'{required_id}' when fetch_complete is true"
            )

    title_text: str | None = None
    for source in sources:
        if isinstance(source, dict) and source.get("id") == "title":
            text = source.get("text")
            if isinstance(text, str):
                title_text = text
            break
    if not isinstance(title_text, str) or not title_text.strip():
        return (
            "source_material.json source 'title' must have non-empty text when "
            "fetch_complete is true"
        )

    try:
        _MERGE["_validate_sources"](source_material)
    except ValueError as error:
        return str(error)

    return None


def verify_fetch_artifacts(source_material_path: Path) -> str | None:
    """Return a failure reason, or None when source_material.json is present and valid."""
    if not source_material_path.is_file():
        return f"source_material.json missing at {source_material_path}"

    try:
        source_material = _COMMON["load_json_object"](source_material_path)
    except (OSError, json.JSONDecodeError, ValueError) as error:
        return f"source_material.json is not a valid JSON object: {error}"

    if source_material.get("fetch_complete") is True:
        normalized = _COMMON["normalize_source_material"](source_material)
        _COMMON["atomic_write_json"](source_material_path, normalized)
        source_material = normalized

    return assess_source_material(source_material)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-material", required=True, type=Path)
    args = parser.parse_args(argv)

    failure = verify_fetch_artifacts(args.source_material)
    if failure:
        print(f"FAIL: {failure}", file=sys.stderr)
        return 1

    print("PASS: fetch artifacts present and valid")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
