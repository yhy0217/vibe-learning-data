"""Tests for finding_priority.py."""

from __future__ import annotations

import finding_priority
import pytest


@pytest.mark.parametrize(
    "severity,expected",
    [
        (1.0, 0),
        (0.9, 0),
        (0.75, 1),
        (0.7, 1),
        (0.5, 2),
        (0.4, 2),
        (0.25, 3),
        (0.1, 3),
        (0.0, 3),
    ],
)
def test_severity_priority_level_nearest_codex_anchor(
    severity: float, expected: int
) -> None:
    assert finding_priority.severity_priority_level(severity) == expected


@pytest.mark.parametrize(
    "severity,expected_alert",
    [
        (1.0, "CAUTION"),
        (0.75, "CAUTION"),
        (0.5, "WARNING"),
        (0.25, "TIP"),
    ],
)
def test_severity_github_alert(severity: float, expected_alert: str) -> None:
    assert finding_priority.severity_github_alert(severity) == expected_alert


@pytest.mark.parametrize("severity", [None, True, "0.5", -0.1])
def test_severity_github_alert_unusable_severity(severity: object) -> None:
    assert finding_priority.severity_github_alert(severity) is None
