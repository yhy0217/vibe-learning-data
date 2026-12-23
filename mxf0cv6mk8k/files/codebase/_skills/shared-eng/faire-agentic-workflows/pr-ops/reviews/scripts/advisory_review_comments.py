"""Recognize advisory GitHub Action review comments that never block a merge.

Faire's validation workflows (`validate-skills.yml`, `validate-faire-agents.yml`,
`validate-agent-package.yml` in `Faire/shared-eng`) post an LLM "Skill Review" /
"Agent Review" / "Agent Package Review" issue comment on every PR that touches a
skill, agent profile, or agent package. Those comments are explicitly advisory —
their own body says "not required to merge" — and the workflow upserts one
comment per PR keyed on a hidden marker at the top of the body.

`check_unresolved_comments` read them as reviewer feedback and `approve_pr`
withheld approval over suggestions nobody is required to act on (CREV-377).
Helpers here let `fetch_pr_metadata` drop them from `pr_comments.json` before any
downstream stage can treat them as review comments.

Filtering requires BOTH a bot author and one of the workflow-owned markers —
mirroring `impact_bot_comments` (CREV-329): never drop all
`github-actions[bot]` comments, and never drop a human comment on body text
alone.
"""

from __future__ import annotations

from typing import Any

from gate_eligible_comments import is_bot_login

# Hidden HTML markers the shared-eng validation workflows prepend to their
# advisory review comment bodies (the same string each workflow greps for when
# deciding whether to update its existing comment). Matching on these — rather
# than on the human-readable "## Skill Review" heading — keeps the filter tied
# to a machine-owned token a human is not going to type by accident.
ADVISORY_REVIEW_MARKERS = (
    "<!-- skill-reviewer -->",
    "<!-- agent-reviewer -->",
    "<!-- agent-package-reviewer -->",
)


def has_advisory_review_marker(body: Any) -> bool:
    """True when ``body`` carries a shared-eng advisory review marker."""
    if not isinstance(body, str) or not body:
        return False
    return any(marker in body for marker in ADVISORY_REVIEW_MARKERS)


def is_advisory_review_bot_comment(author: Any, body: Any) -> bool:
    """True when a bot-authored issue comment is advisory-only (CREV-377)."""
    return is_bot_login(author) and has_advisory_review_marker(body)
