"""Recognize Linear bot PR comments that are not code-review feedback.

Linear's GitHub apps post top-level PR comments about issue linkage and
parent/epic completeness (e.g. that a PR linked to a child issue has not
completed the whole ticket). Those are process/tracking chatter, not review
concerns.

`check_unresolved_comments` historically mistook them for unresolved actionable
feedback and `approve_pr` withheld approval (CREV-103). Helpers here let
`fetch_pr_metadata` drop Linear-authored issue comments from `pr_comments.json`
before any downstream stage can treat them as review comments.

Filtering is author-only: never drop a human comment based on body text, so a
mixed review note that mentions a parent ticket still reaches the approval gate.
"""

from __future__ import annotations

from typing import Any

# GitHub App / bot logins (with or without the `[bot]` suffix) for Linear's
# GitHub integration. Keep the bare slug form; `_normalize_login` strips
# `[bot]`. `linear-code` is the App that posts `<!-- linear-linkback -->`
# comments on Faire PRs.
LINEAR_BOT_LOGINS = frozenset(
    {
        "linear",
        "linear-app",
        "linear-code",
        "linear-sync",
    }
)


def _normalize_login(author: Any) -> str | None:
    """Lowercased login with a trailing ``[bot]`` suffix stripped, or None."""
    if not isinstance(author, str) or not author:
        return None
    lowered = author.lower()
    if lowered.endswith("[bot]"):
        lowered = lowered[: -len("[bot]")]
    return lowered


def is_linear_bot(author: Any) -> bool:
    """True when ``author`` is a known Linear GitHub App / bot login."""
    login = _normalize_login(author)
    return login is not None and login in LINEAR_BOT_LOGINS
