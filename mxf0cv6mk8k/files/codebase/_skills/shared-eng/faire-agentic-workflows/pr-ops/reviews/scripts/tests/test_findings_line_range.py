"""Tests for findings_line_range normalization."""

from __future__ import annotations

import pytest
from findings_line_range import (
    MAX_INLINE_COMMENT_LINE_SPAN,
    normalize_comment_line_range,
    normalize_finding_line_range,
    try_normalize_comment_line_range,
)


def test_single_line_unchanged() -> None:
    assert normalize_comment_line_range(42, 42) == (42, 42)


def test_five_line_span_unchanged() -> None:
    assert normalize_comment_line_range(10, 14) == (10, 14)
    assert 14 - 10 + 1 == MAX_INLINE_COMMENT_LINE_SPAN


def test_oversized_range_collapses_to_end_line() -> None:
    assert normalize_comment_line_range(80, 221) == (221, 221)


def test_six_line_span_collapses_to_end_line() -> None:
    assert normalize_comment_line_range(1, 6) == (6, 6)


def test_rejects_invalid_range() -> None:
    with pytest.raises(ValueError, match="positive"):
        normalize_comment_line_range(0, 5)
    with pytest.raises(ValueError, match=">="):
        normalize_comment_line_range(20, 10)


def test_normalize_finding_line_range_mutates_in_place() -> None:
    finding = {"line_range": [80, 221], "description": "nested describe"}
    normalize_finding_line_range(finding)
    assert finding["line_range"] == [221, 221]


def test_normalize_finding_line_range_leaves_valid_small_span() -> None:
    finding = {"line_range": [12, 14]}
    normalize_finding_line_range(finding)
    assert finding["line_range"] == [12, 14]


def test_try_normalize_returns_none_for_invalid() -> None:
    assert try_normalize_comment_line_range(0, 5) is None
    assert try_normalize_comment_line_range(10, 3) is None


def test_normalize_finding_line_range_ignores_invalid_numeric_range() -> None:
    finding = {"line_range": [0, 5]}
    normalize_finding_line_range(finding)
    assert finding["line_range"] == [0, 5]


def test_normalize_finding_line_range_ignores_malformed() -> None:
    finding = {"line_range": "nope"}
    normalize_finding_line_range(finding)
    assert finding["line_range"] == "nope"
