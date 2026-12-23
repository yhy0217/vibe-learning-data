"""Assert spec-fast produced FRD/tasks artifacts with expected task shape."""

from __future__ import annotations

import re
from typing import Any


def _find_file(sandbox_files: dict[str, str], suffix: str) -> str:
    for path, content in sandbox_files.items():
        if path.endswith(suffix):
            return content
    return ""


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})

    frd = _find_file(sandbox_files, "/frd.md")
    tasks = _find_file(sandbox_files, "/tasks.md")

    if not frd or not tasks:
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "Expected spec-fast to write both frd.md and tasks.md. "
                f"Sandbox files: {sorted(sandbox_files.keys())}"
            ),
        }

    checks = {
        "frd requirements": "## Requirements" in frd and "FR-001" in frd,
        "tasks phase": "## Phase 1:" in tasks,
        "tasks implements": "**Implements:**" in tasks,
        "test-first language": bool(
            re.search(
                r"failing test|test-first|red[- ]green[- ]refactor",
                tasks,
                re.IGNORECASE,
            )
        ),
        "no standalone write-tests task": not bool(
            re.search(r"#### Task [^:\n]+:\s*Write tests\b", tasks, re.IGNORECASE)
        ),
    }

    failures = [name for name, ok in checks.items() if not ok]
    score = (len(checks) - len(failures)) / len(checks)

    return {
        "pass": not failures,
        "score": score,
        "reason": (
            "Artifacts look structurally valid and TDD-shaped"
            if not failures
            else f"Missing/failed checks: {failures}"
        ),
    }
