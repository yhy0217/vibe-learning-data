"""
Structural assertion — verifies README.md has the required section headings.

This is a *high-weight* structural check: it validates that the agent followed
the output format contract.  Structural checks should carry more weight than
semantic checks because a malformed output cannot be meaningfully evaluated for
content quality.

Weighting guideline:
    Structural checks use weight 2–3.  Semantic checks use weight 1.  The ratio
    keeps the overall threshold achievable even when one semantic check fails,
    while ensuring a structural failure is fatal.

Usage in ``promptfooconfig.yaml``::

    assert:
      - type: python
        value: file://assertions/check_format.py
        weight: 3
        metric: structural

See the `Promptfoo Python assertion docs`_ for the full ``context`` schema.

.. _Promptfoo Python assertion docs:
   https://www.promptfoo.dev/docs/configuration/expected-outputs/python/
"""

from __future__ import annotations

from typing import Any

_REQUIRED_SECTIONS = ["## Overview", "## Features"]


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    """Check that README.md exists and contains the required section headings.

    Args:
        output:  Final text response from the agent.
        context: Promptfoo evaluation context.  Provider metadata lives at
                 ``context["providerResponse"]["metadata"]``.

    Returns:
        A ``GradingResult`` dict with keys ``pass``, ``score``, and ``reason``.
    """
    metadata: dict[str, Any] = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})

    readme_content = next(
        (v for k, v in sandbox_files.items() if k.endswith("README.md")), ""
    )

    if not readme_content:
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "README.md not found in metadata.sandbox_files — "
                "agent did not write the output file"
            ),
        }

    failures: list[str] = []
    checks_passed = 0
    total_checks = len(_REQUIRED_SECTIONS)

    for section in _REQUIRED_SECTIONS:
        if section in readme_content:
            checks_passed += 1
        else:
            failures.append(f'README.md missing required section "{section}"')

    score: float = checks_passed / total_checks
    passed: bool = checks_passed == total_checks

    if passed:
        reason = f"All {total_checks} required sections found: " + ", ".join(
            f'"{s}"' for s in _REQUIRED_SECTIONS
        )
    else:
        reason = "; ".join(failures)

    return {"pass": passed, "score": score, "reason": reason}
