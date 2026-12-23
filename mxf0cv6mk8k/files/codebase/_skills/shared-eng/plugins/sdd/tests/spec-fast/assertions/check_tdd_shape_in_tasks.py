"""Assert that generated spec-fast tasks preserve TDD vertical-slice shape."""

from __future__ import annotations

import re
from typing import Any


def _find_tasks(sandbox_files: dict[str, str]) -> str:
    for path, content in sandbox_files.items():
        if path.endswith("/tasks.md") or path.endswith("/tasks.md.draft"):
            return content
    return ""


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})
    tasks = _find_tasks(sandbox_files)

    if not tasks:
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "No tasks.md or tasks.md.draft found in sandbox_files. "
                f"Files: {sorted(sandbox_files.keys())}"
            ),
        }

    has_test_first_signal = bool(
        re.search(
            r"failing test|test-first|red[- ]green[- ]refactor|verification first",
            tasks,
            re.IGNORECASE,
        )
    )
    has_standalone_write_tests_task = bool(
        re.search(r"#### Task [^:\n]+:\s*Write tests\b", tasks, re.IGNORECASE)
    )

    pass_result = has_test_first_signal and not has_standalone_write_tests_task
    return {
        "pass": pass_result,
        "score": 1.0 if pass_result else 0.0,
        "reason": (
            "tasks artifact contains test-first language and avoids a standalone write-tests task"
            if pass_result
            else (
                "tasks artifact failed TDD-shape checks: "
                f"has_test_first_signal={has_test_first_signal}, "
                f"has_standalone_write_tests_task={has_standalone_write_tests_task}"
            )
        ),
    }
