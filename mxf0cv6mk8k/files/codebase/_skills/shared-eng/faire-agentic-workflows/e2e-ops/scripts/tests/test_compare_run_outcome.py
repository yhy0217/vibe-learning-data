"""Unit tests for scripts/compare_run_outcome.py."""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "compare_run_outcome.py"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("compare_run_outcome", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


module = _load_module()


def _outcome(**overrides):
    """A known-good culprit-finder outcome (shadow, single would-be revert)."""
    base = {
        "event_type": "e2e_culprit_outcome",
        "schema_version": 2,
        "run_id": "smrr_abc",
        "workflow_name": "e2e_failure_culprit_finder_v2",
        "commit_sha": "dcf1099",
        "generated_at": "2026-07-21T00:00:00+00:00",
        "mode": "shadow",
        "action": "revert",
        "analysis_status": "complete",
        "failure_stage": None,
        "no_action_reason": None,
        "reverts": [
            {
                "culprit_sha": "9d208e99",
                "revert_pr_url": None,
                "samurai_task_url": None,
                "status": "dry_run",
            }
        ],
        "re_jails": [],
        "reverted_count": 0,
        "revert_pr_count": 0,
    }
    base.update(overrides)
    return base


def _no_action(**overrides):
    base = _outcome(
        action="no_action",
        reverts=[],
        no_action_reason="no_culprit_found",
    )
    base.update(overrides)
    return base


def _production_revert(**overrides):
    """A production run that opened the revert PR — same decision as _outcome()."""
    base = _outcome(
        mode="production",
        action="revert",
        run_id="smrr_prod",
        reverts=[
            {
                "culprit_sha": "9d208e99",
                "revert_pr_url": "https://github.com/Faire/backend/pull/1",
                "samurai_task_url": None,
                "status": "completed",
            }
        ],
        reverted_count=1,
        revert_pr_count=1,
    )
    base.update(overrides)
    return base


def _compare(baseline, candidate):
    flow = candidate.get("workflow_name")
    return module.compare(baseline, candidate, module.spec_for_flow(flow))


# --- decision matches -------------------------------------------------------


def test_baseline_matches_itself() -> None:
    result = _compare(_outcome(), _outcome())
    assert result["passed"] is True
    assert result["groups"]["health"]["passed"] is True
    assert result["groups"]["accuracy"]["passed"] is True


def test_volatile_top_level_fields_ignored() -> None:
    # run id, timestamp, commit_sha and counts differ every run — must not fail.
    candidate = _outcome(
        run_id="smrr_zzz",
        generated_at="2099-01-01T00:00:00+00:00",
        commit_sha="ffffff",
        reverted_count=1,
        revert_pr_count=1,
    )
    assert _compare(_outcome(), candidate)["passed"] is True


def test_volatile_revert_subfields_ignored() -> None:
    # same culprit SHA, but a real PR/status this run (e.g. production) — passes.
    candidate = _outcome(
        reverts=[
            {
                "culprit_sha": "9d208e99",
                "revert_pr_url": "https://github.com/Faire/backend/pull/1",
                "samurai_task_url": "https://dev.faire.team/x",
                "status": "reverted",
            }
        ]
    )
    assert _compare(_outcome(), candidate)["passed"] is True


def test_revert_order_ignored() -> None:
    two = [
        {"culprit_sha": "aaa", "status": "dry_run"},
        {"culprit_sha": "bbb", "status": "dry_run"},
    ]
    baseline = _outcome(reverts=two)
    candidate = _outcome(reverts=list(reversed(two)))
    assert _compare(baseline, candidate)["passed"] is True


def test_re_jail_volatile_subfields_ignored() -> None:
    baseline = _outcome(
        re_jails=[
            {
                "tests": ["suite#t"],
                "reason": "flaky",
                "status": "dry_run",
                "reJailPr": None,
            }
        ]
    )
    candidate = _outcome(
        re_jails=[
            {
                "tests": ["suite#t"],
                "reason": "flaky",
                "status": "opened",
                "reJailPr": "https://github.com/Faire/frontend/pull/9",
            }
        ]
    )
    assert _compare(baseline, candidate)["passed"] is True


def test_re_jail_reason_wording_ignored() -> None:
    # reason is LLM-authored free text; same tests re-jailed for differently
    # worded reasons is the same decision and must not fail the gate.
    baseline = _outcome(
        re_jails=[{"tests": ["suite#t"], "reason": "wording A", "status": "dry_run"}]
    )
    candidate = _outcome(
        re_jails=[{"tests": ["suite#t"], "reason": "wording B", "status": "dry_run"}]
    )
    assert _compare(baseline, candidate)["passed"] is True


# --- cross-mode grading (action is mode-independent at the source) -----------


def test_production_and_shadow_revert_grade_equal() -> None:
    # A production baseline (mode=production, real PR) grades equal to a shadow
    # run (mode=shadow, dry-run) for the same culprit: `action` is `revert` in
    # both (mode-independent at the source) and the revert set drops per-run
    # fields, so the only differences are volatile.
    result = _compare(_production_revert(), _outcome())
    assert result["passed"] is True
    assert result["groups"]["accuracy"]["passed"] is True


def test_cross_mode_grading_is_symmetric() -> None:
    # Works both directions (shadow baseline vs production candidate).
    assert _compare(_outcome(), _production_revert())["passed"] is True


def test_cross_mode_does_not_mask_culprit_difference() -> None:
    # Same action, different culprit SHA still fails — the revert set is graded.
    other = _production_revert(
        reverts=[
            {
                "culprit_sha": "deadbeef",
                "revert_pr_url": "https://github.com/Faire/backend/pull/2",
                "status": "completed",
            }
        ]
    )
    assert _compare(_outcome(), other)["passed"] is False


def test_revert_does_not_match_no_action() -> None:
    # revert vs no_action is a real decision difference — must fail.
    assert _compare(_production_revert(), _no_action())["passed"] is False


# --- decision differs -------------------------------------------------------


def test_changed_action_fails_accuracy() -> None:
    result = _compare(_outcome(), _no_action())
    assert result["passed"] is False
    assert result["groups"]["accuracy"]["passed"] is False
    assert result["groups"]["health"]["passed"] is True


def test_different_culprit_sha_fails() -> None:
    candidate = _outcome(reverts=[{"culprit_sha": "deadbeef", "status": "dry_run"}])
    result = _compare(_outcome(), candidate)
    assert result["passed"] is False
    diffs = {d["field"]: d for d in result["groups"]["accuracy"]["diffs"]}
    assert "reverts" in diffs
    assert diffs["reverts"]["missing"] and diffs["reverts"]["unexpected"]


def test_incomplete_analysis_fails_health() -> None:
    candidate = _outcome(analysis_status="incomplete", failure_stage="analyze_bucket")
    result = _compare(_outcome(), candidate)
    assert result["passed"] is False
    assert result["groups"]["health"]["passed"] is False


def test_no_action_reason_is_gated() -> None:
    baseline = _no_action(no_action_reason="no_culprit_found")
    candidate = _no_action(no_action_reason="followup_infra")
    result = _compare(baseline, candidate)
    assert result["passed"] is False
    assert result["groups"]["accuracy"]["passed"] is False


def test_different_re_jail_identity_fails() -> None:
    baseline = _outcome(re_jails=[{"tests": ["suite#a"], "status": "dry_run"}])
    candidate = _outcome(re_jails=[{"tests": ["suite#b"], "status": "dry_run"}])
    assert _compare(baseline, candidate)["passed"] is False


# --- spec selection + CLI ---------------------------------------------------


def test_unknown_flow_uses_default_spec() -> None:
    assert module.spec_for_flow("not_a_flow") is module.DEFAULT_SPEC
    assert module.spec_for_flow(None) is module.DEFAULT_SPEC


def _write(path: Path, payload: dict) -> str:
    path.write_text(json.dumps(payload))
    return str(path)


def test_main_exit_codes(tmp_path) -> None:
    baseline = _write(tmp_path / "baseline.json", _outcome())
    match = _write(tmp_path / "match.json", _outcome(run_id="other"))
    mismatch = _write(tmp_path / "mismatch.json", _no_action())

    assert module.main(["--candidate", match, "--baseline", baseline]) == 0
    assert module.main(["--candidate", mismatch, "--baseline", baseline]) == 1
    assert (
        module.main(
            ["--candidate", str(tmp_path / "nope.json"), "--baseline", baseline]
        )
        == 2
    )
