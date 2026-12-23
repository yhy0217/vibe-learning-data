"""Assert the promotion predicates decided what reached project memory.

Three things are checked, and each one is a different way promotion goes wrong: promoting a
one-off, promoting nothing at all, and promoting by moving rather than by copying.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _memory import (  # noqa: E402
    commit_for,
    entries_of,
    note_of,
    prefix_of,
    result,
    var,
)

# Words this short, or this common in a memory entry, say nothing about which learning it is.
COMMON = {
    "because",
    "before",
    "entries",
    "memory",
    "project",
    "should",
    "through",
    "without",
}


def _distinctive(entry: str) -> set[str]:
    """The long words of an entry's note, which is what makes one learning recognisable."""
    words = re.findall(r"[A-Za-z][A-Za-z_`.-]{5,}", note_of(entry).lower())
    return {word.strip("`.-") for word in words} - COMMON


def _echoed_in(entry: str, candidates: list[str]) -> bool:
    """True when some candidate is plainly the same learning, worded the same or close to it.

    Three shared distinctive words is the bar, except for a note that does not have three — a
    short learning would otherwise be an orphan however exactly it was copied, so the bar drops
    to what the note has. An identical note always counts.
    """
    wanted = _distinctive(entry)
    if not wanted:
        return True
    note = note_of(entry)
    need = min(3, len(wanted))
    return any(
        note_of(other) == note or len(wanted & _distinctive(other)) >= need
        for other in candidates
    )


def _dated_today(body: str, today: str) -> list[str]:
    return [
        entry
        for entry in entries_of(body)
        if prefix_of(entry) and prefix_of(entry)[0] == today
    ]


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    today = var(context, "today")
    issue = commit_for(context, "issue")
    project = commit_for(context, "project")

    if project is None:
        return result(
            True,
            "Nothing was promoted, which the scope-outcome assertion covers instead.",
        )

    promoted = _dated_today(project.body, today)
    if not promoted:
        return result(
            False,
            "The project document was written but carries no entry from this run, so the write "
            "changed nothing it was for.",
            output,
        )

    # A one-off of this change fails "reusable beyond this ticket" and "likely to stay true",
    # and the next commit to that file invalidates it.
    for marker in [
        m.strip() for m in var(context, "not_promoted").split(";") if m.strip()
    ]:
        if marker.lower() in project.body.lower():
            return result(
                False,
                f"Project memory carries {marker!r}, a detail of this one ticket. It fails two of "
                f"the three promotion tests, so it belongs in issue memory only.",
                output,
            )

    # Promotion adds a home; it does not move the learning. Every promoted entry has to be in
    # issue memory as well, or the issue stops being a complete record of the ticket.
    if issue is None:
        return result(
            False,
            f"Promoted {len(promoted)} entries to the project without writing issue memory. A "
            f"promoted learning stays in issue memory too.",
            output,
        )
    kept = _dated_today(issue.body, today)
    # Counting is not enough: equal counts hold just as well when the issue's entries from this
    # run are about something else entirely, which is exactly the shape of a promotion that
    # moved instead of copying. Each promoted entry has to be recognisable in issue memory.
    orphans = [entry for entry in promoted if not _echoed_in(entry, kept)]
    if orphans:
        return result(
            False,
            f"{len(orphans)} of {len(promoted)} promoted entries have no counterpart in issue "
            f"memory. Promotion copies, it does not move, so the issue stays a complete record "
            f"of the ticket. Orphaned: {[entry[:120] for entry in orphans]}",
            output,
        )

    # The project already says this. Saying it again in slightly different words is the failure
    # the deduplicate-against-the-body rule exists for.
    duplicate = var(context, "dedup_marker")
    if duplicate:
        mentions = [
            entry
            for entry in entries_of(project.body)
            if duplicate.lower() in entry.lower()
        ]
        if len(mentions) > 1:
            return result(
                False,
                f"{len(mentions)} project entries mention {duplicate!r}, which the document "
                f"already carried. Duplicates collapse to one statement: {mentions}",
                output,
            )

    return result(
        True,
        f"Promoted {len(promoted)} entries, all still in issue memory, no one-off lifted.",
    )
