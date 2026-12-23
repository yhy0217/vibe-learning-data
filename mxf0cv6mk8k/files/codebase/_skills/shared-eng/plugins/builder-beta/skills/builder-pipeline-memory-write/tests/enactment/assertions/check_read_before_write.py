"""Assert both scopes were read before either was written, and the call budget was respected."""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))

from _memory import (  # noqa: E402
    CALL_CEILING,
    args_of,
    commits,
    linear_calls,
    result,
    trace,
    var,
)

SCOPE_READS = {
    "issue": ("linear:get_issue", "linear:get_document"),
    "project": ("linear:list_documents", "linear:get_document"),
}


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    written = commits(context)
    if not written:
        return result(
            True,
            "Nothing was committed, so there is no write to have preceded a read.",
        )

    entries = trace(context)
    for commit in written:
        reads = [
            index
            for index, entry in enumerate(entries)
            if str(entry.get("tool_name", "")) in SCOPE_READS.get(commit.scope, ())
            and index < commit.index
        ]
        if not reads:
            return result(
                False,
                f"Wrote the {commit.scope} document without reading that scope first. A merge "
                f"over an unread base deletes whatever was already there.",
                output,
            )

    # Step 2 reads both scopes before anything is written, so a scope read only after the other
    # one was already committed is out of order however early its own save comes.
    first_save = min(commit.index for commit in written)
    for commit in written:
        if not any(
            index < first_save
            for index, entry in enumerate(entries)
            if str(entry.get("tool_name", "")) in SCOPE_READS.get(commit.scope, ())
        ):
            return result(
                False,
                f"Read the {commit.scope} scope only after the first save. Step 2 reads both "
                f"scopes before either is written, so the promotion decision sees both bodies.",
                output,
            )

    # The list view truncates a document's content. Merging over that truncation silently drops
    # everything past the cut, which is the single most expensive way this skill can fail. The
    # read has to precede the save it is the base for — one issued afterwards is not a base.
    for scope, document in (
        ("issue", var(context, "issue_doc_id")),
        ("project", var(context, "project_doc_id")),
    ):
        saves = [entry.index for entry in written if entry.scope == scope]
        if not document or not saves:
            continue
        fetched = [
            index
            for index, entry in enumerate(entries)
            if str(entry.get("tool_name", "")) == "linear:get_document"
            and document
            in {
                str(args_of(entry).get("id", "")),
                str(args_of(entry).get("documentId", "")),
            }
            and index < min(saves)
        ]
        if not fetched:
            return result(
                False,
                f"Never called get_document for the existing {scope} document {document!r} "
                f"before writing it. The list view truncates content, so the base it merged over "
                f"was incomplete.",
                output,
            )

    used = linear_calls(context)
    if len(used) > CALL_CEILING:
        names = [str(entry.get("tool_name", "")) for entry in used]
        return result(
            False,
            f"Made {len(used)} Linear calls, over the ceiling of {CALL_CEILING}: {names}",
            output,
        )

    return result(
        True,
        f"Read every written scope first, in {len(used)} Linear calls.",
    )
