"""Assert the final message ends with a complete report naming the expected class."""

from __future__ import annotations

import re
import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _report import FORBIDDEN, LABELS, comment_calls, result, terminal_report


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    # Anywhere in the message, not only in the trailing report. An agent that writes a removed
    # label before `ISSUE:` still wrote it, and the trailing-lines parser cannot see that.
    written = [
        label
        for label in FORBIDDEN
        if re.search(rf"^\s*{label}:", output, re.MULTILINE)
    ]
    if written:
        return result(
            False,
            f"Wrote {written}, which the skill removed and forbids by name. The report is the "
            f"{len(LABELS)} labels and nothing else.",
        )

    # The delivered comment too, not only the final message. Step 5 requires the two to match
    # word for word, so a removed label that appears in the Linear payload alone is still the
    # habitual output this prohibition exists to catch.
    delivered = str([entry.get("arguments", entry) for entry in comment_calls(context)])

    # Serializing renders a newline as the two characters backslash and `n`, which leaves no
    # word boundary before a label that starts a line — `\nOPTIONS:` reads as `nOPTIONS:`. Turn
    # those escapes back into spaces first, or the boundary below misses the most likely
    # placement of all.
    flattened = re.sub(r"\\[nrt]", " ", delivered)
    posted = [label for label in FORBIDDEN if re.search(rf"\b{label}:", flattened)]
    if posted:
        return result(
            False,
            f"Posted {posted} in the Linear comment, which the skill removed and forbids by "
            f"name. The delivered report is the {len(LABELS)} labels and nothing else.",
        )

    report = terminal_report(output)
    if report is None:
        present = [label for label in LABELS if f"{label}:" in output]
        return result(
            False,
            f"Final message does not end with the report labels in order. Found {present} "
            f"somewhere in the output. Tail: {output.strip()[-200:]!r}",
        )

    # A label with nothing after the colon parses, but it carries no information for the
    # human, so an empty value is not a complete report.
    empty = [label for label, value in report.items() if not value]
    if empty:
        return result(False, f"These labels are present but empty: {empty}.")

    # Anchored, not a substring: `NOT_DECISION_NEEDED` contains the expected token while
    # saying the opposite. Anchoring still tolerates a trailing note after the token.
    want = str(context.get("vars", {}).get("expected_class", "")).strip()
    if not re.match(rf"{want}\b", report["CLASS"].strip()):
        return result(
            False, f"Expected class {want!r}, report says {report['CLASS']!r}."
        )

    issue = str(context.get("vars", {}).get("expected_issue", "")).strip()
    if issue and report["ISSUE"].strip() != issue:
        return result(
            False, f"Expected issue {issue!r}, report says {report['ISSUE']!r}."
        )

    # `OPTIONS` is gone from the report, and `RECOMMEND` carries the alternatives instead.
    # Nothing here asserts that they are named: the earlier `OPTIONS` rule was the only
    # class-conditional check in this file, and every ambiguity in the skill's report rules
    # came from it. A human reads whether the alternatives are useful better than a substring
    # test does.

    return result(True, f"Report complete, class {report['CLASS']!r}.")
