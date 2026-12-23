#!/usr/bin/env python3
"""Tracker abstraction for spec-apply orchestration (init / resume / retro).

``Tracker`` is the minimal surface area that concrete tracker backends must
implement so orchestration code stays tracker-agnostic. Method names map to the
tool-backed flows described in ``init-mode.md`` and ``resume-mode.md``:

- ``create_epic`` / ``create_child_issue`` — parent epic and per-task work items.
- ``fetch_issue`` — sync in-progress work (status + linked PR metadata).
- ``update_issue_status`` — workflow transitions after PR resolution.
- ``append_issue_comment`` — dispatch audit trail on the work item.
- ``format_issue_url`` — persist stable browse URLs alongside opaque keys.

Retro mode does not mutate the tracker; it still relies on the same URL and fetch
shapes when orchestration reads remote metadata alongside ``execution-state.json``.

Dependencies: stdlib only (typing)
"""

from __future__ import annotations

from typing import NotRequired, Protocol, TypedDict


class TrackerEpicParams(TypedDict):
    """Arguments for creating (or idempotently reusing) the spec-level parent."""

    summary: str
    description: str
    idempotence_key: str
    assignee_email: NotRequired[str | None]


class TrackerChildParams(TypedDict):
    """Arguments for creating a child work item under a parent epic/container."""

    parent_issue_key: str
    summary: str
    description: str
    priority: str
    labels: list[str]
    idempotence_key: str
    assignee_email: NotRequired[str | None]


class TrackerCreateResult(TypedDict):
    """Normalized create response shared by epics and child issues."""

    issue_key: str
    issue_url: str
    issue_already_exists: bool


class TrackerIssueSnapshot(TypedDict):
    """Remote fields needed for resume-mode sync and PR-aware status mapping."""

    native_status: str
    linked_pr_urls: list[str]


class Tracker(Protocol):
    """Minimal issue-tracker contract for spec-apply orchestration."""

    def create_epic(self, params: TrackerEpicParams) -> TrackerCreateResult:
        """Create or reuse the spec parent (epic, project, initiative, or equivalent)."""

    def create_child_issue(self, params: TrackerChildParams) -> TrackerCreateResult:
        """Create or reuse a task-sized child under ``parent_issue_key``."""

    def fetch_issue(self, issue_key: str) -> TrackerIssueSnapshot:
        """Load tracker-native status and linked PR URLs for ``issue_key``."""

    def update_issue_status(self, issue_key: str, status: str) -> None:
        """Apply a workflow transition (for example Done, Open) on ``issue_key``."""

    def append_issue_comment(self, issue_key: str, body: str) -> None:
        """Append a human-readable audit comment (for example after dispatching work)."""

    def format_issue_url(self, issue_key: str) -> str:
        """Return the canonical browser URL for ``issue_key`` for persistence in state."""


TRACKER_PROTOCOL_METHODS: frozenset[str] = frozenset(
    {
        "create_epic",
        "create_child_issue",
        "fetch_issue",
        "update_issue_status",
        "append_issue_comment",
        "format_issue_url",
    }
)

__all__ = [
    "TRACKER_PROTOCOL_METHODS",
    "Tracker",
    "TrackerChildParams",
    "TrackerCreateResult",
    "TrackerEpicParams",
    "TrackerIssueSnapshot",
]
