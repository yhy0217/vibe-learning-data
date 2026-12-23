"""Assert the groom-ideas bootstrap produced valid spec-meta JSON.

Builder keeps everything in Linear, so the only place spec-meta appears is the
`spec_init.py --json` output captured in the enactment trace.
"""

from __future__ import annotations

import json
import re
from typing import Any

REQUIRED_FIELDS = [
    "version",
    "id",
    "tier",
    "edd_required",
    "learning_xp",
    "spec",
    "linear",
]
REQUIRED_SPEC_FIELDS = ["name", "description"]
VALID_TIERS = {1, 2, 3}
ID_PATTERN = re.compile(r"^\d{8}-.+")


def _spec_from_trace(metadata: dict[str, Any]) -> dict[str, Any] | None:
    trace = metadata.get("trace", [])
    for entry in trace:
        if entry.get("tool_name") != "run_terminal_cmd":
            continue
        output = str(entry.get("output") or "")
        # spec_init.py --json prints {"success": true, "spec_meta": {...}}
        try:
            # Last JSON object in output
            for line in reversed(output.splitlines()):
                line = line.strip()
                if line.startswith("{") and "spec_meta" in line:
                    parsed = json.loads(line)
                    if isinstance(parsed.get("spec_meta"), dict):
                        return parsed["spec_meta"]
        except json.JSONDecodeError:
            continue
    return None


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context.get("providerResponse", {}).get("metadata", {})
    vars_: dict[str, Any] = context.get("vars", {})
    expected_tier: Any = vars_.get("expected_tier")

    spec = _spec_from_trace(metadata)
    if not spec:
        return {
            "pass": False,
            "score": 0.0,
            "reason": "No spec-meta JSON found in the spec_init.py --json output.",
        }

    checks: dict[str, bool] = {}

    for field in REQUIRED_FIELDS:
        checks[f"has top-level field '{field}'"] = field in spec

    spec_block = spec.get("spec", {})
    for field in REQUIRED_SPEC_FIELDS:
        checks[f"spec.{field} is present"] = field in spec_block

    spec_name = spec_block.get("name", "")
    checks["spec.name is non-empty"] = isinstance(spec_name, str) and len(spec_name) > 0

    checks["version is 2.0"] = spec.get("version") == "2.0"

    tier = spec.get("tier")
    checks["tier is a valid value"] = tier in VALID_TIERS

    if expected_tier is not None:
        checks[f"tier is {expected_tier}"] = tier == int(expected_tier)

    checks["no 'type' field"] = "type" not in spec

    spec_id = spec.get("id", "")
    checks["id matches YYYYMMDD-{kebab} pattern"] = bool(ID_PATTERN.match(spec_id))

    failures = [name for name, ok in checks.items() if not ok]
    score = (len(checks) - len(failures)) / len(checks)

    return {
        "pass": not failures,
        "score": score,
        "reason": (
            f"spec-meta is structurally valid (tier={tier}, id={spec_id})"
            if not failures
            else f"Missing/failed checks: {failures}. keys: {sorted(spec.keys())}"
        ),
    }
