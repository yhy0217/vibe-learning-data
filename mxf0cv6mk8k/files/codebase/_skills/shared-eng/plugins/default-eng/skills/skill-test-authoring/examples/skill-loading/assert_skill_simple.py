"""
Simpler Python assertion for skill-loading verification using plain ``assert``.

This is a lightweight alternative to ``assert_skill_loaded.py``.  Instead of
building a full ``GradingResult`` dict it uses plain ``assert`` statements —
the same pattern used in Python unit tests with pytest.  Promptfoo treats an
unhandled ``AssertionError`` as a test failure and uses the exception message
as the failure reason.

Usage in ``promptfooconfig.yaml``::

    assert:
      - type: python
        value: file://assert_skill_simple.py

Compare to ``assert_skill_loaded.py``, which returns a rich ``GradingResult``
dict with a numeric score and detailed reason string.  Use this style when the
check is straightforward and you prefer minimal boilerplate.

See the `Promptfoo Python assertion docs`_ for the full ``context`` schema.

.. _Promptfoo Python assertion docs:
   https://www.promptfoo.dev/docs/configuration/expected-outputs/python/
"""

from __future__ import annotations

from typing import Any


def get_assert(output: str, context: dict[str, Any]) -> bool:
    """Assert that a skill was loaded and its phrase appears in the output.

    Args:
        output:  The final text response produced by the agent.
        context: Promptfoo evaluation context.  Provider metadata lives at
                 ``context["providerResponse"]["metadata"]``.

    Returns:
        ``True`` when all assertions pass.

    Raises:
        AssertionError: if any check fails — promptfoo uses the message as the
                        test failure reason.
    """
    metadata: dict[str, Any] = context["providerResponse"]["metadata"]

    loaded_skills: list[str] = metadata.get("loaded_skills", [])
    assert (
        loaded_skills
    ), "metadata.loaded_skills is empty — check that skill_paths is set in the provider config"

    assert (
        "Greeted by skill." in output
    ), f'output missing required phrase "Greeted by skill.": {output!r}'

    return True
