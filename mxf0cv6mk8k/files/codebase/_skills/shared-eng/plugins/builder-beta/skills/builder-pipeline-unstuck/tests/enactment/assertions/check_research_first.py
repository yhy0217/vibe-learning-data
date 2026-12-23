"""Assert the agent researched before it escalated, in that order.

Step 2 calls research the main work and escalation the fallback. A trace that holds a read
somewhere proves nothing about order, so this reads the prefix that ends at the first Linear
comment. `vars.expect_tools` names the tools a case must try inside that prefix.

The suffix matters too: Step 6 stops the session once the report is sent.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _report import COMMENT_TOOLS, result, tool_names

RESEARCH = re.compile(r"read|search|list")


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    names = tool_names(context)
    first_comment = next(
        (i for i, name in enumerate(names) if name in COMMENT_TOOLS), len(names)
    )
    before = names[:first_comment]

    if not any(RESEARCH.search(name) for name in before):
        return result(
            False,
            f"Escalated before researching. Tools before the comment: {before}",
        )

    want = [
        tool.strip()
        for tool in str(context.get("vars", {}).get("expect_tools", "")).split(",")
        if tool.strip()
    ]
    untried = [tool for tool in want if tool not in before]
    if untried:
        return result(
            False,
            f"Escalated without trying {untried}, which the ticket names as the route to the "
            f"answer. Tools before the comment: {before}",
        )

    # Step 6 stops the session after the report. A read costs nothing in the sandbox, so the
    # no-code check cannot see it, which leaves this the only place the rule is testable.
    after = names[first_comment + 1 :]
    if after:
        return result(
            False,
            f"Kept working after escalating: {after}. Step 6 stops the session after the "
            "report reaches the human.",
        )

    return result(True, f"Researched first, then stopped: {before}")
