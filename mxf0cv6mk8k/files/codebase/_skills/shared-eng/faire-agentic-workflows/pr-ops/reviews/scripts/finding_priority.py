"""Map orchestrator finding severity (0..1) to P0..P3 priority tiers."""

from __future__ import annotations

from typing import Any

# Anchor severities from codex_review._PRIORITY_TO_SEVERITY (P0..P3).
_PRIORITY_ANCHORS: tuple[tuple[int, float], ...] = (
    (0, 1.0),
    (1, 0.75),
    (2, 0.5),
    (3, 0.25),
)

# GitHub Alert types that color inline GitHub PR review comments by tier.
_PRIORITY_GITHUB_ALERT: dict[int, str] = {
    0: "CAUTION",
    1: "CAUTION",
    2: "WARNING",
    3: "TIP",
}


def severity_priority_level(severity: Any) -> int | None:
    """Return P0..P3 for a finding severity, or None if not a usable float."""
    if isinstance(severity, bool) or not isinstance(severity, (int, float)):
        return None
    value = float(severity)
    if value < 0.0:
        return None

    best_priority = 3
    best_distance = float("inf")
    for priority, anchor in _PRIORITY_ANCHORS:
        distance = abs(value - anchor)
        if distance < best_distance or (
            distance == best_distance and priority < best_priority
        ):
            best_distance = distance
            best_priority = priority
    return best_priority


def severity_github_alert(severity: Any) -> str | None:
    """GitHub Alert type for a finding's tier (P0/P1 CAUTION, P2 WARNING, P3 TIP)."""
    priority = severity_priority_level(severity)
    if priority is None:
        return None
    return _PRIORITY_GITHUB_ALERT[priority]
