"""Tests for the shared reviewer helpers (call_llm + format_as_markdown)."""

import json
from types import SimpleNamespace

from verifier_common import reviewer

# ---------------------------------------------------------------------------
# format_as_markdown
# ---------------------------------------------------------------------------


def test_format_returns_none_when_no_improvements():
    assert (
        reviewer.format_as_markdown({"summary": "Looks good", "improvements": []})
        is None
    )


def test_format_returns_none_when_improvements_missing():
    assert reviewer.format_as_markdown({}) is None


def test_format_includes_summary_as_italic():
    result = {
        "summary": "Overall quality is fine.",
        "improvements": [
            {
                "file": "SKILL.md",
                "line": 10,
                "quoted_text": "some text",
                "issue": "it is vague",
                "suggestion": "replace with something specific",
            }
        ],
    }
    assert reviewer.format_as_markdown(result).startswith("_Overall quality is fine._")


def test_format_numbers_improvements():
    result = {
        "summary": "Two issues.",
        "improvements": [
            {"file": "f", "line": 1, "issue": "a", "suggestion": "x"},
            {"file": "f", "line": 2, "issue": "b", "suggestion": "y"},
        ],
    }
    output = reviewer.format_as_markdown(result)
    assert "**1.**" in output
    assert "**2.**" in output


def test_format_uses_provided_default_file():
    result = {"improvements": [{"line": 42, "issue": "problem", "suggestion": "fix"}]}
    output = reviewer.format_as_markdown(result, default_file="my_agent.yaml")
    assert "`my_agent.yaml:42`" in output


def test_format_defaults_to_skill_md():
    result = {"improvements": [{"line": 1, "issue": "problem"}]}
    output = reviewer.format_as_markdown(result)
    assert "`SKILL.md:1`" in output


def test_format_includes_blockquote_and_suggestion_arrow():
    result = {
        "improvements": [
            {
                "file": "SKILL.md",
                "line": 5,
                "quoted_text": "the exact problematic text",
                "issue": "it is wrong",
                "suggestion": "do this instead",
            }
        ]
    }
    output = reviewer.format_as_markdown(result)
    assert "> the exact problematic text" in output
    assert "→ do this instead" in output


def test_format_handles_missing_optional_fields_gracefully():
    result = {"improvements": [{"file": "SKILL.md", "issue": "something is wrong"}]}
    output = reviewer.format_as_markdown(result)
    assert output is not None
    assert "something is wrong" in output


# ---------------------------------------------------------------------------
# call_llm
# ---------------------------------------------------------------------------


def test_call_llm_returns_error_when_anthropic_unavailable(monkeypatch):
    monkeypatch.setattr(reviewer, "ANTHROPIC_AVAILABLE", False)
    result, error = reviewer.call_llm("prompt", "fake-key")
    assert result is None
    assert "not installed" in error.lower()


class _FakeAnthropic:
    """Stands in for anthropic.Anthropic; every call returns ``response_text``."""

    def __init__(self, response_text):
        self.messages = SimpleNamespace(
            create=lambda **_: SimpleNamespace(
                id="msg_test",
                stop_reason="end_turn",
                content=[SimpleNamespace(text=response_text)],
            )
        )


def _use_fake_anthropic(monkeypatch, response_text):
    monkeypatch.setattr(
        reviewer.anthropic,
        "Anthropic",
        lambda api_key: _FakeAnthropic(response_text),
    )


def test_call_llm_writes_transcript_with_prompt_and_raw_response(monkeypatch, tmp_path):
    _use_fake_anthropic(monkeypatch, "not json")
    transcript_path = tmp_path / "transcripts" / "my-skill.json"

    reviewer.call_llm("the prompt", "fake-key", transcript_path=transcript_path)

    transcript = json.loads(transcript_path.read_text())
    assert (transcript["prompt"], transcript["response"]) == ("the prompt", "not json")


def test_call_llm_records_message_id_and_stop_reason_in_transcript(
    monkeypatch, tmp_path
):
    _use_fake_anthropic(monkeypatch, '{"improvements": []}')
    transcript_path = tmp_path / "my-skill.json"

    reviewer.call_llm("the prompt", "fake-key", transcript_path=transcript_path)

    transcript = json.loads(transcript_path.read_text())
    assert (transcript["message_id"], transcript["stop_reason"]) == (
        "msg_test",
        "end_turn",
    )


def test_call_llm_still_returns_parsed_result_when_writing_transcript(
    monkeypatch, tmp_path
):
    _use_fake_anthropic(monkeypatch, '{"improvements": []}')

    result, error = reviewer.call_llm(
        "the prompt", "fake-key", transcript_path=tmp_path / "my-skill.json"
    )

    assert (result, error) == ({"improvements": []}, None)


def _unwritable_transcript_path(tmp_path):
    """A transcript path whose parent directory is an existing regular file."""
    blocker = tmp_path / "not-a-directory"
    blocker.write_text("")
    return blocker / "my-skill.json"


def test_call_llm_returns_parsed_result_when_transcript_write_fails(
    monkeypatch, tmp_path
):
    _use_fake_anthropic(monkeypatch, '{"improvements": []}')

    result, error = reviewer.call_llm(
        "the prompt",
        "fake-key",
        transcript_path=_unwritable_transcript_path(tmp_path),
    )

    assert (result, error) == ({"improvements": []}, None)


def test_call_llm_reports_transcript_write_failure_on_stderr(
    monkeypatch, tmp_path, capsys
):
    _use_fake_anthropic(monkeypatch, '{"improvements": []}')
    transcript_path = _unwritable_transcript_path(tmp_path)

    reviewer.call_llm("the prompt", "fake-key", transcript_path=transcript_path)

    assert str(transcript_path) in capsys.readouterr().err
