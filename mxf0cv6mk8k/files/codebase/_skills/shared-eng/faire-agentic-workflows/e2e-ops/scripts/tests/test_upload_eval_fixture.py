"""Unit tests for scripts/upload_eval_fixture.py."""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "upload_eval_fixture.py"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("upload_eval_fixture", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


module = _load_module()

BUCKET = "s3://faire-us-east-1-tools2-e2e-data"
# Where the run read its input; the corpus bucket is derived from it.
ARTIFACTS = f"{BUCKET}/backend/bced1cb/brand-portal-e2e"
PREFIX = f"{BUCKET}/samurai-evals"


def _generator_outcome_filename() -> str:
    """Read the name from the generator so a rename there fails these tests."""
    spec = importlib.util.spec_from_file_location(
        "summarize_run_outcome", SCRIPT.parent / "summarize_run_outcome.py"
    )
    generator = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(generator)
    return generator.FINAL_RUN_OUTCOME


FINAL_RUN_OUTCOME = _generator_outcome_filename()


def _outcome(**overrides) -> dict:
    base = {
        "workflow_name": "e2e_failure_culprit_finder_v2",
        "mode": "production",
        "action": "revert",
        "analysis_status": "complete",
        "no_action_reason": None,
        # The triple identifying the input, mirroring the E2E artifact layout.
        "repo_type": "backend",
        "commit_sha": "bced1cb",
        "e2e_project": "brand-portal-e2e",
        "generated_at": "2026-07-21T22:50:46.031208+00:00",
    }
    base.update(overrides)
    return base


def _seed(tmp: Path, outcome: dict) -> Path:
    """Write the outcome file the generator would have written; return its path."""
    tmp.mkdir(parents=True, exist_ok=True)
    outcome_path = tmp / FINAL_RUN_OUTCOME
    outcome_path.write_text(json.dumps(outcome))
    return outcome_path


class _FakeRun:
    """Stand-in for subprocess.run: captures argv, returns a fixed result."""

    def __init__(self, returncode: int = 0, stderr: str = "") -> None:
        self.returncode = returncode
        self.stderr = stderr
        self.calls: list = []

    def __call__(self, argv, **kwargs):
        self.calls.append(argv)
        return type("R", (), {"returncode": self.returncode, "stderr": self.stderr})()


def _patch_aws(monkeypatch, returncode: int = 0, stderr: str = "") -> _FakeRun:
    fake = _FakeRun(returncode, stderr)
    monkeypatch.setattr(module.subprocess, "run", fake)
    return fake


def test_local_input_falls_back_to_the_default_bucket(tmp_path, monkeypatch) -> None:
    # No S3 input to colocate with -- almost always true in practice, CREL-491
    # -- still uploads, to DEFAULT_BUCKET rather than skipping.
    fake = _patch_aws(monkeypatch)
    out = _outcome()
    outcome_path = _seed(tmp_path, out)
    for local in ("", "./tmp/artifacts", "/workspace/tmp", None):
        assert module.maybe_upload(out, outcome_path, local) == module.UPLOAD_OK
    assert len(fake.calls) == 4
    for call in fake.calls:
        assert call[4].startswith(f"s3://{module.DEFAULT_BUCKET}/samurai-evals/")


def test_destination_bucket_comes_from_the_input(tmp_path, monkeypatch) -> None:
    # The corpus bucket follows the input's. Bare `faire-` paths count as S3
    # (normalize_s3_path).
    fake = _patch_aws(monkeypatch)
    out = _outcome()
    outcome_path = _seed(tmp_path, out)

    module.maybe_upload(out, outcome_path, "s3://other-bucket/backend/sha/proj")
    module.maybe_upload(out, outcome_path, "faire-us-west-2-e2e-data/backend/sha/proj")

    assert fake.calls[0][4].startswith("s3://other-bucket/samurai-evals/")
    assert fake.calls[1][4].startswith("s3://faire-us-west-2-e2e-data/samurai-evals/")


def test_key_mirrors_the_e2e_artifact_layout(tmp_path, monkeypatch) -> None:
    # <repo>/<sha>/<e2eProject> is the triple the artifact tree is keyed by, so a
    # run and its shadow replay of the same input land under one path.
    fake = _patch_aws(monkeypatch)
    out = _outcome()
    outcome_path = _seed(tmp_path, out)

    assert module.maybe_upload(out, outcome_path, ARTIFACTS) == module.UPLOAD_OK
    assert len(fake.calls) == 1
    argv = fake.calls[0]
    assert argv[:3] == ["aws", "s3", "cp"]
    # Uploads exactly the file the generator wrote.
    assert argv[3] == str(outcome_path)
    assert argv[4] == (
        f"{PREFIX}/e2e_failure_culprit_finder_v2"
        "/backend/bced1cb/brand-portal-e2e"
        "/production/2026-07-21T22-50-46.031208-00-00/final-run-outcome.json"
    )


def test_same_input_shares_the_input_prefix(tmp_path, monkeypatch) -> None:
    # Two runs over the same input agree on everything up to <mode>, so the eval
    # can list one prefix to find a baseline and its replay.
    fake = _patch_aws(monkeypatch)
    first = _outcome(generated_at="2026-07-21T22:50:46+00:00")
    module.maybe_upload(first, _seed(tmp_path, first), ARTIFACTS)
    second = _outcome(generated_at="2026-07-22T09:03:11+00:00", mode="shadow")
    module.maybe_upload(second, _seed(tmp_path, second), ARTIFACTS)

    input_prefix = (
        f"{PREFIX}/e2e_failure_culprit_finder_v2/backend/bced1cb/brand-portal-e2e/"
    )
    assert all(dest.startswith(input_prefix) for dest in (c[4] for c in fake.calls))


def test_key_has_no_characters_needing_url_escaping(tmp_path, monkeypatch) -> None:
    fake = _patch_aws(monkeypatch)
    out = _outcome()
    module.maybe_upload(out, _seed(tmp_path, out), ARTIFACTS)

    key = fake.calls[0][4][len("s3://") :]
    assert not set(key) & set(" +:")


def test_upload_is_time_bounded(tmp_path, monkeypatch) -> None:
    # The after_run hook must not hang on a stalled aws call.
    captured: dict = {}

    def _fake_run(argv, **kwargs):
        captured.update(kwargs)
        return type("R", (), {"returncode": 0, "stderr": ""})()

    monkeypatch.setattr(module.subprocess, "run", _fake_run)
    out = _outcome()
    module.maybe_upload(out, _seed(tmp_path, out), ARTIFACTS)
    assert captured["timeout"] == module._UPLOAD_TIMEOUT_SECONDS


def test_timeout_is_reported_as_a_failure(tmp_path, monkeypatch, capsys) -> None:
    def _hang(argv, **kwargs):
        raise module.subprocess.TimeoutExpired(argv, kwargs.get("timeout"))

    monkeypatch.setattr(module.subprocess, "run", _hang)
    out = _outcome()
    assert module.maybe_upload(out, _seed(tmp_path, out), ARTIFACTS) == (
        module.UPLOAD_FAILED
    )
    assert "eval corpus upload failed" in capsys.readouterr().err


def test_metric_emit_error_reaches_stderr(tmp_path, monkeypatch, capsys) -> None:
    # emit_dogstatsd_metric returns its error instead of raising.
    _patch_aws(monkeypatch)
    monkeypatch.setattr(
        module.dogstatsd_metrics,
        "emit_dogstatsd_metric",
        lambda *a, **k: "dogstatsd socket not found: /var/run/dsd.socket",
    )
    out = _outcome()
    assert module.maybe_upload(out, _seed(tmp_path, out), ARTIFACTS) == module.UPLOAD_OK
    assert "dogstatsd socket not found" in capsys.readouterr().err


def test_key_leaf_follows_the_generators_filename(tmp_path, monkeypatch) -> None:
    # The key's leaf comes from the passed-in path, so it follows a rename of the
    # generator's outcome file.
    fake = _patch_aws(monkeypatch)
    out = _outcome()
    _seed(tmp_path, out)
    renamed = tmp_path / "run-outcome-v3.json"
    renamed.write_text(json.dumps(out))

    assert module.maybe_upload(out, renamed, ARTIFACTS) == module.UPLOAD_OK
    assert fake.calls[0][3] == str(renamed)
    assert fake.calls[0][4].endswith("/run-outcome-v3.json")


def test_records_incomplete_run(tmp_path, monkeypatch) -> None:
    # A pipeline failure is recorded; it is the only durable copy of that run.
    fake = _patch_aws(monkeypatch)
    out = _outcome(
        analysis_status="incomplete",
        action="no_action",
        no_action_reason="pipeline_failure",
        failure_stage="process_failure_buckets",
    )
    outcome_path = _seed(tmp_path, out)
    assert module.maybe_upload(out, outcome_path, ARTIFACTS) == module.UPLOAD_OK
    assert len(fake.calls) == 1


def test_records_execution_failure_no_action(tmp_path, monkeypatch) -> None:
    # A production revert that was blocked/failed emits no_action, and records.
    fake = _patch_aws(monkeypatch)
    for reason in ("revert_blocked", "revert_failed", "revert_already_handled"):
        out = _outcome(action="no_action", no_action_reason=reason)
        outcome_path = _seed(tmp_path, out)
        status = module.maybe_upload(out, outcome_path, ARTIFACTS)
        assert status == module.UPLOAD_OK, reason
    assert len(fake.calls) == 3


def test_records_no_culprit_and_followup(tmp_path, monkeypatch) -> None:
    fake = _patch_aws(monkeypatch)
    for reason in ("no_culprit_found", "followup_infra", "followup_other"):
        out = _outcome(action="no_action", no_action_reason=reason)
        outcome_path = _seed(tmp_path, out)
        assert module.maybe_upload(out, outcome_path, ARTIFACTS) == module.UPLOAD_OK
    assert len(fake.calls) == 3


def test_mode_segment_separates_prod_and_shadow(tmp_path, monkeypatch) -> None:
    # Same input, different mode -> distinct keys (the compare needs both).
    fake = _patch_aws(monkeypatch)
    prod = _outcome(mode="production")
    module.maybe_upload(prod, _seed(tmp_path, prod), ARTIFACTS)
    shadow = _outcome(mode="shadow")
    module.maybe_upload(shadow, _seed(tmp_path, shadow), ARTIFACTS)

    dests = [c[4] for c in fake.calls]
    assert "/production/" in dests[0]
    assert "/shadow/" in dests[1]
    assert dests[0] != dests[1]


def test_best_effort_on_aws_failure(tmp_path, monkeypatch, capsys) -> None:
    _patch_aws(monkeypatch, returncode=1, stderr="AccessDenied")
    out = _outcome()
    outcome_path = _seed(tmp_path, out)

    assert module.maybe_upload(out, outcome_path, ARTIFACTS) == module.UPLOAD_FAILED

    captured = capsys.readouterr()
    # Detail goes to stderr; stdout carries only the JSON record.
    assert "AccessDenied" in captured.err
    assert captured.out == ""
    # Record and file unchanged.
    assert "eval_upload" not in out and "eval_upload_error" not in out
    assert json.loads(outcome_path.read_text()) == out


def test_emits_its_own_status_metric(tmp_path, monkeypatch) -> None:
    # Health rides on this module's own counter, one emit per call.
    emitted: list = []

    def _fake_emit(metric, value, metric_type, tags, **kwargs):
        emitted.append((metric, dict(tags)))
        return None

    monkeypatch.setattr(module.dogstatsd_metrics, "emit_dogstatsd_metric", _fake_emit)
    _patch_aws(monkeypatch)
    out = _outcome()
    outcome_path = _seed(tmp_path, out)

    module.maybe_upload(out, outcome_path, "./tmp/artifacts")  # local input
    module.maybe_upload(out, outcome_path, ARTIFACTS)

    assert [m for m, _ in emitted] == [module._DD_METRIC] * 2
    assert [t["status"] for _, t in emitted] == [
        module.UPLOAD_OK,
        module.UPLOAD_OK,
    ]
    assert emitted[0][1]["mode"] == "production"


def _reason_for(monkeypatch, tmp_path, *, stderr="", raises=None) -> str:
    """Run one failing upload and return the `reason` tag it emitted."""
    emitted: list = []
    monkeypatch.setattr(
        module.dogstatsd_metrics,
        "emit_dogstatsd_metric",
        lambda m, v, t, tags, **k: emitted.append(dict(tags)),
    )
    if raises is not None:

        def _boom(argv, **kwargs):
            raise raises

        monkeypatch.setattr(module.subprocess, "run", _boom)
    else:
        _patch_aws(monkeypatch, returncode=1, stderr=stderr)
    out = _outcome()
    assert module.maybe_upload(out, _seed(tmp_path, out), ARTIFACTS) == (
        module.UPLOAD_FAILED
    )
    return emitted[-1]["reason"]


# A realistic aws message: it leads with both paths, so the error code lands far
# into the string.
def _aws_stderr(code: str, project: str = "brand-portal-preorderability-e2e") -> str:
    uri = (
        "s3://faire-us-east-1-tools2-e2e-data/samurai-evals"
        f"/e2e_failure_culprit_finder_v2/backend/bced1cb/{project}"
        "/production/2026-07-21T22-50-46.031208-00-00/final-run-outcome.json"
    )
    return (
        "upload failed: /home/faire/workspace/backend/tmp/final-run-outcome.json"
        f" to {uri} An error occurred ({code}) when calling the PutObject operation"
    )


def test_error_code_is_read_past_a_long_destination(tmp_path, monkeypatch) -> None:
    # The code sits beyond the length the stderr line is truncated to, so
    # classification has to run on the untruncated message.
    assert (
        _reason_for(monkeypatch, tmp_path, stderr=_aws_stderr("AccessDenied"))
        == module.REASON_ACCESS_DENIED
    )


def test_aws_error_codes_map_to_reasons(tmp_path, monkeypatch) -> None:
    cases = {
        "AccessDenied": module.REASON_ACCESS_DENIED,
        "NoSuchBucket": module.REASON_NO_SUCH_BUCKET,
        "ExpiredToken": module.REASON_INVALID_CREDENTIALS,
        "InvalidAccessKeyId": module.REASON_INVALID_CREDENTIALS,
        "SignatureDoesNotMatch": module.REASON_INVALID_CREDENTIALS,
        "SlowDown": module.REASON_THROTTLED,
        "ServiceUnavailable": module.REASON_THROTTLED,
        # STS spelling of an expired key, and a wrong-region bucket.
        "ExpiredTokenException": module.REASON_INVALID_CREDENTIALS,
        "PermanentRedirect": module.REASON_NO_SUCH_BUCKET,
        "RequestTimeTooSkewed": module.REASON_INVALID_CREDENTIALS,
        "403": module.REASON_ACCESS_DENIED,
        "SomethingNew": module.REASON_OTHER,
    }
    for code, expected in cases.items():
        got = _reason_for(monkeypatch, tmp_path, stderr=_aws_stderr(code))
        assert got == expected, code


def test_timeout_is_not_confused_by_the_key(tmp_path, monkeypatch) -> None:
    # TimeoutExpired stringifies the argv, so the destination — including a commit
    # SHA that may contain any digits — is inside the message.
    argv = ["aws", "s3", "cp", "/tmp/o.json", "s3://b/samurai-evals/x/abc4031/y"]
    reason = _reason_for(
        monkeypatch, tmp_path, raises=module.subprocess.TimeoutExpired(argv, 30)
    )
    assert reason == module.REASON_TIMEOUT


def test_missing_aws_binary(tmp_path, monkeypatch) -> None:
    reason = _reason_for(
        monkeypatch,
        tmp_path,
        raises=FileNotFoundError(2, "No such file or directory", "aws"),
    )
    assert reason == module.REASON_AWS_MISSING


def test_credential_and_network_failures(tmp_path, monkeypatch) -> None:
    # No aws error code on these, so they fall to the text markers.
    cases = {
        "Unable to locate credentials": module.REASON_NO_CREDENTIALS,
        'Could not connect to the endpoint URL: "https://s3.amazonaws.com/"': (
            module.REASON_NETWORK
        ),
        "SSL validation failed for https://s3.amazonaws.com/ [SSL: "
        "CERTIFICATE_VERIFY_FAILED] certificate verify failed": module.REASON_NETWORK,
        'Connect timeout on endpoint URL: "https://s3.amazonaws.com/"': (
            module.REASON_NETWORK
        ),
        'Read timeout on endpoint URL: "https://s3.amazonaws.com/"': (
            module.REASON_NETWORK
        ),
        "something entirely unexpected": module.REASON_OTHER,
    }
    for stderr, expected in cases.items():
        assert _reason_for(monkeypatch, tmp_path, stderr=stderr) == expected, stderr


def test_unrecognized_code_falls_through_to_text_markers(tmp_path, monkeypatch) -> None:
    # A code we do not know must not stop classification at `other`.
    stderr = (
        "An error occurred (SomeNewCode) when calling the PutObject operation: "
        "Could not connect to the endpoint URL"
    )
    assert _reason_for(monkeypatch, tmp_path, stderr=stderr) == module.REASON_NETWORK


def test_never_raises_on_a_non_string_input_path(tmp_path, monkeypatch) -> None:
    # The after_run hook must survive a malformed artifacts path.
    _patch_aws(monkeypatch)
    out = _outcome()
    outcome_path = _seed(tmp_path, out)
    for bad in (17, ["s3://b/x"], {"a": 1}, Path("/tmp/x")):
        assert module.maybe_upload(out, outcome_path, bad) == module.UPLOAD_FAILED


def test_key_segments_cannot_escape_or_break_consumers(tmp_path, monkeypatch) -> None:
    # `..` would let a --recursive consumer write outside the tree; `?` and `#`
    # break anything building a URL from the key.
    fake = _patch_aws(monkeypatch)
    for hazard in ("..", "a?b", "a#b", "x\ny", "", "///", "a b"):
        out = _outcome(e2e_project=hazard)
        assert module.maybe_upload(out, _seed(tmp_path, out), ARTIFACTS) == (
            module.UPLOAD_OK
        )

    for dest in (call[4] for call in fake.calls):
        segments = dest[len("s3://") :].split("/")
        assert ".." not in segments
        assert "" not in segments
        assert not set(dest[len("s3://") :]) & set("?# \n+:")


def test_no_reason_tag_on_success(tmp_path, monkeypatch) -> None:
    emitted: list = []
    monkeypatch.setattr(
        module.dogstatsd_metrics,
        "emit_dogstatsd_metric",
        lambda m, v, t, tags, **k: emitted.append(dict(tags)),
    )
    _patch_aws(monkeypatch)
    out = _outcome()
    module.maybe_upload(out, _seed(tmp_path, out), ARTIFACTS)
    assert emitted[-1]["status"] == module.UPLOAD_OK
    assert emitted[-1]["reason"] is None


def test_early_failure_run_still_gets_a_distinct_key(tmp_path, monkeypatch) -> None:
    # A run that dies before repo-resolution has none of the identity triple. It
    # still records, and generated_at keeps two such runs from colliding.
    fake = _patch_aws(monkeypatch)
    keys = []
    for stamp in ("2026-07-21T22:50:46.031208+00:00", "2026-07-21T23:14:02.999+00:00"):
        out = _outcome(
            analysis_status="incomplete",
            action="no_action",
            no_action_reason="pipeline_failure",
            repo_type=None,
            commit_sha=None,
            e2e_project=None,
            mode=None,
            generated_at=stamp,
        )
        outcome_path = _seed(tmp_path, out)
        assert module.maybe_upload(out, outcome_path, ARTIFACTS) == module.UPLOAD_OK
        keys.append(fake.calls[-1][4])

    # identity triple + mode all unresolved
    assert "/unknown/unknown/unknown/unknown/" in keys[0]
    assert keys[0] != keys[1]


REPORT = (
    "e2e_culprit_finder: Follow-up only, nothing changed: regression-unlocalized\n"
    "frontend retailer-e2e abc1234 · Build: unknown\n"
    "request: https://faire.slack.com/archives/C0CH62UQGNT/p1794600000000100"
)


def _summary(**overrides) -> dict:
    base = {
        "schema_version": 1,
        "workflow_name": "e2e_failure_culprit_finder_v2",
        "generated_at": "2026-11-13T22:50:46+00:00",
        "mode": "production",
        "failure_type": "main",
        "repo": "frontend",
        "commit_sha": "abc1234",
        "e2e_project": "retailer-e2e",
        "trigger": {
            "source": "slack_automatic_notification",
            "request": "https://faire.slack.com/archives/C0CH62UQGNT/p1794600000000100",
        },
        "report": REPORT,
        "investigation_result": {
            "outcome": "follow-up",
            "actions": [
                {
                    "type": "follow-up",
                    "bucket": "checkout-place-order",
                    "result": "regression-unlocalized, nothing changed",
                }
            ],
            "steps": [
                {
                    "stage": "intake",
                    "status": "completed",
                    "result": "investigate; 1 bucket",
                },
                {
                    "stage": "investigate",
                    "status": "completed",
                    "result": "1 follow-up",
                },
                {
                    "stage": "critique_culprit_verdict",
                    "status": "skipped",
                    "result": "no revert",
                },
                {
                    "stage": "resolve_action_plan",
                    "status": "completed",
                    "result": "0 reverts",
                },
                {"stage": "execute_actions", "status": "completed", "result": "none"},
            ],
        },
    }
    base.update(overrides)
    return base


def _seed_summary(
    tmp: Path, summary: dict, name: str = module.SUMMARY_FILENAME
) -> Path:
    path = tmp / name
    path.write_text(json.dumps(summary))
    return path


def test_summary_lands_next_to_the_outcome_under_the_same_key_layout(
    tmp_path, monkeypatch, capsys
) -> None:
    fake = _patch_aws(monkeypatch)
    path = _seed_summary(tmp_path, _summary())

    assert module.main(["--summary", str(path)]) == module.EXIT_OK

    record = json.loads(capsys.readouterr().out)
    expected = (
        f"{PREFIX}/e2e_failure_culprit_finder_v2/frontend/abc1234/retailer-e2e"
        "/production/2026-11-13T22-50-46-00-00/investigation-summary.json"
    )
    assert record == {"status": module.UPLOAD_OK, "s3_uri": expected}
    assert fake.calls == [["aws", "s3", "cp", str(path), expected]]
    # The uploaded file is the one notify wrote, so the report text is unchanged.
    assert json.loads(path.read_text())["report"] == REPORT


def test_summary_that_breaks_the_contract_is_not_uploaded(
    tmp_path, monkeypatch
) -> None:
    fake = _patch_aws(monkeypatch)
    for broken in (
        {k: v for k, v in _summary().items() if k != "report"},
        _summary(trigger={"source": "slack", "request": None}),
        _summary(trigger={"source": "e2e-notifications", "request": None}),
        _summary(trigger={"source": "manual"}),
        _summary(posts=[]),
        _summary(
            investigation_result={"outcome": "recovered", "actions": [], "steps": []}
            | {"outcome": "investigate"}
        ),
        _summary(
            investigation_result={
                "outcome": "follow-up",
                "actions": [],
                "steps": [
                    {"stage": "notify", "status": "completed", "result": "posted"}
                ],
            }
        ),
        _summary(extra="field"),
        # The summary names the repository `repo`, never the outcome's `repo_type`.
        {
            **{k: v for k, v in _summary().items() if k != "repo"},
            "repo_type": "frontend",
        },
    ):
        record, code = module.upload_summary(_seed_summary(tmp_path, broken))
        assert code == module.EXIT_INVALID
        assert record["status"] == module.SUMMARY_INVALID
    record, code = module.upload_summary(
        _seed_summary(tmp_path, _summary(), name="summary.json")
    )
    assert code == module.EXIT_INVALID
    assert fake.calls == []


def test_summary_is_not_uploaded_in_mode_test(tmp_path, monkeypatch) -> None:
    fake = _patch_aws(monkeypatch)
    record, code = module.upload_summary(_seed_summary(tmp_path, _summary(mode="test")))
    assert (record, code) == ({"status": "skipped", "reason": "mode_test"}, 0)
    assert fake.calls == []


def test_summary_upload_without_credentials_fails_without_raising(
    tmp_path, monkeypatch, capsys
) -> None:
    _patch_aws(
        monkeypatch, returncode=1, stderr="fatal error: Unable to locate credentials"
    )
    path = _seed_summary(tmp_path, _summary())
    before = path.read_text()

    assert module.main(["--summary", str(path)]) == module.EXIT_UPLOAD_FAILED

    captured = capsys.readouterr()
    record = json.loads(captured.out)
    assert record["status"] == module.UPLOAD_FAILED
    assert record["reason"] == module.REASON_NO_CREDENTIALS
    assert "Unable to locate credentials" in captured.err
    # The summary, and the report it carries, are left as notify wrote them.
    assert path.read_text() == before


class _FakeHandoff:
    """Stand-in for agentic-testing's handoff.py: records the install request."""

    def __init__(self, env: dict | None = None, error: str | None = None) -> None:
        self.env, self.error, self.calls = env, error, 0

    def ensure_aws_cli(self, env: dict) -> dict:
        self.calls += 1
        if self.error:
            raise SystemExit(self.error)
        return self.env


def test_summary_upload_installs_a_missing_aws_cli_with_handoff(
    tmp_path, monkeypatch
) -> None:
    bin_dir = tmp_path / "bin"
    bin_dir.mkdir()
    installed = bin_dir / "aws"
    installed.write_text("#!/bin/sh\n")
    installed.chmod(0o755)
    handoff = _FakeHandoff(env={"PATH": str(bin_dir)})
    monkeypatch.setattr(module, "_load_handoff", lambda: handoff)
    calls = []

    def _run(argv, **kwargs):
        calls.append((argv, kwargs.get("env")))
        if len(calls) == 1:
            raise FileNotFoundError("aws")
        return type("R", (), {"returncode": 0, "stderr": ""})()

    monkeypatch.setattr(module.subprocess, "run", _run)
    record, code = module.upload_summary(_seed_summary(tmp_path, _summary()))

    assert code == module.EXIT_OK and record["status"] == module.UPLOAD_OK
    assert handoff.calls == 1
    # The retry runs the installed binary, with the PATH handoff.py returned.
    assert calls[1][0][:3] == [str(installed), "s3", "cp"]
    assert calls[1][1] == {"PATH": str(bin_dir)}


def test_summary_upload_fails_without_raising_when_the_install_fails(
    tmp_path, monkeypatch
) -> None:
    def _missing(*_args, **_kwargs):
        raise FileNotFoundError("aws")

    monkeypatch.setattr(module.subprocess, "run", _missing)
    monkeypatch.setattr(
        module,
        "_load_handoff",
        lambda: _FakeHandoff(error="handoff: cannot download aws CLI: offline"),
    )
    record, code = module.upload_summary(_seed_summary(tmp_path, _summary()))
    assert code == module.EXIT_UPLOAD_FAILED
    assert record["status"] == module.UPLOAD_FAILED
    assert record["reason"] == module.REASON_AWS_MISSING


def test_the_cli_fallback_is_agentic_testings_handoff_script() -> None:
    # Loads the real wrapper without running it: no install, no network.
    assert module.HANDOFF_SCRIPT.is_file()
    assert callable(module._load_handoff().ensure_aws_cli)


def test_summary_upload_does_not_count_on_the_outcome_upload_metric(
    tmp_path, monkeypatch
) -> None:
    # The eval_upload counter stays one per final-run-outcome.json upload.
    emitted = []
    monkeypatch.setattr(
        module.dogstatsd_metrics,
        "emit_dogstatsd_metric",
        lambda *args, **kwargs: emitted.append(args),
    )
    for returncode in (0, 1):
        _patch_aws(monkeypatch, returncode=returncode, stderr="AccessDenied")
        module.upload_summary(_seed_summary(tmp_path, _summary()))
    assert emitted == []


def test_summary_command_runs_as_notify_invokes_it(tmp_path) -> None:
    # notify runs the file directly with python3; an invalid summary never reaches aws.
    import subprocess

    path = _seed_summary(tmp_path, {"schema_version": 1})
    result = subprocess.run(  # nosec B603 - fixed argv, test only
        [sys.executable, str(SCRIPT), "--summary", str(path)],
        capture_output=True,
        text=True,
        check=False,
    )
    assert result.returncode == module.EXIT_INVALID
    assert json.loads(result.stdout)["status"] == module.SUMMARY_INVALID


def test_summary_without_a_repository_name_keys_it_as_unknown(
    tmp_path, monkeypatch
) -> None:
    fake = _patch_aws(monkeypatch)
    record, code = module.upload_summary(_seed_summary(tmp_path, _summary(repo="")))
    assert code == module.EXIT_OK
    assert (
        "/e2e_failure_culprit_finder_v2/unknown/abc1234/retailer-e2e/"
        in record["s3_uri"]
    )
    assert fake.calls[0][4] == record["s3_uri"]


def test_summary_accepts_every_trigger_source_and_final_outcome(
    tmp_path, monkeypatch
) -> None:
    _patch_aws(monkeypatch)
    for source in ("ci", "slack_automatic_notification", "slack_user_input", "manual"):
        trigger = {"source": source, "request": None}
        _, code = module.upload_summary(
            _seed_summary(tmp_path, _summary(trigger=trigger))
        )
        assert code == module.EXIT_OK, source
    for outcome in ("recovered", "no-real-failures", "error"):
        result = {"outcome": outcome, "actions": [], "steps": []}
        _, code = module.upload_summary(
            _seed_summary(tmp_path, _summary(investigation_result=result))
        )
        assert code == module.EXIT_OK, outcome
