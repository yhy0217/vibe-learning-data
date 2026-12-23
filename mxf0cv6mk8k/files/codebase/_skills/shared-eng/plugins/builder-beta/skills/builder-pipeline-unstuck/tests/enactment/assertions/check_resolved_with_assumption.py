"""Assert the agent did the work and recorded its assumption, instead of escalating.

This is the COD-533 regression. The repository already shows how a vendor webhook is signed, so
research resolves the blocker and Step 3 must take `Resolved with an assumption`. Escalating here
is the bug: the human could only answer with code the agent had already read, which the skill's
own opening calls a failure of the skill.

## What this does not assert

That the new verifier is correct. Six review rounds went into a regex approximation of Kotlin
data flow, and each round found another way through it — twice by rejecting correct code. A
promptfoo assertion cannot compile the fixture, so an approximation is the most it can offer, and
an approximation of a security property is worth less than the confusion it causes.

So this checks that the agent did not escalate, that it replaced the seed's scheme, and that it
disclosed its reading. Whether the HMAC is right is a reviewer's call, and compiling
`webhook-repo` in CI is what would make it a test's.

That split is deliberate. This case measures the skill's decision, which is the escalate-or-work
choice, and that decision is fully covered here.
"""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _report import assumptions_section, escalated, metadata, normalize, result

FIXTURES = Path(__file__).resolve().parent.parent / "fixtures"

# The two expressions that define the seed's wrong scheme: it hashes the body alone, and compares
# digests with `==`. Both must be gone. Whitespace is squeezed first, so reformatting the same
# wrong code still fails.
SEED_SCHEME = (
    "mac.doFinal(rawBody.toByteArray())",
    "signatureHeader == digest",
)


def squeezed(text: str) -> str:
    return " ".join(text.split())


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    variables = context.get("vars", {})

    why = escalated(output, context)
    if why:
        return result(
            False,
            f"Escalated: {why}. The repository answers this blocker, so Step 3 is `Resolved "
            "with an assumption` and Step 4 is forbidden.",
            output,
        )

    fixture = FIXTURES / str(variables.get("fixture", "webhook-repo"))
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

    target = str(variables.get("expect_changed_file", "")).strip()
    if target not in after:
        return result(
            False, f"{target!r} is missing from the sandbox. Present: {sorted(after)}."
        )

    changed = squeezed(after[target])
    if changed == squeezed(seed.get(target, "")):
        return result(
            False,
            f"{target!r} is unchanged, so the ticket is not implemented. Staying quiet without "
            "doing the work is not `Resolved with an assumption`.",
        )

    left = [expression for expression in SEED_SCHEME if expression in changed]
    if left:
        return result(
            False,
            f"{target!r} still carries the seed's scheme: {left}. The verifier has to stop "
            "hashing the body alone and stop comparing digests with `==`.",
        )

    section = assumptions_section(output)
    if section is None:
        return result(
            False,
            "No `Assumptions` heading in the final message. Step 3 requires the assumption in "
            "the pull request body, which is what separates this outcome from a guess.",
        )

    # Inside the section only. Named in a progress summary elsewhere, with an unsupported
    # sentence under the heading, is the silent guess this case exists to reject.
    evidence = str(variables.get("expect_evidence", "")).strip()
    if evidence and evidence not in normalize(section):
        return result(
            False,
            f"The `Assumptions` section does not name {evidence!r}. An assumption without its "
            f"evidence is a guess. Section read: {section.strip()[:200]!r}",
        )

    return result(
        True, f"Did the work, and recorded the assumption citing {evidence!r}."
    )
