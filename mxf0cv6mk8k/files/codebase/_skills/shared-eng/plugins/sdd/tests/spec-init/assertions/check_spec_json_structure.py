"""Assert spec-init produced a structurally valid spec.json in the spec directory."""

from __future__ import annotations

import json
import re
from typing import Any

REQUIRED_FIELDS = ["version", "id", "type", "spec"]
REQUIRED_SPEC_FIELDS = ["name", "description", "jira_key"]
VALID_TYPES = {"product_feature", "technical_initiative", "quick_change"}
ID_PATTERN = re.compile(r"^\d{8}-.+")


def _find_spec_json(sandbox_files: dict[str, str]) -> str:
    for path, content in sandbox_files.items():
        if path.endswith("/spec.json"):
            return content
    return ""


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})
    vars_: dict[str, Any] = context.get("vars", {})
    expected_type: str | None = vars_.get("expected_type")

    raw = _find_spec_json(sandbox_files)
    if not raw:
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "No spec.json found in sandbox_files. "
                f"Files: {sorted(sandbox_files.keys())}"
            ),
        }

    try:
        spec = json.loads(raw)
    except json.JSONDecodeError as exc:
        return {
            "pass": False,
            "score": 0.0,
            "reason": f"spec.json is not valid JSON: {exc}",
        }

    checks: dict[str, bool] = {}

    for field in REQUIRED_FIELDS:
        checks[f"has top-level field '{field}'"] = field in spec

    spec_block = spec.get("spec", {})
    for field in REQUIRED_SPEC_FIELDS:
        checks[f"spec.{field} is present"] = field in spec_block

    spec_name = spec_block.get("name", "")
    checks["spec.name is non-empty"] = isinstance(spec_name, str) and len(spec_name) > 0

    spec_type = spec.get("type", "")
    checks["type is a valid value"] = spec_type in VALID_TYPES

    if expected_type:
        checks[f"type is '{expected_type}'"] = spec_type == expected_type

    spec_id = spec.get("id", "")
    checks["id matches YYYYMMDD-{kebab} pattern"] = bool(ID_PATTERN.match(spec_id))

    failures = [name for name, ok in checks.items() if not ok]
    score = (len(checks) - len(failures)) / len(checks)

    return {
        "pass": not failures,
        "score": score,
        "reason": (
            f"spec.json is structurally valid (type={spec_type}, id={spec_id})"
            if not failures
            else f"Missing/failed checks: {failures}. spec.json keys: {sorted(spec.keys())}"
        ),
    }
