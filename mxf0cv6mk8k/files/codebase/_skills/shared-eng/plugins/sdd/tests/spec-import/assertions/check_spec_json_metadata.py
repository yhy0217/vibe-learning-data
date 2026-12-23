"""Assert spec.json contains a well-formed import_metadata block after import."""

from __future__ import annotations

import json
from typing import Any


def _find_spec_json(sandbox_files: dict[str, str]) -> str:
    for path, content in sandbox_files.items():
        if path.endswith("/spec.json"):
            return content
    return ""


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})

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

    import_meta = spec.get("import_metadata")
    if not import_meta:
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "spec.json missing 'import_metadata' key. "
                f"Top-level keys: {sorted(spec.keys())}"
            ),
        }

    artifacts: list[str] = import_meta.get("artifacts") or []

    # When the test declares expected_artifacts, assert each one is present.
    # This prevents the PRD+FRD scenario from passing on PRD-only output.
    vars_ = context.get("vars", {})
    raw_expected = vars_.get("expected_artifacts")
    if isinstance(raw_expected, list):
        expected_artifacts: list[str] = raw_expected
    elif isinstance(raw_expected, str):
        expected_artifacts = [a.strip() for a in raw_expected.split(",") if a.strip()]
    else:
        expected_artifacts = []

    checks: dict[str, bool] = {
        "has source": isinstance(import_meta.get("source"), str)
        and len(import_meta["source"]) > 0,
        "has format": isinstance(import_meta.get("format"), str)
        and len(import_meta["format"]) > 0,
        "has imported_at": isinstance(import_meta.get("imported_at"), str)
        and len(import_meta["imported_at"]) > 0,
        "has artifacts list": isinstance(artifacts, list) and len(artifacts) > 0,
    }

    for artifact in expected_artifacts:
        checks[f"artifacts contains '{artifact}'"] = artifact in artifacts

    failures = [name for name, ok in checks.items() if not ok]
    score = (len(checks) - len(failures)) / len(checks)

    return {
        "pass": not failures,
        "score": score,
        "reason": (
            f"import_metadata is well-formed: {import_meta}"
            if not failures
            else f"import_metadata checks failed: {failures}. Got: {import_meta}"
        ),
    }
