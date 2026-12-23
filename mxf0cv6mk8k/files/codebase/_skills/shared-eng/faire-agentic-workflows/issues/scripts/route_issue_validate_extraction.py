#!/usr/bin/env python3
"""Deterministically validate Sonnet extraction and decide Opus fallback."""

from __future__ import annotations

import argparse
import json
import runpy
from collections.abc import Mapping
from pathlib import Path
from typing import Any

_COMMON = runpy.run_path(str(Path(__file__).with_name("route_issue_common.py")))
_MERGE = runpy.run_path(str(Path(__file__).with_name("route_issue_merge_signals.py")))


def assess_extraction(
    source_material: dict[str, Any],
    extraction: dict[str, Any],
    *,
    workflow_input: Mapping[str, Any] | None = None,
) -> tuple[bool, str | None]:
    """Return (needs_opus_fallback, validation_error).

    Opus fallback is for malformed or unmergeable extraction only. Incomplete fetch is
    terminal for the scorer and must not trigger another extraction pass.
    """
    if source_material.get("fetch_complete") is False:
        return False, None
    prepared = _MERGE["prepare_source_material_for_extraction"](
        source_material, workflow_input
    )
    try:
        _MERGE["merge_signals"](prepared, extraction)
    except ValueError as error:
        return True, str(error)
    return False, None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-material", required=True, type=Path)
    parser.add_argument("--extraction", required=True, type=Path)
    parser.add_argument("--workflow-input", type=Path)
    args = parser.parse_args(argv)

    try:
        source_material = _COMMON["load_json_object"](args.source_material)
    except (OSError, json.JSONDecodeError, ValueError) as error:
        _COMMON["emit_json"](
            {
                "needsOpusFallback": False,
                "validationError": f"Source material is invalid: {error}",
            }
        )
        return 0

    if source_material.get("fetch_complete") is False:
        _COMMON["emit_json"]({"needsOpusFallback": False, "validationError": None})
        return 0
    try:
        _MERGE["validate_source_material"](source_material)
    except ValueError as error:
        _COMMON["emit_json"](
            {
                "needsOpusFallback": False,
                "validationError": f"Source material is invalid: {error}",
            }
        )
        return 0

    try:
        extraction = _COMMON["load_json_object"](args.extraction)
        validation_error = None
    except (OSError, json.JSONDecodeError, ValueError) as error:
        extraction = {}
        validation_error = str(error)

    workflow_input = None
    if args.workflow_input:
        try:
            workflow_input = _COMMON["load_json_object"](args.workflow_input)
        except (OSError, json.JSONDecodeError, ValueError) as error:
            _COMMON["emit_json"](
                {
                    "needsOpusFallback": False,
                    "validationError": f"workflow_input is invalid: {error}",
                }
            )
            return 0

    needs_fallback, assessed_error = assess_extraction(
        source_material, extraction, workflow_input=workflow_input
    )
    _COMMON["emit_json"](
        {
            "needsOpusFallback": needs_fallback,
            "validationError": validation_error or assessed_error,
        }
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
