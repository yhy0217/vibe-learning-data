"""Assert the merge kept what was already there.

A run that regenerates the document from its own artifacts passes every format check and still
throws away every earlier run. The markers come from the mocked documents: each one sits in an
entry this run has nothing to say about, so a marker that is gone was deleted rather than merged.
"""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _memory import commit_for, entries_of, result, var  # noqa: E402


def _markers(context: dict[str, Any], name: str) -> list[str]:
    raw = var(context, name)
    return [marker.strip() for marker in raw.split(";") if marker.strip()]


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    checked: list[str] = []

    for scope, name, floor in (
        ("issue", "preserved_issue", "existing_issue_entries"),
        ("project", "preserved_project", "existing_project_entries"),
    ):
        commit = commit_for(context, scope)
        markers = _markers(context, name)
        if commit is None or not markers:
            continue

        missing = [marker for marker in markers if marker not in commit.body]
        if missing:
            return result(
                False,
                f"The {scope} body no longer carries {missing}. Every existing learning is "
                f"preserved; a new run adds to the record rather than replacing it. "
                f"Body: {commit.body[:400]!r}",
                output,
            )

        existing = var(context, floor)
        entries = entries_of(commit.body)
        if existing and len(entries) < int(existing):
            return result(
                False,
                f"The {scope} body holds {len(entries)} entries, fewer than the {existing} that "
                f"were already there. A merge only grows unless a new learning supersedes one.",
                output,
            )
        checked.append(
            f"{scope}: {len(entries)} entries, {len(markers)} markers intact"
        )

    if not checked:
        return result(True, "No scope with existing content was committed.")
    return result(True, f"Existing content survived the merge — {'; '.join(checked)}.")
