"""
Semantic assertion — verifies README.md lists the features as bullet points.

This is a *normal-weight* semantic check: it validates content quality beyond
the format contract.  Semantic checks carry less weight than structural checks
so a single content failure does not block CI if the structure is correct.

Weighting guideline:
    Semantic checks use weight 1 while structural checks use weight 2–3.
    This lets the overall score exceed the 0.8 threshold even when one semantic
    check fails, as long as all structural checks pass.

Usage in ``promptfooconfig.yaml``::

    assert:
      - type: python
        value: file://assertions/check_content.py
        weight: 1
        metric: semantic

See the `Promptfoo Python assertion docs`_ for the full ``context`` schema.

.. _Promptfoo Python assertion docs:
   https://www.promptfoo.dev/docs/configuration/expected-outputs/python/
"""

from __future__ import annotations

from typing import Any

# Minimum number of bullet-point lines expected in the ## Features section.
_MIN_BULLET_COUNT = 3


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    """Check that README.md lists features as bullet points under ## Features.

    Args:
        output:  Final text response from the agent.
        context: Promptfoo evaluation context.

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
            "reason": "README.md not found in sandbox_files — skipping content check",
        }

    failures: list[str] = []
    checks_passed = 0
    total_checks = 2

    # ------------------------------------------------------------------
    # Check 1: ## Features section exists and has bullet points
    # ------------------------------------------------------------------
    features_section = ""
    if "## Features" in readme_content:
        # Extract text after ## Features heading.
        after_features = readme_content.split("## Features", 1)[1]
        # Stop at the next ## heading if present.
        features_section = after_features.split("\n##", 1)[0]

    bullet_lines = [
        line.strip()
        for line in features_section.splitlines()
        if line.strip().startswith(("-", "*", "+"))
    ]

    if len(bullet_lines) >= _MIN_BULLET_COUNT:
        checks_passed += 1
    else:
        failures.append(
            f"## Features has {len(bullet_lines)} bullet point(s), "
            f"expected at least {_MIN_BULLET_COUNT}"
        )

    # ------------------------------------------------------------------
    # Check 2: ## Overview section is non-empty prose (not just a heading)
    # ------------------------------------------------------------------
    overview_section = ""
    if "## Overview" in readme_content:
        after_overview = readme_content.split("## Overview", 1)[1]
        overview_section = after_overview.split("\n##", 1)[0].strip()

    if len(overview_section) >= 20:  # noqa: PLR2004 — prose must have real content
        checks_passed += 1
    else:
        failures.append(
            "## Overview is empty or too short — agent should write 1–2 sentences"
        )

    score: float = checks_passed / total_checks
    passed: bool = checks_passed == total_checks

    if passed:
        reason = (
            f"Content checks passed: {len(bullet_lines)} bullet(s) in ## Features, "
            f"## Overview is {len(overview_section)} chars"
        )
    else:
        reason = "; ".join(failures)

    return {"pass": passed, "score": score, "reason": reason}
