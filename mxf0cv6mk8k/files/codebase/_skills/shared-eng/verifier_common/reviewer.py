"""Shared helpers for the advisory LLM PR-comment reviewer.

`faire-agent-testing/review.py` produces advisory, non-blocking PR-comment
feedback from an LLM. This module holds the Anthropic model configuration, the
API call, and the markdown formatter. Prompt construction and input parsing
stay in `review.py`.

`anthropic` is imported lazily and never at package import time (via
`verifier_common/__init__.py`), so lightweight consumers of `LintError` don't
pay for it.
"""

import json
import re
import sys
from pathlib import Path
from typing import Optional, Tuple

# Only import anthropic if available (allows stub behavior without install)
try:
    import anthropic

    ANTHROPIC_AVAILABLE = True
except ImportError:
    ANTHROPIC_AVAILABLE = False

# Model configuration
MODEL = "claude-sonnet-4-6"
# 2048 leaves room for several fully-specified improvements (each carries quoted
# text + issue + suggestion). 1024 could truncate the JSON on busier reviews.
MAX_TOKENS = 2048
TEMPERATURE = 0  # Deterministic for consistent evaluations


def call_llm(
    prompt: str, api_key: str, *, transcript_path: Optional[Path] = None
) -> Tuple[Optional[dict], Optional[str]]:
    """Call Claude and parse a JSON object out of the response.

    When ``transcript_path`` is given, the prompt and the raw response text are
    written there as JSON before parsing, so a review can be inspected later.

    Returns (parsed_json, error_message); exactly one is non-None.
    """
    if not ANTHROPIC_AVAILABLE:
        return None, "anthropic package not installed"

    try:
        client = anthropic.Anthropic(api_key=api_key)
        message = client.messages.create(
            model=MODEL,
            max_tokens=MAX_TOKENS,
            temperature=TEMPERATURE,
            messages=[{"role": "user", "content": prompt}],
        )
        response_text = message.content[0].text
        if transcript_path is not None:
            _write_transcript(
                transcript_path,
                {
                    "model": MODEL,
                    "message_id": message.id,
                    "stop_reason": message.stop_reason,
                    "prompt": prompt,
                    "response": response_text,
                },
            )
        try:
            return json.loads(response_text), None
        except json.JSONDecodeError:
            json_match = re.search(r"\{.*\}", response_text, re.DOTALL)
            if json_match:
                return json.loads(json_match.group()), None
            return None, f"Could not parse JSON response: {response_text[:200]}"
    except anthropic.APIError as e:
        return None, f"Anthropic API error: {e}"
    except Exception as e:
        return None, f"Unexpected error ({type(e).__name__}): {e}"


def _write_transcript(path: Path, transcript: dict) -> None:
    """Write a review transcript as JSON.

    The transcript is a debugging aid, so a write failure is reported on stderr
    instead of raised, and the review result is still returned.
    """
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(transcript, indent=2))
    except OSError as e:
        print(f"Could not write review transcript to {path}: {e}", file=sys.stderr)


def format_as_markdown(result: dict, default_file: str = "SKILL.md") -> Optional[str]:
    """Format an LLM review result as markdown for a PR comment.

    Expects a ``{"summary": str, "improvements": [{file, line, quoted_text,
    issue, suggestion}]}`` shape. Returns None when there are no improvements to
    report. ``default_file`` is used as the file reference when an improvement
    omits its own ``file``.
    """
    improvements = result.get("improvements", [])
    if not improvements:
        return None

    summary = result.get("summary", "")
    lines = []
    if summary:
        lines += [f"_{summary}_", ""]

    for i, imp in enumerate(improvements, 1):
        file_ref = f"`{imp.get('file', default_file)}:{imp.get('line', '?')}`"
        lines.append(f"**{i}.** {file_ref} — {imp.get('issue', '')}")
        if imp.get("quoted_text"):
            lines.append(f"> {imp['quoted_text']}")
        if imp.get("suggestion"):
            lines.append(f"→ {imp['suggestion']}")
        lines.append("")

    return "\n".join(lines).strip()
