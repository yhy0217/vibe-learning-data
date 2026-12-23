"""
Structural assertion — verifies the Stage 2 report has the required sections.

Checks that ``report.md`` (the final output written to ``metadata.sandbox_files``)
contains both ``## Overview`` and ``## Key Points`` headings, matching the
contract defined in ``prompts/formatter.md``.

This is a *structural* check: it validates the format contract without caring
about content quality.  Pair it with a semantic check or LLM judge (see the
``llm-judge`` example) when content quality also matters.

Usage in ``promptfooconfig.yaml``::

    assert:
      - type: python
        value: file://assertions/check_structure.py
        weight: 3
        metric: structural

See the `Promptfoo Python assertion docs`_ for the full ``context`` schema.

.. _Promptfoo Python assertion docs:
   https://www.promptfoo.dev/docs/configuration/expected-outputs/python/
"""

from __future__ import annotations

from typing import Any

# Required section headings — must match what formatter.md instructs the model to produce.
_REQUIRED_SECTIONS = ["## Overview", "## Key Points"]


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    """Verify that the generated report contains the required markdown sections.

    Args:
        output:  The final text response produced by the provider (Stage 2 output).
        context: Promptfoo evaluation context.  Provider metadata lives at
                 ``context["providerResponse"]["metadata"]``.

    Returns:
        A ``GradingResult`` dict with keys ``pass``, ``score``, and ``reason``.
    """
    metadata: dict[str, Any] = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})

    # Locate report.md using endswith so the key format doesn't matter.
    report_content = next(
        (v for k, v in sandbox_files.items() if k.endswith("report.md")), ""
    )

    if not report_content:
        return {
            "pass": False,
            "score": 0.0,
            "reason": "report.md not found in metadata.sandbox_files — Stage 2 did not produce output",
        }

    failures: list[str] = []
    checks_passed = 0
    total_checks = len(_REQUIRED_SECTIONS)

    for section in _REQUIRED_SECTIONS:
        if section in report_content:
            checks_passed += 1
        else:
            failures.append(
                f'report.md is missing required section "{section}" — '
                "check the formatter prompt or Stage 2 model output"
            )

    score: float = checks_passed / total_checks
    passed: bool = checks_passed == total_checks

    if passed:
        reason = (
            f"All {total_checks} required sections found in report.md: "
            + ", ".join(f'"{s}"' for s in _REQUIRED_SECTIONS)
        )
    else:
        reason = "; ".join(failures)

    return {"pass": passed, "score": score, "reason": reason}
