"""Unit tests for `finding_types.py`."""

from __future__ import annotations

import email.message
import json
import logging
import socket
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

import finding_types
import pytest
import score_findings_shadow as sfs


def test_labels_cover_every_model_option_except_other() -> None:
    config = sfs.load_scorecard_config(sfs.FINDING_TYPE_QUESTIONS_CONFIG)
    question = config.questions[0]

    assert question.question_id == finding_types.FINDING_TYPE_QUESTION_ID
    assert finding_types.NO_BADGE_TYPE in question.options
    assert finding_types.NO_BADGE_TYPE not in finding_types.FINDING_TYPE_LABELS
    assert list(finding_types.FINDING_TYPE_LABELS) == [
        option for option in question.options if option != finding_types.NO_BADGE_TYPE
    ]


def test_badge_renders_light_and_dark_images_with_the_label_as_alt_text() -> None:
    badge = finding_types.render_finding_type_badge("doc_vs_code")

    assert badge.startswith(
        f'<a href="{finding_types.PRIORITY_DOC_URL}"><picture>'
    ) and badge.endswith("</picture></a>")
    assert "\n" not in badge
    assert 'alt="Doc vs. code"' in badge
    assert (
        'src="https://img.shields.io/badge/Doc%20vs.%20code-ddf4ff?style=flat"' in badge
    )
    assert (
        'srcset="https://img.shields.io/badge/Doc%20vs.%20code-1b4b91?style=flat"'
        in badge
    )


@pytest.mark.parametrize("finding_type", [None, "", "other", "made_up", 3, ["x"]])
def test_badge_is_empty_for_missing_unknown_or_other_types(finding_type: Any) -> None:
    assert finding_types.render_finding_type_badge(finding_type) == ""


def test_strip_badge_removes_only_a_leading_badge_row() -> None:
    badge = finding_types.render_finding_type_badge("edge_case")
    text = "🟠 **Problem:** A 429 drops the rest.\n\n<picture>later</picture>"

    assert finding_types.strip_finding_type_badge(f"{badge}\n\n{text}") == text
    assert finding_types.strip_finding_type_badge(text) == text
    assert finding_types.strip_finding_type_badge("") == ""


def test_load_finding_types_reads_picks_and_ignores_everything_else(
    tmp_path: Path,
) -> None:
    path = tmp_path / "finding_types.json"
    path.write_text(
        json.dumps(
            {
                "findings": [
                    {"id": "a", "choices": {"finding_type": "edge_case"}},
                    {"id": "b", "choices": {"finding_type": "other"}},
                    {"id": "c", "choices": {"finding_type": "made_up"}},
                    {"id": "d", "choices": {}},
                    {"id": "e"},
                    {"id": 7, "choices": {"finding_type": "mismatch"}},
                    "not a record",
                ]
            }
        ),
        encoding="utf-8",
    )

    assert finding_types.load_finding_types(path) == {"a": "edge_case"}


@pytest.mark.parametrize("content", ["not json", "[]", '{"findings": 3}', "{}"])
def test_load_finding_types_fails_open(tmp_path: Path, content: str) -> None:
    path = tmp_path / "finding_types.json"
    path.write_text(content, encoding="utf-8")

    assert finding_types.load_finding_types(path) == {}
    assert finding_types.load_finding_types(tmp_path / "missing.json") == {}
    assert finding_types.load_finding_types(tmp_path) == {}
    assert finding_types.load_finding_types(None) == {}


@pytest.mark.parametrize(
    ("priority", "light", "dark"),
    [
        (0, "cf222e", "da3633"),
        (1, "cf222e", "da3633"),
        (2, "9a6700", "9e6a03"),
        (3, "57606a", "6e7681"),
    ],
)
def test_priority_badge_is_colored_by_level(priority: int, light: str, dark: str):
    badge = finding_types.render_priority_badge(priority)

    assert f'alt="P{priority}"' in badge
    assert f'src="https://img.shields.io/badge/P{priority}-{light}?style=flat"' in badge
    assert f"/badge/P{priority}-{dark}?style=flat" in badge


PR_BOT = "https://pr-bot.example"
# The real opener, kept before the autouse fixture in `conftest.py` replaces it.
_REAL_PROBE_OPENER = finding_types._probe_opener


class _ProbeResponse:
    def __init__(self, status: int, content_type: str | None) -> None:
        self.status = status
        self.headers = email.message.Message()
        if content_type is not None:
            self.headers["Content-Type"] = content_type

    def __enter__(self) -> _ProbeResponse:
        return self

    def __exit__(self, *_args: object) -> None:
        return None


def _install_probe(
    monkeypatch: pytest.MonkeyPatch, result: _ProbeResponse | BaseException
) -> list[urllib.request.Request]:
    """Answer the pr-bot probe with `result` and record each probe request."""
    requests: list[urllib.request.Request] = []

    class _Opener:
        def open(self, request: urllib.request.Request, timeout: float) -> object:
            assert timeout == finding_types.PR_BOT_PROBE_TIMEOUT_SECONDS
            requests.append(request)
            if isinstance(result, BaseException):
                raise result
            return result

    monkeypatch.setattr(finding_types, "_probe_opener", _Opener)
    return requests


def _pr_bot_badge(label_path: str, alt: str, tone: str, href: str | None = None) -> str:
    picture = (
        "<picture>"
        '<source media="(prefers-color-scheme: dark)" '
        f'srcset="{PR_BOT}/badge/v1/{tone}/{label_path}.dark.svg">'
        f'<img alt="{alt}" src="{PR_BOT}/badge/v1/{tone}/{label_path}.light.svg">'
        "</picture>"
    )
    return f'<a href="{href}">{picture}</a>' if href else picture


@pytest.mark.parametrize("confidence", [0.0, 0.2, 0.29, 0])
def test_low_confidence_badge_shows_below_the_threshold(confidence: Any) -> None:
    badge = finding_types.render_low_confidence_badge(confidence)

    assert badge == finding_types.render_badge(
        "low-confidence", "caution", href=finding_types.LOW_CONFIDENCE_DOC_URL
    )
    assert 'alt="low-confidence"' in badge
    assert (
        'src="https://img.shields.io/badge/low--confidence-eac54f?style=flat"' in badge
    )
    assert (
        'srcset="https://img.shields.io/badge/low--confidence-e3b341?style=flat"'
        in badge
    )


@pytest.mark.parametrize(
    "confidence", [0.3, 0.31, 0.6, 0.9, 1, None, "0.2", True, False, float("nan")]
)
def test_low_confidence_badge_is_empty_otherwise(confidence: Any) -> None:
    assert finding_types.render_low_confidence_badge(confidence) == ""


@pytest.mark.parametrize(
    ("confidence", "expected"),
    [(0.29, True), (0, True), (0.3, False), (None, False), (True, False)],
)
def test_is_low_confidence_matches_the_badge(confidence: Any, expected: bool) -> None:
    assert finding_types.is_low_confidence(confidence) is expected
    assert bool(finding_types.render_low_confidence_badge(confidence)) is expected


@pytest.mark.parametrize(
    ("priority", "tone"),
    [(0, "danger"), (1, "danger"), (2, "warning"), (3, "neutral")],
)
def test_pr_bot_priority_badge_names_the_tone_for_its_level(
    priority: int, tone: str
) -> None:
    badge = finding_types.render_priority_badge(priority, pr_bot_base_url=PR_BOT)

    assert badge == _pr_bot_badge(
        f"P{priority}", f"P{priority}", tone, finding_types.PRIORITY_DOC_URL
    )


def test_pr_bot_type_and_skill_badges_use_info_and_neutral_tones() -> None:
    type_badge = finding_types.render_finding_type_badge(
        "doc_vs_code", pr_bot_base_url=PR_BOT + "/"
    )
    skill_badge = finding_types.render_badge(
        "review-logic_correctness", pr_bot_base_url=PR_BOT
    )

    assert type_badge == _pr_bot_badge(
        "Doc%20vs.%20code", "Doc vs. code", "info", finding_types.PRIORITY_DOC_URL
    )
    assert skill_badge == _pr_bot_badge(
        "review-logic_correctness", "review-logic_correctness", "neutral"
    )


@pytest.mark.parametrize("label", ["a<b>&c", "Ünicode", "x" * 41, "a/b", "a+b"])
def test_pr_bot_falls_back_to_shields_for_a_label_its_route_rejects(
    label: str,
) -> None:
    assert finding_types.render_badge(
        label, pr_bot_base_url=PR_BOT
    ) == finding_types.render_badge(label)


def test_pr_bot_accepts_a_label_of_exactly_40_characters() -> None:
    label = "x" * 40

    assert finding_types.render_badge(label, pr_bot_base_url=PR_BOT) == (
        _pr_bot_badge(label, label, "neutral")
    )


def test_shields_badges_are_unchanged_without_a_pr_bot_host() -> None:
    assert finding_types.render_finding_type_badge("edge_case") == (
        f'<a href="{finding_types.PRIORITY_DOC_URL}">'
        "<picture>"
        '<source media="(prefers-color-scheme: dark)" '
        'srcset="https://img.shields.io/badge/Edge%20case-1b4b91?style=flat">'
        '<img alt="Edge case" '
        'src="https://img.shields.io/badge/Edge%20case-ddf4ff?style=flat">'
        "</picture></a>"
    )
    assert finding_types.render_badge("languages-python") == (
        "<picture>"
        '<source media="(prefers-color-scheme: dark)" '
        'srcset="https://img.shields.io/badge/languages--python-6e7681?style=flat">'
        '<img alt="languages-python" '
        'src="https://img.shields.io/badge/languages--python-57606a?style=flat">'
        "</picture>"
    )


def test_strip_badge_removes_a_pr_bot_badge_row() -> None:
    row = " ".join(
        [
            finding_types.render_priority_badge(1, pr_bot_base_url=PR_BOT),
            finding_types.render_finding_type_badge("mismatch", pr_bot_base_url=PR_BOT),
            finding_types.render_badge("languages-python", pr_bot_base_url=PR_BOT),
        ]
    )
    text = "> [!CAUTION]\n> Lead."

    assert "/badge/v1/" in row
    assert finding_types.strip_finding_type_badge(f"{row}\n\n{text}") == text


@pytest.mark.parametrize(
    ("priority", "label_light", "label_dark"),
    [(1, "cf222e", "da3633"), (2, "9a6700", "9e6a03"), (3, "57606a", "6e7681")],
)
def test_priority_badge_carries_the_type_as_its_right_part(
    priority: int, label_light: str, label_dark: str
) -> None:
    badge = finding_types.render_priority_badge(priority, "edge_case")

    assert badge.count("<picture>") == 1
    assert f'alt="P{priority}: Edge case"' in badge
    assert (
        f'src="https://img.shields.io/badge/P{priority}-Edge%20case-ddf4ff'
        f'?style=flat&amp;labelColor={label_light}"'
    ) in badge
    assert f"Edge%20case-1b4b91?style=flat&amp;labelColor={label_dark}" in badge
    assert f'<a href="{finding_types.PRIORITY_DOC_URL}">' in badge


@pytest.mark.parametrize("finding_type", [None, "other", "made_up"])
def test_priority_badge_without_a_known_type_is_one_part(finding_type: Any) -> None:
    assert finding_types.render_priority_badge(
        1, finding_type
    ) == finding_types.render_priority_badge(1)


def test_pr_bot_keeps_priority_and_type_as_two_badges() -> None:
    badge = finding_types.render_priority_badge(1, "mismatch", pr_bot_base_url=PR_BOT)

    assert badge == " ".join(
        [
            finding_types.render_priority_badge(1, pr_bot_base_url=PR_BOT),
            finding_types.render_finding_type_badge("mismatch", pr_bot_base_url=PR_BOT),
        ]
    )


def test_two_part_badges_are_drawn_by_shields_even_with_pr_bot() -> None:
    badge = finding_types.render_badge(
        "skill", message="82% acted on", pr_bot_base_url=PR_BOT
    )

    assert PR_BOT not in badge
    assert "img.shields.io/badge/skill-82%25%20acted%20on-57606a" in badge


def test_explicit_colors_override_the_tone_and_skip_pr_bot() -> None:
    badge = finding_types.render_badge(
        "skill", "danger", colors=("abcdef", "123456"), pr_bot_base_url=PR_BOT
    )

    assert PR_BOT not in badge
    assert 'src="https://img.shields.io/badge/skill-abcdef?style=flat"' in badge
    assert 'srcset="https://img.shields.io/badge/skill-123456?style=flat"' in badge


def test_badge_link_is_escaped() -> None:
    badge = finding_types.render_badge("x", href='https://e.example/?a=1&b="2"')

    assert badge.startswith('<a href="https://e.example/?a=1&amp;b=&quot;2&quot;">')


def test_strip_badge_removes_a_row_of_linked_badges() -> None:
    row = " ".join(
        [
            finding_types.render_priority_badge(1, "edge_case"),
            finding_types.render_badge("languages-python", href="https://e.example"),
            finding_types.render_low_confidence_badge(0.1),
        ]
    )
    text = '> [!CAUTION]\n> Lead. <a href="x"><picture>keep</picture></a>'

    assert row.count("<a href=") == 3
    assert finding_types.strip_finding_type_badge(f"{row}\n\n{text}") == text


def test_probe_passes_on_a_direct_svg_response(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    requests = _install_probe(
        monkeypatch, _ProbeResponse(200, "image/svg+xml; charset=utf-8")
    )

    assert finding_types.probe_pr_bot_badges(PR_BOT + "/") is None
    assert [r.full_url for r in requests] == [
        f"{PR_BOT}/badge/v1/neutral/probe.light.svg"
    ]
    assert requests[0].get_method() == "GET"
    assert not any(k.lower() == "authorization" for k in requests[0].headers)


@pytest.mark.parametrize(
    ("result", "reason"),
    [
        (socket.timeout("timed out"), "timed out"),
        (urllib.error.URLError("no route"), "no route"),
        (
            urllib.error.HTTPError(
                f"{PR_BOT}/badge/v1/neutral/probe.light.svg",
                302,
                "Found",
                email.message.Message(),
                None,
            ),
            "HTTP 302",
        ),
        (
            urllib.error.HTTPError(
                f"{PR_BOT}/badge/v1/neutral/probe.light.svg",
                404,
                "Not Found",
                email.message.Message(),
                None,
            ),
            "HTTP 404",
        ),
        (_ProbeResponse(204, "image/svg+xml"), "HTTP 204"),
        (_ProbeResponse(200, "text/html; charset=utf-8"), "text/html"),
        (_ProbeResponse(200, None), "missing"),
    ],
)
def test_probe_fails_without_a_direct_svg_response(
    monkeypatch: pytest.MonkeyPatch, result: object, reason: str
) -> None:
    _install_probe(monkeypatch, result)  # type: ignore[arg-type]

    failure = finding_types.probe_pr_bot_badges(PR_BOT)

    assert failure is not None
    assert reason in failure


@pytest.mark.parametrize(
    ("base_url", "reason"),
    [
        ("pr-bot.example", "ValueError"),
        ("https://", "URLError"),
        ("not a url", "ValueError"),
    ],
)
def test_a_malformed_base_url_fails_the_probe_and_falls_back_to_shields(
    monkeypatch: pytest.MonkeyPatch, base_url: str, reason: str
) -> None:
    monkeypatch.setattr(finding_types, "_probe_opener", _REAL_PROBE_OPENER)

    failure = finding_types.probe_pr_bot_badges(base_url)

    assert failure is not None and failure.startswith(reason)
    assert finding_types.resolve_badge_base_url("auto", base_url) is None


def test_probe_does_not_follow_redirects() -> None:
    opener = _REAL_PROBE_OPENER()
    handler = next(
        h for h in opener.handlers if isinstance(h, urllib.request.HTTPRedirectHandler)
    )
    request = urllib.request.Request(f"{PR_BOT}/badge/v1/neutral/probe.light.svg")

    assert isinstance(handler, finding_types._NoRedirect)
    assert (
        handler.redirect_request(
            request, None, 302, "Found", {}, "https://login.example/"
        )
        is None
    )


def test_auto_uses_pr_bot_when_the_probe_passes(
    monkeypatch: pytest.MonkeyPatch, caplog: pytest.LogCaptureFixture
) -> None:
    _install_probe(monkeypatch, _ProbeResponse(200, "image/svg+xml"))

    with caplog.at_level(logging.INFO, logger=finding_types.__name__):
        assert finding_types.resolve_badge_base_url("auto", PR_BOT + "/") == PR_BOT
    assert len(caplog.records) == 1


def test_auto_falls_back_to_shields_and_logs_one_line_when_the_probe_fails(
    monkeypatch: pytest.MonkeyPatch, caplog: pytest.LogCaptureFixture
) -> None:
    _install_probe(monkeypatch, _ProbeResponse(200, "text/html"))

    with caplog.at_level(logging.INFO, logger=finding_types.__name__):
        assert finding_types.resolve_badge_base_url("auto", PR_BOT) is None
    assert len(caplog.records) == 1
    message = caplog.records[0].getMessage()
    assert caplog.records[0].levelno == logging.WARNING
    assert "\n" not in message
    assert "img.shields.io" in message and "text/html" in message


@pytest.mark.parametrize(
    ("source", "expected"), [("shields", None), ("pr-bot", PR_BOT)]
)
def test_forced_badge_sources_skip_the_probe(
    monkeypatch: pytest.MonkeyPatch, source: str, expected: str | None
) -> None:
    requests = _install_probe(monkeypatch, AssertionError("probe must not run"))

    assert finding_types.resolve_badge_base_url(source, PR_BOT) == expected
    assert requests == []


def test_pr_bot_low_confidence_badge_uses_the_warning_tone() -> None:
    badge = finding_types.render_low_confidence_badge(0.2, pr_bot_base_url=PR_BOT)

    assert badge == _pr_bot_badge(
        "low-confidence",
        "low-confidence",
        "warning",
        finding_types.LOW_CONFIDENCE_DOC_URL,
    )


@pytest.mark.parametrize("confidence", [0.3, None, "0.2", True, float("nan")])
def test_pr_bot_low_confidence_badge_is_empty_otherwise(confidence: Any) -> None:
    assert (
        finding_types.render_low_confidence_badge(confidence, pr_bot_base_url=PR_BOT)
        == ""
    )


@pytest.mark.parametrize("pr_bot_base_url", [None, PR_BOT])
def test_strip_badge_removes_a_four_badge_row(pr_bot_base_url: str | None) -> None:
    row = " ".join(
        [
            finding_types.render_priority_badge(1, pr_bot_base_url=pr_bot_base_url),
            finding_types.render_finding_type_badge(
                "mismatch", pr_bot_base_url=pr_bot_base_url
            ),
            finding_types.render_badge(
                "languages-python", pr_bot_base_url=pr_bot_base_url
            ),
            finding_types.render_low_confidence_badge(
                0.2, pr_bot_base_url=pr_bot_base_url
            ),
        ]
    )
    text = "> [!CAUTION]\n> Lead."

    assert row.count("<picture>") == 4
    assert finding_types.strip_finding_type_badge(f"{row}\n\n{text}") == text
