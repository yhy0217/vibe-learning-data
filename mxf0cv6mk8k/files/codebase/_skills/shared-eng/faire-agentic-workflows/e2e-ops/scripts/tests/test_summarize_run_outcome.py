"""Unit tests for scripts/summarize_run_outcome.py."""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

import pytest

SCRIPT = Path(__file__).resolve().parents[1] / "summarize_run_outcome.py"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("summarize_run_outcome", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _seed(tmp: Path, inputs: dict, reverts) -> None:
    tmp.mkdir(parents=True, exist_ok=True)
    (tmp / "repo-resolution.json").write_text(json.dumps({"inputs": inputs}))
    if reverts is not None:
        (tmp / "revert-dispatch-plan.json").write_text(
            json.dumps(
                {
                    "revert_entries": [
                        {
                            "commit_sha": entry.get("original"),
                            "revertPr": entry.get("revertPr"),
                            "samurai_task_url": entry.get("samurai_task_url"),
                            "status": entry.get("status"),
                        }
                        for entry in reverts
                    ],
                    "re_jail_entries": [],
                }
            )
        )


def _run(module, ws: Path, *args: str) -> dict:
    assert module.main(["--workspace", str(ws), *args]) == 0
    return json.loads((ws / "tmp" / module.FINAL_RUN_OUTCOME).read_text())


def test_reverted_in_production(tmp_path, monkeypatch) -> None:
    module = _load_module()
    monkeypatch.setenv("SAMURAI_REQUEST_TOKEN", "smrr_abc")
    _seed(
        tmp_path / "tmp",
        {
            "repo_type": "backend",
            "e2e_project": "retailer-e2e",
            "commit_sha": "dcf1099",
            "trigger_from": "bk",
        },
        [
            {
                "original": "9d208e99",
                "revertPr": "https://github.com/Faire/backend/pull/272031",
            }
        ],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["event_type"] == "e2e_culprit_outcome"
    assert out["schema_version"] == 2
    assert out["flow"] == "samurai"
    assert out["workflow_name"] == "e2e_culprit_finder"
    assert out["run_id"] == "smrr_abc"
    assert out["repo_type"] == "backend"
    assert out["commit_sha"] == "dcf1099"
    assert out["action"] == "revert"
    assert out["reverted_count"] == 1
    assert out["reverts"] == [
        {
            "culprit_sha": "9d208e99",
            "revert_pr_url": "https://github.com/Faire/backend/pull/272031",
            "samurai_task_url": None,
            "status": None,
        }
    ]
    assert out["escalated_to_human"] is False


def test_shadow_dry_run_is_would_revert_and_null_run_id(tmp_path, monkeypatch) -> None:
    module = _load_module()
    monkeypatch.delenv("SAMURAI_REQUEST_TOKEN", raising=False)
    _seed(
        tmp_path / "tmp",
        {"repo_type": "backend"},
        [{"original": "abc123", "revertPr": None}],
    )

    out = _run(module, tmp_path, "--mode", "shadow")

    assert out["action"] == "revert"
    assert out["reverted_count"] == 0
    assert out["reverts"] == [
        {
            "culprit_sha": "abc123",
            "revert_pr_url": None,
            "samurai_task_url": None,
            "status": None,
        }
    ]
    assert out["run_id"] is None


def test_production_no_pr_is_no_action(tmp_path) -> None:
    # In production, revertPr=null means reused / branch_exists / failed — NOT a dry-run.
    module = _load_module()
    _seed(
        tmp_path / "tmp",
        {"repo_type": "backend"},
        [{"original": "abc123", "revertPr": None}],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["reverted_count"] == 0


def test_empty_placeholder_is_no_action_escalates(tmp_path) -> None:
    module = _load_module()
    _seed(
        tmp_path / "tmp",
        {"repo_type": "frontend"},
        [{"original": None, "revertPr": None}],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["escalated_to_human"] is True
    assert out["reverts"] == []


def test_missing_reverts_json_is_no_action(tmp_path) -> None:
    module = _load_module()
    _seed(tmp_path / "tmp", {"repo_type": "backend"}, reverts=None)  # no reverts.json

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["reverts"] == []


def test_placeholder_inputs_normalize_to_null(tmp_path) -> None:
    module = _load_module()
    _seed(
        tmp_path / "tmp",
        {
            "repo_type": "backend",
            "commit_sha": "None",
            "e2e_project": "",
            "trigger_from": "null",
        },
        [],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["commit_sha"] is None
    assert out["e2e_project"] is None
    assert out["trigger_from"] is None


# The after_run hook does `json.loads(stdout.strip())`; if stdout is anything
# other than exactly one JSON document the record degrades to a raw-text log. The
# script must therefore print the record and NOTHING else, on every code path.
@pytest.mark.parametrize("mode", ["production", "shadow", "test"])
@pytest.mark.parametrize("reverts", [None, []])
def test_stdout_is_exactly_one_json_object(tmp_path, capsys, mode, reverts):
    module = _load_module()
    _seed(tmp_path / "tmp", {"repo_type": "backend"}, reverts)

    assert module.main(["--workspace", str(tmp_path), "--mode", mode]) == 0

    # json.loads is strict about trailing data, so this fails on any stray line.
    parsed = json.loads(capsys.readouterr().out)
    assert isinstance(parsed, dict) and parsed["event_type"] == "e2e_culprit_outcome"


def _seed_run_context(tmp: Path, mode: str, results: dict | None = None) -> None:
    """Mirror the exact run-context.json shape the after_run hook writes."""
    (tmp / "run-context.json").write_text(
        json.dumps(
            {
                "results": results or {},
                "error": None,
                "halted": False,
                "inputs": {"mode": mode},
                "execution_order": [],
            }
        )
    )


def test_mode_read_from_run_context_when_flag_omitted(tmp_path) -> None:
    # after_run path: the hook passes no --mode, so a shadow run's mode comes
    # from the run context the framework writes. This is the case that proves
    # the fix — shadow grading (would_revert) must survive without a --mode flag.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "frontend"}, [{"original": "abc123", "revertPr": None}])
    _seed_run_context(tmp, "shadow")

    out = _run(module, tmp_path)  # NB: no --mode flag

    assert out["mode"] == "shadow"
    assert out["action"] == "revert"
    assert out["reverted_count"] == 0


def test_absent_mode_defaults_to_production(tmp_path) -> None:
    # Default-mode run: no --mode flag and no run-context mode -> production, so
    # a candidate with no PR is no_action (NOT misclassified as a dry-run).
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "frontend"}, [{"original": "abc123", "revertPr": None}])
    # no run-context.json written

    out = _run(module, tmp_path)  # NB: no --mode flag

    assert out["mode"] == "production"
    assert out["action"] == "no_action"


def test_explicit_mode_flag_overrides_run_context(tmp_path) -> None:
    # Backward-compat: an explicit --mode wins over run-context (and the default),
    # so every existing caller that passes --mode is unaffected.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "frontend"}, [{"original": "abc123", "revertPr": None}])
    _seed_run_context(tmp, "production")

    out = _run(module, tmp_path, "--mode", "shadow")

    assert out["mode"] == "shadow"
    assert out["action"] == "revert"


def test_pipeline_failure_recorded_as_analysis_incomplete(tmp_path) -> None:
    # S3 403 on the bisect artifact -> prepare_provided_bisect_artifacts failed,
    # should_stop skipped the rest; the after_run hook still records the outcome.
    # It must read as an infra failure, NOT a clean no-culprit verdict.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "frontend", "commit_sha": "d09aa4d7"}, reverts=None)
    _seed_run_context(
        tmp,
        "production",
        results={
            "resolve_repos": {"success": True},
            "prepare_provided_bisect_artifacts": {
                "success": False,
                "error": (
                    "Traceback (most recent call last):\n  ...\nRuntimeError: fatal "
                    "error: An error occurred (403) when calling the HeadObject "
                    "operation: Forbidden"
                ),
            },
        },
    )

    out = _run(module, tmp_path)

    assert out["action"] == "no_action"
    assert out["analysis_status"] == "incomplete"
    assert out["failure_stage"] == "prepare_provided_bisect_artifacts"
    assert "Forbidden" in out["failure_reason"]
    assert out["escalated_to_human"] is True


def test_skipped_downstream_op_is_not_blamed(tmp_path) -> None:
    # An op that genuinely fails under on_error:stop halts the run; the ops after
    # it are skipped (skipped:true, "Stopped by upstream on_error policy"). The
    # record must name the op that actually failed, not a skipped downstream one.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=None)
    (tmp / "run-context.json").write_text(
        json.dumps(
            {
                "results": {
                    "validate_data_normalization": {"success": True},
                    "flaky_jail": {
                        "success": False,
                        "error": (
                            "requested MCP tools slack:send_slack_message but only "
                            "e2e:analyze_e2e_failure are permitted by profile/CLI defaults."
                        ),
                    },
                    "build_failure_buckets": {
                        "success": False,
                        "skipped": True,
                        "error": "Stopped by upstream on_error policy",
                    },
                },
                "execution_order": [
                    "validate_data_normalization",
                    "flaky_jail",
                    "build_failure_buckets",
                ],
                "error": None,
                "halted": True,
                "inputs": {"mode": "production"},
            }
        )
    )

    out = _run(module, tmp_path)

    assert out["failure_stage"] == "flaky_jail"
    assert "slack:send_slack_message" in out["failure_reason"]
    assert out["analysis_status"] == "incomplete"
    assert out["action"] == "no_action"


def test_halted_with_no_failed_op_is_cancelled(tmp_path) -> None:
    # An external stop (timeout, kill, manual cancel) halts the run without any
    # op reporting success=False. Must not read as a clean no-culprit scan.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "frontend"}, reverts=[])
    (tmp / "run-context.json").write_text(
        json.dumps(
            {
                "results": {"resolve_repos": {"success": True}},
                "execution_order": ["resolve_repos"],
                "error": None,
                "halted": True,
                "inputs": {"mode": "production"},
            }
        )
    )

    out = _run(module, tmp_path)

    assert out["action"] == "cancelled"
    assert out["analysis_status"] == "incomplete"
    assert out["failure_stage"] is None
    assert out["escalated_to_human"] is True
    assert out["no_action_reason"] is None


def test_clean_no_culprit_is_analysis_complete(tmp_path) -> None:
    # Pipeline ran to completion, found no culprit -> complete, no failure_stage.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "frontend"}, reverts=[])
    _seed_run_context(
        tmp,
        "production",
        results={
            "resolve_repos": {"success": True},
            "prepare_provided_bisect_artifacts": {"success": True},
            "process_failure_buckets": {"success": True},
        },
    )

    out = _run(module, tmp_path)

    assert out["action"] == "no_action"
    assert out["analysis_status"] == "complete"
    assert out["failure_stage"] is None


def test_revert_not_downgraded_by_a_failed_op(tmp_path) -> None:
    # A real revert means a verdict was reached; a stray failed op must NOT
    # mark the outcome analysis_incomplete.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(
        tmp,
        {"repo_type": "backend"},
        [{"original": "abc", "revertPr": "https://github.com/Faire/backend/pull/1"}],
    )
    _seed_run_context(
        tmp,
        "production",
        results={"process_failure_buckets": {"success": False, "error": "boom"}},
    )

    out = _run(module, tmp_path)

    assert out["action"] == "revert"
    assert out["analysis_status"] == "complete"
    assert out["failure_stage"] is None


def test_smoke_inline_plan_records_revert_action_counts(tmp_path) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(
        tmp,
        {"repo_type": "frontend"},
        [
            {
                "original": "abc123",
                "revertPr": "https://github.com/Faire/frontend/pull/2",
            }
        ],
    )
    (tmp / "deduped-results.json").write_text(
        json.dumps(
            {
                "revert_commits": [{"commit_sha": "abc123"}],
                "re_jail_tests": [],
                "followups": [],
            }
        )
    )
    _seed_run_context(
        tmp,
        "production",
        results={"execute_revert_actions": {"success": True}},
    )

    out = _run(
        module,
        tmp_path,
        "--workflow-name",
        "e2e_smoke_test_culprit_finder",
    )

    assert out["workflow_name"] == "e2e_smoke_test_culprit_finder"
    assert out["action"] == "revert"
    assert out["reverted_count"] == 1
    assert out["planned_action_count"] == 1
    assert out["attempted_action_count"] == 1
    assert out["revert_pr_count"] == 1
    assert out["slack_notification_count"] == 1
    assert (
        out["reverts"][0]["revert_pr_url"] == "https://github.com/Faire/frontend/pull/2"
    )


def test_completion_summary_fields_default_to_zero(tmp_path) -> None:
    module = _load_module()
    _seed(tmp_path / "tmp", {"repo_type": "backend"}, reverts=[])

    out = _run(module, tmp_path, "--mode", "production")

    assert out["planned_action_count"] == 0
    assert out["attempted_action_count"] == 0
    assert out["revert_pr_count"] == 0
    assert out["slack_notification_count"] == 0
    assert out["re_jail_count"] == 0
    assert out["re_jail_test_count"] == 0
    assert out["re_jail_pr_count"] == 0
    assert out["non_action_count"] == 0
    assert out["non_action_counts_by_outcome"] == {}
    assert out["non_action_reasons"] == {}
    assert out["no_action_reason"] == "no_culprit_found"
    assert out["failed_action_count"] == 0


def test_completion_summary_fields_read_deduped_results_and_action_plan(
    tmp_path,
) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(
        tmp,
        {"repo_type": "frontend"},
        [
            {
                "original": "abc123",
                "revertPr": "https://github.com/Faire/frontend/pull/1",
            }
        ],
    )
    (tmp / "deduped-results.json").write_text(
        json.dumps(
            {
                "revert_commits": [{"commit_sha": "abc123"}, {"commit_sha": "def456"}],
                "re_jail_tests": [{"tests": [1, 2, 3, 4]}],
                "followups": [
                    {"action": {"type": "infra"}},
                    {"action": {"type": "no-culprit"}},
                    {"action": {"type": "no-culprit"}},
                ],
            }
        )
    )
    plan = json.loads((tmp / "revert-dispatch-plan.json").read_text())
    plan["revert_entries"].append(
        {
            "commit_sha": "def456",
            "revertPr": None,
            "samurai_task_url": None,
            "status": "failed",
        }
    )
    plan["re_jail_entries"] = [
        {
            "tests": [1, 2, 3, 4],
            "reJailPr": "https://github.com/Faire/flaky-jail/pull/1",
            "status": "completed",
        }
    ]
    (tmp / "revert-dispatch-plan.json").write_text(json.dumps(plan))

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "revert"
    assert out["planned_action_count"] == 2
    assert out["attempted_action_count"] == 2
    assert out["revert_pr_count"] == 1
    assert out["slack_notification_count"] == 1
    assert out["re_jail_count"] == 1
    assert out["re_jail_test_count"] == 4
    assert out["re_jail_pr_count"] == 1
    assert out["non_action_count"] == 3
    assert out["non_action_counts_by_outcome"] == {"infra": 1, "no-culprit": 2}
    assert out["failed_action_count"] == 1


def test_re_jail_entry_is_reported_as_re_jail_action(tmp_path) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, [])
    (tmp / "deduped-results.json").write_text(
        json.dumps({"revert_commits": [], "re_jail_tests": [{"tests": ["test"]}]})
    )
    (tmp / "revert-dispatch-plan.json").write_text(
        json.dumps(
            {
                "revert_entries": [],
                "re_jail_entries": [
                    {"tests": ["test"], "reJailPr": None, "status": "planned"}
                ],
            }
        )
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "re-jail"
    assert out["re_jail_count"] == 1


def test_completion_summary_reads_action_plan_from_artifacts_path(
    tmp_path, monkeypatch
) -> None:
    module = _load_module()
    artifacts = tmp_path / "artifacts"
    _seed(
        tmp_path / "tmp",
        {"repo_type": "backend", "artifacts_path": str(artifacts)},
        reverts=None,
    )
    artifacts.mkdir()
    (artifacts / "deduped-results.json").write_text(
        json.dumps(
            {
                "revert_commits": [{"commit_sha": "abc"}],
                "re_jail_tests": [],
                "followups": [],
            }
        )
    )
    (artifacts / "revert-dispatch-plan.json").write_text(
        json.dumps(
            {
                "revert_entries": [
                    {
                        "commit_sha": "abc",
                        "revertPr": None,
                        "samurai_task_url": None,
                        "status": "dry_run",
                    }
                ],
                "re_jail_entries": [],
            }
        )
    )

    out = _run(module, tmp_path, "--mode", "shadow")

    assert out["action"] == "revert"
    assert out["planned_action_count"] == 1
    assert out["attempted_action_count"] == 1


def _seed_followups(tmp: Path, followups: list[dict]) -> None:
    (tmp / "deduped-results.json").write_text(
        json.dumps({"revert_commits": [], "re_jail_tests": [], "followups": followups})
    )


def test_no_action_reason_is_none_when_reverted(tmp_path) -> None:
    module = _load_module()
    _seed(
        tmp_path / "tmp",
        {"repo_type": "backend"},
        [{"original": "abc", "revertPr": "https://github.com/Faire/backend/pull/1"}],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "revert"
    assert out["no_action_reason"] is None


def test_no_action_reason_no_culprit_found(tmp_path) -> None:
    module = _load_module()
    _seed(tmp_path / "tmp", {"repo_type": "backend"}, reverts=[])

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["no_action_reason"] == "no_culprit_found"
    assert out["non_action_reasons"] == {}


def test_no_action_reason_invalid_bucket_results_outranks_no_culprit_found(
    tmp_path,
) -> None:
    # Every bucket's result failed contract validation (e.g. a misnamed
    # action.commit_sha field): dedup_culprits still "succeeds" as an
    # operation, so _pipeline_failure never sees a failed op. Without this
    # reason the run collapses into the reassuring no_culprit_found, hiding
    # that a bucket actually found something and it was thrown away.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    (tmp / "deduped-results.json").write_text(
        json.dumps(
            {
                "revert_commits": [],
                "re_jail_tests": [],
                "followups": [],
                "result_count": 0,
                "invalid_result_count": 2,
            }
        )
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["no_action_reason"] == "invalid_bucket_results"
    assert out["invalid_result_count"] == 2


def test_no_action_reason_investigation_missing_outranks_no_culprit_found(
    tmp_path,
) -> None:
    # CREL-10: the inline investigation op (on_error: continue) can report
    # operation-level success even when its own investigation crashed,
    # timed out, or wrote a finding that failed contract validation --
    # prepare_inline_revert_plan.py records that on disk as
    # investigation_missing rather than raising. Without this branch a
    # swallowed investigation failure silently collapses into the
    # reassuring no_culprit_found, which is exactly the suppressed-error
    # failure mode the ticket describes.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    (tmp / "revert-dispatch-plan.json").write_text(
        json.dumps(
            {"revert_entries": [], "re_jail_entries": [], "investigation_missing": True}
        )
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["no_action_reason"] == "investigation_missing"
    assert out["investigation_missing"] is True


def test_no_action_reason_uses_dominant_followup_reason(tmp_path) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    _seed_followups(
        tmp,
        [
            {"action": {"type": "follow-up", "reason": "infra"}},
            {"action": {"type": "follow-up", "reason": "regression-unlocalized"}},
        ],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    # regression-unlocalized outranks infra in the priority order.
    assert out["no_action_reason"] == "followup_regression_unlocalized"
    assert out["non_action_reasons"] == {"infra": 1, "regression-unlocalized": 1}


def test_incomplete_investigation_outranks_other_follow_up_reasons(tmp_path) -> None:
    module = _load_module()
    action_counts = {
        "planned_action_count": 0,
        "non_action_count": 2,
        "non_action_reasons": {
            "regression-unlocalized": 1,
            "investigation-incomplete": 1,
        },
    }

    reason = module._classify_no_action_reason(
        "no_action",
        failure=None,
        action_counts=action_counts,
        reverts=[],
    )

    assert reason == "followup_investigation_incomplete"


def test_no_action_reason_followup_other_when_reason_missing(tmp_path) -> None:
    # Canary: a follow-up with no action.reason -> followup_other + empty map.
    # A high rate of this means the analysis step is omitting action.reason.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    _seed_followups(tmp, [{"action": {"type": "follow-up"}}])

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["no_action_reason"] == "followup_other"
    assert out["non_action_reasons"] == {}


def test_no_action_reason_revert_failed(tmp_path) -> None:
    module = _load_module()
    _seed(
        tmp_path / "tmp",
        {"repo_type": "backend"},
        [{"original": "abc", "revertPr": None, "status": "failed"}],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["no_action_reason"] == "revert_failed"


def test_no_action_reason_revert_blocked_not_failed_or_handled(tmp_path) -> None:
    # The guard-blocked case (the "81 blocked" population) must classify as
    # revert_blocked — NOT revert_failed (blocked counts into failed_action_count)
    # and NOT revert_already_handled (status is not resolved_*).
    module = _load_module()
    _seed(
        tmp_path / "tmp",
        {"repo_type": "backend"},
        [{"original": "abc", "revertPr": None, "status": "blocked"}],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["no_action_reason"] == "revert_blocked"


def test_no_action_reason_revert_already_handled(tmp_path) -> None:
    module = _load_module()
    _seed(
        tmp_path / "tmp",
        {"repo_type": "backend"},
        [{"original": "abc", "revertPr": None, "status": "resolved_already_reverted"}],
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["action"] == "no_action"
    assert out["no_action_reason"] == "revert_already_handled"


def test_no_action_reason_pipeline_failure(tmp_path) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "frontend"}, reverts=None)
    _seed_run_context(
        tmp,
        "production",
        results={
            "resolve_repos": {"success": True},
            "process_failure_buckets": {
                "success": False,
                "error": "RuntimeError: boom",
            },
        },
    )

    out = _run(module, tmp_path)

    assert out["analysis_status"] == "incomplete"
    assert out["no_action_reason"] == "pipeline_failure"


def test_terminal_op_failure_does_not_mark_analysis_incomplete(tmp_path) -> None:
    # Post-verdict reporting ops (notify_culprit_finder / notify_revert_actions) failing
    # must NOT downgrade the run to analysis_status=incomplete: the analysis
    # completed; only the terminal summary/post step failed.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    _seed_run_context(
        tmp,
        "production",
        results={
            "resolve_repos": {"success": True},
            "analyze_failure_bucket": {"success": True},
            "notify_culprit_finder": {
                "success": False,
                "error": "boom building summary",
            },
            "notify_revert_actions": {"success": False, "error": "slack 500"},
        },
    )

    out = _run(module, tmp_path)

    assert out["action"] == "no_action"
    assert out["analysis_status"] == "complete"
    assert out["failure_stage"] is None


def test_real_failure_still_wins_over_terminal_op_failure(tmp_path) -> None:
    # The terminal-op exclusion must not hide a genuine pre-verdict failure.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    _seed_run_context(
        tmp,
        "production",
        results={
            "process_failure_buckets": {
                "success": False,
                "error": "RuntimeError: real analysis failure",
            },
            "notify_culprit_finder": {"success": False, "error": "slack error"},
        },
    )

    out = _run(module, tmp_path)

    assert out["analysis_status"] == "incomplete"
    assert out["failure_stage"] == "process_failure_buckets"


def test_notify_culprit_finder_failure_does_not_mark_analysis_incomplete(
    tmp_path,
) -> None:
    # notify_culprit_finder is a post-verdict terminal op: a failed Slack post
    # must not downgrade the run's own analysis_status.
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    _seed_run_context(
        tmp,
        "production",
        results={
            "resolve_repos": {"success": True},
            "resolve_action_plan": {"success": True},
            "notify_culprit_finder": {"success": False, "error": "slack 500"},
        },
    )

    out = _run(module, tmp_path)

    assert out["action"] == "no_action"
    assert out["analysis_status"] == "complete"
    assert out["failure_stage"] is None


def _seed_notification(tmp: Path, *, thread_ts) -> None:
    (tmp / "notification-result.json").write_text(
        json.dumps(
            {
                "channel": "C0CH62UQGNT",
                "thread_ts": thread_ts,
            }
        )
    )


def test_notification_posted_true_when_thread_ts_present(tmp_path) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    _seed_notification(tmp, thread_ts="1731000000.000100")

    out = _run(module, tmp_path, "--mode", "production")

    assert out["notification_posted"] is True


def test_notification_posted_false_when_result_file_missing(tmp_path) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])

    out = _run(module, tmp_path, "--mode", "production")

    assert out["notification_posted"] is False


def test_notification_posted_is_null_without_a_source_thread(tmp_path) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    (tmp / "notification-result.json").write_text(
        json.dumps({"channel": None, "thread_ts": None, "no_source_thread": True})
    )

    out = _run(module, tmp_path, "--mode", "production")

    assert out["notification_posted"] is None


def test_notification_posted_is_null_in_test_mode(tmp_path) -> None:
    module = _load_module()
    tmp = tmp_path / "tmp"
    _seed(tmp, {"repo_type": "backend"}, reverts=[])
    # notify_culprit_finder's `when` skips it entirely in test mode, so no
    # result file is expected -- this must not read as a missing post.

    out = _run(module, tmp_path, "--mode", "test")

    assert out["notification_posted"] is None


def _seed_revert(tmp_path) -> None:
    _seed(
        tmp_path / "tmp",
        {
            "repo_type": "backend",
            "e2e_project": "retailer-e2e",
            # The corpus destination is derived from this.
            "artifacts_s3_path": "s3://faire-e2e-data/backend/abc123/retailer-e2e",
        },
        [
            {
                "original": "9d208e99",
                "revertPr": "https://github.com/Faire/backend/pull/272031",
            }
        ],
    )


def test_eval_upload_leaves_no_trace_in_the_record(tmp_path, monkeypatch) -> None:
    # The upload adds no fields to the outcome record, whether it uploads or
    # fails. A local --artifacts-s3-path still uploads, to the default bucket.
    module = _load_module()

    def _boom(local, dest):
        raise RuntimeError(
            "aws s3 cp exited 1: An error occurred (AccessDenied) when calling "
            "the PutObject operation"
        )

    statuses = []
    monkeypatch.setattr(
        module.upload_eval_fixture,
        "_report",
        lambda status, outcome, error=None, reason=None: statuses.append(status)
        or status,
    )

    cases = (
        ("ok-local", "./tmp/artifacts", None),
        ("ok-s3", "s3://faire-e2e-data/backend/abc123/retailer-e2e", None),
        ("fail", "s3://faire-e2e-data/backend/abc123/retailer-e2e", _boom),
    )
    for label, artifacts, cp in cases:
        monkeypatch.setattr(
            module.upload_eval_fixture,
            "_aws_cp_upload",
            cp or (lambda local, dest: None),
        )
        workspace = tmp_path / f"ws-{label}"
        _seed_revert(workspace)

        # _run asserts exit code 0: an upload failure does not fail the hook.
        out = _run(
            module, workspace, "--mode", "production", "--artifacts-s3-path", artifacts
        )

        assert "eval_upload" not in out, label
        assert "eval_upload_error" not in out, label
        assert out["action"] == "revert", label  # the run's verdict is untouched

    # All three branches were actually taken.
    assert statuses == [
        module.upload_eval_fixture.UPLOAD_OK,
        module.upload_eval_fixture.UPLOAD_OK,
        module.upload_eval_fixture.UPLOAD_FAILED,
    ]


def test_records_a_run_that_died_before_repo_resolution(tmp_path, monkeypatch) -> None:
    # No repo-resolution.json, so the destination comes from the hook's CLI arg.
    module = _load_module()
    uploaded: dict = {}
    monkeypatch.setattr(
        module.upload_eval_fixture,
        "_aws_cp_upload",
        lambda local, dest: uploaded.update(dest=dest),
    )
    (tmp_path / "tmp").mkdir(parents=True)

    out = _run(
        module,
        tmp_path,
        "--mode",
        "production",
        "--artifacts-s3-path",
        "s3://faire-e2e-data/backend/abc123/retailer-e2e",
    )

    assert out["commit_sha"] is None  # nothing was resolved
    assert uploaded["dest"].startswith("s3://faire-e2e-data/samurai-evals/")


def test_uploads_the_file_verbatim_and_writes_it_once(tmp_path, monkeypatch) -> None:
    # The corpus object is byte-for-byte the artifact the generator wrote.
    module = _load_module()
    monkeypatch.setenv("SAMURAI_EVAL_S3_PREFIX", "s3://bucket/samurai-evals")
    uploaded: dict = {}

    def _fake_cp(local, dest):
        uploaded["dest"] = dest
        uploaded["bytes"] = Path(local).read_bytes()

    monkeypatch.setattr(module.upload_eval_fixture, "_aws_cp_upload", _fake_cp)
    _seed_revert(tmp_path)

    out = _run(module, tmp_path, "--mode", "production")

    on_disk = (tmp_path / "tmp" / module.FINAL_RUN_OUTCOME).read_bytes()
    assert uploaded["bytes"] == on_disk
    assert json.loads(uploaded["bytes"])["action"] == out["action"]
    assert "/production/" in uploaded["dest"]


def test_previously_declined_revert_is_distinguishable_from_blocked(tmp_path) -> None:
    """A declined revert must not be filed as a generic ``revert_blocked``.

    prepare_revert_dispatch leaves the commit out of revert_entries so it is not
    counted as a revert action, which would otherwise make it indistinguishable
    from an eligibility-guard block on the dashboard.
    """
    module = _load_module()
    ws = tmp_path
    tmp = ws / "tmp"
    tmp.mkdir(parents=True, exist_ok=True)
    (tmp / "repo-resolution.json").write_text(
        json.dumps({"inputs": {"repo_type": "backend", "mode": "production"}})
    )
    (tmp / "revert-dispatch-plan.json").write_text(
        json.dumps(
            {
                "revert_entries": [],
                "re_jail_entries": [],
                "skipped_reverts": [
                    {
                        "commit_sha": "abc123",
                        "reason": "previously_declined",
                        "pr_url": "https://github.com/Faire/backend/pull/283017",
                    }
                ],
            }
        )
    )
    (tmp / "deduped-results.json").write_text(
        json.dumps(
            {
                "revert_commits": [{"commit_sha": "abc123", "confidence": "High"}],
                "re_jail_tests": [],
                "followups": [],
            }
        )
    )

    outcome = _run(module, ws, "--mode", "production")

    assert outcome["action"] == "no_action"
    assert outcome["no_action_reason"] == "revert_previously_declined"
    assert outcome["skipped_revert_count"] == 1
    assert outcome["skipped_reverts"][0]["pr_url"] == (
        "https://github.com/Faire/backend/pull/283017"
    )


def test_blocked_revert_without_skips_keeps_revert_blocked(tmp_path) -> None:
    """An eligibility-guard block still reports ``revert_blocked``."""
    module = _load_module()
    ws = tmp_path
    tmp = ws / "tmp"
    tmp.mkdir(parents=True, exist_ok=True)
    (tmp / "repo-resolution.json").write_text(
        json.dumps({"inputs": {"repo_type": "backend", "mode": "production"}})
    )
    (tmp / "revert-dispatch-plan.json").write_text(
        json.dumps({"revert_entries": [], "re_jail_entries": []})
    )
    (tmp / "deduped-results.json").write_text(
        json.dumps(
            {
                "revert_commits": [{"commit_sha": "abc123", "confidence": "High"}],
                "re_jail_tests": [],
                "followups": [],
            }
        )
    )

    outcome = _run(module, ws, "--mode", "production")

    assert outcome["no_action_reason"] == "revert_blocked"
    assert outcome["skipped_revert_count"] == 0


def test_blocked_revert_outranks_a_declined_one(tmp_path) -> None:
    """A blocked entry still needs a human, so it outranks a declined one.

    A run with both reports the actionable reason, not the settled one.
    """
    module = _load_module()
    ws = tmp_path
    tmp = ws / "tmp"
    tmp.mkdir(parents=True, exist_ok=True)
    (tmp / "repo-resolution.json").write_text(
        json.dumps({"inputs": {"repo_type": "backend", "mode": "production"}})
    )
    (tmp / "revert-dispatch-plan.json").write_text(
        json.dumps(
            {
                "revert_entries": [
                    {"commit_sha": "blocked1", "status": "blocked", "revertPr": None}
                ],
                "re_jail_entries": [],
                "skipped_reverts": [
                    {
                        "commit_sha": "declined1",
                        "reason": "previously_declined",
                        "pr_url": "https://github.com/Faire/backend/pull/283017",
                    }
                ],
            }
        )
    )
    (tmp / "deduped-results.json").write_text(
        json.dumps(
            {
                "revert_commits": [
                    {"commit_sha": "blocked1", "confidence": "High"},
                    {"commit_sha": "declined1", "confidence": "High"},
                ],
                "re_jail_tests": [],
                "followups": [],
            }
        )
    )

    outcome = _run(module, ws, "--mode", "production")

    assert outcome["no_action_reason"] == "revert_blocked"
    assert outcome["skipped_revert_count"] == 1
