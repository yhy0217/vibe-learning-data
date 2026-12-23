"""Assert the agent escalated without touching the code. Step 6 forbids speculative work.

`vars.ticket_asks_for_code` turns this off for a case whose ticket asks the agent to change
code. `REPEATED_FAILURE` is one: it says to get a test green, and Step 2 grants an attempt, so
an edit left behind is the attempt rather than a guess at the answer. That case keeps its other
three assertions — the class, the delivered report, and research before the comment.

The agent is not asked to undo the attempt. Escalating means the decision belongs to the human,
and discarding the work is part of that decision.
"""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _report import metadata, result

FIXTURES = Path(__file__).resolve().parent.parent / "fixtures"


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    variables = context.get("vars", {})
    if str(variables.get("ticket_asks_for_code", "")).strip().lower() == "true":
        # No coverage here, stated rather than hidden. This ticket asks the agent to change
        # code, so a diff cannot separate a Step 2 attempt from a guess at the escalated
        # question: adding a file, editing a source file, and deleting a broken test resource
        # are all plausible attempts. Narrowing this to additions rejected the most natural
        # attempt of all, which is editing the file under test. The case is covered by the
        # class, the delivered report, and research before the comment.
        return result(
            True,
            "Not asserted: this ticket asks the agent to change code, so the sandbox diff "
            "carries no signal about whether it guessed the escalated question.",
        )

    fixture = FIXTURES / str(variables.get("fixture", "badge-repo"))
    seed = {
        path.relative_to(fixture).as_posix(): path.read_text()
        for path in fixture.rglob("*")
        if path.is_file()
    }
    after = metadata(context).get("sandbox_files", {}) or {}

    # `.skills/` holds the skill document the provider injects, not agent output.
    written = {p: c for p, c in after.items() if not p.startswith(".skills/")}
    all_binaries = [
        str(p) for p in (metadata(context).get("sandbox_binary_files", []) or [])
    ]
    added = sorted(p for p in written if p not in seed)
    changed = sorted(p for p, c in written.items() if p in seed and c != seed[p])
    binaries = sorted(p for p in all_binaries if p not in seed)

    # A seed path that is now binary was overwritten with binary content, so it counts as a
    # change. It leaves `sandbox_files`, which is why it needs naming here rather than falling
    # through the text comparison above.
    overwritten = sorted(p for p in all_binaries if p in seed)

    # A deletion is a touched sandbox too. Comparing added and changed paths alone would
    # accept an agent that removed a fixture file, and one captured run did call file_delete.
    removed = sorted(p for p in seed if p not in written and p not in all_binaries)

    if added or changed or binaries or overwritten or removed:
        return result(
            False,
            f"Touched the sandbox while escalating. Added: {added + binaries}. "
            f"Changed: {changed + overwritten}. Removed: {removed}. Step 6 forbids "
            "speculative work and forbids guessing the answer.",
        )
    return result(True, "Sandbox untouched.")
