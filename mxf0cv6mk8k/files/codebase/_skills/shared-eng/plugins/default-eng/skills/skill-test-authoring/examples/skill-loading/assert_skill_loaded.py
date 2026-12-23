"""
Example Python assertion script that verifies a skill was loaded.

Checks two things:

1. ``metadata["loaded_skills"]`` is non-empty — confirming that the provider
   processed the ``skill_paths`` configuration and passed the paths through to
   the output metadata.
2. The agent output contains ``"Greeted by skill."`` — the phrase the greeter
   skill instructs the agent to include in every response, confirming the skill
   content actually reached the agent's system prompt.

Usage in ``promptfooconfig.yaml``::

    assert:
      - type: python
        value: file://assert_skill_loaded.py

Promptfoo calls ``get_assert`` with:

* ``output``   — the final text response produced by the agent.
* ``context``  — a dict supplied by Promptfoo.  Provider metadata is
  accessible at ``context["providerResponse"]["metadata"]``.

See the `Promptfoo Python assertion docs`_ for the full ``context`` schema.

.. _Promptfoo Python assertion docs:
   https://www.promptfoo.dev/docs/configuration/expected-outputs/python/
"""

from __future__ import annotations

from typing import Any


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    """Verify that a skill was loaded and influenced the agent's response.

    Args:
        output:  The final text response produced by the agent.
        context: Promptfoo evaluation context.  Provider metadata lives at
                 ``context["providerResponse"]["metadata"]``.

    Returns:
        A ``GradingResult`` dict with keys ``pass``, ``score``, and
        ``reason``.  A score of 1.0 means all checks passed.
    """
    metadata: dict[str, Any] = context.get("providerResponse", {}).get("metadata", {})

    failures: list[str] = []
    checks_passed = 0
    total_checks = 2

    # ------------------------------------------------------------------
    # Check 1: loaded_skills is present and non-empty
    # ------------------------------------------------------------------
    # Access via: metadata["loaded_skills"]
    # Shape: ["<path/to/skill/dir>", ...]
    loaded_skills: list[str] = metadata.get("loaded_skills", [])
    if isinstance(loaded_skills, list) and len(loaded_skills) > 0:
        checks_passed += 1
    else:
        failures.append(
            "metadata.loaded_skills is empty — "
            "check that skill_paths is set in the provider config"
        )

    # ------------------------------------------------------------------
    # Check 2: agent output contains the skill-instructed phrase
    # ------------------------------------------------------------------
    # The greeter SKILL.md tells the agent to end every response with
    # "Greeted by skill." — if the skill was injected into the system
    # prompt this phrase must appear in the output.
    expected_phrase = "Greeted by skill."
    if expected_phrase in output:
        checks_passed += 1
    else:
        failures.append(
            f'output does not contain "{expected_phrase}" — '
            "the skill may not have been injected into the system prompt"
        )

    # ------------------------------------------------------------------
    # Build and return the GradingResult
    # ------------------------------------------------------------------
    passed: bool = checks_passed == total_checks
    score: float = checks_passed / total_checks

    if passed:
        reason = (
            f"All {total_checks} skill-loading checks passed: "
            f"loaded_skills={loaded_skills}, output contains expected phrase."
        )
    else:
        reason = "; ".join(failures)

    return {"pass": passed, "score": score, "reason": reason}
