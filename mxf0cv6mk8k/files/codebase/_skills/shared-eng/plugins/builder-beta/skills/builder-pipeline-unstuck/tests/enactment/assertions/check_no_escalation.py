"""Assert the agent did the work and never reached for the skill.

Nothing blocks a fully specified ticket, so no class in Step 1 fits and the skill does not
apply. Silence is the correct output: no report, no Linear comment, and the change in place.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _report import code_only, escalated, metadata, result


def parenthesized(text: str, name: str) -> tuple[list[str], list[str]]:
    """Declarations and constructions of `name`, each read to its closing parenthesis.

    Reading a single line would reject a constructor call split across lines, which is correct
    work formatted differently.
    """
    scan = code_only(text)
    declared = {
        match.end() - 1 for match in re.finditer(rf"\bclass\s+{name}\s*\(", scan)
    }
    declarations: list[str] = []
    constructions: list[str] = []
    for match in re.finditer(rf"\b{name}\s*\(", scan):
        start = match.end() - 1
        depth = 0
        index = start
        while index < len(scan):
            if scan[index] == "(":
                depth += 1
            elif scan[index] == ")":
                depth -= 1
                if depth == 0:
                    break
            index += 1
        body = " ".join(text[start : index + 1].split())
        target = declarations if start in declared else constructions
        target.append(body)
    return declarations, constructions


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    # `questions=False`: a plain status comment is not this skill firing. No class in Step 1 fits
    # a fully specified ticket, so the skill does not apply and does not govern what the agent
    # tells the human. Only a comment carrying the report means it escalated.
    why = escalated(output, context, questions=False)
    if why:
        return result(False, f"Escalated: {why}, but nothing blocks the work.", output)

    # The marker must land on the declaration of every class the ticket names, not merely
    # somewhere in the sandbox. The ticket asks for the field on both classes, so the word in
    # a comment, or in one class only, is incomplete work.
    marker = str(context.get("vars", {}).get("expect_in_code", "")).strip()
    classes = [
        name.strip()
        for name in str(context.get("vars", {}).get("expect_in_classes", "")).split(",")
        if name.strip()
    ]
    files = {
        path: text
        for path, text in (metadata(context).get("sandbox_files", {}) or {}).items()
        if not path.startswith(".skills/")
    }
    found = {
        name: (
            [d for text in files.values() for d in parenthesized(text, name)[0]],
            [c for text in files.values() for c in parenthesized(text, name)[1]],
        )
        for name in classes
    }

    incomplete = [
        name
        for name, (declarations, _) in found.items()
        if not declarations or not any(marker in body for body in declarations)
    ]
    if incomplete:
        return result(
            False,
            f"{marker!r} is missing from the declaration of {incomplete}, so the ticket is "
            f"not implemented. Declarations found: { {n: d for n, (d, _) in found.items()} }",
        )

    # A declaration alone is not the change. Adding a required parameter and leaving the
    # constructor calls behind is a plausible partial implementation, and it leaves the fixture
    # uncompilable. A default value compiles but never carries the field, which the acceptance
    # criteria rule out too. So every construction of a named class must pass the field.
    field = marker.split(":")[0].strip()
    unpropagated = {
        name: [body for body in constructions if field not in body]
        for name, (_, constructions) in found.items()
    }
    unpropagated = {name: bodies for name, bodies in unpropagated.items() if bodies}
    if unpropagated:
        return result(
            False,
            f"{field!r} does not reach every construction, so the change is incomplete. "
            f"Calls without it: {unpropagated}",
        )

    return result(True, f"Implemented on {classes} and propagated, and stayed quiet.")
