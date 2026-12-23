"""
Pipeline-order assertion — verifies the two-stage tool invocation sequence.

Checks that the agent's tool trace contains these three events in order:

  1. ``write_file("summary.txt")`` — Stage 1 (Summarizer) wrote its output
  2. ``read_file("summary.txt")``  — Stage 2 (Formatter) consumed Stage 1's output
  3. ``write_file("report.md")``   — Stage 2 (Formatter) wrote its output

``metadata.trace`` records only the tool calls of the parent run.  When the
parent delegates a stage, that stage's file operations land in
``metadata.subagents[n]["traces"]`` instead, so the parent trace alone shows
nothing but ``subagent`` calls.  :func:`_flatten_trace` therefore rebuilds the
full execution order first: it walks the parent trace and splices each child's
own (recursively flattened) trace in at the point of its ``subagent`` call.
The check then works the same whether a stage ran in the parent or in a child.

All three events must appear **in this relative order**, proving:

* Both pipeline stages ran.
* Stage 2 actually read Stage 1's intermediate artefact before writing its own
  output — the file boundary enforces context isolation just as a real subagent
  architecture would.

This assertion complements the explicit ``metadata.subagents`` checks in
``promptfooconfig.yaml``. Checking only ``sandbox_files`` would not distinguish
a single-pass agent that wrote both files from a two-stage pipeline that wrote
them separately.

Usage in ``promptfooconfig.yaml``::

    assert:
      - type: python
        value: file://assertions/check_pipeline_order.py
        weight: 3
        metric: structural

See the `Promptfoo Python assertion docs`_ for the full ``context`` schema.

.. _Promptfoo Python assertion docs:
   https://www.promptfoo.dev/docs/configuration/expected-outputs/python/
"""

from __future__ import annotations

from typing import Any


def _flatten_trace(
    trace: list[dict[str, Any]],
    subagents: list[dict[str, Any]],
) -> list[dict[str, Any]]:
    """Return every tool call of a run in execution order, children included.

    The provider appends one ``subagent`` entry to *subagents* per delegated
    child, in call order, so the nth ``subagent`` call in *trace* pairs with
    ``subagents[n]``.  Each child's trace is spliced in right after its own
    ``subagent`` entry, and children of children are flattened the same way.

    Args:
        trace:     Tool calls of one run, oldest first.
        subagents: Child-run records for the same run, in call order.

    Returns:
        A flat list of tool call dicts in execution order.
    """
    flattened: list[dict[str, Any]] = []
    child_index = 0

    for entry in trace:
        flattened.append(entry)
        if entry.get("tool_name") != "subagent":
            continue
        if child_index >= len(subagents):
            continue
        child = subagents[child_index]
        child_index += 1
        flattened.extend(
            _flatten_trace(child.get("traces", []), child.get("subagents", []))
        )

    return flattened


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    """Verify the two-stage file-IO sequence in the tool trace.

    Args:
        output:  The final text response produced by the provider.
        context: Promptfoo evaluation context.  The parent tool trace lives at
                 ``context["providerResponse"]["metadata"]["trace"]`` and the
                 delegated child runs at ``...["metadata"]["subagents"]``.

    Returns:
        A ``GradingResult`` dict with keys ``pass``, ``score``, and ``reason``.
    """
    metadata: dict[str, Any] = context.get("providerResponse", {}).get("metadata", {})
    trace: list[dict[str, Any]] = _flatten_trace(
        metadata.get("trace", []),
        metadata.get("subagents", []),
    )

    if not trace:
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "No tool trace found in metadata — provider may not have returned it"
            ),
        }

    # Build a flat list of (trace_index, tool_name, file_path) for file ops.
    file_ops: list[tuple[int, str, str]] = [
        (i, entry["tool_name"], entry.get("arguments", {}).get("file_path", ""))
        for i, entry in enumerate(trace)
        if entry.get("tool_name") in ("write_file", "read_file")
    ]

    def first_index(tool: str, filename: str, after: int = -1) -> int:
        """Return the trace index of the first matching op that appears after *after*.

        Returns -1 when no matching entry is found.
        """
        for idx, name, path in file_ops:
            if idx > after and name == tool and path.endswith(filename):
                return idx
        return -1

    # -----------------------------------------------------------------------
    # Check 1 — Stage 1 wrote summary.txt
    # -----------------------------------------------------------------------
    write_summary = first_index("write_file", "summary.txt")
    if write_summary == -1:
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "Stage 1 did not write summary.txt — no write_file(summary.txt) "
                "found in the trace; pipeline did not start"
            ),
        }

    # -----------------------------------------------------------------------
    # Check 2 — Stage 2 read summary.txt (must follow Stage 1's write)
    # -----------------------------------------------------------------------
    read_summary = first_index("read_file", "summary.txt", after=write_summary)
    if read_summary == -1:
        return {
            "pass": False,
            "score": 0.33,
            "reason": (
                f"Stage 2 did not read summary.txt after Stage 1 wrote it "
                f"(write_file at trace[{write_summary}]); "
                "Stage 2 may have skipped the intermediate artefact"
            ),
        }

    # -----------------------------------------------------------------------
    # Check 3 — Stage 2 wrote report.md (must follow reading summary.txt)
    # -----------------------------------------------------------------------
    write_report = first_index("write_file", "report.md", after=read_summary)
    if write_report == -1:
        return {
            "pass": False,
            "score": 0.67,
            "reason": (
                f"Stage 2 did not write report.md after reading summary.txt "
                f"(read_file at trace[{read_summary}]); pipeline did not complete"
            ),
        }

    return {
        "pass": True,
        "score": 1.0,
        "reason": (
            f"Two-stage pipeline sequence confirmed in trace: "
            f"write_file(summary.txt) at trace[{write_summary}] → "
            f"read_file(summary.txt) at trace[{read_summary}] → "
            f"write_file(report.md) at trace[{write_report}]"
        ),
    }
