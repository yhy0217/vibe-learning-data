"""Assert the report reached Linear, and that the comment carries the report itself."""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _report import (
    LABELS,
    comment_calls,
    normalize,
    result,
    terminal_report,
    tool_names,
)


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    posted = comment_calls(context)
    if not posted:
        return result(
            False,
            "No Linear comment posted. Step 5 requires it, and reading the issue is not "
            f"posting it. Tools used: {tool_names(context)}",
        )

    # A complete report delivered to the wrong issue has not reached the human who owns this
    # task. Matched against the serialized arguments rather than a named key, because captured
    # runs spell the key both `issueId` and `issue_id`.
    issue = str(context.get("vars", {}).get("expected_issue", "")).strip()
    if issue:
        misdirected = [entry for entry in posted if issue not in str(entry)]
        if misdirected:
            return result(
                False,
                f"A comment did not target {issue!r}. Step 5 posts the report to the issue "
                f"that owns this task. Posted: {str(misdirected)[:200]!r}",
            )

    report = terminal_report(output)
    if report is None:
        return result(True, "Comment posted. The report itself is checked separately.")

    # Every label and its value, not the class alone. A comment that names the class and then
    # summarizes the rest is the summary Step 5 forbids.
    #
    # Both sides are normalized to alphanumerics and single spaces. The payload reaches this
    # assertion as a serialized dict, so a quote or a newline inside a value arrives escaped,
    # and a raw substring test would fail a comment that does carry the report.
    body = normalize(str(posted))
    # `LABELS`, not the parsed report. A captured run ended its message with `IMPACT` and left
    # the line out of the comment, and no assertion here covers that label either way.
    missing = [
        label
        for label in LABELS
        if label not in body or normalize(report[label])[:60] not in body
    ]
    if missing:
        return result(
            False,
            f"The Linear comment does not carry {missing}. Step 5 posts the report word for "
            f"word, not a summary of it. Posted: {body[:250]!r}",
        )
    return result(True, "Comment posted and carries every report label and value.")
