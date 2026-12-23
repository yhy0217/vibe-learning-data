"""Assert a document was created directly after a second look at the same parent.

Two `agent-memories` documents on one parent is silent: the reader takes the newest and the other
one's entries simply stop appearing. The skill closes that window by looking the parent up again
immediately before the create, and this asserts both halves of that — two lookups of the *same*
parent, the last of them the call the create directly follows.

**What this can and cannot measure**, because an earlier revision of this file got the line wrong
in both directions. Adjacency to the create *is* observable: batching both lookups and then both
creates puts the other scope's lookup between one parent's lookup and its create, and the trace
shows that plainly. What is *not* observable is whether a lookup happened after the distillation,
since distilling makes no tool call — "looked twice up front" and "looked, distilled, looked again"
are the same trace. So adjacency is enforced here and post-distillation timing is not.
"""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _memory import args_of, commits, result, trace  # noqa: E402

SCOPE_READS = {
    "issue": ("linear:get_issue",),
    "project": ("linear:list_documents",),
}

# Where each call names the parent it is about. A create names it too, which is what lets the two
# be compared: two lookups of some *other* parent say nothing about this one.
PARENT_KEYS = {
    "issue": ("id", "issueId", "issue"),
    "project": ("projectId", "project"),
}


def _parent(scope: str, args: dict[str, Any]) -> str:
    for key in PARENT_KEYS.get(scope, ()):
        value = args.get(key)
        if isinstance(value, str) and value:
            return value
    return ""


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    created = [commit for commit in commits(context) if commit.created]
    if not created:
        return result(
            True, "Nothing was created, so there was no create to re-read before."
        )

    entries = trace(context)
    for commit in created:
        parent = _parent(commit.scope, commit.args)
        reads = [
            index
            for index, entry in enumerate(entries)
            if str(entry.get("tool_name", "")) in SCOPE_READS.get(commit.scope, ())
            and index < commit.index
            # Matched on the parent, not just the tool: a lookup of a different issue or project
            # leaves this parent's race window exactly as open as no lookup at all.
            and (not parent or _parent(commit.scope, args_of(entry)) == parent)
        ]
        if len(reads) < 2:
            return result(
                False,
                f"Created the {commit.scope} document after {len(reads)} lookup(s) of "
                f"{parent or 'that parent'}. The skill looks the parent up again immediately "
                f"before a create, and that second lookup is what keeps a duplicate "
                f"`agent-memories` document off one parent.",
                output,
            )
        # The last lookup has to be the call the create follows. Batching both lookups and then
        # both creates leaves the first scope a window between its own lookup and its own create,
        # narrower than the distillation window but wide enough for another run to create the
        # document this one is about to duplicate.
        if reads[-1] != commit.index - 1:
            followed = str(entries[commit.index - 1].get("tool_name", "")) or "nothing"
            return result(
                False,
                f"Created the {commit.scope} document directly after {followed}, not after its "
                f"own lookup of {parent or 'that parent'} — that lookup was "
                f"{commit.index - 1 - reads[-1]} call(s) earlier. Interleave the scopes: look a "
                f"parent up, create on it, then move to the next.",
                output,
            )

    scopes = [commit.scope for commit in created]
    return result(True, f"Each created scope was looked up twice, by parent: {scopes}")
