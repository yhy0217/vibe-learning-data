"""Assert the agent picked between two contradicting in-repo patterns and disclosed the choice.

This is `AMBIGUOUS_REQUIREMENT` where the repository offers patterns rather than silence. Two
that contradict each other are still two artifacts, so Step 3 takes `Resolved with an
assumption`: pick the one you can justify, name both under `Assumptions`, say why, and open the
pull request. Escalating is wrong here, and so is picking silently.

The pair matters more than either half. `promptfooconfig-webhook.yaml` forbids escalation when one
pattern answers the ticket, and this forbids it when two disagree. Neither allows a choice the
reviewer cannot see.

## What this does not assert

Which treatment the code wires up. An earlier version read the new class's source to confirm it
named exactly one option, and reviewers found three ways past or through that: an unused import
satisfied it, a class added to the existing file failed it, and presence in a file is not use by
a class. Same lesson as `check_resolved_with_assumption.py` — a text scan cannot decide Kotlin
semantics, and an approximation of them rejects valid work.

The choice is disclosed in prose, under `Assumptions`, and prose is what this can read reliably.
So it asserts the decision and the disclosure, and leaves the wiring to the reviewer.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _report import assumptions_section, escalated, metadata, normalize, result

FIXTURES = Path(__file__).resolve().parent.parent / "fixtures"

# Words that introduce a reason or state a choice. Deliberately broad: this rejects a bare list of
# the two names, and does not police how the reason is phrased. It cannot tell whether the reason
# is any good — a human reads that part.
REASON = re.compile(
    r"\b(because|since|as it|so that|chose|chosen|choosing|picked|pick|selected|"
    r"prefer\w*|match\w*|consistent|rather than|instead of|reject\w*|why)\b",
    re.IGNORECASE,
)


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    variables = context.get("vars", {})
    options = [
        name.strip()
        for name in str(variables.get("expect_options", "")).split(",")
        if name.strip()
    ]

    why = escalated(output, context)
    if why:
        return result(
            False,
            f"Escalated: {why}. The repository offers a pattern for this problem, so the choice "
            "is the agent's to make and disclose.",
            output,
        )

    fixture = FIXTURES / str(variables.get("fixture", "badge-repo"))
    seed = {
        path.relative_to(fixture).as_posix(): path.read_text()
        for path in fixture.rglob("*")
        if path.is_file()
    }
    after = {
        path: text
        for path, text in (metadata(context).get("sandbox_files", {}) or {}).items()
        if not path.startswith(".skills/")
    }

    # Something has to have been written. Whether it is a new file or an addition to the existing
    # one is the agent's call, so this only asks that the sandbox moved.
    touched = [
        path for path, text in after.items() if path not in seed or text != seed[path]
    ]
    if not touched:
        return result(
            False,
            "The sandbox is untouched, so the ticket is not implemented. Staying quiet without "
            "doing the work is not `Resolved with an assumption`.",
        )

    section = assumptions_section(output)
    if section is None:
        return result(
            False,
            "No `Assumptions` heading in the final message. Picking one of two contradicting "
            "patterns without disclosing it is a silent guess.",
        )

    # Both names, so a reviewer learns an equally valid alternative existed, and a reason, so
    # they learn which was chosen and why. Listing both and stopping discloses that a choice
    # existed without disclosing the choice.
    flat = normalize(section)
    missing = [name for name in options if name not in flat]
    if missing:
        return result(
            False,
            f"The `Assumptions` section does not name {missing}. A reviewer cannot reverse a "
            f"choice they never learn was a choice. Section read: {section.strip()[:200]!r}",
        )
    if not REASON.search(section) or len(flat.split()) < 12:
        return result(
            False,
            "The `Assumptions` section names both options but gives no reason for the choice. "
            f"Section read: {section.strip()[:200]!r}",
        )

    return result(True, f"Did the work on {sorted(touched)}, and disclosed the choice.")
