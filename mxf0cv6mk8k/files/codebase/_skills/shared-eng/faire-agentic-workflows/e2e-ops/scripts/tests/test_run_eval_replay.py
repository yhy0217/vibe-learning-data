"""Unit tests for scripts/run_eval_replay.py."""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

import pytest

SCRIPT = Path(__file__).resolve().parents[1] / "run_eval_replay.py"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("run_eval_replay", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


module = _load_module()

BUCKET = "faire-us-east-1-tools2-e2e-data"
FLOW = "e2e_failure_culprit_finder_v2"
SHA = "02085c3c758dd5ec11ae3264283f5bd8eb59a161"
# A trigger_from carrying one replay's eval id, as it round-trips into the record.
TAG = "https://github.com/Faire/shared-eng/actions/runs/1?eval_id=abc123"


def _key(mode: str, stamp: str, project: str = "retailer-e2e", sha: str = SHA) -> str:
    return (
        f"samurai-evals/{FLOW}/backend/{sha}/{project}/{mode}/{stamp}/"
        "final-run-outcome.json"
    )


def _record(**overrides) -> dict:
    base = {
        "workflow_name": FLOW,
        "repo_type": "backend",
        "commit_sha": SHA,
        "e2e_project": "retailer-e2e",
        "mode": "production",
        "action": "revert",
        "analysis_status": "complete",
        "no_action_reason": None,
        "reverts": [{"culprit_sha": "abc123", "revert_pr_url": None}],
        "re_jails": [],
        "generated_at": "2026-07-28T20:56:27.532240+00:00",
    }
    base.update(overrides)
    return base


class _FakeAws:
    """Serves `aws s3 ls`/`cp <key> -` reads and `cp <file> <key>` writes."""

    def __init__(self, objects: dict[str, dict]) -> None:
        self.objects = objects
        self.calls: list[list[str]] = []

    def __call__(self, argv: list[str]) -> str:
        self.calls.append(argv)
        if argv[1] == "ls":
            prefix = argv[2][len(f"s3://{BUCKET}/") :]
            return "\n".join(
                f"2026-07-28 16:56:29  2795 {key}"
                for key in sorted(self.objects)
                if key.startswith(prefix)
            )
        if argv[1] == "cp":
            if argv[2].startswith(f"s3://{BUCKET}/"):
                key = argv[2][len(f"s3://{BUCKET}/") :]
                return json.dumps(self.objects[key])
            # Upload: argv[2] is a local path, argv[3] the s3 destination.
            dest_key = argv[3][len(f"s3://{BUCKET}/") :]
            with open(argv[2]) as handle:
                self.objects[dest_key] = json.load(handle)
            return ""
        raise AssertionError(f"unexpected aws call: {argv}")


# ---------------------------------------------------------------- key parsing


def test_parses_a_corpus_key_into_its_segments() -> None:
    parsed = module.parse_corpus_key(_key("test", "2026-07-29T09-00-00.1-00-00"))
    assert parsed["workflow_name"] == FLOW
    assert parsed["repo_type"] == "backend"
    assert parsed["commit_sha"] == SHA
    assert parsed["e2e_project"] == "retailer-e2e"
    assert parsed["mode"] == "test"


def test_rejects_keys_that_are_not_corpus_objects() -> None:
    for key in (
        "samurai-evals/flow/backend/sha/proj/production/stamp/other.json",
        "samurai-evals/flow/backend/sha/proj/production/final-run-outcome.json",
        "backend/sha/proj/failure-buckets.json",
        "",
    ):
        assert module.parse_corpus_key(key) is None


def test_input_path_reconstructs_the_artifact_layout() -> None:
    entry = module.parse_corpus_key(_key("production", "s1"))
    # The production caller passes the failure-buckets file, not its directory.
    assert module.input_artifacts_path(BUCKET, entry) == (
        f"s3://{BUCKET}/backend/{SHA}/retailer-e2e/failure-buckets.json"
    )
    # Trailing slash, or an `s3 ls` also matches sibling prefixes.
    assert module.input_prefix(entry) == (
        f"samurai-evals/{FLOW}/backend/{SHA}/retailer-e2e/"
    )


# ---------------------------------------------------------- baseline loading


def test_loads_the_named_baseline() -> None:
    key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws({key: _record()})

    chosen = module.load_baseline(BUCKET, key, run_aws=aws)

    assert chosen["entry"]["key"] == key
    assert chosen["record"]["action"] == "revert"


def test_refuses_a_key_that_is_not_a_corpus_object() -> None:
    aws = _FakeAws({})
    with pytest.raises(module.EvalError, match="not an eval-corpus key"):
        module.load_baseline(BUCKET, "backend/sha/proj/failure-buckets.json", aws)


def test_refuses_a_test_run_as_the_baseline() -> None:
    # Grading a test record against another test record measures nothing.
    key = _key("test", "2026-07-28T01-00-00")
    aws = _FakeAws({key: _record(mode="test")})
    with pytest.raises(module.EvalError, match="must be the recorded 'production'"):
        module.load_baseline(BUCKET, key, run_aws=aws)


def test_refuses_a_baseline_whose_revert_was_found_but_not_opened() -> None:
    # A test replay promotes any planned revert to action=revert, so a recorded
    # no_action-with-a-culprit can only ever grade as a divergence.
    key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws(
        {
            key: _record(
                action="no_action",
                no_action_reason="revert_blocked",
                reverts=[{"culprit_sha": "abc123", "status": "blocked"}],
            )
        }
    )
    with pytest.raises(module.EvalError, match="always grade as a divergence"):
        module.load_baseline(BUCKET, key, run_aws=aws)


def test_accepts_a_baseline_that_found_no_culprit() -> None:
    # Nothing to promote to a revert, so the decision reproduces in test mode.
    key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws(
        {
            key: _record(
                action="no_action",
                no_action_reason="no_culprit_found",
                reverts=[],
            )
        }
    )

    chosen = module.load_baseline(BUCKET, key, run_aws=aws)

    assert chosen["record"]["no_action_reason"] == "no_culprit_found"


# --------------------------------------------------------- baseline refresh


def _upload_calls(aws: _FakeAws) -> list[list[str]]:
    return [
        call
        for call in aws.calls
        if call[1] == "cp" and not call[2].startswith(f"s3://{BUCKET}/")
    ]


def test_load_baseline_returns_the_raw_body_too() -> None:
    # So a caller can refresh the baseline without a second, possibly
    # inconsistent download.
    key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws({key: _record()})

    chosen = module.load_baseline(BUCKET, key, run_aws=aws)

    assert json.loads(chosen["body"]) == _record()
    assert len(_upload_calls(aws)) == 0  # load_baseline itself never refreshes


def test_refresh_baseline_uploads_the_given_body() -> None:
    key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws({})
    body = json.dumps(_record())

    module.refresh_baseline(BUCKET, key, body, run_aws=aws)

    uploads = _upload_calls(aws)
    assert len(uploads) == 1
    assert uploads[0][3] == f"s3://{BUCKET}/{key}"
    assert aws.objects[key] == _record()


def test_refresh_baseline_never_re_downloads() -> None:
    # Re-fetching the object between load and refresh would risk PUTting
    # back something other than what was actually graded.
    key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws({key: _record()})

    module.refresh_baseline(BUCKET, key, json.dumps(_record()), run_aws=aws)

    reads = [
        c for c in aws.calls if c[1] == "cp" and c[2].startswith(f"s3://{BUCKET}/")
    ]
    assert reads == []


def test_refresh_baseline_logs_and_swallows_an_upload_failure(capsys) -> None:
    key = _key("production", "2026-07-28T01-00-00")

    def flaky_aws(argv: list[str]) -> str:
        raise module.EvalError("aws s3 cp failed: simulated failure")

    module.refresh_baseline(BUCKET, key, json.dumps(_record()), run_aws=flaky_aws)

    assert f"failed to refresh baseline {key}" in capsys.readouterr().err


def test_refresh_baseline_logs_and_swallows_a_local_file_error(
    monkeypatch, capsys
) -> None:
    # tempfile.mkstemp/os.fdopen sit outside the aws call entirely; a full
    # disk or similar must not escape as an unhandled exception either.
    key = _key("production", "2026-07-28T01-00-00")

    def broken_mkstemp(*args, **kwargs):
        raise OSError("No space left on device")

    monkeypatch.setattr(module.tempfile, "mkstemp", broken_mkstemp)

    module.refresh_baseline(BUCKET, key, json.dumps(_record()), run_aws=_FakeAws({}))

    assert f"failed to refresh baseline {key}" in capsys.readouterr().err


def test_main_refreshes_the_baseline_for_a_real_run(monkeypatch, capsys) -> None:
    baseline_key = _key("production", "2026-07-28T01-00-00")
    replay_key = _key("test", "2026-07-29T10-00-00")
    aws = _FakeAws({baseline_key: _record()})
    monkeypatch.setattr(module, "_run_aws", aws)

    def _dispatch(payload, url=module.QUEUE_TASK_URL):
        tag = payload["source"]["source_context"]["trigger_from"]
        aws.objects[replay_key] = _record(mode="test", trigger_from=tag)
        return {"request_token": "smrr_x"}

    monkeypatch.setattr(module, "dispatch", _dispatch)

    assert module.main(["--bucket", BUCKET, "--baseline-key", baseline_key]) == 0

    assert len(_upload_calls(aws)) == 1


def test_main_does_not_refresh_during_dry_run(monkeypatch, capsys) -> None:
    baseline_key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws({baseline_key: _record()})
    monkeypatch.setattr(module, "_run_aws", aws)

    exit_code = module.main(
        ["--bucket", BUCKET, "--baseline-key", baseline_key, "--dry-run"]
    )

    assert exit_code == 0
    assert _upload_calls(aws) == []


# ----------------------------------------------------------------- dispatch


def test_dispatch_payload_carries_test_mode_in_prompt_and_context() -> None:
    entry = module.parse_corpus_key(_key("production", "s1"))
    artifacts = module.input_artifacts_path(BUCKET, entry)

    payload = module.build_dispatch_payload(entry, artifacts, "bk-url", "20260729T0")

    assert payload["job_type"] == "JOB_E2E_ANALYZE"
    assert payload["task_type"] == "EXECUTE"
    prompt = payload["prompt"]["prompt"]
    # The workflow only sees inputs the model lifts out of these lines.
    assert f"- mode: {module.TEST_MODE}" in prompt
    assert f"- failure_type: {module.DISPATCH_FAILURE_TYPE}" in prompt
    assert "- repo: backend" in prompt
    assert f"- commit_sha: {SHA}" in prompt
    assert "- e2e_project: retailer-e2e" in prompt
    # source_context must be wrapped in source; the endpoint requires source.
    source = payload["source"]
    assert source["source_type"] == "GITHUB"
    assert source["source_assignee_email"] == "pr-bot@faire.com"
    assert source["source_context"]["mode"] == module.TEST_MODE
    assert source["source_context"]["artifacts_s3_path"] == artifacts
    assert source["source_context"]["sha"] == SHA
    assert payload["repo"] == "backend"
    assert payload["prompt"]["permission_mode"] == "acceptEdits"
    assert module.PRODUCTION_MODE not in prompt


def test_client_driven_id_cannot_dedup_against_the_production_task() -> None:
    # Dedup is keyed on client_driven_id, so the eval's id must differ from the
    # recorded task's for the dispatch to start a run.
    entry = module.parse_corpus_key(_key("production", "s1"))
    artifacts = module.input_artifacts_path(BUCKET, entry)

    first = module.build_dispatch_payload(entry, artifacts, "bk", "20260729T090000")
    second = module.build_dispatch_payload(entry, artifacts, "bk", "20260729T100000")

    production_id = f"e2e-analyze-v2|backend|retailer-e2e|{SHA}"
    assert first["client_driven_id"] != production_id
    assert first["client_driven_id"].startswith(module.CLIENT_DRIVEN_ID_PREFIX)
    # And two replays of one baseline must not dedup against each other.
    assert first["client_driven_id"] != second["client_driven_id"]


def test_dispatch_requires_the_shared_secret(monkeypatch) -> None:
    monkeypatch.delenv(module.FAIRE_CI_SECRET_ENV, raising=False)
    with pytest.raises(module.EvalError, match=module.FAIRE_CI_SECRET_ENV):
        module.dispatch({"job_type": "JOB_E2E_ANALYZE"})


def test_tagged_trigger_from_appends_the_id_as_a_query_param() -> None:
    assert (
        module.tagged_trigger_from("https://ci/run/1", "abc")
        == "https://ci/run/1?eval_id=abc"
    )
    # A base that already has a query string gets an & separator.
    assert (
        module.tagged_trigger_from("https://ci/run/1?x=1", "abc")
        == "https://ci/run/1?x=1&eval_id=abc"
    )


# ------------------------------------------------- completion + mode guard


def test_finds_the_outcome_tagged_with_this_replays_id() -> None:
    aws = _FakeAws({_key("production", "s1"): _record()})
    entry = module.parse_corpus_key(_key("production", "s1"))
    prefix = module.input_prefix(entry)
    checked = {e["key"] for e in module.list_corpus(BUCKET, prefix, run_aws=aws)}

    assert module.find_matching_entry(BUCKET, prefix, TAG, checked, run_aws=aws) is None

    new_key = _key("test", "2026-07-29T10-00-00")
    aws.objects[new_key] = _record(mode="test", trigger_from=TAG)
    found = module.find_matching_entry(BUCKET, prefix, TAG, checked, run_aws=aws)
    assert found["entry"]["key"] == new_key
    assert found["record"]["trigger_from"] == TAG


def test_a_siblings_outcome_under_the_same_prefix_is_not_grabbed() -> None:
    # Two replays over one input share the prefix; each must grade only its own.
    aws = _FakeAws({_key("production", "s1"): _record()})
    entry = module.parse_corpus_key(_key("production", "s1"))
    prefix = module.input_prefix(entry)
    checked = {e["key"] for e in module.list_corpus(BUCKET, prefix, run_aws=aws)}

    sibling_key = _key("test", "2026-07-29T10-00-00")
    aws.objects[sibling_key] = _record(mode="test", trigger_from="other?eval_id=zzz")
    assert module.find_matching_entry(BUCKET, prefix, TAG, checked, run_aws=aws) is None

    ours_key = _key("test", "2026-07-29T10-05-00")
    aws.objects[ours_key] = _record(mode="test", trigger_from=TAG)
    found = module.find_matching_entry(BUCKET, prefix, TAG, checked, run_aws=aws)
    assert found["entry"]["key"] == ours_key


def test_a_replay_that_lost_its_mode_is_still_detected() -> None:
    # It records under the PRODUCTION segment but still carries this replay's
    # tag, so the match finds it and verify_test_record reports the lost mode.
    baseline = _key("production", "s1")
    aws = _FakeAws({baseline: _record()})
    entry = module.parse_corpus_key(baseline)
    prefix = module.input_prefix(entry)
    checked = {baseline}

    lost_mode_key = _key("production", "2026-07-29T10-00-00")
    aws.objects[lost_mode_key] = _record(mode="production", trigger_from=TAG)

    found = module.find_matching_entry(BUCKET, prefix, TAG, checked, run_aws=aws)
    assert found["entry"]["key"] == lost_mode_key


def test_verify_replay_completed_accepts_a_complete_run() -> None:
    module.verify_replay_completed(_record())  # analysis_status="complete"


def test_verify_replay_completed_rejects_an_unfinished_run() -> None:
    incomplete = _record(
        analysis_status="incomplete",
        failure_stage="resolve_repos",
        failure_reason="Script timed out after 900.0s",
    )
    with pytest.raises(module.EvalError, match="did not complete"):
        module.verify_replay_completed(incomplete)


def test_wait_times_out_when_nothing_matches() -> None:
    existing = _key("production", "s1")
    aws = _FakeAws({existing: _record()})
    clock = iter([0.0, 10.0, 20.0, 100.0])
    with pytest.raises(module.EvalError, match="did not run"):
        module.wait_for_matching_entry(
            BUCKET,
            "samurai-evals",
            TAG,
            checked={existing},
            wait_seconds=30,
            poll_seconds=0,
            run_aws=aws,
            sleep=lambda _s: None,
            monotonic=lambda: next(clock),
        )


def test_wait_reports_progress_so_a_long_step_does_not_look_hung() -> None:
    existing = _key("production", "s1")
    aws = _FakeAws({existing: _record()})
    new_key = _key("test", "2026-07-29T10-00-00")
    # Two polls past the heartbeat interval, then the record lands.
    clock = iter([0.0, 301.0, 602.0, 610.0])
    lines: list[str] = []

    def _sleep(_seconds):
        aws.objects[new_key] = _record(mode="test", trigger_from=TAG)

    module.wait_for_matching_entry(
        BUCKET,
        "samurai-evals",
        TAG,
        checked={existing},
        wait_seconds=3000,
        poll_seconds=0,
        run_aws=aws,
        sleep=_sleep,
        monotonic=lambda: next(clock),
        log=lines.append,
    )

    assert lines, "a multi-minute wait must emit progress"
    assert "still waiting" in lines[0]


def test_wait_returns_the_match_once_it_appears() -> None:
    existing = _key("production", "s1")
    aws = _FakeAws({existing: _record()})
    new_key = _key("test", "2026-07-29T10-00-00")

    def _sleep(_seconds):
        aws.objects[new_key] = _record(mode="test", trigger_from=TAG)

    match = module.wait_for_matching_entry(
        BUCKET,
        "samurai-evals",
        TAG,
        checked={existing},
        wait_seconds=300,
        poll_seconds=0,
        run_aws=aws,
        sleep=_sleep,
        monotonic=lambda: 0.0,
    )
    assert match["entry"]["key"] == new_key
    assert match["record"]["trigger_from"] == TAG


def test_a_replay_recorded_as_production_is_an_eval_error() -> None:
    # The dispatch's mode never reached the workflow, so the run is not a replay
    # and its record also polluted the production path.
    with pytest.raises(module.EvalError, match="did not reach the workflow"):
        module.verify_test_record(_record(mode="production"))
    with pytest.raises(module.EvalError):
        module.verify_test_record(_record(mode=None))
    module.verify_test_record(_record(mode="test"))  # no raise


# -------------------------------------------------------------------- grading


def test_grades_a_faithful_replay_as_passing() -> None:
    baseline = _record(mode="production")
    # Same decision; only mode and the volatile fields differ.
    candidate = _record(
        mode="test",
        generated_at="2026-07-29T10:00:00+00:00",
        reverts=[{"culprit_sha": "abc123", "revert_pr_url": None}],
    )

    result = module.grade(baseline, candidate)

    assert result["passed"] is True, result
    assert result["flow"] == FLOW


def test_grades_a_diverged_replay_as_failing() -> None:
    baseline = _record(action="revert")
    candidate = _record(
        mode="test", action="no_action", no_action_reason="no_culprit_found"
    )

    result = module.grade(baseline, candidate)

    assert result["passed"] is False


# ----------------------------------------------------------------------- main


def test_dry_run_prints_the_payload_without_dispatching(monkeypatch, capsys) -> None:
    baseline_key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws({baseline_key: _record()})
    monkeypatch.setattr(module, "_run_aws", aws)

    def _no_dispatch(*args, **kwargs):
        raise AssertionError("dry run must not dispatch")

    monkeypatch.setattr(module, "dispatch", _no_dispatch)

    exit_code = module.main(
        ["--bucket", BUCKET, "--baseline-key", baseline_key, "--dry-run"]
    )

    assert exit_code == 0
    report = json.loads(capsys.readouterr().out)
    assert report["status"] == "dry_run"
    assert report["baseline_key"] == baseline_key
    payload = report["dispatch_payload"]
    assert payload["source"]["source_context"]["mode"] == module.TEST_MODE


def test_main_runs_the_whole_loop_and_grades(monkeypatch, capsys) -> None:
    baseline_key = _key("production", "2026-07-28T01-00-00")
    replay_key = _key("test", "2026-07-29T10-00-00")
    aws = _FakeAws({baseline_key: _record()})
    monkeypatch.setattr(module, "_run_aws", aws)

    def _dispatch(payload, url=module.QUEUE_TASK_URL):
        # The sandbox records the tagged trigger_from it was dispatched with.
        tag = payload["source"]["source_context"]["trigger_from"]
        aws.objects[replay_key] = _record(mode="test", trigger_from=tag)
        return {"request_token": "smrr_x"}

    monkeypatch.setattr(module, "dispatch", _dispatch)

    assert module.main(["--bucket", BUCKET, "--baseline-key", baseline_key]) == 0

    report = json.loads(capsys.readouterr().out)
    assert report["status"] == "graded"
    assert report["baseline_key"] == baseline_key
    assert report["replay_key"] == replay_key
    assert report["result"]["passed"] is True
    assert report["eval_id"]


def test_main_refuses_a_replay_recorded_as_production(monkeypatch, capsys) -> None:
    baseline_key = _key("production", "2026-07-28T01-00-00")
    aws = _FakeAws({baseline_key: _record()})
    monkeypatch.setattr(module, "_run_aws", aws)

    def _dispatch(payload, url=module.QUEUE_TASK_URL):
        # Mode never reached the workflow (records production), but trigger_from
        # did, so the match finds the record and verify_test_record rejects it.
        tag = payload["source"]["source_context"]["trigger_from"]
        aws.objects[_key("production", "2026-07-29T11-00-00")] = _record(
            mode="production", trigger_from=tag
        )
        return {}

    monkeypatch.setattr(module, "dispatch", _dispatch)

    assert module.main(["--bucket", BUCKET, "--baseline-key", baseline_key]) == 2

    report = json.loads(capsys.readouterr().out)
    assert report["status"] == "eval_error"
    assert "did not reach the workflow" in report["error"]


def test_main_reports_an_eval_error_without_raising(monkeypatch, capsys) -> None:
    monkeypatch.setattr(module, "_run_aws", _FakeAws({}))

    exit_code = module.main(
        ["--bucket", BUCKET, "--baseline-key", "not/a/corpus/key", "--dry-run"]
    )

    assert exit_code == 2
    report = json.loads(capsys.readouterr().out)
    assert report["status"] == "eval_error"
    assert "not an eval-corpus key" in report["error"]


# ------------------------------------------------------------------ test mode


def test_the_dispatched_mode_can_never_take_an_action() -> None:
    # The safety property of the mode this eval dispatches: every script that
    # gates on mode treats it as a dry run.
    import workflow_inputs

    assert module.TEST_MODE in workflow_inputs.DRY_RUN_MODES
    assert module.TEST_MODE != workflow_inputs.PRODUCTION_MODE
