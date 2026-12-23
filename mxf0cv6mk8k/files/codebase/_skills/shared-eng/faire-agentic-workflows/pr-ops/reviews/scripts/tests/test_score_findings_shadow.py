"""Unit tests for `score_findings_shadow.py`."""

from __future__ import annotations

import errno
import http.client
import json
import re
import threading
import time
import urllib.error
import urllib.request
from io import BytesIO
from pathlib import Path
from typing import Any
from unittest.mock import patch

import post_ai_reviewer_operations
import post_github_comments
import pytest
import score_findings_shadow as sfs
import yaml

SCRIPTS_DIR = Path(__file__).resolve().parent.parent
PROFILE_PATH = SCRIPTS_DIR.parent.parent / "code-review-orchestrator.yaml"

# Mirrors `faire_review_telemetry.py` (`RateLimitScanner`) so neither stderr
# logs nor stdout extracted JSON can ever count as a Cursor rate-limit hit.
_TELEMETRY_RATE_LIMIT_RE = re.compile(
    r"rate[ _-]?limits?[ _-]?(?:error|exceeded|reached|hit\b)"
    r"|rate[ _-]?limited"
    r"|too many requests"
    r"|resource[ _]exhausted"
    r"|(?:status|code|error|http)\D{0,6}429\b",
    re.IGNORECASE,
)
_TELEMETRY_ERROR_CONTEXT_RE = re.compile(
    r"\[(?:ERROR|WARNING)\]"
    r"|❌"
    r"|\bFAILED:"
    r"|^[\w.]+(?:Error|Exception):"
    r"|\"HTTP/\d(?:\.\d)? 429\b"
)
_TELEMETRY_TRACEBACK_HEADER_RE = re.compile(r"^Traceback \(most recent call last\)")


def _scan_rate_limit_hits(lines: list[str]) -> list[str]:
    """Stateful mirror of `faire_review_telemetry.RateLimitScanner`."""
    in_traceback = False
    hits: list[str] = []
    for line in lines:
        in_context = in_traceback
        if _TELEMETRY_TRACEBACK_HEADER_RE.match(line):
            in_traceback = True
        elif in_traceback and line.strip() and not line[0].isspace():
            in_traceback = False
            in_context = True
        if _TELEMETRY_RATE_LIMIT_RE.search(line) and (
            in_context or _TELEMETRY_ERROR_CONTEXT_RE.search(line)
        ):
            hits.append(line)
    return hits


_SAMPLE_DIFF = """\
diff --git a/src/foo.py b/src/foo.py
index 1111111..2222222 100644
--- a/src/foo.py
+++ b/src/foo.py
@@ -1,4 +1,5 @@
 def first():
     x = 1
+    y = 2
     return x
 
@@ -40,4 +41,5 @@ def second():
 def second():
     a = 10
+    b = 20
     return a + b
diff --git a/src/deleted.py b/src/deleted.py
deleted file mode 100644
--- a/src/deleted.py
+++ /dev/null
@@ -1,2 +0,0 @@
-old_a = 1
-old_b = 2
"""


def _ok_answers(
    *,
    verbose: float = 0.2,
    hard_to_decode: float = 0.05,
    needs_diagram_score: float = 0.2,
    input_tokens: int = 650,
    extra: dict[str, dict[str, Any]] | None = None,
) -> dict[str, Any]:
    answers: dict[str, dict[str, Any]] = {
        "verbose": {"type": "noul", "noul": verbose, "confidence": 0.9},
        "hard_to_decode": {"type": "noul", "noul": hard_to_decode, "confidence": 0.9},
        "needs_diagram": {
            "type": "score",
            "score": needs_diagram_score,
            "confidence": 0.9,
            "legend": {"0": "Not at all", "1": "A little", "2": "A lot"},
        },
    }
    if extra:
        answers.update(extra)
    return {
        "answers": answers,
        "usage": {
            "total_input_tokens": input_tokens,
            "total_output_tokens": 0,
            "total_tokens": input_tokens,
        },
    }


def _write_inputs(
    tmp_path: Path,
    *,
    findings: list[dict[str, Any]],
    pr_title: str = "Fix retry handling",
    pr_body: str = "Updates backoff calculation.",
    diff_text: str = _SAMPLE_DIFF,
) -> dict[str, Path]:
    surviving = tmp_path / "surviving_findings.json"
    pr_summary = tmp_path / "pr_summary.json"
    pr_diff = tmp_path / "pr.diff"
    scores_out = tmp_path / "shadow_scores" / "decision_scores.json"

    surviving.write_text(json.dumps({"findings": findings}), encoding="utf-8")
    pr_summary.write_text(
        json.dumps({"title": pr_title, "body": pr_body}), encoding="utf-8"
    )
    pr_diff.write_text(diff_text, encoding="utf-8")
    return {
        "surviving_findings_path": surviving,
        "pr_summary_path": pr_summary,
        "pr_diff_path": pr_diff,
        "scores_out_path": scores_out,
    }


def test_vendored_questions_config_matches_eval_winners() -> None:
    config = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)

    assert config.schema_version == 3
    assert config.model == "gemini-decision-1"
    assert (
        config.endpoint == "https://generativelanguage.googleapis.com/v1beta/decisions"
    )
    assert sfs.DEFAULT_REQUEST_TIMEOUT_SECONDS == 5.0
    assert sfs.DEFAULT_TOTAL_BUDGET_SECONDS == 12.0
    assert sfs.MAX_ATTEMPTS == 2
    assert [
        (
            q.question_id,
            q.question_type.value,
            q.action.value if q.action else None,
            q.threshold,
        )
        for q in config.questions
    ] == [
        ("verbose", "noul", None, None),
        ("hard_to_decode", "noul", "rewrite_plainly", 0.101),
        ("needs_diagram", "score", "add_diagram", 0.6595),
    ]
    assert config.variants == (sfs.InputVariant.COMMENT_ONLY,)
    assert [r.rule_id for r in config.rules] == [
        "code_names_in_lead",
        "run_on_opening",
        "jargon_idiom",
        "one_block",
    ]

    api_questions = config.api_questions(sfs.InputVariant.COMMENT_ONLY)
    assert list(api_questions) == ["verbose", "hard_to_decode", "needs_diagram"]
    assert config.api_questions(sfs.InputVariant.WITH_PR_CONTEXT) == {}

    assert api_questions["verbose"]["type"] == "noul"
    assert set(api_questions["verbose"]["criteria"]) == {
        "true_description",
        "false_description",
    }
    assert api_questions["hard_to_decode"]["type"] == "noul"
    assert set(api_questions["hard_to_decode"]["criteria"]) == {
        "true_description",
        "false_description",
    }
    decode_instructions = api_questions["hard_to_decode"]["instructions"].lower()
    for leaked in ("fail open", "the waiter", "the floor", "downstack top", "flapping"):
        assert leaked not in decode_instructions

    assert api_questions["needs_diagram"]["type"] == "score"
    assert isinstance(api_questions["needs_diagram"]["criteria"], list)
    assert len(api_questions["needs_diagram"]["criteria"]) == 3


def test_decide_actions_uses_thresholds_and_keeps_verbose_signal_only() -> None:
    config = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)

    assert sfs.decide_actions({}, config) == ()
    assert (
        sfs.decide_actions(
            {"verbose": 0.99, "hard_to_decode": 0.1009, "needs_diagram": 0.6594},
            config,
        )
        == ()
    )
    assert sfs.decide_actions(
        {"verbose": 0.99, "hard_to_decode": 0.101, "needs_diagram": 0.6595},
        config,
    ) == ("rewrite_plainly", "add_diagram")
    assert sfs.decide_actions(
        {"verbose": 0.9, "hard_to_decode": float("nan"), "needs_diagram": 0.8},
        config,
    ) == ("add_diagram",)


def test_visible_word_count_excludes_details_blocks() -> None:
    comment = (
        "**Cache key drops tenant id.**\n\n"
        "Include tenant id when hashing keys.\n\n"
        "<details><summary>Evidence</summary>\n"
        "Twenty hidden words should not be counted in visible word count.\n"
        "</details>"
    )
    assert sfs.visible_word_count(comment) == 11
    assert sfs.visible_word_count("") == 0
    assert (
        sfs.visible_word_count("<details><summary>Only hidden</summary>words</details>")
        == 0
    )


def test_jargon_rule_ignores_details_block_and_rules_never_drive_actions() -> None:
    config = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)
    comment = (
        "Calls to `alpha` drop `beta` entries.\n\n"
        "Follow-up sentence.\n\n"
        "<details><summary>Evidence</summary>\n"
        "This fails open with large blast radius.\n"
        "</details>"
    )
    hits = sfs.compute_rule_hits(comment, config)
    assert hits == ["code_names_in_lead"]
    assert sfs.decide_actions({}, config) == ()

    visible_jargon = "This path fails open and widens the blast radius.\n\nFix it."
    assert sfs.compute_rule_hits(visible_jargon, config) == ["jargon_idiom"]


@pytest.mark.parametrize(
    ("comment", "expected"),
    [
        ("", False),
        ("<details><summary>Evidence</summary>Hidden only.</details>", False),
        (
            "The cache key omits tenant_id, so users share entries. Pass tenant_id into cache_key().",
            True,
        ),
        (
            "The cache key omits tenant_id. Pass tenant_id into cache_key().\n"
            "<details><summary>Evidence</summary>\n\nLines 10-20\n</details>",
            True,
        ),
        (
            "**The cache key omits tenant_id.**\n\nPass tenant_id into cache_key().",
            False,
        ),
        (
            "**The cache key omits tenant_id.**\nPass tenant_id into cache_key().",
            False,
        ),
        (
            "🔴 **The cache key omits tenant_id.**\nPass tenant_id into cache_key().",
            False,
        ),
        (
            "> [!WARNING]\n> The cache key omits tenant_id. Pass tenant_id into cache_key().",
            False,
        ),
        (
            "![P1](https://img.shields.io/badge/P1-red) The cache key omits tenant_id.",
            False,
        ),
        ("- First item\n- Second item", False),
        ("### Heading\nBody text.", False),
    ],
)
def test_one_block_deterministic_rule(comment: str, expected: bool) -> None:
    config = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)
    assert sfs.is_one_block(comment) is expected
    hits = sfs.compute_rule_hits(comment, config)
    assert ("one_block" in hits) is expected


@pytest.mark.parametrize("bad_entry", ["verbose", ["verbose"], 123, True, None])
def test_load_scorecard_config_rejects_non_dict_question_and_rule(
    tmp_path: Path, bad_entry: Any
) -> None:
    raw_cfg = json.loads(sfs.DEFAULT_QUESTIONS_CONFIG.read_text(encoding="utf-8"))

    bad_q = json.loads(json.dumps(raw_cfg))
    bad_q["questions"][0] = bad_entry
    bad_q_path = tmp_path / "bad_question.json"
    bad_q_path.write_text(json.dumps(bad_q), encoding="utf-8")
    with pytest.raises(ValueError, match="Invalid question entry"):
        sfs.load_scorecard_config(bad_q_path)

    bad_r = json.loads(json.dumps(raw_cfg))
    bad_r["rules"][0] = bad_entry
    bad_r_path = tmp_path / "bad_rule.json"
    bad_r_path.write_text(json.dumps(bad_r), encoding="utf-8")
    with pytest.raises(ValueError, match="Invalid rule entry"):
        sfs.load_scorecard_config(bad_r_path)


def test_load_scorecard_config_rejects_invalid_thresholds_score_criteria_and_rules(
    tmp_path: Path,
) -> None:
    base_cfg = json.loads(sfs.DEFAULT_QUESTIONS_CONFIG.read_text(encoding="utf-8"))

    for bad_threshold in (0.0, 1.0, -0.1, 1.2, True, "0.5"):
        cfg = json.loads(json.dumps(base_cfg))
        cfg["questions"][1]["threshold"] = bad_threshold
        path = tmp_path / "bad_threshold.json"
        path.write_text(json.dumps(cfg), encoding="utf-8")
        with pytest.raises(ValueError):
            sfs.load_scorecard_config(path)

    mismatched_pair = json.loads(json.dumps(base_cfg))
    mismatched_pair["questions"][0]["threshold"] = 0.5
    path = tmp_path / "mismatched_pair.json"
    path.write_text(json.dumps(mismatched_pair), encoding="utf-8")
    with pytest.raises(ValueError, match="both action and threshold or neither"):
        sfs.load_scorecard_config(path)

    bad_score_criteria = json.loads(json.dumps(base_cfg))
    bad_score_criteria["questions"][2]["question"]["criteria"] = ["Only one anchor"]
    path = tmp_path / "bad_score_criteria.json"
    path.write_text(json.dumps(bad_score_criteria), encoding="utf-8")
    with pytest.raises(ValueError, match="at least 2 anchors"):
        sfs.load_scorecard_config(path)

    dup_action = json.loads(json.dumps(base_cfg))
    dup_action["questions"][2]["action"] = "rewrite_plainly"
    path = tmp_path / "dup_action.json"
    path.write_text(json.dumps(dup_action), encoding="utf-8")
    with pytest.raises(ValueError, match="distinct action"):
        sfs.load_scorecard_config(path)

    dup_rule = json.loads(json.dumps(base_cfg))
    dup_rule["rules"].append({"id": "one_block", "type": "one_block"})
    path = tmp_path / "dup_rule.json"
    path.write_text(json.dumps(dup_rule), encoding="utf-8")
    with pytest.raises(ValueError, match="Duplicate rule id"):
        sfs.load_scorecard_config(path)

    bad_scope = json.loads(json.dumps(base_cfg))
    bad_scope["rules"][2]["scope"] = "other"
    path = tmp_path / "bad_scope.json"
    path.write_text(json.dumps(bad_scope), encoding="utf-8")
    with pytest.raises(ValueError, match="Unsupported regex scope"):
        sfs.load_scorecard_config(path)


@pytest.mark.parametrize("raw_key", ["", "   "])
def test_missing_or_blank_key_skips_quietly_without_network(
    tmp_path: Path, raw_key: str
) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": "f-1",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Something breaks.\n\nDetails here.",
            }
        ],
    )
    calls = 0

    def fail_if_called(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        nonlocal calls
        calls += 1
        raise AssertionError("Network must not be called when key is missing")

    summary = sfs.score_findings(**paths, api_key=raw_key, http_post=fail_if_called)

    assert calls == 0
    assert summary["scoring_status"] == "skipped_missing_key"
    assert summary["scoring_skip_reason"] == "missing_api_key"
    assert summary["error_type"] is None
    assert summary["schema_version"] == 3
    assert summary["findings_total"] == 0
    assert summary["calls_succeeded"] == 0
    assert summary["calls_failed"] == 0
    assert summary["actions_rewrite_plainly"] == 0
    assert summary["actions_add_diagram"] == 0
    assert summary["findings_with_action"] == 0
    assert summary["latency_ms_median"] is None
    assert summary["latency_ms_max"] is None
    assert summary["finding_scores"] == []
    assert summary["artifact_write_failed"] is False
    artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert artifact["scoring_status"] == "skipped_missing_key"
    assert artifact["reason"] == "missing_api_key"
    assert "error_type" not in artifact
    assert "error_detail" not in artifact


@pytest.mark.parametrize(
    ("http_status", "body"),
    [
        (401, '{"error": {"code": 401, "message": "Unauthorized"}}'),
        (403, '{"error": {"code": 403, "status": "PERMISSION_DENIED"}}'),
        (
            400,
            '{"error": {"code": 400, "status": "INVALID_ARGUMENT", "message": "API key not valid: SECRET_TOKEN_XYZ"}}',
        ),
    ],
)
def test_rejected_key_skips_quietly_after_single_probe_and_never_leaks_secret(
    tmp_path: Path,
    caplog: pytest.LogCaptureFixture,
    http_status: int,
    body: str,
) -> None:
    secret = "SECRET_TOKEN_XYZ"
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": f"f-{idx}",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": f"Finding {idx} breaks.\n\nDetail {idx}.",
            }
            for idx in range(5)
        ],
    )
    calls = 0

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        nonlocal calls
        calls += 1
        assert headers["x-goog-api-key"] == secret
        return sfs.HttpResult(http_status=http_status, body=body)

    with caplog.at_level("INFO"):
        summary = sfs.score_findings(**paths, api_key=secret, http_post=fake_post)

    # First synchronous probe aborts the remaining 4 calls immediately.
    assert calls == 1
    assert summary["scoring_status"] == "skipped_key_rejected"
    assert summary["scoring_skip_reason"] == "key_rejected"
    assert summary["error_type"] is None
    assert summary["calls_succeeded"] == 0
    assert summary["calls_failed"] == 0
    assert summary["finding_scores"] == []

    stdout_blob = json.dumps(summary)
    artifact_blob = paths["scores_out_path"].read_text(encoding="utf-8")
    artifact = json.loads(artifact_blob)
    assert artifact["reason"] == "key_rejected"
    assert "error_type" not in artifact
    assert "error_detail" not in artifact
    log_blob = "\n".join(rec.getMessage() for rec in caplog.records)
    assert secret not in stdout_blob
    assert secret not in artifact_blob
    assert secret not in log_blob


def test_empty_findings_skips_without_network(tmp_path: Path) -> None:
    paths = _write_inputs(tmp_path, findings=[])

    def fail_if_called(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        raise AssertionError("Network must not be called on 0 findings")

    summary = sfs.score_findings(**paths, api_key="real-key", http_post=fail_if_called)

    assert summary["scoring_status"] == "skipped_no_findings"
    assert summary["scoring_skip_reason"] == "no_findings"
    assert summary["error_type"] is None
    assert summary["findings_total"] == 0
    assert summary["finding_scores"] == []


def test_invalid_surviving_findings_fails_open(tmp_path: Path) -> None:
    paths = _write_inputs(tmp_path, findings=[])
    paths["surviving_findings_path"].write_text("{not json", encoding="utf-8")

    summary = sfs.score_findings(**paths, api_key="real-key")

    assert summary["scoring_status"] == "skipped_invalid_input"
    assert summary["findings_total"] == 0


def test_scores_three_questions_normalizes_score_maps_actions_and_logs_word_count(
    tmp_path: Path,
) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": "f-1",
                "skill_id": "review-logic",
                "file_path": "b/src/foo.py",
                "line_range": [43, 43],
                "description": (
                    "This fails open on `foo` and `bar`.\n\n"
                    "Cache misses cascade through three services.\n\n"
                    "<details><summary>Evidence</summary>\n"
                    "Hidden words excluded from word count.\n"
                    "</details>"
                ),
            },
            {
                "id": "f-2",
                "skill_id": "review-logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": (
                    "**Clean lead with one `token`.**\n\n"
                    "Pass `tenant_id` into the cache key."
                ),
            },
        ],
        pr_title="Add helper",
        pr_body="Adds second helper.",
    )
    recorded_requests: list[dict[str, Any]] = []

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        req = json.loads(payload.decode("utf-8"))
        recorded_requests.append(req)
        comment_block = req["input"][-1]["text"]

        if "fails open" in comment_block:
            # hard_to_decode 0.101 -> rewrite_plainly;
            # needs_diagram score 1.319 / 2.0 = 0.6595 -> add_diagram;
            # verbose 0.99 -> logged as signal only, no action.
            resp = _ok_answers(
                verbose=0.99,
                hard_to_decode=0.101,
                needs_diagram_score=1.319,
                input_tokens=620,
            )
        else:
            # Below both action thresholds even though verbose is 0.95.
            resp = _ok_answers(
                verbose=0.95,
                hard_to_decode=0.1009,
                needs_diagram_score=1.318,
                input_tokens=580,
            )
        return sfs.HttpResult(http_status=200, body=json.dumps(resp))

    summary = sfs.score_findings(
        **paths, api_key="test-key", max_workers=2, http_post=fake_post
    )

    assert len(recorded_requests) == 2
    for req in recorded_requests:
        assert req["model"] == "gemini-decision-1"
        assert len(req["input"]) == 1
        assert list(req["questions"]) == ["verbose", "hard_to_decode", "needs_diagram"]
        assert req["questions"]["needs_diagram"]["type"] == "score"

    assert summary["scoring_status"] == "scored"
    assert summary["schema_version"] == 3
    assert summary["findings_total"] == 2
    assert summary["findings_scored"] == 2
    assert summary["calls_succeeded"] == 2
    assert summary["calls_failed"] == 0
    assert summary["total_input_tokens"] == 1200
    assert summary["actions_rewrite_plainly"] == 1
    assert summary["actions_add_diagram"] == 1
    assert summary["findings_with_action"] == 1
    assert isinstance(summary["latency_ms_median"], int)
    assert isinstance(summary["latency_ms_max"], int)
    assert summary["latency_ms_max"] >= summary["latency_ms_median"] >= 0
    assert isinstance(summary["elapsed_ms"], int)

    f1 = summary["finding_scores"][0]
    assert f1["diff_hunk_found"] is True
    assert f1["word_count"] == 13
    assert f1["rule_hits"] == ["code_names_in_lead", "jargon_idiom"]
    assert f1["actions"] == ["rewrite_plainly", "add_diagram"]
    assert f1["answers"] == {
        "verbose": 0.99,
        "hard_to_decode": 0.101,
        "needs_diagram": 0.6595,
    }
    assert f1["calls"]["comment_only"]["status"] == "ok"
    assert f1["calls"]["comment_only"]["tokens"] == 620

    f2 = summary["finding_scores"][1]
    assert f2["word_count"] == 11
    assert f2["rule_hits"] == []
    assert f2["actions"] == []
    assert f2["answers"] == {
        "verbose": 0.95,
        "hard_to_decode": 0.1009,
        "needs_diagram": 0.659,
    }

    artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert artifact["schema_version"] == 3
    assert artifact["pr_summary_loaded"] is True
    assert artifact["questions"] == {
        "verbose": {
            "input": "comment_only",
            "type": "noul",
            "action": None,
            "threshold": None,
        },
        "hard_to_decode": {
            "input": "comment_only",
            "type": "noul",
            "action": "rewrite_plainly",
            "threshold": 0.101,
        },
        "needs_diagram": {
            "input": "comment_only",
            "type": "score",
            "action": "add_diagram",
            "threshold": 0.6595,
        },
    }
    assert artifact["findings"][0]["word_count"] == 13
    assert artifact["findings"][0]["actions"] == ["rewrite_plainly", "add_diagram"]
    assert artifact["findings"][0]["calls"]["comment_only"]["answers"] == {
        "verbose": 0.99,
        "hard_to_decode": 0.101,
        "needs_diagram": 0.6595,
    }

    # Verify compatibility with `post_ai_reviewer_operations` Snowflake serializer.
    op_result = {"success": True, **summary}
    row = post_ai_reviewer_operations._build_operation_row(
        "score_findings_shadow",
        op_result,
        repo="Faire/shared-eng",
        pr_number=42,
        sha="abc123",
        run_id="run-1",
        run_mode="shadow",
        created_at="2026-11-26T00:00:00Z",
    )
    assert row["operation_id"] == "score_findings_shadow"
    assert row["success"] is True
    assert "skip_reason" not in row
    assert row["data"]["scoring_status"] == "scored"
    assert row["data"]["actions_rewrite_plainly"] == 1
    assert row["data"]["actions_add_diagram"] == 1
    assert row["data"]["findings_with_action"] == 1
    assert len(row["data"]["finding_scores"]) == 2


def test_with_pr_context_question_config_still_supported_and_caps_inputs(
    tmp_path: Path,
) -> None:
    custom_cfg = json.loads(sfs.DEFAULT_QUESTIONS_CONFIG.read_text(encoding="utf-8"))
    custom_cfg["questions"][2]["input"] = "with_pr_context"
    cfg_path = tmp_path / "mixed_variants.json"
    cfg_path.write_text(json.dumps(custom_cfg), encoding="utf-8")

    huge_comment = "A" * 50_000
    huge_title = "T" * 2_000
    huge_body = "B" * 20_000
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": "f-huge",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [43, 43],
                "description": huge_comment,
            }
        ],
        pr_title=huge_title,
        pr_body=huge_body,
    )
    sent_requests: list[dict[str, Any]] = []

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        req = json.loads(payload.decode("utf-8"))
        sent_requests.append(req)
        if len(req["input"]) == 1:
            body = {
                "answers": {
                    "verbose": {"type": "noul", "noul": 0.1},
                    "hard_to_decode": {"type": "noul", "noul": 0.05},
                },
                "usage": {"total_input_tokens": 500},
            }
        else:
            body = {
                "answers": {"needs_diagram": {"type": "score", "score": 1.6}},
                "usage": {"total_input_tokens": 2100},
            }
        return sfs.HttpResult(http_status=200, body=json.dumps(body))

    summary = sfs.score_findings(
        **paths,
        questions_config_path=cfg_path,
        api_key="test-key",
        http_post=fake_post,
    )

    assert summary["scoring_status"] == "scored"
    assert summary["calls_succeeded"] == 2
    assert summary["actions_add_diagram"] == 1
    assert len(sent_requests) == 2

    comment_req = next(r for r in sent_requests if len(r["input"]) == 1)
    context_req = next(r for r in sent_requests if len(r["input"]) == 4)
    assert set(comment_req["questions"]) == {"verbose", "hard_to_decode"}
    assert set(context_req["questions"]) == {"needs_diagram"}

    for req in sent_requests:
        comment_block = req["input"][-1]["text"]
        prefix = "DRAFT REVIEW COMMENT (the text being judged):\n"
        assert comment_block.startswith(prefix)
        sent_comment = comment_block[len(prefix) :].rstrip("\n")
        assert len(sent_comment) == sfs.MAX_COMMENT_CHARS

    title_block = context_req["input"][0]["text"]
    assert len(title_block) == len("PR title: ") + sfs.MAX_PR_TITLE_CHARS + len("\n\n")
    body_block = context_req["input"][1]["text"]
    assert "B" * sfs.MAX_PR_BODY_CHARS in body_block
    assert "B" * (sfs.MAX_PR_BODY_CHARS + 1) not in body_block
    assert context_req["input"][2]["text"].startswith(
        "File: src/foo.py\nDiff hunk the comment is anchored on:\n@@ -40,4 +41,5 @@"
    )


def test_extract_diff_hunk_handles_bare_unified_diff_missing_file_and_truncation() -> (
    None
):
    bare_diff = """\
--- a/a.py
+++ b/a.py
@@ -1,2 +1,3 @@
 line1
+added_a
 line2
--- a/b.py
+++ b/b.py
@@ -10,2 +10,3 @@
 b1
+added_b
 b2
"""
    hunks = sfs.parse_diff_hunks(bare_diff)
    assert set(hunks) == {"a.py", "b.py"}

    hunk_a, found_a = sfs.extract_diff_hunk(hunks, "a.py", [2, 2])
    assert found_a is True
    assert "+added_a" in hunk_a

    hunk_b, found_b = sfs.extract_diff_hunk(hunks, "b.py", [11, 11])
    assert found_b is True
    assert "+added_b" in hunk_b

    missing_hunk, found_missing = sfs.extract_diff_hunk(hunks, "nope.py", [1, 1])
    assert found_missing is False
    assert missing_hunk == ""

    big_lines = "\n".join(f"+line_{i:04d} = {i}" for i in range(1, 201))
    big_diff = (
        f"diff --git a/big.py b/big.py\n+++ b/big.py\n@@ -0,0 +1,200 @@\n{big_lines}\n"
    )
    big_hunks = sfs.parse_diff_hunks(big_diff)
    truncated, found_big = sfs.extract_diff_hunk(
        big_hunks, "big.py", [120, 120], max_chars=250
    )
    assert found_big is True
    assert len(truncated) <= 250
    assert truncated.startswith("@@ -0,0 +1,200 @@")
    assert "+line_0120 = 120" in truncated


def test_truncate_hunk_clips_oversized_anchor_line_to_max_chars() -> None:
    oversized_line = "+" + ("x" * 500)
    diff = (
        f"diff --git a/min.js b/min.js\n"
        f"+++ b/min.js\n"
        f"@@ -1,1 +1,2 @@\n"
        f" header = 1\n"
        f"{oversized_line}\n"
    )
    hunks = sfs.parse_diff_hunks(diff)
    truncated, found = sfs.extract_diff_hunk(hunks, "min.js", [2, 2], max_chars=120)

    assert found is True
    assert truncated.startswith("@@ -1,1 +1,2 @@\n")
    assert len(truncated) <= 120


def test_429_retries_once_and_never_triggers_cursor_rate_limit_scanner(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": "f-throttle",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Issue A.\n\nDetail.",
            },
            {
                "id": "f-retry-ok",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Issue B.\n\nDetail.",
            },
        ],
    )
    attempts_by_finding: dict[str, int] = {"A": 0, "B": 0}

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        text = json.loads(payload.decode("utf-8"))["input"][-1]["text"]
        if "Issue A." in text:
            attempts_by_finding["A"] += 1
            return sfs.HttpResult(
                http_status=429,
                body='{"error": {"code": 429, "message": "RESOURCE_EXHAUSTED"}}',
                retry_after="0",
            )
        attempts_by_finding["B"] += 1
        if attempts_by_finding["B"] == 1:
            return sfs.HttpResult(http_status=503, body="unavailable")
        return sfs.HttpResult(http_status=200, body=json.dumps(_ok_answers()))

    with patch.object(threading.Event, "wait", return_value=False):
        with caplog.at_level("INFO"):
            summary = sfs.score_findings(
                **paths, api_key="test-key", max_workers=1, http_post=fake_post
            )

    assert attempts_by_finding == {"A": 2, "B": 2}
    assert summary["scoring_status"] == "partial"
    assert summary["calls_succeeded"] == 1
    assert summary["calls_failed"] == 1
    by_id = {row["id"]: row for row in summary["finding_scores"]}
    assert by_id["f-throttle"]["calls"]["comment_only"]["status"] == "throttled"
    assert by_id["f-throttle"]["calls"]["comment_only"]["http_status"] == 429
    assert by_id["f-retry-ok"]["calls"]["comment_only"]["status"] == "ok"

    stderr_lines = [f"{rec.levelname} {rec.getMessage()}" for rec in caplog.records]
    raw_stdout = json.dumps(summary, ensure_ascii=True, allow_nan=False)
    indented_block = "\n".join(
        f"      {line}" for line in json.dumps(summary, indent=2).splitlines()
    )
    runner_stream_lines = [
        *stderr_lines,
        raw_stdout,
        f"2026-11-26 12:00:00 [INFO] {raw_stdout}",
        "2026-11-26 12:00:00 [INFO] ✅ [score_findings_shadow] completed (500ms)",
        "2026-11-26 12:00:00 [INFO]    📤 Extracted:",
        *indented_block.splitlines(),
    ]
    assert _scan_rate_limit_hits(runner_stream_lines) == []


def test_safety_blocks_timeout_and_malformed_responses_fail_open(
    tmp_path: Path,
) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": "f-block-200",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Case A.",
            },
            {
                "id": "f-block-400",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Case B.",
            },
            {
                "id": "f-bad-noul",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Case C.",
            },
            {
                "id": "f-bad-score",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Case D.",
            },
            {
                "id": "f-missing-q",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Case E.",
            },
            {
                "id": "f-timeout",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Case F.",
            },
        ],
    )
    timeout_attempts = 0

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        nonlocal timeout_attempts
        text = json.loads(payload.decode("utf-8"))["input"][-1]["text"]
        if "Case A." in text:
            return sfs.HttpResult(
                http_status=200,
                body=json.dumps(
                    {
                        "answers": {},
                        "prompt_feedback": {"block_reason": "safety"},
                        "usage": {"total_input_tokens": 500},
                    }
                ),
            )
        if "Case B." in text:
            return sfs.HttpResult(
                http_status=400,
                body=json.dumps(
                    {
                        "error": {
                            "code": "prohibited_content",
                            "message": "blocked",
                        }
                    }
                ),
            )
        if "Case C." in text:
            resp = _ok_answers()
            resp["answers"]["verbose"]["noul"] = "bad"
            return sfs.HttpResult(http_status=200, body=json.dumps(resp))
        if "Case D." in text:
            resp = _ok_answers(needs_diagram_score=2.5)
            return sfs.HttpResult(http_status=200, body=json.dumps(resp))
        if "Case E." in text:
            resp = _ok_answers()
            del resp["answers"]["hard_to_decode"]
            return sfs.HttpResult(http_status=200, body=json.dumps(resp))
        timeout_attempts += 1
        return sfs.HttpResult(http_status=None, body="", timed_out=True)

    with patch.object(threading.Event, "wait", return_value=False):
        summary = sfs.score_findings(
            **paths, api_key="test-key", max_workers=1, http_post=fake_post
        )

    assert timeout_attempts == 2
    assert summary["scoring_status"] == "failed"
    assert summary["calls_succeeded"] == 0
    assert summary["calls_failed"] == 6
    assert summary["actions_rewrite_plainly"] == 0
    assert summary["actions_add_diagram"] == 0
    assert summary["findings_with_action"] == 0
    assert summary["latency_ms_median"] is None
    assert summary["latency_ms_max"] is None

    by_id = {row["id"]: row for row in summary["finding_scores"]}
    assert by_id["f-block-200"]["calls"]["comment_only"]["status"] == "blocked"
    assert by_id["f-block-200"]["calls"]["comment_only"]["detail"] == "safety"
    assert by_id["f-block-400"]["calls"]["comment_only"]["status"] == "blocked"
    assert (
        by_id["f-block-400"]["calls"]["comment_only"]["detail"] == "prohibited_content"
    )
    assert (
        by_id["f-bad-noul"]["calls"]["comment_only"]["status"] == "malformed_response"
    )
    assert (
        by_id["f-bad-noul"]["calls"]["comment_only"]["detail"] == "invalid_noul:verbose"
    )
    assert (
        by_id["f-bad-score"]["calls"]["comment_only"]["status"] == "malformed_response"
    )
    assert (
        by_id["f-bad-score"]["calls"]["comment_only"]["detail"]
        == "invalid_score:needs_diagram"
    )
    assert (
        by_id["f-missing-q"]["calls"]["comment_only"]["status"] == "malformed_response"
    )
    assert (
        by_id["f-missing-q"]["calls"]["comment_only"]["detail"]
        == "missing_question:hard_to_decode"
    )
    assert by_id["f-timeout"]["calls"]["comment_only"]["status"] == "timeout"
    for row in by_id.values():
        assert row["answers"] == {}
        assert row["actions"] == []


def test_retry_after_exceeding_budget_bails_immediately() -> None:
    config = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)
    abort = threading.Event()
    calls = 0

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        nonlocal calls
        calls += 1
        return sfs.HttpResult(http_status=429, body="", retry_after="60")

    outcome = sfs.call_decisions_api(
        input_blocks=[{"type": "text", "text": "test"}],
        variant=sfs.InputVariant.COMMENT_ONLY,
        config=config,
        api_key="test-key",
        request_timeout=5.0,
        deadline=time.monotonic() + 3.0,
        abort_key_rejected=abort,
        http_post=fake_post,
    )
    assert calls == 1
    assert outcome.status == sfs.CallStatus.THROTTLED


def test_artifact_write_failure_sets_flag_and_still_succeeds(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    paths = _write_inputs(tmp_path, findings=[])

    with caplog.at_level("WARNING"):
        with patch.object(Path, "write_text", side_effect=OSError("disk full")):
            summary = sfs.score_findings(**paths, api_key="")

    assert summary["scoring_status"] == "skipped_missing_key"
    assert summary["artifact_write_failed"] is True
    warn_msg = "\n".join(rec.getMessage() for rec in caplog.records)
    assert str(paths["scores_out_path"]) in warn_msg
    assert "os_error" in warn_msg


def test_stdout_budget_trims_finding_scores_under_cap() -> None:
    huge = {
        "scoring_status": "scored",
        "model": "gemini-decision-1",
        "schema_version": 3,
        "findings_total": 300,
        "findings_scored": 300,
        "calls_succeeded": 300,
        "calls_failed": 0,
        "total_input_tokens": 200_000,
        "actions_rewrite_plainly": 0,
        "actions_add_diagram": 0,
        "findings_with_action": 0,
        "artifact_write_failed": False,
        "scores_truncated": False,
        "finding_scores": [{"id": f"f-{i}", "padding": "x" * 1000} for i in range(300)],
    }
    trimmed = sfs._enforce_stdout_budget(huge)

    assert trimmed["scores_truncated"] is True
    assert len(trimmed["finding_scores"]) < 300
    assert (
        len(json.dumps(trimmed, ensure_ascii=False, allow_nan=False).encode("utf-8"))
        <= sfs.MAX_STDOUT_BYTES
    )


@pytest.mark.parametrize(
    ("comment", "expected"),
    [
        (
            "**Should this PR ship only the credit-summary field, or everything the regeneration pulled in?**\n\nDetails.",
            False,
        ),
        (
            "![P2](https://img.shields.io/badge/P2-orange)\n\n> [!WARNING]\n> **Should X do A, or B?**\n\nDetails.",
            False,
        ),
        (
            "**Drop `foo: bar` from the config.**\n\nDetails.",
            False,
        ),
        (
            "**The cache expires early, so reads hit the database.**\n\nDetails.",
            True,
        ),
        (
            "**Retry fails because the flag is inverted.**\n\nDetails.",
            True,
        ),
        (
            "**Retry fails: the key is missing.**\n\nDetails.",
            True,
        ),
        (
            "**`merge_findings` drops retries.**\n\nDetails.",
            True,
        ),
        (
            "**The `merge_findings` step drops retries.**\n\nDetails.",
            True,
        ),
        (
            "**" + " ".join(["word"] * 26) + ".**\n\nDetails.",
            True,
        ),
    ],
)
def test_run_on_opening_deterministic_rule(comment: str, expected: bool) -> None:
    config = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)
    assert sfs.is_run_on_opening(comment) is expected
    hits = sfs.compute_rule_hits(comment, config)
    assert ("run_on_opening" in hits) is expected
    assert sfs.decide_actions({}, config) == ()


@pytest.mark.parametrize(
    ("exc", "expected_code"),
    [
        (ConnectionResetError("peer reset"), "connection_reset_error"),
        (http.client.RemoteDisconnected("closed"), "remote_disconnected"),
        (http.client.IncompleteRead(b"partial"), "incomplete_read"),
    ],
)
def test_default_http_post_catches_dropped_connections(
    exc: Exception, expected_code: str
) -> None:
    with patch.object(urllib.request, "urlopen", side_effect=exc):
        res = sfs._default_http_post(
            "https://generativelanguage.googleapis.com/v1beta/decisions",
            {"Content-Type": "application/json"},
            b"{}",
            5.0,
        )

    assert res.http_status is None
    assert res.timed_out is False
    assert res.network_error == expected_code


def test_default_http_post_catches_dropped_connection_reading_http_error_body() -> None:
    class _BrokenStream(BytesIO):
        def read(self, *args: Any, **kwargs: Any) -> bytes:
            raise http.client.IncompleteRead(b"half")

    http_err = urllib.error.HTTPError(
        url="https://generativelanguage.googleapis.com/v1beta/decisions",
        code=502,
        msg="Bad Gateway",
        hdrs=http.client.HTTPMessage(),
        fp=_BrokenStream(),
    )
    with patch.object(urllib.request, "urlopen", side_effect=http_err):
        res = sfs._default_http_post(
            "https://generativelanguage.googleapis.com/v1beta/decisions",
            {"Content-Type": "application/json"},
            b"{}",
            5.0,
        )

    assert res.http_status == 502
    assert res.body == ""


def test_non_utf8_input_files_exit_cleanly(tmp_path: Path) -> None:
    paths = _write_inputs(tmp_path, findings=[])
    paths["surviving_findings_path"].write_bytes(
        b'{"findings": [{"id": "f-1", "skill_id": "logic", '
        b'"file_path": "src/foo.py", "line_range": [3, 3], '
        b'"description": "Bad byte \xff in description."}]}'
    )
    paths["pr_summary_path"].write_bytes(
        b'{"title": "Title \xfe", "body": "Body \xff"}'
    )
    paths["pr_diff_path"].write_bytes(
        b"diff --git a/src/foo.py b/src/foo.py\n+++ b/src/foo.py\n"
        b"@@ -1,2 +1,3 @@\n+x = '\xff'\n"
    )

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        return sfs.HttpResult(http_status=200, body=json.dumps(_ok_answers()))

    summary = sfs.score_findings(**paths, api_key="test-key", http_post=fake_post)
    assert summary["scoring_status"] == "scored"
    assert summary["findings_scored"] == 1

    paths["surviving_findings_path"].write_bytes(b"\x80\x81\xff\xfe\x00not-json")
    bad_summary = sfs.score_findings(**paths, api_key="test-key", http_post=fake_post)
    assert bad_summary["scoring_status"] == "skipped_invalid_input"


def test_lone_surrogates_in_inputs_and_descriptions_never_crash(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
    capsys: pytest.CaptureFixture[str],
) -> None:
    paths = _write_inputs(tmp_path, findings=[])
    paths["surviving_findings_path"].write_text(
        '{"findings": [{"id": "f-\\ud83d", "skill_id": "logic", '
        '"file_path": "src/foo.py", "line_range": [3, 3], '
        '"description": "\\ud83d Broken surrogate and valid emoji \\ud83d\\udfe0."}]}',
        encoding="utf-8",
    )
    paths["pr_summary_path"].write_text(
        '{"title": "PR \\ud83d title", "body": "Body \\udc00 text"}',
        encoding="utf-8",
    )
    captured_payloads: list[bytes] = []

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        captured_payloads.append(payload)
        payload.decode("utf-8")
        return sfs.HttpResult(http_status=200, body=json.dumps(_ok_answers()))

    monkeypatch.setenv(sfs.GEMINI_API_KEY_ENV, "test-key")
    with patch.object(sfs, "_default_http_post", side_effect=fake_post):
        rc = sfs.main(
            [
                "--surviving-findings",
                str(paths["surviving_findings_path"]),
                "--pr-summary",
                str(paths["pr_summary_path"]),
                "--pr-diff",
                str(paths["pr_diff_path"]),
                "--scores-out",
                str(paths["scores_out_path"]),
            ]
        )

    assert rc == 0
    assert len(captured_payloads) == 1
    decoded = captured_payloads[0].decode("utf-8")
    assert "🟠" in decoded
    assert "? Broken surrogate" in decoded
    assert not any(0xD800 <= ord(ch) <= 0xDFFF for ch in decoded)

    stdout_raw = capsys.readouterr().out
    stdout_payload = json.loads(stdout_raw)
    assert stdout_payload["scoring_status"] == "scored"
    assert stdout_payload["artifact_write_failed"] is False
    artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert artifact["scoring_status"] == "scored"


def test_unexpected_worker_exception_does_not_abort_pool(tmp_path: Path) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": "f-ok",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "First finding.",
            },
            {
                "id": "f-boom",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Second finding explodes.",
            },
        ],
    )

    def flaky_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        text = json.loads(payload.decode("utf-8"))["input"][-1]["text"]
        if "explodes" in text:
            raise RuntimeError("sensitive SECRET_PAYLOAD inside worker crash")
        return sfs.HttpResult(http_status=200, body=json.dumps(_ok_answers()))

    summary = sfs.score_findings(
        **paths, api_key="test-key", max_workers=2, http_post=flaky_post
    )

    assert summary["scoring_status"] == "partial"
    assert summary["findings_scored"] == 1
    assert summary["calls_succeeded"] == 1
    assert summary["calls_failed"] == 1
    by_id = {row["id"]: row for row in summary["finding_scores"]}
    assert by_id["f-ok"]["calls"]["comment_only"]["status"] == "ok"
    assert by_id["f-boom"]["calls"]["comment_only"]["status"] == "internal_error"
    assert (
        by_id["f-boom"]["calls"]["comment_only"]["detail"] == "unexpected_runtime_error"
    )
    assert "SECRET_PAYLOAD" not in json.dumps(summary)
    assert "SECRET_PAYLOAD" not in paths["scores_out_path"].read_text(encoding="utf-8")


def test_budget_exhaustion_with_many_findings_counted_separately_from_failures(
    tmp_path: Path,
) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": f"f-{idx}",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": f"Finding {idx} issue.\n\nDetail {idx}.",
            }
            for idx in range(12)
        ],
    )
    now = 100.0
    calls = 0

    def fake_monotonic() -> float:
        return now

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        nonlocal now, calls
        calls += 1
        if calls >= 3:
            now = 115.0
        return sfs.HttpResult(http_status=200, body=json.dumps(_ok_answers()))

    with patch.object(sfs.time, "monotonic", side_effect=fake_monotonic):
        summary = sfs.score_findings(
            **paths,
            api_key="test-key",
            total_budget=10.0,
            max_workers=1,
            http_post=fake_post,
        )

    assert calls == 3
    assert summary["scoring_status"] == "partial"
    assert summary["findings_total"] == 12
    assert summary["findings_scored"] == 3
    assert summary["findings_not_scored_budget"] == 9
    assert summary["calls_succeeded"] == 3
    assert summary["calls_failed"] == 0
    assert summary["calls_budget_exhausted"] == 9

    clock_ticks = iter([200.0, 220.0])

    def expired_clock() -> float:
        return next(clock_ticks, 220.0)

    with patch.object(sfs.time, "monotonic", side_effect=expired_clock):
        all_cut = sfs.score_findings(
            **paths,
            api_key="test-key",
            total_budget=5.0,
            max_workers=1,
            http_post=fake_post,
        )

    assert all_cut["scoring_status"] == "budget_exhausted"
    assert all_cut["findings_scored"] == 0
    assert all_cut["findings_not_scored_budget"] == 12
    assert all_cut["calls_failed"] == 0
    assert all_cut["calls_budget_exhausted"] == 12


def test_lead_of_three_field_finding_is_the_problem_summary() -> None:
    config = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)

    short = (
        "**Problem:** A 429 response drops the rest of the transcript.\n\n"
        "**Suggested action:** Add 429 to the retryable statuses."
    )
    assert sfs._lead_of_comment(short) == (
        "A 429 response drops the rest of the transcript."
    )
    assert sfs.compute_rule_hits(short, config) == []

    code_heavy = (
        "**Problem:** `fetch_page` and `retry_policy` disagree, so a 429 drops "
        "later pages.\n\n"
        "**Description:** Only 5xx is retried.\n\n"
        "**Suggested action:** Add 429 to the retryable statuses."
    )
    assert sfs._lead_of_comment(code_heavy).startswith("`fetch_page` and")
    assert sfs.compute_rule_hits(code_heavy, config) == [
        "code_names_in_lead",
        "run_on_opening",
    ]

    fenced = "**Problem:**\n\n```python\nx = 1\n```\n\n**Suggested action:** Remove it."
    assert sfs._lead_of_comment(fenced) == ""


def test_posted_comment_text_matches_what_the_poster_renders() -> None:
    structured = {
        "problem_summary": "A 429 response drops the rest of the transcript.",
        "problem_details": "Only 5xx is retried.",
        "action": "Add 429 to the retryable statuses.",
    }
    assert sfs._posted_comment_text(structured) == (
        "**Problem:** A 429 response drops the rest of the transcript.\n\n"
        "**Description:** Only 5xx is retried.\n\n"
        "**Suggested action:** Add 429 to the retryable statuses."
    )
    # Whatever the poster does with a stored `description` on a three-field
    # finding, the grader reads the same text.
    edited = {**structured, "description": "  Edited text.  "}
    assert (
        sfs._posted_comment_text(edited)
        == post_github_comments._comment_text(dict(edited)).strip()
    )
    legacy = {"description": "Retries stop early.\n\nThe loop exits on 429."}
    assert sfs._posted_comment_text(legacy) == (
        "**Retries stop early.**\n\nThe loop exits on 429."
    )
    assert sfs._posted_comment_text({"description": 7}) == ""
    assert sfs._posted_comment_text({}) == ""


def test_lead_ignores_later_bold_labels_when_opening_is_unbolded() -> None:
    config = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)

    long_unbolded = (
        "When `alpha` calls `beta` inside a retry loop that has already exhausted its "
        "configured wall clock timeout and keeps iterating across all remaining targets "
        "without checking whether the shared cancellation event was raised by another "
        "worker thread, downstream requests continue to fire after the deadline has passed "
        "and corrupt state across every later step in the pipeline.\n\n"
        "**Suggested fix:** Check the deadline before each iteration."
    )
    formatted_long = sfs._format_description(long_unbolded)
    assert not formatted_long.startswith("**")
    assert sfs._lead_of_comment(formatted_long).startswith("When `alpha` calls `beta`")
    assert sfs.compute_rule_hits(formatted_long, config) == [
        "code_names_in_lead",
        "run_on_opening",
    ]

    multiline_unbolded = (
        "Calls to `alpha` drop `beta` entries\n"
        "when the queue wraps around.\n\n"
        "**Suggested fix:** Guard the wrap-around index."
    )
    formatted_multi = sfs._format_description(multiline_unbolded)
    assert not formatted_multi.startswith("**")
    assert sfs._lead_of_comment(formatted_multi) == (
        "Calls to `alpha` drop `beta` entries\nwhen the queue wraps around."
    )
    assert sfs.compute_rule_hits(formatted_multi, config) == ["code_names_in_lead"]

    mid_sentence_bold = (
        "When `alpha` reads **cached** `beta` entries, stale rows survive.\n\n"
        "**Suggested fix:** Invalidate the cache."
    )
    formatted_mid = sfs._format_description(mid_sentence_bold)
    assert sfs._lead_of_comment(formatted_mid) == (
        "When `alpha` reads **cached** `beta` entries, stale rows survive."
    )

    emoji_bold = "🟡 **Cache invalidation misses stale rows.**\n\nBody."
    assert sfs._lead_of_comment(emoji_bold) == "Cache invalidation misses stale rows."

    emoji_code_open = (
        "🟠 `alpha` drops `beta` on retry.\n\n**Suggested fix:** Reset the buffer."
    )
    assert sfs._lead_of_comment(emoji_code_open) == "`alpha` drops `beta` on retry."
    assert sfs.compute_rule_hits(emoji_code_open, config) == [
        "code_names_in_lead",
        "run_on_opening",
    ]

    unclosed_leading_stars = (
        "**kwargs are dropped on retry. Extra detail with `alpha` and `beta`.\n\n"
        "**Suggested fix:** Forward `**kwargs` to the helper."
    )
    formatted_stars = sfs._format_description(unclosed_leading_stars)
    assert sfs._lead_of_comment(formatted_stars) == "**kwargs are dropped on retry."
    assert sfs.compute_rule_hits(formatted_stars, config) == []


def test_config_and_findings_warnings_include_path_and_error_detail(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    paths = _write_inputs(tmp_path, findings=[])

    missing_cfg = tmp_path / "missing_questions.json"
    caplog.clear()
    with caplog.at_level("WARNING"):
        res_missing = sfs.score_findings(
            **paths,
            questions_config_path=missing_cfg,
            api_key="test-key",
        )
    assert res_missing["scoring_status"] == "skipped_invalid_input"
    assert res_missing["scoring_skip_reason"] == "invalid_questions_config"
    assert res_missing["error_type"] == "file_not_found_error"
    assert "error_detail" not in res_missing
    assert str(missing_cfg) not in json.dumps(res_missing)
    missing_artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert missing_artifact["reason"] == "invalid_questions_config"
    assert missing_artifact["error_type"] == "file_not_found_error"
    assert "file_not_found_error" in missing_artifact["error_detail"]
    assert "\n" not in missing_artifact["error_detail"]
    missing_msg = "\n".join(rec.getMessage() for rec in caplog.records)
    assert str(missing_cfg) in missing_msg
    assert "file_not_found_error" in missing_msg

    bad_cfg = tmp_path / "bad_questions.json"
    raw_cfg = json.loads(sfs.DEFAULT_QUESTIONS_CONFIG.read_text(encoding="utf-8"))
    raw_cfg["rules"][0] = {"id": "broken_rule", "type": "bogus_kind"}
    bad_cfg.write_text(json.dumps(raw_cfg), encoding="utf-8")
    caplog.clear()
    with caplog.at_level("WARNING"):
        res_bad = sfs.score_findings(
            **paths,
            questions_config_path=bad_cfg,
            api_key="test-key",
        )
    assert res_bad["scoring_status"] == "skipped_invalid_input"
    assert res_bad["scoring_skip_reason"] == "invalid_questions_config"
    assert res_bad["error_type"] == "value_error"
    assert "error_detail" not in res_bad
    assert "Unsupported rule type" not in json.dumps(res_bad)
    bad_artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert bad_artifact["reason"] == "invalid_questions_config"
    assert bad_artifact["error_type"] == "value_error"
    assert "Unsupported rule type" in bad_artifact["error_detail"]
    assert "\n" not in bad_artifact["error_detail"]
    bad_msg = "\n".join(rec.getMessage() for rec in caplog.records)
    assert str(bad_cfg) in bad_msg
    assert "value_error" in bad_msg
    assert "Unsupported rule type" in bad_msg

    bad_findings = tmp_path / "bad_findings.json"
    bad_findings.write_text("{not json", encoding="utf-8")
    caplog.clear()
    with caplog.at_level("WARNING"):
        res_bad_findings = sfs.score_findings(
            surviving_findings_path=bad_findings,
            pr_summary_path=paths["pr_summary_path"],
            pr_diff_path=paths["pr_diff_path"],
            scores_out_path=paths["scores_out_path"],
            api_key="test-key",
        )
    assert res_bad_findings["scoring_status"] == "skipped_invalid_input"
    assert res_bad_findings["scoring_skip_reason"] == "invalid_surviving_findings"
    assert res_bad_findings["error_type"] == "json_decode_error"
    assert "error_detail" not in res_bad_findings
    bad_findings_artifact = json.loads(
        paths["scores_out_path"].read_text(encoding="utf-8")
    )
    assert bad_findings_artifact["reason"] == "invalid_surviving_findings"
    assert bad_findings_artifact["error_type"] == "json_decode_error"
    assert bad_findings_artifact["error_detail"].startswith("json_decode_error: ")
    assert "\n" not in bad_findings_artifact["error_detail"]
    bad_findings_msg = "\n".join(rec.getMessage() for rec in caplog.records)
    assert str(bad_findings) in bad_findings_msg
    assert "json_decode_error" in bad_findings_msg

    missing_findings = tmp_path / "absent_findings.json"
    caplog.clear()
    with caplog.at_level("WARNING"):
        res_missing_findings = sfs.score_findings(
            surviving_findings_path=missing_findings,
            pr_summary_path=paths["pr_summary_path"],
            pr_diff_path=paths["pr_diff_path"],
            scores_out_path=paths["scores_out_path"],
            api_key="test-key",
        )
    assert res_missing_findings["scoring_status"] == "skipped_invalid_input"
    assert res_missing_findings["scoring_skip_reason"] == "invalid_surviving_findings"
    assert res_missing_findings["error_type"] == "file_not_found_error"
    missing_findings_artifact = json.loads(
        paths["scores_out_path"].read_text(encoding="utf-8")
    )
    assert missing_findings_artifact["error_type"] == "file_not_found_error"
    assert "does not exist" in missing_findings_artifact["error_detail"]
    assert str(missing_findings) in "\n".join(
        rec.getMessage() for rec in caplog.records
    )

    no_list_findings = tmp_path / "no_list_findings.json"
    no_list_findings.write_text('{"other": 1}', encoding="utf-8")
    caplog.clear()
    with caplog.at_level("WARNING"):
        res_no_list = sfs.score_findings(
            surviving_findings_path=no_list_findings,
            pr_summary_path=paths["pr_summary_path"],
            pr_diff_path=paths["pr_diff_path"],
            scores_out_path=paths["scores_out_path"],
            api_key="test-key",
        )
    assert res_no_list["scoring_status"] == "skipped_invalid_input"
    assert res_no_list["scoring_skip_reason"] == "invalid_surviving_findings"
    assert res_no_list["error_type"] == "missing_findings_list"
    no_list_artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert no_list_artifact["error_type"] == "missing_findings_list"
    assert "missing 'findings' list" in no_list_artifact["error_detail"]
    assert str(no_list_findings) in "\n".join(
        rec.getMessage() for rec in caplog.records
    )


def test_skip_artifact_error_detail_is_bounded_single_line_and_redacted(
    tmp_path: Path,
) -> None:
    secret = "SUPER_SECRET_GEMINI_KEY_999"
    paths = _write_inputs(tmp_path, findings=[])
    multiline_msg = f"\nBad config with {secret} and {'x' * 400}\nsecond line ignored"

    with patch.object(
        sfs,
        "load_scorecard_config",
        side_effect=ValueError(multiline_msg),
    ):
        summary = sfs.score_findings(**paths, api_key=secret)

    assert summary["scoring_status"] == "skipped_invalid_input"
    assert summary["scoring_skip_reason"] == "invalid_questions_config"
    assert summary["error_type"] == "value_error"
    summary_raw = json.dumps(summary)
    assert secret not in summary_raw
    assert "error_detail" not in summary
    assert "Bad config" not in summary_raw

    artifact_raw = paths["scores_out_path"].read_text(encoding="utf-8")
    assert secret not in artifact_raw
    artifact = json.loads(artifact_raw)
    detail = artifact["error_detail"]
    assert "\n" not in detail
    assert "second line ignored" not in detail
    assert detail.startswith("value_error: Bad config with [REDACTED]")
    assert len(detail) <= len("value_error: ") + 200

    row = post_ai_reviewer_operations._build_operation_row(
        "score_findings_shadow",
        {"success": True, **summary},
        repo="Faire/shared-eng",
        pr_number=42,
        sha="abc123",
        run_id="run-skip-1",
        run_mode="shadow",
        created_at="2026-11-26T00:00:00Z",
    )
    assert "skip_reason" not in row
    assert row["data"]["scoring_skip_reason"] == "invalid_questions_config"
    assert row["data"]["error_type"] == "value_error"
    assert "error_detail" not in row["data"]
    assert secret not in json.dumps(row)

    empty_desc_dir = tmp_path / "empty_desc"
    empty_desc_dir.mkdir()
    empty_desc_paths = _write_inputs(
        empty_desc_dir,
        findings=[
            {
                "id": "f-empty",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [1, 1],
                "description": "   ",
            }
        ],
    )
    empty_desc_summary = sfs.score_findings(**empty_desc_paths, api_key="test-key")
    assert empty_desc_summary["scoring_status"] == "skipped_no_findings"
    assert empty_desc_summary["scoring_skip_reason"] == "no_findings"
    assert empty_desc_summary["error_type"] is None
    empty_desc_artifact = json.loads(
        empty_desc_paths["scores_out_path"].read_text(encoding="utf-8")
    )
    assert empty_desc_artifact["reason"] == "no_findings"
    assert "error_type" not in empty_desc_artifact
    assert "error_detail" not in empty_desc_artifact


def test_read_error_detail_omits_raw_paths(tmp_path: Path) -> None:
    paths = _write_inputs(tmp_path, findings=[])

    findings_dir = tmp_path / "secret_findings_dir_token"
    findings_dir.mkdir()
    res_dir_findings = sfs.score_findings(
        surviving_findings_path=findings_dir,
        pr_summary_path=paths["pr_summary_path"],
        pr_diff_path=paths["pr_diff_path"],
        scores_out_path=paths["scores_out_path"],
        api_key="test-key",
    )
    assert res_dir_findings["scoring_status"] == "skipped_invalid_input"
    assert res_dir_findings["scoring_skip_reason"] == "invalid_surviving_findings"
    assert res_dir_findings["error_type"] == "is_a_directory_error"
    dir_findings_raw = paths["scores_out_path"].read_text(encoding="utf-8")
    dir_findings_art = json.loads(dir_findings_raw)
    assert (
        dir_findings_art["error_detail"]
        == "is_a_directory_error: failed to read file (EISDIR)"
    )
    assert str(findings_dir) not in dir_findings_raw
    assert findings_dir.name not in dir_findings_raw
    assert findings_dir.name not in json.dumps(res_dir_findings)

    cfg_dir = tmp_path / "secret_config_dir_token"
    cfg_dir.mkdir()
    res_dir_cfg = sfs.score_findings(
        **paths,
        questions_config_path=cfg_dir,
        api_key="test-key",
    )
    assert res_dir_cfg["scoring_skip_reason"] == "invalid_questions_config"
    assert res_dir_cfg["error_type"] == "is_a_directory_error"
    dir_cfg_raw = paths["scores_out_path"].read_text(encoding="utf-8")
    dir_cfg_art = json.loads(dir_cfg_raw)
    assert (
        dir_cfg_art["error_detail"]
        == "is_a_directory_error: failed to read file (EISDIR)"
    )
    assert str(cfg_dir) not in dir_cfg_raw
    assert cfg_dir.name not in dir_cfg_raw

    perm_findings = tmp_path / "restricted_findings_token.json"
    perm_findings.write_text('{"findings": []}', encoding="utf-8")
    orig_read_text = Path.read_text

    def raise_eacces(self: Path, *args: Any, **kwargs: Any) -> str:
        if self == perm_findings:
            raise PermissionError(errno.EACCES, "Permission denied", str(self))
        return orig_read_text(self, *args, **kwargs)

    with patch.object(Path, "read_text", raise_eacces):
        res_perm = sfs.score_findings(
            surviving_findings_path=perm_findings,
            pr_summary_path=paths["pr_summary_path"],
            pr_diff_path=paths["pr_diff_path"],
            scores_out_path=paths["scores_out_path"],
            api_key="test-key",
        )
    assert res_perm["scoring_skip_reason"] == "invalid_surviving_findings"
    assert res_perm["error_type"] == "permission_error"
    perm_raw = paths["scores_out_path"].read_text(encoding="utf-8")
    perm_art = json.loads(perm_raw)
    assert perm_art["error_detail"] == "permission_error: failed to read file (EACCES)"
    assert str(perm_findings) not in perm_raw
    assert perm_findings.name not in perm_raw

    def raise_bare_perm(self: Path, *args: Any, **kwargs: Any) -> str:
        if self == perm_findings:
            raise PermissionError(f"cannot read {self}")
        return orig_read_text(self, *args, **kwargs)

    with patch.object(Path, "read_text", raise_bare_perm):
        sfs.score_findings(
            surviving_findings_path=perm_findings,
            pr_summary_path=paths["pr_summary_path"],
            pr_diff_path=paths["pr_diff_path"],
            scores_out_path=paths["scores_out_path"],
            api_key="test-key",
        )
    bare_perm_raw = paths["scores_out_path"].read_text(encoding="utf-8")
    bare_perm_art = json.loads(bare_perm_raw)
    assert bare_perm_art["error_detail"] == "permission_error: failed to read file"
    assert str(perm_findings) not in bare_perm_raw
    assert perm_findings.name not in bare_perm_raw

    missing_cfg = tmp_path / "missing_cfg_token.json"
    sfs.score_findings(**paths, questions_config_path=missing_cfg, api_key="test-key")
    missing_cfg_raw = paths["scores_out_path"].read_text(encoding="utf-8")
    missing_cfg_art = json.loads(missing_cfg_raw)
    assert (
        missing_cfg_art["error_detail"]
        == "file_not_found_error: failed to read file (ENOENT)"
    )
    assert str(missing_cfg) not in missing_cfg_raw
    assert missing_cfg.name not in missing_cfg_raw

    list_cfg = tmp_path / "list_cfg_token.json"
    list_cfg.write_text("[]", encoding="utf-8")
    sfs.score_findings(**paths, questions_config_path=list_cfg, api_key="test-key")
    list_cfg_raw = paths["scores_out_path"].read_text(encoding="utf-8")
    list_cfg_art = json.loads(list_cfg_raw)
    assert (
        list_cfg_art["error_detail"]
        == "value_error: Questions config root must be an object"
    )
    assert str(list_cfg) not in list_cfg_raw
    assert list_cfg.name not in list_cfg_raw


def test_mid_run_key_rejected_reports_partial_and_counts_failed_calls(
    tmp_path: Path,
) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": f"f-{idx}",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": f"Finding {idx} fails.\n\nDetail {idx}.",
            }
            for idx in range(4)
        ],
    )
    call_num = 0

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        nonlocal call_num
        call_num += 1
        if call_num == 1:
            return sfs.HttpResult(http_status=200, body=json.dumps(_ok_answers()))
        return sfs.HttpResult(
            http_status=403,
            body='{"error": {"code": 403, "status": "PERMISSION_DENIED"}}',
        )

    summary = sfs.score_findings(
        **paths, api_key="test-key", max_workers=1, http_post=fake_post
    )

    assert summary["scoring_status"] == "partial"
    assert summary["calls_succeeded"] == 1
    assert summary["calls_failed"] == 3
    artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert artifact["scoring_status"] == "partial"


def test_missing_or_bad_pr_summary_and_diff_log_warnings_and_flag_artifact(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": "f-1",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Finding 1 fails.\n\nDetail 1.",
            }
        ],
    )
    ok_body = json.dumps(_ok_answers())

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        return sfs.HttpResult(http_status=200, body=ok_body)

    sfs.score_findings(**paths, api_key="test-key", http_post=fake_post)
    ok_artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert ok_artifact["pr_summary_loaded"] is True

    paths["pr_summary_path"].unlink()
    paths["pr_diff_path"].unlink()
    caplog.clear()
    with caplog.at_level("WARNING"):
        sfs.score_findings(**paths, api_key="test-key", http_post=fake_post)
    missing_artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert missing_artifact["pr_summary_loaded"] is False
    warning_msgs = [
        rec.getMessage() for rec in caplog.records if rec.levelname == "WARNING"
    ]
    assert any("PR summary" in msg for msg in warning_msgs)
    assert any("PR diff" in msg for msg in warning_msgs)

    paths["pr_summary_path"].write_text("{not json", encoding="utf-8")
    paths["pr_diff_path"].mkdir()
    caplog.clear()
    with caplog.at_level("WARNING"):
        sfs.score_findings(**paths, api_key="test-key", http_post=fake_post)
    bad_artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert bad_artifact["pr_summary_loaded"] is False
    bad_warnings = [
        rec.getMessage() for rec in caplog.records if rec.levelname == "WARNING"
    ]
    assert any("PR summary" in msg for msg in bad_warnings)
    assert any("PR diff" in msg for msg in bad_warnings)


def test_main_unexpected_exception_does_not_claim_artifact_write_failed(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    paths = _write_inputs(tmp_path, findings=[])
    argv = [
        "--surviving-findings",
        str(paths["surviving_findings_path"]),
        "--pr-summary",
        str(paths["pr_summary_path"]),
        "--pr-diff",
        str(paths["pr_diff_path"]),
        "--scores-out",
        str(paths["scores_out_path"]),
    ]

    with patch.object(sfs, "score_findings", side_effect=RuntimeError("boom")):
        rc = sfs.main(argv)

    assert rc == 0
    summary = json.loads(capsys.readouterr().out)
    assert summary["scoring_status"] == "failed"
    assert summary["error_type"] == "runtime_error"
    assert summary["artifact_write_failed"] is False


@pytest.mark.parametrize(
    "bad_request_body",
    [
        '{"error": {"code": 400, "status": "INVALID_ARGUMENT", "message": "Invalid field: billing has not been used with api_key"}}',
        '{"error": {"code": 400, "status": "INVALID_ARGUMENT", "message": "Payload too large", "details": [{"echo": "api_key_invalid"}]}}',
    ],
)
def test_broad_http_400_body_does_not_trigger_key_rejected_abort(
    tmp_path: Path, bad_request_body: str
) -> None:
    paths = _write_inputs(
        tmp_path,
        findings=[
            {
                "id": f"f-{idx}",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": f"Finding {idx} fails.\n\nDetail {idx}.",
            }
            for idx in range(4)
        ],
    )
    calls = 0

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        nonlocal calls
        calls += 1
        if calls == 1:
            return sfs.HttpResult(http_status=400, body=bad_request_body)
        return sfs.HttpResult(http_status=200, body=json.dumps(_ok_answers()))

    summary = sfs.score_findings(
        **paths, api_key="test-key", max_workers=1, http_post=fake_post
    )

    assert calls == 4
    assert summary["scoring_status"] == "partial"
    assert summary["scoring_skip_reason"] is None
    assert summary["calls_succeeded"] == 3
    assert summary["calls_failed"] == 1


def test_cli_main_matches_orchestrator_declared_outputs(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
    capsys: pytest.CaptureFixture[str],
) -> None:
    paths = _write_inputs(tmp_path, findings=[])
    monkeypatch.delenv(sfs.GEMINI_API_KEY_ENV, raising=False)

    rc = sfs.main(
        [
            "--surviving-findings",
            str(paths["surviving_findings_path"]),
            "--pr-summary",
            str(paths["pr_summary_path"]),
            "--pr-diff",
            str(paths["pr_diff_path"]),
            "--scores-out",
            str(paths["scores_out_path"]),
        ]
    )

    assert rc == 0
    payload = json.loads(capsys.readouterr().out)
    profile = yaml.safe_load(PROFILE_PATH.read_text(encoding="utf-8"))
    outputs_schema = profile["operations"]["score_findings_shadow"]["outputs"]
    declared = set(outputs_schema)
    assert set(payload) == declared
    assert payload["scoring_skip_reason"] == "missing_api_key"
    assert payload["error_type"] is None
    assert payload["schema_version"] == 3
    assert payload["latency_ms_median"] is None
    assert payload["latency_ms_max"] is None

    skip_reason_schema = outputs_schema["scoring_skip_reason"]
    assert skip_reason_schema["nullable"] is True
    assert skip_reason_schema["required"] is False
    assert skip_reason_schema["default"] is None
    assert skip_reason_schema["enum"] == [reason.value for reason in sfs.SkipReason]

    for nullable_key in (
        "error_type",
        "schema_version",
        "latency_ms_median",
        "latency_ms_max",
    ):
        assert outputs_schema[nullable_key]["nullable"] is True
        assert outputs_schema[nullable_key]["required"] is False
        assert outputs_schema[nullable_key]["default"] is None

    scored_dir = tmp_path / "scored"
    scored_dir.mkdir()
    scored_paths = _write_inputs(
        scored_dir,
        findings=[
            {
                "id": "f-1",
                "skill_id": "logic",
                "file_path": "src/foo.py",
                "line_range": [3, 3],
                "description": "Breaks cleanly.\n\nDetails.",
            }
        ],
    )
    scored_summary = sfs.score_findings(
        **scored_paths,
        api_key="test-key",
        http_post=lambda url, headers, body, timeout: sfs.HttpResult(
            http_status=200, body=json.dumps(_ok_answers())
        ),
    )
    assert set(scored_summary) == declared
    assert scored_summary["scoring_status"] == "scored"
    assert scored_summary["scoring_skip_reason"] is None
    assert scored_summary["error_type"] is None


def test_main_catch_all_logs_safe_line_and_exits_zero(
    tmp_path: Path,
    caplog: pytest.LogCaptureFixture,
    capsys: pytest.CaptureFixture[str],
) -> None:
    paths = _write_inputs(tmp_path, findings=[])
    secret = "AIzaSySecretValueNeverLog"

    with patch.object(
        sfs,
        "score_findings",
        side_effect=RuntimeError(f"HTTP 429 Too Many Requests for {secret}"),
    ):
        with caplog.at_level("INFO"):
            rc = sfs.main(
                [
                    "--surviving-findings",
                    str(paths["surviving_findings_path"]),
                    "--pr-summary",
                    str(paths["pr_summary_path"]),
                    "--pr-diff",
                    str(paths["pr_diff_path"]),
                    "--scores-out",
                    str(paths["scores_out_path"]),
                ]
            )

    assert rc == 0
    stdout_raw = capsys.readouterr().out
    payload = json.loads(stdout_raw)
    profile = yaml.safe_load(PROFILE_PATH.read_text(encoding="utf-8"))
    assert set(payload) == set(
        profile["operations"]["score_findings_shadow"]["outputs"]
    )
    assert payload["scoring_status"] == "failed"
    assert payload["scoring_skip_reason"] is None
    assert payload["error_type"] == "runtime_error"
    assert payload["artifact_write_failed"] is False
    assert secret not in stdout_raw

    log_lines = [f"{rec.levelname} {rec.getMessage()}" for rec in caplog.records]
    assert len(log_lines) == 1
    assert "runtime_error" in log_lines[0]
    assert secret not in log_lines[0]
    assert "Traceback" not in log_lines[0]
    assert _scan_rate_limit_hits([*log_lines, stdout_raw]) == []


# --- `choice` questions and the `finding_type` question set -----------------

_TYPE_OPTIONS = [
    "edge_case",
    "mismatch",
    "doc_vs_code",
    "repo_rule",
    "doc_outside_diff",
    "test_coverage",
    "pr_vs_code",
    "state_or_timing",
    "other",
]

_TYPE_FINDINGS = [
    {
        "id": "f-1",
        "skill_id": "review-logic-correctness",
        "file_path": "src/foo.py",
        "line_range": [3, 3],
        "problem_summary": "A 429 response drops the rest of the transcript.",
        "action": "Add 429 to the retryable statuses.",
        "description": (
            "**Problem:** A 429 response drops the rest of the transcript.\n\n"
            "**Suggested action:** Add 429 to the retryable statuses."
        ),
    },
    {
        "id": "f-2",
        "skill_id": "review-logic-correctness",
        "file_path": "src/foo.py",
        "line_range": [43, 43],
        "description": "The README still describes the old retry count.",
    },
]


def _choice_response(choice: Any, *, input_tokens: int = 900) -> str:
    return json.dumps(
        {
            "answers": {
                "finding_type": {"type": "choice", "choice": choice, "confidence": 0.8}
            },
            "usage": {"total_input_tokens": input_tokens},
        }
    )


def test_vendored_finding_type_config_is_one_choice_question_with_pr_context() -> None:
    config = sfs.load_scorecard_config(sfs.FINDING_TYPE_QUESTIONS_CONFIG)

    assert sfs.QUESTION_SETS == {
        "scorecard": sfs.DEFAULT_QUESTIONS_CONFIG,
        "finding_type": sfs.FINDING_TYPE_QUESTIONS_CONFIG,
    }
    assert config.model == "gemini-decision-1"
    assert (
        config.endpoint == "https://generativelanguage.googleapis.com/v1beta/decisions"
    )
    assert config.rules == ()
    assert len(config.questions) == 1
    question = config.questions[0]
    assert question.question_id == "finding_type"
    assert question.question_type is sfs.QuestionType.CHOICE
    assert question.action is None and question.threshold is None
    assert list(question.options) == _TYPE_OPTIONS
    # Asked with PR context, in its own API call, never beside the scorecard.
    assert config.variants == (sfs.InputVariant.WITH_PR_CONTEXT,)
    assert config.api_questions(sfs.InputVariant.COMMENT_ONLY) == {}
    api_question = config.api_questions(sfs.InputVariant.WITH_PR_CONTEXT)[
        "finding_type"
    ]
    assert api_question["type"] == "choice"
    assert list(api_question["criteria"]) == _TYPE_OPTIONS
    assert all(text.strip() for text in api_question["criteria"].values())
    assert sfs.decide_actions({}, config) == ()

    scorecard = sfs.load_scorecard_config(sfs.DEFAULT_QUESTIONS_CONFIG)
    assert all(q.options == () for q in scorecard.questions)


@pytest.mark.parametrize(
    ("mutate", "match"),
    [
        (lambda q: q["question"].update(criteria={"only": "One."}), "at least 2"),
        (lambda q: q["question"].update(criteria=["a", "b"]), "at least 2"),
        (
            lambda q: q["question"].update(criteria={"bad id": "A.", "ok": "B."}),
            "at least 2",
        ),
        (
            lambda q: q["question"].update(criteria={"a": "A.", "b": "  "}),
            "at least 2",
        ),
        (
            lambda q: q.update(action="rewrite_plainly", threshold=0.5),
            "cannot map to an action",
        ),
    ],
)
def test_load_scorecard_config_rejects_invalid_choice_questions(
    tmp_path: Path, mutate: Any, match: str
) -> None:
    raw = json.loads(sfs.FINDING_TYPE_QUESTIONS_CONFIG.read_text(encoding="utf-8"))
    mutate(raw["questions"][0])
    path = tmp_path / "bad_choice.json"
    path.write_text(json.dumps(raw), encoding="utf-8")

    with pytest.raises(ValueError, match=match):
        sfs.load_scorecard_config(path)


def test_finding_type_set_logs_one_pick_per_finding(tmp_path: Path) -> None:
    paths = _write_inputs(tmp_path, findings=_TYPE_FINDINGS)
    picks = {"A 429 response": "edge_case", "README": "doc_outside_diff"}
    requests: list[dict[str, Any]] = []
    lock = threading.Lock()

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        body = json.loads(payload)
        with lock:
            requests.append(body)
        comment = body["input"][-1]["text"]
        choice = next(v for k, v in picks.items() if k in comment)
        return sfs.HttpResult(http_status=200, body=_choice_response(choice))

    summary = sfs.score_findings(
        **paths,
        questions_config_path=sfs.FINDING_TYPE_QUESTIONS_CONFIG,
        api_key="real-key",
        http_post=fake_post,
    )

    assert len(requests) == 2
    for body in requests:
        assert list(body["questions"]) == ["finding_type"]
        assert body["questions"]["finding_type"]["type"] == "choice"
        assert list(body["questions"]["finding_type"]["criteria"]) == _TYPE_OPTIONS
        texts = [block["text"] for block in body["input"]]
        assert texts[0].startswith("PR title: Fix retry handling")
        assert "Diff hunk the comment is anchored on" in texts[2]
        assert texts[-1].startswith("DRAFT REVIEW COMMENT")

    assert summary["scoring_status"] == "scored"
    assert summary["schema_version"] == 1
    assert summary["calls_succeeded"] == 2
    assert summary["calls_failed"] == 0
    assert summary["findings_with_action"] == 0
    by_id = {rec["id"]: rec for rec in summary["finding_scores"]}
    assert by_id["f-1"]["choices"] == {"finding_type": "edge_case"}
    assert by_id["f-2"]["choices"] == {"finding_type": "doc_outside_diff"}
    assert by_id["f-1"]["answers"] == {} and by_id["f-1"]["actions"] == []

    artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert artifact["choice_counts"] == {
        "finding_type": {"edge_case": 1, "doc_outside_diff": 1}
    }
    assert artifact["questions"]["finding_type"]["type"] == "choice"
    art_by_id = {rec["id"]: rec for rec in artifact["findings"]}
    assert art_by_id["f-1"]["choices"] == {"finding_type": "edge_case"}
    assert art_by_id["f-1"]["calls"]["with_pr_context"]["choices"] == {
        "finding_type": "edge_case"
    }


@pytest.mark.parametrize(
    ("body", "detail"),
    [
        (_choice_response("not_an_option"), "invalid_choice:finding_type"),
        (_choice_response(3), "invalid_choice:finding_type"),
        (_choice_response(None), "invalid_choice:finding_type"),
        (json.dumps({"answers": {}}), "missing_question:finding_type"),
        (
            json.dumps({"answers": {"finding_type": "edge_case"}}),
            "missing_question:finding_type",
        ),
    ],
)
def test_finding_type_set_rejects_a_pick_outside_the_options(
    tmp_path: Path, body: str, detail: str
) -> None:
    paths = _write_inputs(tmp_path, findings=_TYPE_FINDINGS[:1])

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        return sfs.HttpResult(http_status=200, body=body)

    summary = sfs.score_findings(
        **paths,
        questions_config_path=sfs.FINDING_TYPE_QUESTIONS_CONFIG,
        api_key="real-key",
        http_post=fake_post,
    )

    assert summary["scoring_status"] == "failed"
    assert summary["calls_succeeded"] == 0
    assert summary["calls_failed"] == 1
    record = summary["finding_scores"][0]
    assert record["choices"] == {}
    assert record["calls"]["with_pr_context"]["status"] == "malformed_response"
    assert record["calls"]["with_pr_context"]["detail"] == detail
    artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert artifact["choice_counts"] == {}


def test_scorecard_records_keep_their_shape_without_choice_questions(
    tmp_path: Path,
) -> None:
    paths = _write_inputs(tmp_path, findings=_TYPE_FINDINGS[:1])

    def fake_post(
        url: str, headers: dict[str, str], payload: bytes, timeout: float
    ) -> sfs.HttpResult:
        return sfs.HttpResult(http_status=200, body=json.dumps(_ok_answers()))

    summary = sfs.score_findings(**paths, api_key="real-key", http_post=fake_post)

    assert summary["scoring_status"] == "scored"
    assert "choices" not in summary["finding_scores"][0]
    artifact = json.loads(paths["scores_out_path"].read_text(encoding="utf-8"))
    assert "choice_counts" not in artifact
    assert "choices" not in artifact["findings"][0]
    assert "choices" not in artifact["findings"][0]["calls"]["comment_only"]


@pytest.mark.parametrize(
    ("extra_argv", "expected_config"),
    [
        ([], "DEFAULT_QUESTIONS_CONFIG"),
        (["--question-set", "scorecard"], "DEFAULT_QUESTIONS_CONFIG"),
        (["--question-set", "finding_type"], "FINDING_TYPE_QUESTIONS_CONFIG"),
    ],
)
def test_main_question_set_selects_the_vendored_config(
    tmp_path: Path,
    capsys: pytest.CaptureFixture[str],
    extra_argv: list[str],
    expected_config: str,
) -> None:
    paths = _write_inputs(tmp_path, findings=[])
    seen: dict[str, Any] = {}

    def fake_score_findings(**kwargs: Any) -> dict[str, Any]:
        seen.update(kwargs)
        return sfs._empty_summary(status=sfs.ScoringStatus.SKIPPED_NO_FINDINGS)

    argv = [
        "--surviving-findings",
        str(paths["surviving_findings_path"]),
        "--pr-summary",
        str(paths["pr_summary_path"]),
        "--pr-diff",
        str(paths["pr_diff_path"]),
        "--scores-out",
        str(paths["scores_out_path"]),
        *extra_argv,
    ]
    with patch.object(sfs, "score_findings", side_effect=fake_score_findings):
        assert sfs.main(argv) == 0
    capsys.readouterr()
    assert seen["questions_config_path"] == getattr(sfs, expected_config)

    override = tmp_path / "custom.json"
    with patch.object(sfs, "score_findings", side_effect=fake_score_findings):
        assert sfs.main([*argv, "--questions-config", str(override)]) == 0
    capsys.readouterr()
    assert seen["questions_config_path"] == override
