"""Structural checks for ``Tracker`` (``_tracker.py``).

Ensures the protocol exposes the six orchestration hooks and that a fully-typed
stub satisfies static assignment (``mypy --strict`` when run on ``_tracker.py``).
"""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

from _tracker import (
    TRACKER_PROTOCOL_METHODS,
    Tracker,
    TrackerChildParams,
    TrackerCreateResult,
    TrackerEpicParams,
    TrackerIssueSnapshot,
)

SCRIPTS_DIR = Path(__file__).resolve().parent.parent
TRACKER_MODULE = SCRIPTS_DIR / "_tracker.py"


def test_tracker_defines_six_protocol_methods() -> None:
    assert TRACKER_PROTOCOL_METHODS == {
        "append_issue_comment",
        "create_child_issue",
        "create_epic",
        "fetch_issue",
        "format_issue_url",
        "update_issue_status",
    }


class _CompleteTrackerImpl:
    """Reference implementation for typing + runtime structural checks."""

    def create_epic(self, params: TrackerEpicParams) -> TrackerCreateResult:
        _ = params
        return {
            "issue_key": "EPIC-1",
            "issue_url": "https://example.test/EPIC-1",
            "issue_already_exists": False,
        }

    def create_child_issue(self, params: TrackerChildParams) -> TrackerCreateResult:
        _ = params
        return {
            "issue_key": "TASK-1",
            "issue_url": "https://example.test/TASK-1",
            "issue_already_exists": False,
        }

    def fetch_issue(self, issue_key: str) -> TrackerIssueSnapshot:
        _ = issue_key
        return {"native_status": "Open", "linked_pr_urls": []}

    def update_issue_status(self, issue_key: str, status: str) -> None:
        _ = issue_key, status

    def append_issue_comment(self, issue_key: str, body: str) -> None:
        _ = issue_key, body

    def format_issue_url(self, issue_key: str) -> str:
        return f"https://example.test/{issue_key}"


def test_complete_impl_is_assignable_to_tracker_protocol() -> None:
    impl: Tracker = _CompleteTrackerImpl()
    got = impl.create_epic({"summary": "s", "description": "d", "idempotence_key": "k"})
    assert got["issue_key"] == "EPIC-1"


def test_mypy_strict_passes_on_tracker_module() -> None:
    result = subprocess.run(
        [
            sys.executable,
            "-m",
            "mypy",
            "--strict",
            str(TRACKER_MODULE),
            str(Path(__file__).resolve()),
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    assert result.returncode == 0, result.stdout + result.stderr
