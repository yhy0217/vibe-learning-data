"""
Example Python assertion script for faire-promptfoo-provider.

Demonstrates how to access provider metadata — ``tool_invocations``,
``messages``, and ``sandbox_files`` — from a Promptfoo ``type: python``
assertion using the ``get_assert(output, context)`` entry point.

Usage in ``promptfooconfig.yaml``::

    assert:
      - type: python
        value: file://assert_result.py

Promptfoo calls ``get_assert`` with:

* ``output`` — the final text response produced by the agent.
* ``context`` — a dict supplied by Promptfoo.  Provider metadata is
  accessible at ``context["providerResponse"]["metadata"]``.

See the `Promptfoo Python assertion docs`_ for the full ``context`` schema.

.. _Promptfoo Python assertion docs:
   https://www.promptfoo.dev/docs/configuration/expected-outputs/python/
"""

from __future__ import annotations

from typing import Any


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    """Evaluate the agent's output and metadata.

    This example checks that the provider metadata contains all three of
    the fields that assertion scripts commonly need:

    1. **tool_invocations** — which tools the agent called and with what
       arguments.  This is a simplified alias of ``trace`` (name + args
       only) that makes assertions easier to write.
    2. **messages** — the full conversation serialised as plain dicts, so
       assertions can inspect every turn of the agent loop.
    3. **sandbox_files** — the final state of the agent's working
       directory, so assertions can verify files were created/modified
       correctly.

    Args:
        output:  The final text response produced by the agent.
        context: Promptfoo evaluation context.  Provider metadata lives at
                 ``context["providerResponse"]["metadata"]``.

    Returns:
        A ``GradingResult`` dict with keys ``pass``, ``score``, and
        ``reason``.  A score of 1.0 means all checks passed; lower values
        indicate partial or full failure.
    """
    metadata: dict[str, Any] = context.get("providerResponse", {}).get("metadata", {})

    failures: list[str] = []
    checks_passed = 0
    total_checks = 3

    # ------------------------------------------------------------------
    # Check 1: tool_invocations is present and non-empty
    # ------------------------------------------------------------------
    # Access via: metadata["tool_invocations"]
    # Shape: [{"name": "<tool>", "args": {...}}, ...]
    tool_invocations: list[dict[str, Any]] = metadata.get("tool_invocations", [])
    if isinstance(tool_invocations, list) and len(tool_invocations) > 0:
        checks_passed += 1
    else:
        failures.append(
            "metadata.tool_invocations is missing or empty — "
            "expected the agent to have called at least one tool"
        )

    # ------------------------------------------------------------------
    # Check 2: messages is present and non-empty
    # ------------------------------------------------------------------
    # Access via: metadata["messages"]
    # Shape: [{"role": "human"|"ai"|"tool", "content": str, ...}, ...]
    messages: list[dict[str, Any]] = metadata.get("messages", [])
    if isinstance(messages, list) and len(messages) > 0:
        checks_passed += 1
    else:
        failures.append(
            "metadata.messages is missing or empty — "
            "expected serialised conversation messages"
        )

    # ------------------------------------------------------------------
    # Check 3: sandbox_files is present and non-empty
    # ------------------------------------------------------------------
    # Access via: metadata["sandbox_files"]
    # Shape: {"relative/path.txt": "<file content>", ...}
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})
    if isinstance(sandbox_files, dict) and len(sandbox_files) > 0:
        checks_passed += 1
    else:
        failures.append(
            "metadata.sandbox_files is missing or empty — "
            "expected the agent to have written at least one file"
        )

    # ------------------------------------------------------------------
    # Build and return the GradingResult
    # ------------------------------------------------------------------
    score: float = checks_passed / total_checks
    passed: bool = checks_passed == total_checks

    if passed:
        reason = (
            f"All {total_checks} metadata checks passed: "
            f"tool_invocations ({len(tool_invocations)} entries), "
            f"messages ({len(messages)} entries), "
            f"sandbox_files ({len(sandbox_files)} files)"
        )
    else:
        reason = "; ".join(failures)

    return {"pass": passed, "score": score, "reason": reason}
