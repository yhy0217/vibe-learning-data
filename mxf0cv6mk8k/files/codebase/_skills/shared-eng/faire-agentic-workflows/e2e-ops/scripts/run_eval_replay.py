#!/usr/bin/env python3
"""Replay a recorded production run in test mode and grade the result.

The loop, end to end:

1. Read the curated baseline: a recorded PRODUCTION outcome in the S3 eval
   corpus, named by its key.
2. Reconstruct that run's input path. The corpus is keyed
   ``<workflow>/<repo>/<sha>/<project>/<mode>/<generated_at>/`` and the E2E
   artifacts live at ``s3://<bucket>/<repo>/<sha>/<project>/``, so the same three
   segments name the input.
3. Dispatch the culprit finder over that input with ``mode=test``, building the
   same ``queue-task`` request the production caller builds (frontend
   ``culpritFinderSamurai.ts``) with the mode flipped and a distinct
   ``client_driven_id``.
4. Wait for the outcome carrying this replay's own id under the input's corpus
   prefix. The dispatch tags ``trigger_from`` with a per-replay id that
   round-trips into the record, so concurrent replays over one input each grade
   the outcome their own dispatch produced, never a sibling's or a straggler's.
5. Check that the matched record is a test run, then grade it against the
   production record.

A completed grading exits 0, pass or fail, and carries the verdict in the JSON
report. Only a broken eval exits non-zero.

Steps 4 and 5 are separate. ``mode`` reaches the workflow only when the sandbox
model copies the ``- mode: test`` line out of the prompt into its tool call; a
run that loses it records itself as ``production``, under the production segment
of the baseline's own prefix. The id match still finds that record, and step 5
reports a dispatch whose mode did not take effect.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess  # nosec B404 - fixed aws argv, no shell.
import sys
import tempfile
import time
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from compare_run_outcome import grade  # noqa: E402
from summarize_run_outcome import FINAL_RUN_OUTCOME  # noqa: E402
from upload_eval_fixture import EVAL_PREFIX  # noqa: E402

QUEUE_TASK_URL = "https://agent-dojo.faire.team/api/samurai/jobs/queue-task"
FAIRE_CI_SECRET_ENV = (
    "FAIRE_CI_SECRET"  # noqa: S105 # nosec B105 - env var name, not a secret value
)
from workflow_inputs import PRODUCTION_MODE, TEST_MODE  # noqa: E402

# Corpus baselines are still keyed by the workflow name recorded when they
# were captured. Only v2-shaped (main failure_type) baselines are replayable
# here -- smoke's inputs are primary_repo and suite, a different prompt shape.
SUPPORTED_WORKFLOW = "e2e_failure_culprit_finder_v2"

# The live registered workflow every replay actually dispatches against,
# regardless of which name a baseline was historically recorded under.
DISPATCH_WORKFLOW = "e2e_culprit_finder"
DISPATCH_FAILURE_TYPE = "main"

# The workflow reads its input from this file under the artifacts path. The
# production caller passes the full path.
FAILURE_BUCKETS = "failure-buckets.json"

# Task dedup is keyed on client_driven_id, so the eval carries its own prefix,
# distinct from production's `e2e-analyze-v2|...`.
CLIENT_DRIVEN_ID_PREFIX = "e2e-eval-test"

EVAL_ID_PARAM = "eval_id"

# The two graded `action` values, from summarize_run_outcome.build_outcome.
NO_ACTION = "no_action"

# analysis_status of a run that finished; anything else is an unfinished replay.
ANALYSIS_COMPLETE = "complete"

# Interval between progress lines while waiting for a replay's outcome.
_HEARTBEAT_SECONDS = 5 * 60

_AWS_TIMEOUT_SECONDS = 60
_DISPATCH_TIMEOUT_SECONDS = 30
_DEFAULT_WAIT_SECONDS = 45 * 60
_DEFAULT_POLL_SECONDS = 30


class EvalError(RuntimeError):
    """A problem with the eval itself, as distinct from a failed comparison."""


def _log(message: str) -> None:
    """Progress line on stderr, keeping stdout a clean JSON document."""
    print(message, file=sys.stderr, flush=True)


def parse_corpus_key(key: str) -> dict | None:
    """Split a corpus key into its segments, or None if it isn't one."""
    parts = key.split("/")
    if len(parts) != 8 or parts[0] != EVAL_PREFIX or parts[7] != FINAL_RUN_OUTCOME:
        return None
    return {
        "key": key,
        "workflow_name": parts[1],
        "repo_type": parts[2],
        "commit_sha": parts[3],
        "e2e_project": parts[4],
        "mode": parts[5],
        "generated_at": parts[6],
    }


def input_prefix(entry: dict) -> str:
    """Corpus prefix shared by every run over this entry's input.

    Ends in a slash, so an ``s3 ls`` on it matches only this input's records and
    not sibling prefixes sharing these segments.
    """
    return (
        "/".join(
            [
                EVAL_PREFIX,
                entry["workflow_name"],
                entry["repo_type"],
                entry["commit_sha"],
                entry["e2e_project"],
            ]
        )
        + "/"
    )


def input_artifacts_path(bucket: str, entry: dict) -> str:
    """The failure-buckets path this run read, per the E2E artifact layout."""
    return (
        f"s3://{bucket}/{entry['repo_type']}/{entry['commit_sha']}"
        f"/{entry['e2e_project']}/{FAILURE_BUCKETS}"
    )


def _run_aws(argv: list[str]) -> str:
    try:
        result = subprocess.run(  # nosec B603 B607 - fixed argv, no shell
            ["aws", *argv],
            capture_output=True,
            text=True,
            check=False,
            timeout=_AWS_TIMEOUT_SECONDS,
        )
    except subprocess.TimeoutExpired as exc:
        raise EvalError(
            f"aws {argv[0]} timed out after {_AWS_TIMEOUT_SECONDS}s"
        ) from exc
    except FileNotFoundError as exc:
        raise EvalError("aws is not on PATH") from exc
    if result.returncode != 0:
        raise EvalError(f"aws {argv[0]} failed: {result.stderr.strip()[:400]}")
    return result.stdout


def list_corpus(bucket: str, prefix: str, run_aws=None) -> list[dict]:
    """Every parseable corpus entry under ``prefix``, oldest first."""
    run_aws = run_aws or _run_aws
    output = run_aws(["s3", "ls", f"s3://{bucket}/{prefix}", "--recursive"])
    entries = []
    for line in output.splitlines():
        fields = line.split()
        if not fields:
            continue
        parsed = parse_corpus_key(fields[-1])
        if parsed:
            entries.append(parsed)
    return sorted(entries, key=lambda e: e["generated_at"])


def _parse_record(key: str, body: str) -> dict:
    try:
        record = json.loads(body)
    except ValueError as exc:
        raise EvalError(f"{key} is not JSON: {exc}") from exc
    if not isinstance(record, dict):
        raise EvalError(f"{key} does not contain an object")
    return record


def read_record(bucket: str, key: str, run_aws=None) -> dict:
    """Fetch and parse one corpus object."""
    run_aws = run_aws or _run_aws
    body = run_aws(["s3", "cp", f"s3://{bucket}/{key}", "-"])
    return _parse_record(key, body)


def verify_replayable_decision(record: dict) -> None:
    """Refuse a baseline whose decision a test replay cannot reproduce.

    Rejected: a recorded ``no_action`` that names a culprit. Outside production
    ``summarize_run_outcome.build_outcome`` reports any planned revert as
    ``revert``, so such a baseline differs from its replay on ``action`` and
    ``no_action_reason``, both graded scalars.

    Accepted: a recorded ``revert``, and a record with no reverts. Neither
    depends on the culprit's later history — the revert skill's stage 4 looks up
    an existing revert only in production, and the graded revert identity is the
    culprit SHA alone once the pull request URL and entry status are dropped.
    """
    if record.get("action") == NO_ACTION and record.get("reverts"):
        raise EvalError(
            f"baseline recorded {NO_ACTION!r} with a culprit already found "
            f"({record.get('no_action_reason')!r}): a {TEST_MODE!r} replay "
            f"reports every planned revert as 'revert', so this case would "
            "always grade as a divergence. Replayable baselines are those whose "
            "recorded action is 'revert', and those with no reverts at all"
        )


def refresh_baseline(bucket: str, key: str, body: str, run_aws=None) -> None:
    """Re-upload the baseline's own bytes to reset its retention clock.

    Takes the body the caller already downloaded and validated, rather than
    fetching it again, so a concurrent write landing between two separate
    GETs can never PUT back something other than what was actually graded.
    A same-key S3-to-S3 copy would need a metadata change anyway (the API
    refuses a no-op self-copy), hence a real re-upload instead.

    Best-effort: every failure, including a local temp-file error, is caught
    and logged, never raised. Swallowing silently would mean a permanently
    broken refresh lets every case quietly age out under the bucket's
    retention policy (CREL-491) with the eval still reporting green.
    """
    run_aws = run_aws or _run_aws
    path = None
    try:
        fd, path = tempfile.mkstemp(suffix=".json")
        with os.fdopen(fd, "w") as handle:
            handle.write(body)
        run_aws(["s3", "cp", path, f"s3://{bucket}/{key}"])
    except Exception as exc:  # noqa: BLE001 - best-effort; must never fail the eval
        _log(f"failed to refresh baseline {key}: {exc}")
    finally:
        if path:
            Path(path).unlink(missing_ok=True)


def load_baseline(bucket: str, key: str, run_aws=None) -> dict:
    """Read the curated baseline named by ``key``.

    Returns ``{"entry": ..., "record": ..., "body": ...}``. The case is named
    by the caller, since which run is known-good is a human judgement; this
    checks only that the named key is one the eval can replay. ``body`` is the
    raw bytes behind ``record``, for a caller that wants to refresh the
    baseline without a second, possibly-inconsistent download.
    """
    run_aws = run_aws or _run_aws
    entry = parse_corpus_key(key)
    if entry is None:
        raise EvalError(f"{key!r} is not an eval-corpus key")
    if entry["mode"] != PRODUCTION_MODE:
        raise EvalError(
            f"baseline is a {entry['mode']!r} run; a baseline must be the "
            f"recorded {PRODUCTION_MODE!r} run being replayed"
        )
    if entry["workflow_name"] != SUPPORTED_WORKFLOW:
        raise EvalError(
            f"baseline is a {entry['workflow_name']!r} run; only "
            f"{SUPPORTED_WORKFLOW!r} baselines can be replayed, because the "
            "dispatch prompt carries that flow's inputs"
        )
    body = run_aws(["s3", "cp", f"s3://{bucket}/{key}", "-"])
    record = _parse_record(key, body)
    verify_replayable_decision(record)
    return {"entry": entry, "record": record, "body": body}


def tagged_trigger_from(trigger_from: str, eval_id: str) -> str:
    """``trigger_from`` with a per-replay ``eval_id`` appended as a query parameter.

    ``eval_id`` round-trips into the outcome record's ``trigger_from``, so a
    replay recognises the outcome its own dispatch produced. A query parameter
    keeps the value a working link.
    """
    separator = "&" if "?" in trigger_from else "?"
    return f"{trigger_from}{separator}{EVAL_ID_PARAM}={eval_id}"


def build_dispatch_payload(
    entry: dict, artifacts_s3_path: str, trigger_from: str, stamp: str
) -> dict:
    """Queue-task request replaying this input in test mode.

    Matches the production caller (frontend ``culpritFinderSamurai.ts``): the
    workflow's inputs travel as ``- key: value`` lines in the prompt text,
    ``source_context`` repeats them, and ``source`` wraps that — the endpoint
    rejects a request without ``source``.
    """
    sha = entry["commit_sha"]
    repo_type = entry["repo_type"]
    project = entry["e2e_project"]
    prompt = "\n".join(
        [
            f"Run profile {DISPATCH_WORKFLOW}.",
            "Data:",
            f"- failure_type: {DISPATCH_FAILURE_TYPE}",
            f"- commit_sha: {sha}",
            f"- repo: {repo_type}",
            f"- e2e_project: {project}",
            f"- trigger_from: {trigger_from}",
            f"- mode: {TEST_MODE}",
        ]
    )
    return {
        "job_type": "JOB_E2E_ANALYZE",
        "task_type": "EXECUTE",
        "prompt": {"prompt": prompt, "permission_mode": "acceptEdits"},
        "source": {
            "source_type": "GITHUB",
            "source_assignee_email": "pr-bot@faire.com",
            "source_context": {
                "sha": sha,
                "repo_type": repo_type,
                "e2e_project": project,
                "artifacts_s3_path": artifacts_s3_path,
                "trigger_from": trigger_from,
                "profile_name": DISPATCH_WORKFLOW,
                "agent_name": DISPATCH_WORKFLOW,
                "failure_type": DISPATCH_FAILURE_TYPE,
                "mode": TEST_MODE,
            },
        },
        "repo": repo_type,
        # Stamped so repeated replays of one baseline don't dedup against each
        # other either.
        "client_driven_id": "|".join(
            [CLIENT_DRIVEN_ID_PREFIX, repo_type, project, sha, stamp]
        ),
    }


def dispatch(payload: dict) -> dict:
    """POST the queue-task request with the shared FAIRE_CI secret."""
    secret = os.environ.get(FAIRE_CI_SECRET_ENV)
    if not secret:
        raise EvalError(f"{FAIRE_CI_SECRET_ENV} is not set")
    request = urllib.request.Request(  # nosec B310 - fixed https URL
        QUEUE_TASK_URL,
        data=json.dumps(payload).encode(),
        headers={
            "Content-Type": "application/json",
            "X-IF-EXTERNAL-SERVICE": f"FAIRE_CI={secret}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(  # nosec B310 - fixed https URL
            request, timeout=_DISPATCH_TIMEOUT_SECONDS
        ) as response:
            body = response.read().decode()
    except urllib.error.HTTPError as exc:
        # The response body names the reason, e.g. a missing required field; the
        # status line alone is just "HTTP Error 400: Bad Request".
        detail = exc.read().decode(errors="replace")[:400] if exc.fp else ""
        raise EvalError(f"queue-task rejected the request: {exc} {detail}") from exc
    except (urllib.error.URLError, TimeoutError) as exc:
        raise EvalError(f"queue-task dispatch failed: {exc}") from exc
    try:
        return json.loads(body) if body else {}
    except ValueError:
        return {"raw": body[:400]}


def find_matching_entry(
    bucket: str,
    prefix: str,
    trigger_from: str,
    checked: set[str],
    run_aws=None,
) -> dict | None:
    """The corpus entry under ``prefix`` whose record carries ``trigger_from``.

    Reads each object not already in ``checked`` and compares its
    ``trigger_from`` to this replay's tagged value. A non-matching record — a
    sibling replay's, or a straggler from another run sharing the prefix — is
    added to ``checked`` so it is not re-read. Mode is not filtered: a replay
    that lost its mode still carries this trigger_from, so it matches here and
    ``verify_test_record`` reports it. Returns ``{"entry": ..., "record": ...}``
    or ``None``.
    """
    for entry in list_corpus(bucket, prefix, run_aws=run_aws):
        if entry["key"] in checked:
            continue
        record = read_record(bucket, entry["key"], run_aws=run_aws)
        if record.get("trigger_from") == trigger_from:
            return {"entry": entry, "record": record}
        checked.add(entry["key"])
    return None


def wait_for_matching_entry(
    bucket: str,
    prefix: str,
    trigger_from: str,
    checked: set[str],
    wait_seconds: int = _DEFAULT_WAIT_SECONDS,
    poll_seconds: int = _DEFAULT_POLL_SECONDS,
    run_aws=None,
    sleep=None,
    monotonic=None,
    log=None,
) -> dict:
    """Poll the corpus until the outcome tagged with ``trigger_from`` appears.

    Raises ``EvalError`` on timeout. The upload is best-effort, so a run whose
    upload was rejected is indistinguishable from here from one that never ran,
    and the message covers both alongside a run still in progress.
    """
    sleep = sleep or time.sleep
    monotonic = monotonic or time.monotonic
    log = log or _log
    start = monotonic()
    deadline = start + wait_seconds
    next_heartbeat = _HEARTBEAT_SECONDS
    while True:
        found = find_matching_entry(
            bucket, prefix, trigger_from, checked, run_aws=run_aws
        )
        if found:
            return found
        now = monotonic()
        elapsed = now - start
        if now >= deadline:
            raise EvalError(
                f"no outcome tagged {trigger_from!r} under {prefix} within "
                f"{wait_seconds}s: the replay did not run, is still running, or "
                "its upload was rejected"
            )
        if elapsed >= next_heartbeat:
            log(f"still waiting for the replay's outcome ({int(elapsed)}s elapsed)")
            next_heartbeat += _HEARTBEAT_SECONDS
        sleep(poll_seconds)


def verify_test_record(record: dict) -> None:
    """Refuse a record that is not actually from a test run.

    ``mode`` survives only if the sandbox model copied it out of the prompt. A
    run that lost it reports production, which means the dispatch did not take
    effect: it is not a replay, and it also wrote a spurious production record
    into the baseline's own prefix.
    """
    mode = record.get("mode")
    if mode != TEST_MODE:
        raise EvalError(
            f"replay recorded mode={mode!r}, not {TEST_MODE!r}: the dispatch's "
            "mode did not reach the workflow, so this is not a test replay, and "
            "it added a spurious record under the production prefix"
        )


def verify_replay_completed(record: dict) -> None:
    """Refuse a replay that did not finish its analysis.

    An incomplete run's decision is not the finder's real decision, so grading
    it against a complete baseline reports a divergence that says nothing about
    the finder.
    """
    status = record.get("analysis_status")
    if status != ANALYSIS_COMPLETE:
        raise EvalError(
            f"replay did not complete (analysis_status={status!r}, "
            f"stage={record.get('failure_stage')!r}, "
            f"reason={record.get('failure_reason')!r}): the finder hit an "
            "unfinished/infra state, so the run is uninformative, not a divergence"
        )


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Replay a recorded production run in test mode and grade it."
    )
    parser.add_argument("--bucket", required=True, help="E2E data bucket.")
    parser.add_argument(
        "--baseline-key",
        required=True,
        help="Corpus key of the curated production run to replay, e.g. "
        "samurai-evals/<flow>/<repo>/<sha>/<project>/production/<stamp>/"
        "final-run-outcome.json",
    )
    parser.add_argument(
        "--trigger-from",
        default=os.environ.get("BUILDKITE_BUILD_URL", "samurai-regression-eval"),
        help="Recorded as the run's origin, and rendered in the flow's Slack "
        "summary — set it so an eval replay is attributable.",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Print the dispatch payload for the named baseline without sending it.",
    )
    parser.add_argument(
        "--wait-seconds",
        type=int,
        default=_DEFAULT_WAIT_SECONDS,
        help="How long to wait for the replay to record its outcome.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = _parse_args(argv)
    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S")
    eval_id = uuid.uuid4().hex
    trigger_from = tagged_trigger_from(args.trigger_from, eval_id)
    try:
        chosen = load_baseline(args.bucket, args.baseline_key)
        artifacts_s3_path = input_artifacts_path(args.bucket, chosen["entry"])
        payload = build_dispatch_payload(
            chosen["entry"], artifacts_s3_path, trigger_from, stamp
        )
    except EvalError as exc:
        print(json.dumps({"status": "eval_error", "error": str(exc)}, indent=2))
        return 2

    report = {
        "baseline_key": chosen["entry"]["key"],
        "artifacts_s3_path": artifacts_s3_path,
        "eval_id": eval_id,
    }
    if args.dry_run:
        report["status"] = "dry_run"
        report["dispatch_payload"] = payload
        print(json.dumps(report, indent=2))
        return 0

    # Refresh only a real run's baseline: dry-run promises to print the
    # dispatch payload without sending anything, and a PUT to the live
    # corpus is a side effect that breaks that promise.
    refresh_baseline(args.bucket, chosen["entry"]["key"], chosen["body"])

    prefix = input_prefix(chosen["entry"])
    try:
        checked = {e["key"] for e in list_corpus(args.bucket, prefix)}
        _log(f"replaying {chosen['entry']['key']}")
        report["dispatch"] = dispatch(payload)
        _log(
            f"dispatched; waiting up to {args.wait_seconds}s for the outcome "
            f"tagged {eval_id} under {prefix}"
        )
        match = wait_for_matching_entry(
            args.bucket, prefix, trigger_from, checked, wait_seconds=args.wait_seconds
        )
        _log(f"outcome recorded at {match['entry']['key']}")
        report["replay_key"] = match["entry"]["key"]
        candidate = match["record"]
        verify_test_record(candidate)
        verify_replay_completed(candidate)
    except EvalError as exc:
        report.update(status="eval_error", error=str(exc))
        print(json.dumps(report, indent=2))
        return 2

    report["status"] = "graded"
    report["result"] = grade(chosen["record"], candidate)
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
