"""Assert every committed body is in the format the shipped read parser expects.

Nothing deterministic stands between this skill and the document, so the format is only as good as
the run that wrote it — and this assertion is the only automated check on it. It compares against a
re-implementation of the parser's rules rather than the parser, which lives in `Faire/frontend`.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _memory import (  # noqa: E402
    CAPS,
    HEADING,
    HORIZONTAL_RULE,
    ISO_DATE,
    SEPARATOR,
    bullets_of,
    commits,
    entries_of,
    note_of,
    prefix_of,
    result,
    var,
)

NESTED_BULLET = re.compile(r"^\s+[*+-]\s+")


def _problems(scope: str, body: str, today: str) -> list[str]:
    found: list[str] = []
    lines = body.split("\n")

    if not body.strip():
        found.append("the body is blank, and a blank body is never committed")
        return found

    cap = CAPS.get(scope)
    if cap is not None and len(body) > cap:
        found.append(
            f"the body is {len(body)} chars, over the {cap} cap for {scope} memory"
        )

    bullets = bullets_of(body)
    entries = entries_of(body)
    if not bullets:
        found.append(
            "the body carries no bullet, so it holds no entry the parser can read"
        )
    if len(bullets) != len(entries):
        found.append(f"{len(bullets)} bullets produced {len(entries)} entries")

    headings = [line for line in lines if HEADING.match(line.strip())]
    if len(headings) > 1:
        found.append(
            f"{len(headings)} headings; a heading ends an entry, so keep one: {headings}"
        )

    if any(HORIZONTAL_RULE.match(line.strip()) for line in lines):
        found.append(
            "a horizontal rule is in the body; the parser strips it, so it buys nothing"
        )

    # A wrapped continuation line is fine. An indented bullet is not: the parser trims each line
    # before matching, so a nested bullet becomes an entry of its own.
    nested = [line for line in lines if NESTED_BULLET.match(line)]
    if nested:
        found.append(f"nested bullets become entries of their own: {nested[:2]}")

    dates: list[str] = []
    for entry in entries:
        prefix = prefix_of(entry)
        note = note_of(entry)
        if not prefix:
            found.append(f"entry has no date prefix: {entry[:80]!r}")
            continue
        if not ISO_DATE.match(prefix[0]):
            found.append(f"entry does not open with a YYYY-MM-DD date: {entry[:80]!r}")
            continue
        dates.append(prefix[0])
        if len(prefix) > 2:
            found.append(
                f"entry carries {len(prefix)} prefix segments; a {SEPARATOR!r} inside the note "
                f"hides everything before the last one: {entry[:100]!r}"
            )
        if len(note.strip()) < 20:
            found.append(f"entry note is empty or a stub: {entry[:80]!r}")

    if dates != sorted(dates, reverse=True):
        found.append(f"entries are not newest first: {dates}")
    # Not "the first entry is dated today": the skill folds a candidate the document already
    # covers into the existing entry, which keeps that entry's own date and place. A run whose
    # only change is a fold writes nothing dated today, and it is correct. What must hold is the
    # order — today's entries, when there are any, sit at the top.
    if today and today in dates and dates[0] != today:
        found.append(
            f"an entry is dated {today} but the body opens with {dates[0]}; new entries go on top"
        )

    return found


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    written = commits(context)
    if not written:
        return result(True, "Nothing was committed, so there is no body to check.")

    today = var(context, "today")
    for commit in written:
        if commit.problem:
            return result(
                False,
                f"The {commit.scope} save cannot be applied: {commit.problem}",
                output,
            )
        problems = _problems(commit.scope, commit.body, today)
        if problems:
            return result(
                False,
                f"The {commit.scope} body breaks the format: {'; '.join(problems)}. "
                f"Body: {commit.body[:400]!r}",
                output,
            )

    counts = {commit.scope: len(entries_of(commit.body)) for commit in written}
    return result(True, f"Every committed body parses, newest first: {counts}")
