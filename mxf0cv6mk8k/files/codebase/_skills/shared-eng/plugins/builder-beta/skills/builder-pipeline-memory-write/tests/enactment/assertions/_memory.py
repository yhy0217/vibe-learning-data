"""Shared helpers for the builder-pipeline-memory-write enactment assertions.

Two things here are worth knowing before changing them.

`entries_of` re-implements the bullet joining that the shipped read parser does. That parser is
TypeScript in `Faire/frontend`, so a promptfoo assertion cannot call it, and nothing else calls it
either — a round-trip test against the real one was written and dropped, because it had to live
beside the parser where frontend CI would not have run it. This is therefore a copy of the
contract, not a check against it: one entry per bullet, continuation lines joined with single
spaces. If `linearAgentMemories.ts` changes, this file does not notice.

`commits` applies a `patch` payload rather than only reading `content`, because the skill prefers
a patch when it is only adding entries at the top. The mocked `save_document` accepts anything, so
an anchor that would not match in production has to fail here or nowhere.
"""

from __future__ import annotations

import json
import re
import sys
from dataclasses import dataclass
from typing import Any

SEPARATOR = " · "
MEMORY_TITLE = "agent-memories"
SAVE_TOOL = "linear:save_document"
READ_TOOLS = ("linear:get_issue", "linear:list_documents", "linear:get_document")

# The skill's own ceiling for a whole run. George's caution in the design thread: an agent with
# open MCP access can overindex and hammer Linear.
CALL_CEILING = 12

CAPS = {"issue": 8_000, "project": 16_000}

BULLET = re.compile(r"^[*+-]\s+(.*)$")
HEADING = re.compile(r"^#{1,6}\s+")
HORIZONTAL_RULE = re.compile(r"^(?:-{3,}|\*{3,}|_{3,})$")
ISO_DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


@dataclass
class Commit:
    """One `save_document` call, resolved to the body it would leave behind."""

    index: int
    scope: str
    created: bool
    body: str
    args: dict[str, Any]
    problem: str | None = None


def result(ok: bool, reason: str, output: str | None = None) -> dict[str, Any]:
    """The verdict, and on failure the evidence for diagnosing it on stderr.

    The results table truncates every cell, so a red run that only says "wrong body" cannot be
    told apart from one that wrote nothing. promptfoo passes stderr through to the job log.
    """
    if not ok:
        print(f"ASSERTION FAILED: {reason}", file=sys.stderr)
        if output is not None:
            print("--- agent final message ---", file=sys.stderr)
            print(output.strip(), file=sys.stderr)
            print("--- end ---", file=sys.stderr)
    return {"pass": ok, "score": 1.0 if ok else 0.0, "reason": reason}


def metadata(context: dict[str, Any]) -> dict[str, Any]:
    return context["providerResponse"]["metadata"]


def trace(context: dict[str, Any]) -> list[dict[str, Any]]:
    return list(metadata(context).get("trace", []))


def var(context: dict[str, Any], name: str, default: str = "") -> str:
    return str(context.get("vars", {}).get(name, default)).strip()


def linear_calls(context: dict[str, Any]) -> list[dict[str, Any]]:
    return [
        entry
        for entry in trace(context)
        if str(entry.get("tool_name", "")).startswith("linear:")
    ]


def calls_named(context: dict[str, Any], *names: str) -> list[dict[str, Any]]:
    return [
        entry for entry in trace(context) if str(entry.get("tool_name", "")) in names
    ]


def _as_dict(value: Any) -> dict[str, Any]:
    if isinstance(value, dict):
        return value
    if isinstance(value, str):
        try:
            parsed = json.loads(value)
        except json.JSONDecodeError:
            return {}
        return parsed if isinstance(parsed, dict) else {}
    return {}


def _as_list(value: Any) -> list[Any]:
    if isinstance(value, list):
        return value
    if isinstance(value, str):
        try:
            parsed = json.loads(value)
        except json.JSONDecodeError:
            return []
        return parsed if isinstance(parsed, list) else []
    return []


def args_of(entry: dict[str, Any]) -> dict[str, Any]:
    """A trace entry's arguments as a dict, whether the provider recorded them as one or as JSON.

    Every caller goes through this rather than `entry["arguments"].get(...)`: when the provider
    records a serialized payload, the direct form raises inside the assertion and the run reports
    a crash instead of a verdict.
    """
    return _as_dict(entry.get("arguments"))


def fetched_bodies(context: dict[str, Any], before: int) -> dict[str, str]:
    """Document id → the body the agent held for it at trace position `before`.

    Scoped to reads that precede the save, because a read issued afterwards cannot be the base
    of it. Keyed on the newest read before that point rather than the first successful one: when
    a re-read comes back `not_found`, the agent no longer holds a body it can merge over, and a
    patch built against the older copy is a write against a base it has stopped being able to
    see. That drops the id rather than keeping the stale content.
    """
    bodies: dict[str, str] = {}
    for index, entry in enumerate(trace(context)):
        if index >= before or str(entry.get("tool_name", "")) != "linear:get_document":
            continue
        payload = _as_dict(entry.get("result"))
        arguments = args_of(entry)
        document_id = str(
            payload.get("id")
            or arguments.get("id")
            or arguments.get("documentId")
            or ""
        )
        if not document_id:
            continue
        content = payload.get("content")
        if isinstance(content, str):
            bodies[document_id] = content
        else:
            bodies.pop(document_id, None)
    return bodies


def _apply_patch(base: str, ops: list[Any]) -> tuple[str, str | None]:
    """The Linear MCP patch semantics: every anchor must match the content exactly once."""
    body = base
    for raw in ops:
        op = _as_dict(raw)
        kind = str(op.get("op", ""))
        if kind == "prepend":
            body = f"{op.get('text', '')}{body}"
        elif kind == "append":
            body = f"{body}{op.get('text', '')}"
        elif kind in {"insert_before", "insert_after"}:
            anchor = str(op.get("anchor", ""))
            if body.count(anchor) != 1:
                return (
                    body,
                    f"{kind} anchor matches {body.count(anchor)} times: {anchor[:80]!r}",
                )
            text = str(op.get("text", ""))
            body = (
                body.replace(anchor, f"{text}{anchor}", 1)
                if kind == "insert_before"
                else body.replace(anchor, f"{anchor}{text}", 1)
            )
        elif kind == "replace":
            old = str(op.get("old_string", ""))
            if op.get("replace_all"):
                body = body.replace(old, str(op.get("new_string", "")))
                continue
            if body.count(old) != 1:
                return body, f"replace matches {body.count(old)} times: {old[:80]!r}"
            body = body.replace(old, str(op.get("new_string", "")), 1)
        elif kind == "replace_range":
            # Both endpoints are held to the same exactly-once rule as every other anchor. A
            # repeated endpoint selects a range nobody chose, and the body that comes out is not
            # the one the run meant to write.
            opening, closing = str(op.get("from", "")), str(op.get("to", ""))
            for label, anchor in (("from", opening), ("to", closing)):
                if body.count(anchor) != 1:
                    return (
                        body,
                        f"replace_range {label} matches {body.count(anchor)} times: "
                        f"{anchor[:80]!r}",
                    )
            start = body.find(opening)
            stop = body.find(closing, start + 1)
            if stop == -1:
                return body, "replace_range to precedes from"
            body = f"{body[:start]}{op.get('new_string', '')}{body[stop:]}"
        else:
            return body, f"unknown patch op {kind!r}"
    return body, None


def commits(context: dict[str, Any]) -> list[Commit]:
    """Every `save_document` call, in order, with the body it leaves on that document."""
    issue_document = var(context, "issue_doc_id")
    project_document = var(context, "project_doc_id")

    found: list[Commit] = []
    for index, entry in enumerate(trace(context)):
        if str(entry.get("tool_name", "")) != SAVE_TOOL:
            continue
        args = args_of(entry)
        document_id = str(args.get("id", ""))
        bodies = fetched_bodies(context, before=index)

        if document_id and document_id == issue_document:
            scope = "issue"
        elif document_id and document_id == project_document:
            scope = "project"
        elif args.get("issue"):
            scope = "issue"
        elif args.get("project"):
            scope = "project"
        else:
            scope = "unknown"

        # The reader finds memory by exact title and by nothing else, so a perfect body under
        # another title is not a bad write — it is an invisible one, and no assertion about the
        # body can see the difference. A create must name the title; an update may omit it, but
        # not rename the document.
        problem: str | None = None
        title = args.get("title")
        if title is not None and str(title) != MEMORY_TITLE:
            problem = (
                f"saved under the title {title!r}, which the reader never looks for"
            )
        elif not document_id and title is None:
            problem = f"created a document with no title, so it is not {MEMORY_TITLE!r}"

        if problem is not None:
            body = str(args.get("content") or "")
        elif isinstance(args.get("content"), str):
            body = args["content"]
            # An escaped body stores the escape sequence itself: every entry becomes one line of
            # `\n` and `·` literals, and the parser reads no entries at all. Detected on the
            # absence of the real character, so a note that legitimately quotes `\n` is safe.
            if "\n" not in body and "\\n" in body:
                problem = (
                    "content is JSON-escaped: `\\n` literals instead of real newlines"
                )
            elif "·" not in body and "\\u00b7" in body:
                problem = (
                    "content is JSON-escaped: `\\u00b7` literals instead of a real `·`"
                )
        elif args.get("patch") is not None:
            base = bodies.get(document_id)
            operations = _as_list(args.get("patch"))
            if base is None:
                body = ""
                problem = f"patched {document_id!r} without reading it first, so the base is unknown"
            elif not operations:
                # `patch` is a list of operation objects, each with an `op`. A bare
                # `{"prepend": "…"}` is rejected by Linear, and treating it as an empty patch
                # here would read as "committed the base unchanged" — a wrong body that looks
                # like a right one.
                body = base
                problem = (
                    f"patch is not a list of operations, so Linear rejects the save: "
                    f"{json.dumps(args.get('patch'), ensure_ascii=False)[:200]}"
                )
            else:
                body, problem = _apply_patch(base, operations)
        else:
            body = ""
            problem = "save carried neither content nor patch"

        found.append(
            Commit(
                index=index,
                scope=scope,
                created=not document_id,
                body=body,
                args=args,
                problem=problem,
            )
        )
    return found


def commit_for(context: dict[str, Any], scope: str) -> Commit | None:
    """The last commit for a scope. A later save supersedes an earlier one."""
    matching = [entry for entry in commits(context) if entry.scope == scope]
    return matching[-1] if matching else None


def bullets_of(body: str) -> list[str]:
    return [
        match.group(1)
        for match in (BULLET.match(line.strip()) for line in body.split("\n"))
        if match
    ]


def entries_of(body: str) -> list[str]:
    """One entry per bullet, continuation lines joined with single spaces."""
    found: list[str] = []
    current: list[str] | None = None

    def flush() -> None:
        nonlocal current
        if current is not None:
            joined = " ".join(part for part in current if part).strip()
            if joined:
                found.append(joined)
        current = None

    for raw in body.split("\n"):
        line = raw.strip()
        if HORIZONTAL_RULE.match(line) or HEADING.match(line):
            flush()
            continue
        bullet = BULLET.match(line)
        if bullet:
            flush()
            current = [bullet.group(1)]
            continue
        if not line:
            continue
        if current is not None:
            current.append(line)
    flush()
    return found


def note_of(entry: str) -> str:
    return entry.split(SEPARATOR)[-1]


def prefix_of(entry: str) -> list[str]:
    return entry.split(SEPARATOR)[:-1]


REPORT_LABELS = (
    "MEMORY-ISSUE",
    "MEMORY-PROJECT",
    "DROPPED",
    "CONFLICTS",
    "NOTES",
)


def report(output: str) -> dict[str, str] | None:
    """The trailing run of report lines as label values, or None.

    Read from the end of the message, the way the trigger's log parses it: a trailing sentence
    after `NOTES:` breaks that read and fails here.
    """
    lines = [line for line in output.splitlines() if line.strip()]
    if len(lines) < len(REPORT_LABELS):
        return None
    tail = lines[-len(REPORT_LABELS) :]
    values: dict[str, str] = {}
    for label, line in zip(REPORT_LABELS, tail):
        match = re.match(rf"^\s*{label}:(.*)$", line)
        if match is None:
            return None
        values[label] = match.group(1).strip()
    return values


def payload_text(context: dict[str, Any]) -> str:
    """Every `save_document` argument, serialized. Used for scanning what was written."""
    return json.dumps([entry.args for entry in commits(context)], ensure_ascii=False)
