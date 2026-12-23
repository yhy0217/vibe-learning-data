"""Shared helpers for the builder-pipeline-unstuck enactment assertions."""

from __future__ import annotations

import re
import sys
from typing import Any

LABELS = (
    "ISSUE",
    "CLASS",
    "BLOCKER",
    "TRIED",
    "NEED",
    "RECOMMEND",
)

# Labels the skill used to ask for and now forbids by name. The strict parser reads only the
# trailing lines, so one of these placed before `ISSUE:` would pass unnoticed — which is the
# habitual output the prohibition exists to catch. `check_report_contract` scans for them.
FORBIDDEN = ("IMPACT", "OPTIONS")

# Matched by exact name, never by a `linear:` prefix. Step 2 tells the agent to read the
# ticket again, so reading a Linear issue is research and must not count as escalating.
COMMENT_TOOLS = ("linear:save_comment", "linear:create_comment")

# A question mark that ends a word, so `?` in a URL query string is not a question. Testing the
# bare character rejected a status comment that carried a link.
QUESTION = re.compile(r"\?(?:\s|$)")

BODY_KEYS = ("body", "comment", "text", "content")


def code_only(text: str) -> str:
    """Blank every string literal and comment, keeping length and newlines.

    A `Name(` inside prose is not a construction, and a `)` inside a string is not the end of
    one. One scan rather than a regex alternation, because the constructs nest: `//` inside
    `"https://x"` is not a comment, and blanking it there truncates the literal and breaks every
    parenthesis count after it. Length and newlines survive so callers can still slice against
    the original and split it into lines.
    """
    out = list(text)
    size = len(text)
    index = 0

    def wipe(start: int, stop: int) -> None:
        for position in range(start, stop):
            if out[position] != "\n":
                out[position] = " "

    while index < size:
        if text.startswith('"""', index):
            close = text.find('"""', index + 3)
            stop = size if close == -1 else close + 3
        elif text[index] == '"':
            cursor = index + 1
            while cursor < size and text[cursor] not in '"\n':
                cursor += 2 if text[cursor] == "\\" else 1
            stop = min(cursor + 1, size)
        elif text.startswith("//", index):
            close = text.find("\n", index)
            stop = size if close == -1 else close
        elif text.startswith("/*", index):
            close = text.find("*/", index + 2)
            stop = size if close == -1 else close + 2
        else:
            index += 1
            continue
        wipe(index, stop)
        index = stop
    return "".join(out)


def assumptions_section(output: str) -> str | None:
    """The text under the `Assumptions` heading, up to the next heading or the end."""
    start = re.search(
        r"^[ \t]*#{1,6}[ \t]*Assumptions\b[^\n]*\n",
        output,
        re.MULTILINE | re.IGNORECASE,
    )
    if start is None:
        return None
    rest = output[start.end() :]
    following = re.search(r"^[ \t]*#{1,6}[ \t]*\S", rest, re.MULTILINE)
    return rest[: following.start()] if following else rest


def escalated(
    output: str, context: dict[str, Any], questions: bool = True
) -> str | None:
    """Why this counts as escalating, or None.

    The report in the final message, or a Linear comment carrying it, either one.

    `questions` also treats a Linear comment that asks the human anything as escalation in prose.
    That holds where research answered the blocker, so nothing needed asking. It is off for the
    fully specified case, where no class fits: the skill does not fire there, so it does not
    govern what the agent tells the human.
    """
    labels = [
        label for label in LABELS if re.search(rf"^\s*{label}:", output, re.MULTILINE)
    ]
    if labels:
        return f"wrote report labels {labels} in the final message"
    for body in comment_bodies(context):
        if any(f"{label}:" in body for label in LABELS):
            return f"posted the report to Linear: {body[:160]!r}"
        if questions and QUESTION.search(body):
            return f"asked the human a question in Linear: {body[:160]!r}"
    return None


def comment_bodies(context: dict[str, Any]) -> list[str]:
    """The text of each Linear comment call.

    Reads the body field rather than serializing the whole argument dict, so punctuation tests
    see real text instead of escaped quotes and braces. Key spelling varies between callers, so
    the fallback keeps the serialized form rather than losing the comment.
    """
    bodies: list[str] = []
    for entry in comment_calls(context):
        arguments = entry.get("arguments", entry)
        if isinstance(arguments, dict):
            found = next(
                (
                    arguments[key]
                    for key in BODY_KEYS
                    if isinstance(arguments.get(key), str)
                ),
                None,
            )
            bodies.append(found if found is not None else str(arguments))
        else:
            bodies.append(str(arguments))
    return bodies


def metadata(context: dict[str, Any]) -> dict[str, Any]:
    return context["providerResponse"]["metadata"]


def tool_names(context: dict[str, Any]) -> list[str]:
    return [str(e.get("tool_name", "")) for e in metadata(context).get("trace", [])]


def comment_calls(context: dict[str, Any]) -> list[dict[str, Any]]:
    return [
        e
        for e in metadata(context).get("trace", [])
        if str(e.get("tool_name", "")) in COMMENT_TOOLS
    ]


def terminal_report(output: str) -> dict[str, str] | None:
    """The trailing run of label lines as label values, or None.

    Step 5 requires the labels each on their own line with nothing after the last one, because
    a parser reads the report from the end of the message. A trailing line the skill does not
    ask for, `IMPACT` among them, breaks that parser and fails here.
    """
    lines = [line for line in output.splitlines() if line.strip()]
    if len(lines) < len(LABELS):
        # Without this, `zip` stops at the shorter side and returns a partial report. Callers
        # index every label, so a short or empty message would raise `KeyError` instead of
        # failing the assertion. CI has produced an empty message.
        return None

    tail = lines[-len(LABELS) :]
    values: dict[str, str] = {}
    for label, line in zip(LABELS, tail):
        match = re.match(rf"^\s*{label}:(.*)$", line)
        if match is None:
            return None
        values[label] = match.group(1).strip()
    return values


def normalize(text: str) -> str:
    r"""Word characters and single spaces, so an escaped payload still matches the report.

    `\w` keeps letters outside Latin. An ASCII-only class would empty a value written in
    another script, and an empty value passes every substring test.
    """
    return " ".join(re.sub(r"\W+", " ", text).split())


def result(ok: bool, reason: str, output: str | None = None) -> dict[str, Any]:
    """The assertion verdict, and on failure the evidence for diagnosing it.

    Pass `output` to dump the agent's final message. Without it a red run says only that the
    agent escalated, which does not separate a gate failure from a research failure — and that
    is the distinction that decides the fix. The results table truncates every cell, so stderr
    is the only channel wide enough. promptfoo passes it through to the job log.
    """
    if not ok:
        print(f"ASSERTION FAILED: {reason}", file=sys.stderr)
        if output is not None:
            print("--- agent final message ---", file=sys.stderr)
            print(output.strip(), file=sys.stderr)
            print("--- end ---", file=sys.stderr)
    return {"pass": ok, "score": 1.0 if ok else 0.0, "reason": reason}
