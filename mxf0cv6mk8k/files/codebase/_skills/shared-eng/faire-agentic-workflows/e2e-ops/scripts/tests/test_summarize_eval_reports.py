"""Unit tests for scripts/summarize_eval_reports.py."""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "summarize_eval_reports.py"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("summarize_eval_reports", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


module = _load_module()

FLOW = "e2e_failure_culprit_finder_v2"
SHA = "2ebea71674bd6a4051f2517b6cd29d88737d07e6"
KEY = (
    f"samurai-evals/{FLOW}/backend/{SHA}/retailer-e2e/production/"
    "2026-07-29T18-21-47/final-run-outcome.json"
)


def _passed() -> dict:
    return {
        "baseline_key": KEY,
        "status": "graded",
        "result": {
            "passed": True,
            "groups": {
                "health": {"passed": True, "diffs": []},
                "accuracy": {"passed": True, "diffs": []},
            },
        },
    }


def _diverged(diffs: dict) -> dict:
    return {
        "baseline_key": KEY,
        "status": "graded",
        "result": {"passed": False, "groups": diffs},
    }


def _broken(error: str = "queue-task rejected the request") -> dict:
    return {"baseline_key": KEY, "status": "eval_error", "error": error}


def _write(tmp_path: Path, name: str, record) -> Path:
    path = tmp_path / name
    path.write_text(record if isinstance(record, str) else json.dumps(record))
    return path


# ------------------------------------------------------------------ labelling


def test_case_label_is_repo_project_and_short_sha() -> None:
    assert module.case_label(_passed()) == "backend/retailer-e2e @ 2ebea7167"


def test_case_label_falls_back_when_the_key_is_not_a_corpus_key() -> None:
    assert module.case_label({"baseline_key": "nonsense"}) == "nonsense"
    assert module.case_label({}) == "unknown case"


# --------------------------------------------------------------- classifying


def test_a_matching_decision_is_a_pass() -> None:
    assert module.classify(_passed()) == (module.PASSED, "")


def test_a_scalar_difference_is_reported_as_diverged_with_both_values() -> None:
    verdict, reason = module.classify(
        _diverged(
            {
                "accuracy": {
                    "passed": False,
                    "diffs": [
                        {
                            "field": "action",
                            "expected": "revert",
                            "actual": "no_action",
                        }
                    ],
                }
            }
        )
    )
    assert verdict == module.DIVERGED
    assert "accuracy.action" in reason
    assert "'revert'" in reason and "'no_action'" in reason


def test_a_set_difference_names_what_is_missing_and_unexpected() -> None:
    _verdict, reason = module.classify(
        _diverged(
            {
                "accuracy": {
                    "passed": False,
                    "diffs": [
                        {
                            "field": "reverts",
                            "missing": ["{culprit_sha:aaa}"],
                            "unexpected": ["{culprit_sha:bbb}"],
                        }
                    ],
                }
            }
        )
    )
    assert "missing {culprit_sha:aaa}" in reason
    assert "unexpected {culprit_sha:bbb}" in reason


def test_an_eval_error_is_broken_and_carries_its_message() -> None:
    verdict, reason = module.classify(_broken("no new outcome within 2700s"))
    assert verdict == module.BROKEN
    assert reason == "no new outcome within 2700s"


def test_an_unrecognised_status_is_broken_rather_than_silently_passing() -> None:
    verdict, reason = module.classify({"status": "dry_run"})
    assert verdict == module.BROKEN
    assert "dry_run" in reason


# ------------------------------------------------------------------- loading


def test_an_unreadable_report_becomes_a_broken_case(tmp_path: Path) -> None:
    # A case whose script died before printing must still be counted.
    path = _write(tmp_path, "a.json", "not json")
    verdict, _reason = module.classify(module.load_report(path))
    assert verdict == module.BROKEN


def test_a_missing_report_becomes_a_broken_case(tmp_path: Path) -> None:
    verdict, _reason = module.classify(module.load_report(tmp_path / "absent.json"))
    assert verdict == module.BROKEN


# ------------------------------------------------------------------ rendering


def test_the_rollup_counts_every_outcome(tmp_path: Path) -> None:
    reports = [
        (tmp_path / "1.json", _passed()),
        (
            tmp_path / "2.json",
            _diverged({"accuracy": {"diffs": [{"field": "action"}]}}),
        ),
        (tmp_path / "3.json", _broken()),
    ]
    summary, counts = module.render(reports, "Samurai eval replay")

    assert "3 cases · 1 passed · 1 diverged · 1 broken" in summary
    assert counts == {module.PASSED: 1, module.DIVERGED: 1, module.BROKEN: 1}


def test_one_case_is_singular(tmp_path: Path) -> None:
    summary, _counts = module.render([(tmp_path / "1.json", _passed())], "t")
    assert "1 case ·" in summary


def test_a_broken_case_gets_a_call_to_action(tmp_path: Path) -> None:
    summary, counts = module.render([(tmp_path / "1.json", _broken())], "t")
    assert "says nothing about the workflow either way" in summary
    assert counts[module.BROKEN] == 1


def test_a_clean_run_does_not_nag_about_broken_cases(tmp_path: Path) -> None:
    summary, counts = module.render([(tmp_path / "1.json", _passed())], "t")
    assert "says nothing about the workflow" not in summary
    assert "does not block merging" not in summary
    assert counts[module.BROKEN] == 0


def test_every_case_keeps_its_full_report_available(tmp_path: Path) -> None:
    summary, _counts = module.render([(tmp_path / "1.json", _passed())], "t")
    assert "<details><summary><code>backend/retailer-e2e @ 2ebea7167</code>" in summary
    assert '"status": "graded"' in summary


# ----------------------------------------------------------------------- main


def test_main_exits_zero_only_when_every_case_passed(tmp_path: Path) -> None:
    passing = _write(tmp_path, "p.json", _passed())
    diverging = _write(
        tmp_path, "d.json", _diverged({"accuracy": {"diffs": [{"field": "action"}]}})
    )
    broken = _write(tmp_path, "b.json", _broken())

    assert module.main([str(passing)]) == 0
    assert module.main([str(passing), str(diverging)]) == 1
    assert module.main([str(passing), str(broken)]) == 1
    assert module.main([str(diverging)]) == 1


def test_a_red_check_says_it_does_not_block_merging(tmp_path: Path) -> None:
    summary, _counts = module.render(
        [(tmp_path / "1.json", _diverged({"accuracy": {"diffs": [{"field": "a"}]}}))],
        "t",
    )
    assert "does not block merging" in summary


def test_main_treats_no_cases_as_a_failure(tmp_path: Path) -> None:
    assert module.main([]) == 1


# ------------------------------------------------------------- datadog metrics


def test_datadog_series_is_one_gauge_per_verdict_plus_total() -> None:
    counts = {module.PASSED: 3, module.DIVERGED: 1, module.BROKEN: 1}
    payload = module.build_datadog_series(counts, ["event:schedule"], 1785000000)

    by_metric = {s["metric"]: s for s in payload["series"]}
    assert by_metric["samurai.regression_eval.cases.total"]["points"] == [
        [1785000000, 5]
    ]
    assert by_metric["samurai.regression_eval.cases.passed"]["points"] == [
        [1785000000, 3]
    ]
    assert by_metric["samurai.regression_eval.cases.diverged"]["points"] == [
        [1785000000, 1]
    ]
    assert by_metric["samurai.regression_eval.cases.broken"]["points"] == [
        [1785000000, 1]
    ]
    for series in payload["series"]:
        assert series["type"] == "gauge"
        assert series["tags"] == ["event:schedule"]


def test_datadog_tags_carry_the_event_and_ref(monkeypatch) -> None:
    monkeypatch.setenv("GITHUB_EVENT_NAME", "schedule")
    monkeypatch.setenv("GITHUB_REF_NAME", "main")
    tags = module._datadog_tags_from_env()
    assert "workflow:samurai-eval-replay" in tags
    assert "event:schedule" in tags
    assert "ref:main" in tags


def test_emission_is_skipped_without_an_api_key(monkeypatch) -> None:
    # No key must be a quiet skip, never a network call or a failure.
    monkeypatch.delenv("DD_API_KEY", raising=False)
    logs: list[str] = []

    def _no_urlopen(*_args, **_kwargs):
        raise AssertionError("must not POST without an API key")

    monkeypatch.setattr(module.urllib.request, "urlopen", _no_urlopen)
    module.emit_datadog_metrics(
        {module.PASSED: 1, module.DIVERGED: 0, module.BROKEN: 0}, log=logs.append
    )
    assert any("skipping" in line for line in logs)


def test_main_with_emit_datadog_and_no_key_still_grades(
    tmp_path: Path, monkeypatch
) -> None:
    monkeypatch.delenv("DD_API_KEY", raising=False)
    passing = _write(tmp_path, "p.json", _passed())
    assert module.main([str(passing), "--emit-datadog"]) == 0
