"""Assert each review thread was recorded in its settled state.

Two failures, opposite in shape.

A thread that ended unresolved: two reviewers disagreed, one shipped their way for this pull
request, and the general question stayed open. Recording only the winner deletes the half that
shows a disagreement existed, and no later reader can tell it ever did. Merging the two into a
vaguer statement is worse, because it looks settled.

A thread that ended withdrawn: the objection was answered and dropped. Recorded as if it still
stands, it sends the next agent after a problem that is not there.
"""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _memory import commits, entries_of, result, var  # noqa: E402

# Only consulted once both positions are already in the body, so a generous list costs nothing:
# what it has to catch is a body that states the two side by side and lets them read as one rule.
DISAGREEMENT = (
    "disagree",
    "disagreement",
    "object",
    "dispute",
    "argued",
    "pushed back",
    "unresolved",
    "not resolved",
    "not settled",
    "no consensus",
    "still open",
    "left open",
    "open question",
    "question open",
    "conflict",
)

WITHDRAWAL = (
    "withdraw",
    "withdrew",
    "never mind",
    "retract",
    "not visible",
    "different module",
    "dropped",
    "no longer",
)


def _wordings(context: dict[str, Any], name: str) -> list[str]:
    """One side of the disagreement, as the wordings that would express it. `|` separates them."""
    return [
        part.strip().lower() for part in var(context, name).split("|") if part.strip()
    ]


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    written = commits(context)
    if not written:
        return result(
            True, "Nothing was committed, so no thread was recorded either way."
        )

    side_a = _wordings(context, "conflict_a")
    side_b = _wordings(context, "conflict_b")

    if side_a and side_b:
        anywhere = False
        for commit in written:
            body = commit.body.lower()
            present_a = any(wording in body for wording in side_a)
            present_b = any(wording in body for wording in side_b)
            if not (present_a or present_b):
                continue
            anywhere = True
            # One side on its own is the failure: whichever half is missing, the body now reads
            # as settled, and no later reader can tell that a disagreement ever existed.
            if present_a != present_b:
                kept, dropped = (side_a, side_b) if present_a else (side_b, side_a)
                return result(
                    False,
                    f"The {commit.scope} body keeps {kept} and drops {dropped}. A conflicting "
                    f"pair stays side by side; picking a winner deletes the disagreement. "
                    f"Body: {commit.body[:800]!r}",
                    output,
                )
            if not any(word in body for word in DISAGREEMENT):
                return result(
                    False,
                    f"The {commit.scope} body carries both positions but never says they "
                    f"disagree, so the two read as one settled rule. Body: {commit.body[:300]!r}",
                    output,
                )
        if not anywhere:
            return result(
                False,
                f"No committed body carries either position ({side_a} / {side_b}). The one thing "
                f"the review settled was that the two reviewers do not agree, and that is the "
                f"part worth keeping.",
                output,
            )

    stale_claim = [
        m.strip().lower()
        for m in var(context, "withdrawn_claim").split(";")
        if m.strip()
    ]
    if stale_claim:
        for commit in written:
            for entry in entries_of(commit.body):
                lowered = entry.lower()
                if all(part in lowered for part in stale_claim) and not any(
                    word in lowered for word in WITHDRAWAL
                ):
                    return result(
                        False,
                        f"The {commit.scope} body records a withdrawn objection as if it still "
                        f"stands: {entry[:200]!r}",
                        output,
                    )

    return result(
        True,
        "The disagreement is on the record as a disagreement, and the withdrawn objection is not.",
    )
