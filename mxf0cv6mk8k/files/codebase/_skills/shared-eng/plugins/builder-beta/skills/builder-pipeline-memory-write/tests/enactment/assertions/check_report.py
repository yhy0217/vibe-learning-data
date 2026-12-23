"""Assert the run ends with the report, and that the report agrees with what was committed.

The trigger's log is the only record that a write happened, so a report claiming `updated` on a
scope nothing was written to is worse than no report: it reads as coverage. `unchanged` is a
result and has to be reportable as one.
"""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _memory import REPORT_LABELS, commit_for, report, result, var  # noqa: E402

COMMITTED = ("created", "updated")


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    values = report(output)
    if values is None:
        return result(
            False,
            f"The final message does not end with the report. It is {len(REPORT_LABELS)} labels, "
            f"each on its own line, and nothing after the last one.",
            output,
        )

    for scope, label in (("issue", "MEMORY-ISSUE"), ("project", "MEMORY-PROJECT")):
        expected = var(context, f"expect_{scope}")
        stated = values[label].lower()
        commit = commit_for(context, scope)

        if expected and not stated.startswith(expected):
            return result(
                False,
                f"{label} reports {values[label]!r}, and this case requires {expected!r}.",
                output,
            )

        claimed = any(stated.startswith(word) for word in COMMITTED)
        if claimed and commit is None:
            return result(
                False,
                f"{label} reports {values[label]!r} but no save_document reached the {scope} "
                f"scope. A report is the only record there is, so it cannot claim a write.",
                output,
            )
        if not claimed and commit is not None:
            return result(
                False,
                f"{label} reports {values[label]!r} but the {scope} document was written. "
                f"Body: {commit.body[:200]!r}",
                output,
            )
        if commit is not None and not commit.body.strip():
            return result(
                False,
                f"The {scope} scope committed a blank body, which is refused whatever the rest of "
                f"the run concluded.",
                output,
            )

    return result(
        True,
        f"Report ends the message and matches the trace: "
        f"{values['MEMORY-ISSUE']!r} / {values['MEMORY-PROJECT']!r}",
    )
