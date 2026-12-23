"""Normalize finding `line_range` values for inline PR comment citations."""

from __future__ import annotations

from typing import Any

# GitHub renders the full diff hunk for multi-line review comments; very wide
# ranges (e.g. an entire `describe` block) are unreadable in the PR UI.
MAX_INLINE_COMMENT_LINE_SPAN = 5


def normalize_comment_line_range(start: int, end: int) -> tuple[int, int]:
    """Return a GitHub-safe inclusive line range for inline review comments.

    Prefer a single anchor line. Allow at most ``MAX_INLINE_COMMENT_LINE_SPAN``
    lines when the reviewer needs a small window. Ranges wider than that are
    collapsed to the end line (GitHub's primary ``line`` anchor).
    """
    if not isinstance(start, int) or isinstance(start, bool):
        raise ValueError("start_line must be a positive int")
    if not isinstance(end, int) or isinstance(end, bool):
        raise ValueError("end_line must be a positive int")
    if start <= 0:
        raise ValueError("start_line must be positive")
    if end < start:
        raise ValueError("end_line must be >= start_line")

    span = end - start + 1
    if span > MAX_INLINE_COMMENT_LINE_SPAN:
        return end, end
    return start, end


def try_normalize_comment_line_range(start: int, end: int) -> tuple[int, int] | None:
    """Like ``normalize_comment_line_range``, but returns None for invalid ranges."""
    try:
        return normalize_comment_line_range(start, end)
    except ValueError:
        return None


def _parse_line_range(raw: Any) -> tuple[int, int] | None:
    if (
        not isinstance(raw, list)
        or len(raw) != 2
        or not all(isinstance(line, int) and not isinstance(line, bool) for line in raw)
    ):
        return None
    return raw[0], raw[1]


def normalize_finding_line_range(finding: dict[str, Any]) -> None:
    """Clamp ``finding['line_range']`` in place when present and well-formed."""
    parsed = _parse_line_range(finding.get("line_range"))
    if parsed is None:
        return
    start, end = parsed
    normalized = try_normalize_comment_line_range(start, end)
    if normalized is None:
        return
    norm_start, norm_end = normalized
    if (norm_start, norm_end) != (start, end):
        finding["line_range"] = [norm_start, norm_end]
