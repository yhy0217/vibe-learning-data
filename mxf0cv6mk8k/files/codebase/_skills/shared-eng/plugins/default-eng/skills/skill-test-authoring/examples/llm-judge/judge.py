"""
LLM-as-judge assertion — evaluates agent output quality using a judge model.

Ports the judge pattern from the spec-draft CI test harness (PR #146) into a
reusable example.  A separate, cheaper model scores the main agent's output
across three dimensions defined in ``rubric.md``.

Uses LangChain so the judge model is not coupled to a specific provider — swap
the model string (e.g. ``openai:gpt-4o-mini``) and the corresponding
``langchain-*`` extra to switch vendors.

Why a separate judge model?
  Using the same model to evaluate its own output is circular.  A smaller,
  faster model is a good judge when the rubric is well-defined — it reduces
  cost while still catching quality drift.

Environment:
    ANTHROPIC_API_KEY — must be set when using an Anthropic judge model.
    (Or the appropriate key for whichever provider you configure.)

Usage in ``promptfooconfig.yaml``::

    assert:
      - type: python
        value: file://judge.py
        weight: 2
        metric: quality

See the `Promptfoo Python assertion docs`_ for the full ``context`` schema.

.. _Promptfoo Python assertion docs:
   https://www.promptfoo.dev/docs/configuration/expected-outputs/python/
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from langchain.chat_models import init_chat_model
from langchain_core.messages import HumanMessage, SystemMessage

# ---------------------------------------------------------------------------
# Judge configuration
# ---------------------------------------------------------------------------

_JUDGE_MODEL = "anthropic:claude-haiku-5-5"
_PASS_THRESHOLD = 3  # overall_score must be >= this (out of 5) to pass

_JUDGE_SYSTEM = (
    "You are an expert evaluator of technical writing. "
    "Evaluate the given explanation using the structured rubric. "
    "Return ONLY valid JSON — no prose before or after."
)

# Rubric is kept in a separate file so non-engineers can edit it without
# touching Python code.
_RUBRIC = (Path(__file__).parent / "rubric.md").read_text()


# ---------------------------------------------------------------------------
# Internal helpers
# ---------------------------------------------------------------------------


def _call_judge(content: str) -> dict[str, Any]:
    """Call the judge model with the rubric and return the parsed JSON verdict."""
    llm = init_chat_model(_JUDGE_MODEL, max_tokens=8192)

    user_message = (
        "Evaluate this technical explanation:\n\n"
        f"<explanation>\n{content}\n</explanation>\n\n"
        f"{_RUBRIC}"
    )

    response = llm.invoke(
        [
            SystemMessage(content=_JUDGE_SYSTEM),
            HumanMessage(content=user_message),
        ]
    )

    # response.text joins the text blocks; current models also return thinking blocks.
    raw = response.text.strip()

    # Strip markdown code fences if the model wrapped the JSON.
    if raw.startswith("```"):
        raw = raw.split("```", 2)[1]
        if raw.startswith("json"):
            raw = raw[4:]
        raw = raw.rsplit("```", 1)[0]

    return json.loads(raw.strip())


# ---------------------------------------------------------------------------
# Promptfoo assertion entry point
# ---------------------------------------------------------------------------


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    """Evaluate the agent's output quality using an LLM judge.

    The judge reads ``explanation.txt`` from ``metadata.sandbox_files`` (where
    the agent is instructed to write it) rather than the raw ``output`` string.
    This ensures we evaluate the persisted artefact, not just the agent's reply.

    Args:
        output:  The final text response produced by the agent.
        context: Promptfoo evaluation context.  Provider metadata lives at
                 ``context["providerResponse"]["metadata"]``.

    Returns:
        A ``GradingResult`` dict with keys ``pass``, ``score``, and ``reason``.
        ``score`` is normalised to 0.0–1.0 (overall_score / 5).
    """
    # Prefer the persisted file over the raw output string so that assertions
    # evaluate what was actually written, not what the agent said it wrote.
    metadata: dict[str, Any] = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})

    explanation = next(
        (v for k, v in sandbox_files.items() if k.endswith("explanation.txt")),
        "",
    )

    # Fall back to the raw output if the file is missing (e.g. the agent wrote
    # the explanation inline rather than saving it).
    content_to_judge = explanation or output

    if not content_to_judge.strip():
        return {
            "pass": False,
            "score": 0.0,
            "reason": "Nothing to evaluate — explanation.txt is empty and output is blank",
        }

    # ------------------------------------------------------------------
    # Call the judge
    # ------------------------------------------------------------------
    try:
        result = _call_judge(content_to_judge)
    except json.JSONDecodeError as exc:
        return {
            "pass": False,
            "score": 0.0,
            "reason": f"Judge returned invalid JSON: {exc}",
        }
    except Exception as exc:  # noqa: BLE001
        return {
            "pass": False,
            "score": 0.0,
            "reason": f"Judge API call failed: {exc}",
        }

    # ------------------------------------------------------------------
    # Parse and return the verdict
    # ------------------------------------------------------------------
    overall = result.get("overall_score", 0)
    passed = overall >= _PASS_THRESHOLD
    score_normalized = overall / 5.0

    dims = result.get("dimensions", {})
    dim_summary = ", ".join(f"{k[:8]}={v.get('score', '?')}" for k, v in dims.items())

    reason_parts = [f"Judge overall_score={overall}/5 ({dim_summary})"]
    if not passed:
        reason_parts.append(f"FAILED: score {overall} < threshold {_PASS_THRESHOLD}")

    return {
        "pass": passed,
        "score": score_normalized,
        "reason": "\n".join(reason_parts),
    }
