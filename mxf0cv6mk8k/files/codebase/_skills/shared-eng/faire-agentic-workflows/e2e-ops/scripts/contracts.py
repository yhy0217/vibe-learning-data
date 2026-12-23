#!/usr/bin/env python3
"""Load and validate E2E culprit-finder v2 JSON contracts."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

CONTRACTS_DIR = Path(__file__).resolve().parents[1] / "contracts"
ACTION_SUMMARY_SCHEMA = "action-summary.schema.json"
BUCKET_RESULT_SCHEMA = "bucket-result.schema.json"
DEDUPED_RESULTS_SCHEMA = "deduped-results.schema.json"
INVESTIGATION_RESULT_SCHEMA = "investigation-result.schema.json"
INVESTIGATION_SUMMARY_SCHEMA = "investigation-summary.schema.json"
REVERT_DISPATCH_PLAN_SCHEMA = "revert-dispatch-plan.schema.json"
RE_JAILS_SCHEMA = "re-jails.schema.json"
REVERTS_SCHEMA = "reverts.schema.json"

_JSON_TYPES = {
    "array": list,
    "boolean": bool,
    "integer": int,
    "null": type(None),
    "number": (int, float),
    "object": dict,
    "string": str,
}


def load_contract_schema(name: str) -> dict[str, Any]:
    """Read a v2 contract schema by filename."""
    path = CONTRACTS_DIR / name
    loaded = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(loaded, dict):
        raise RuntimeError(f"{path} must contain a JSON object")
    return loaded


def action_count_defaults() -> dict[str, object]:
    """Return the action count fields from the canonical summary schema."""
    schema = load_contract_schema(ACTION_SUMMARY_SCHEMA)
    properties = schema.get("properties", {})
    if not isinstance(properties, dict):
        return {}
    defaults: dict[str, object] = {}
    for field, spec in properties.items():
        if field == "schema_version":
            continue
        if not isinstance(spec, dict) or spec.get("type") != "integer":
            continue
        defaults[field] = 0
    defaults["non_action_counts_by_outcome"] = {}
    return defaults


def validate_json_contract(payload: object, schema_name: str, label: str) -> None:
    """Validate ``payload`` against the local JSON Schema subset used by v2."""
    _validate_schema(payload, load_contract_schema(schema_name), label)


def _validate_schema(payload: object, schema: dict[str, Any], label: str) -> None:
    ref = schema.get("$ref")
    if isinstance(ref, str):
        _validate_schema(payload, load_contract_schema(ref), label)
        return

    expected_type = schema.get("type")
    if expected_type is not None and not _matches_type(payload, expected_type):
        raise RuntimeError(f"{label} must be {_format_type(expected_type)}")

    if "const" in schema and payload != schema["const"]:
        raise RuntimeError(f"{label} must be {schema['const']!r}")

    enum = schema.get("enum")
    if isinstance(enum, list) and payload not in enum:
        raise RuntimeError(f"{label} must be one of {enum!r}")

    if isinstance(payload, dict):
        _validate_object(payload, schema, label)
    elif isinstance(payload, list):
        _validate_array(payload, schema, label)


def _validate_object(
    payload: dict[str, Any], schema: dict[str, Any], label: str
) -> None:
    required = schema.get("required", [])
    if isinstance(required, list):
        missing = [field for field in required if field not in payload]
        if missing:
            raise RuntimeError(f"{label} missing required fields: {', '.join(missing)}")

    properties = schema.get("properties", {})
    if not isinstance(properties, dict):
        properties = {}

    if schema.get("additionalProperties") is False:
        allowed = set(properties)
        extras = sorted(set(payload) - allowed)
        if extras:
            raise RuntimeError(f"{label} has unexpected fields: {', '.join(extras)}")

    for field, field_schema in properties.items():
        if field not in payload or not isinstance(field_schema, dict):
            continue
        _validate_schema(payload[field], field_schema, f"{label}.{field}")


def _validate_array(payload: list[Any], schema: dict[str, Any], label: str) -> None:
    item_schema = schema.get("items")
    if not isinstance(item_schema, dict):
        return
    for index, item in enumerate(payload):
        _validate_schema(item, item_schema, f"{label}[{index}]")


def _matches_type(payload: object, expected_type: object) -> bool:
    if isinstance(expected_type, list):
        return any(_matches_type(payload, item) for item in expected_type)
    if not isinstance(expected_type, str):
        return True
    python_type = _JSON_TYPES.get(expected_type)
    if python_type is None:
        return True
    if expected_type == "integer":
        return isinstance(payload, int) and not isinstance(payload, bool)
    if expected_type == "number":
        return isinstance(payload, (int, float)) and not isinstance(payload, bool)
    return isinstance(payload, python_type)


def _format_type(expected_type: object) -> str:
    if isinstance(expected_type, list):
        return " or ".join(str(item) for item in expected_type)
    return str(expected_type)
