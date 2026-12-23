"""Recognize bot PR issue comments that only report PR impact, not review feedback.

CI bots such as Codeless Tests post top-level issue comments that summarize
tables changed, blast radius, and schema/design advisories. Those are
informational impact reports, not actionable code-review concerns.

`check_unresolved_comments` historically mistook them for unresolved feedback
and `approve_pr` withheld approval (CREV-329). Helpers here let
`fetch_pr_metadata` drop matching bot-authored issue comments from
`pr_comments.json` before any downstream stage can treat them as review
comments.

Filtering requires both a bot author and a stable Codeless/CLCI body marker —
never drop all ``github-actions[bot]`` comments, and never drop a human comment
based on body text alone.
"""

from __future__ import annotations

from typing import Any

from gate_eligible_comments import is_bot_login

_CLCI_MARKER = "<clci>"
_CODELESS_TESTS_MARKER = "codeless tests"


def is_bot_author(author: Any) -> bool:
    """True when ``author`` looks like a GitHub App / bot login."""
    return is_bot_login(author)


def is_codeless_impact_comment(body: Any) -> bool:
    """True when ``body`` looks like a Codeless Tests / CLCI impact report."""
    if not isinstance(body, str) or not body:
        return False
    lowered = body.lower()
    return _CLCI_MARKER in lowered or _CODELESS_TESTS_MARKER in lowered


def is_impact_only_bot_issue_comment(author: Any, body: Any) -> bool:
    """True when a bot-authored issue comment only reports PR impact (CREV-329)."""
    return is_bot_author(author) and is_codeless_impact_comment(body)
