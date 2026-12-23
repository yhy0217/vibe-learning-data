#!/usr/bin/env python3
"""Copies a run's ``final-run-outcome.json`` to the S3 eval corpus.

Called by ``summarize_run_outcome.py``'s after_run hook once the outcome file is
written. The corpus is what the regression harness replays a curated input
against and grades (see ``compare_run_outcome.py``).

The orchestrator's ``notify`` stage also runs this file as a command
(``--summary <artifacts_path>/investigation-summary.json``) in both CI and the
factory. That validates the summary against
``contracts/investigation-summary.schema.json`` and copies it under the same key
layout. Replay readers select only ``final-run-outcome.json`` and skip it.

Edits nothing: not the outcome file, not the outcome record. The generator passes
the path it wrote (``outcome_path``) and this module only reads it via ``aws s3
cp``, so the S3 object is byte-for-byte that file. Health is reported on the
``e2e_culprit_finder.eval_upload`` counter, tagged ``status`` (ok/failed) and,
for a failure, ``reason`` (access_denied, timeout, …).
Only the hook's stdout is collected from the sandbox and that carries just the
JSON record, so the metric is where a failure has to be legible; the stderr line
is for reading a raw run. Errors are caught and returned as a status; nothing
raises.

The destination bucket is ``DEFAULT_BUCKET`` -- the one bucket the eval role's
IAM grant (``samurai_eval_corpus_read`` in platform-configs) actually covers --
unless ``artifacts_s3_path`` (where the run read its input) names a different
bucket to colocate with, in which case that one is used instead. In practice
``artifacts_s3_path`` is almost never set (see CREL-491: the current V2 profile
never populates it), so this falls back to ``DEFAULT_BUCKET``::

  s3://<bucket>/samurai-evals
    /<workflow_name>/<repo_type>/<commit_sha>/<e2e_project>/<mode>/<generated_at>/<file>

``<repo_type>/<commit_sha>/<e2e_project>`` is the triple identifying the run's
input, matching the E2E artifact layout ``s3://<bucket>/<repo>/<sha>/<e2eProject>/``;
it reads off the outcome record. A run and its shadow replay of the same input therefore share a prefix.
``<mode>`` keeps a production baseline and a shadow re-run from overwriting each
other. ``<generated_at>`` is unique per run, unlike ``run_id``, which is a
sandbox-worker token shared across several runs.

Every run is recorded, including failed and incomplete ones: the sandbox
workspace is ephemeral and Datadog redacts 40-char SHAs, so this object is the
only durable unredacted copy. Choosing which recorded runs can serve as an
expected-output baseline belongs to whatever reads the corpus.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import re
import shutil
import subprocess  # nosec B404 - fixed aws argv, no shell.
import sys
from pathlib import Path

import dogstatsd_metrics
from contracts import INVESTIGATION_SUMMARY_SCHEMA, validate_json_contract
from workflow_inputs import normalize_s3_path

EVAL_PREFIX = "samurai-evals"

# Fallback bucket, and in practice almost always the actual one: the eval
# role's IAM grant is hardcoded to this bucket only, so colocating with some
# other input bucket only works when the eval role also has access there.
DEFAULT_BUCKET = "faire-us-east-1-tools2-e2e-data"

_DD_METRIC = "e2e_culprit_finder.eval_upload"

# The triple identifying a run's input, mirroring the E2E artifact layout
# s3://<e2e-data-bucket>/<repo>/<sha>/<e2eProject>/.
_INPUT_IDENTITY_FIELDS = ("repo_type", "commit_sha", "e2e_project")

# Low-cardinality `status` tag values on the metric above.
UPLOAD_OK = "ok"
UPLOAD_FAILED = "failed"

# notify's investigation summary (`--summary`): extra statuses and exit codes.
SUMMARY_FILENAME = "investigation-summary.json"
# Runners without the aws CLI (the factory's default runner) install it with this.
HANDOFF_SCRIPT = (
    Path(__file__).resolve().parents[3] / "agentic-testing/scripts/handoff.py"
)
SUMMARY_INVALID = "invalid"
SUMMARY_SKIPPED = "skipped"
EXIT_OK = 0
EXIT_INVALID = 1
EXIT_UPLOAD_FAILED = 2

# Coarse cause of a failure, carried on the metric's `reason` tag. Only the
# after_run hook's stdout is collected from the sandbox, and that is reserved for
# the JSON record, so the metric is where a failure's cause has to be legible.
REASON_ACCESS_DENIED = "access_denied"
REASON_NO_SUCH_BUCKET = "no_such_bucket"
REASON_NO_CREDENTIALS = "no_credentials"
REASON_INVALID_CREDENTIALS = "invalid_credentials"
REASON_NETWORK = "network"
REASON_THROTTLED = "throttled"
REASON_TIMEOUT = "timeout"
REASON_AWS_MISSING = "aws_missing"
REASON_OTHER = "other"

# `aws` reports a failure as "An error occurred (Code) when calling ...". Reading
# the code out of that avoids matching the destination URI, which the same message
# carries and which holds an arbitrary commit SHA.
_AWS_ERROR_CODE = re.compile(r"an error occurred \(([^)]+)\)", re.IGNORECASE)

_ERROR_CODE_REASONS = {
    "accessdenied": REASON_ACCESS_DENIED,
    "allaccessdisabled": REASON_ACCESS_DENIED,
    "accountproblem": REASON_ACCESS_DENIED,
    "403": REASON_ACCESS_DENIED,
    "nosuchbucket": REASON_NO_SUCH_BUCKET,
    "permanentredirect": REASON_NO_SUCH_BUCKET,
    "expiredtoken": REASON_INVALID_CREDENTIALS,
    "expiredtokenexception": REASON_INVALID_CREDENTIALS,
    "invalidaccesskeyid": REASON_INVALID_CREDENTIALS,
    "invalidtoken": REASON_INVALID_CREDENTIALS,
    "signaturedoesnotmatch": REASON_INVALID_CREDENTIALS,
    "tokenrefreshrequired": REASON_INVALID_CREDENTIALS,
    "requesttimetooskewed": REASON_INVALID_CREDENTIALS,
    "slowdown": REASON_THROTTLED,
    "serviceunavailable": REASON_THROTTLED,
    "requesttimeout": REASON_THROTTLED,
    "internalerror": REASON_THROTTLED,
}

_NETWORK_MARKERS = (
    "could not connect",
    "connection was closed",
    "connection reset",
    "name resolution",
    "ssl validation failed",
    "connect timeout on endpoint",
    "read timeout on endpoint",
)

# The after_run hook runs on every termination path, so a stalled upload would
# hold the sandbox open for an optional side effect.
_UPLOAD_TIMEOUT_SECONDS = 30

# S3 accepts almost anything in a key, but `?`, `#` and `..` break consumers that
# build a URL from it or copy the tree with `--recursive`. Allow-list instead of
# chasing the deny-list.
_UNSAFE_KEY_CHARS = re.compile(r"[^A-Za-z0-9._-]+")


def _sanitize(segment: str) -> str:
    """Reduce a value to one safe S3 key path segment."""
    cleaned = _UNSAFE_KEY_CHARS.sub("-", segment).strip("-._")
    return cleaned or "unknown"


def _input_signature(outcome: dict) -> list[str]:
    """Key segments identifying the run's input: repo, commit, e2e project.

    Covers the whole input, which a run fans out over every bucket of. Segments
    missing before repo resolution become ``unknown``.
    """
    return [
        _sanitize(str(outcome.get(field) or "unknown"))
        for field in _INPUT_IDENTITY_FIELDS
    ]


def _corpus_root(artifacts_s3_path: str | None) -> str:
    """Corpus root: the run's own input bucket when known, else DEFAULT_BUCKET.

    Falls back rather than returning None so a run with no (or non-S3)
    ``artifacts_s3_path`` -- the common case, CREL-491 -- still lands
    somewhere the eval role can actually write to.
    """
    normalized = normalize_s3_path((artifacts_s3_path or "").strip())
    if normalized.startswith("s3://"):
        bucket = normalized[len("s3://") :].split("/", 1)[0]
        if bucket:
            return f"s3://{bucket}/{EVAL_PREFIX}"
    return f"s3://{DEFAULT_BUCKET}/{EVAL_PREFIX}"


def _aws_cp_upload(local: Path, s3_uri: str, env: dict | None = None) -> None:
    aws = shutil.which("aws", path=env["PATH"]) if env else None
    result = subprocess.run(  # nosec B603 B607 - fixed argv, no shell
        [aws or "aws", "s3", "cp", str(local), s3_uri],
        capture_output=True,
        text=True,
        check=False,
        timeout=_UPLOAD_TIMEOUT_SECONDS,
        env=env,
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"aws s3 cp exited {result.returncode}: {result.stderr.strip()}"
        )


def _failure_reason(exc: BaseException) -> str:
    """Classify an upload failure into one of the coarse REASON_* values.

    Takes the exception, not a message: the type settles a timeout and a missing
    `aws` exactly, and the full text is classified before any truncation.
    """
    if isinstance(exc, subprocess.TimeoutExpired):
        return REASON_TIMEOUT
    if isinstance(exc, FileNotFoundError):
        return REASON_AWS_MISSING
    text = str(exc)
    code = _AWS_ERROR_CODE.search(text)
    if code:
        reason = _ERROR_CODE_REASONS.get(code.group(1).strip().lower())
        if reason:
            return reason
    lowered = text.lower()
    if "unable to locate credentials" in lowered or "no credentials" in lowered:
        return REASON_NO_CREDENTIALS
    if any(marker in lowered for marker in _NETWORK_MARKERS):
        return REASON_NETWORK
    return REASON_OTHER


def _report(
    status: str, outcome: dict, error: str | None = None, reason: str | None = None
) -> str:
    """Emit the status counter, and a stderr line for any error."""
    try:
        if error:
            print(f"eval corpus upload {status}: {error}", file=sys.stderr)
        # emit_dogstatsd_metric RETURNS its error rather than raising.
        emit_error = dogstatsd_metrics.emit_dogstatsd_metric(
            _DD_METRIC,
            1,
            "c",
            [
                ("status", status),
                ("reason", reason),
                ("workflow_name", outcome.get("workflow_name")),
                ("mode", outcome.get("mode")),
            ],
            require_existing_socket=True,
        )
        if emit_error:
            print(f"eval corpus upload metric failed: {emit_error}", file=sys.stderr)
    except Exception:  # noqa: BLE001 - reporting never breaks the hook
        return status
    return status


def corpus_key(outcome: dict, path: Path, artifacts_s3_path: str | None) -> str:
    """The S3 URI a record lands at; ``path.name`` is the last segment."""
    return "/".join(
        [
            _corpus_root(artifacts_s3_path),
            _sanitize(str(outcome.get("workflow_name") or "unknown")),
            *_input_signature(outcome),
            _sanitize(str(outcome.get("mode") or "unknown")),
            _sanitize(str(outcome.get("generated_at") or "unknown")),
            path.name,
        ]
    )


def maybe_upload(
    outcome: dict, outcome_path: Path, artifacts_s3_path: str | None
) -> str:
    """Copy the outcome file to the eval corpus.

    Uploads every run, failed and incomplete included. Reads ``outcome_path``;
    writes nothing locally and leaves ``outcome`` unmodified. Returns the status
    (ok/failed) and never raises.
    """
    try:
        _aws_cp_upload(
            outcome_path, corpus_key(outcome, outcome_path, artifacts_s3_path)
        )
    except BaseException as exc:  # noqa: BLE001 - best-effort; never fatal
        return _report(UPLOAD_FAILED, outcome, f"{exc}"[:300], _failure_reason(exc))
    return _report(UPLOAD_OK, outcome)


def _load_handoff():
    """agentic-testing's handoff.py, which installs AWS CLI v2 into ~/.local."""
    spec = importlib.util.spec_from_file_location(
        "agentic_testing_handoff", HANDOFF_SCRIPT
    )
    handoff = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(handoff)
    return handoff


def _upload_with_cli_fallback(local: Path, s3_uri: str) -> None:
    """Copy with `aws`; when it is not installed, install it with handoff.py first."""
    try:
        _aws_cp_upload(local, s3_uri)
    except FileNotFoundError:
        try:
            env = _load_handoff().ensure_aws_cli(dict(os.environ))
        except SystemExit as exc:  # handoff.py reports a failed install by exiting
            raise FileNotFoundError(
                f"aws CLI missing and not installed: {exc}"
            ) from exc
        _aws_cp_upload(local, s3_uri, env)


def upload_summary(summary_path: Path) -> tuple[dict, int]:
    """Validate notify's investigation summary and copy it to the eval corpus.

    It lands under the same key layout as ``final-run-outcome.json``. When the
    ``aws`` CLI is not installed, agentic-testing's ``handoff.py`` installs it
    first. It emits no ``_DD_METRIC`` count, which stays one per outcome upload;
    the status line carries the failure reason instead. Returns the status record
    and the exit code; never raises.
    """
    try:
        if summary_path.name != SUMMARY_FILENAME:
            raise ValueError(f"expected a file named {SUMMARY_FILENAME}")
        summary = json.loads(summary_path.read_text(encoding="utf-8"))
        validate_json_contract(summary, INVESTIGATION_SUMMARY_SCHEMA, SUMMARY_FILENAME)
    except (OSError, ValueError, RuntimeError) as exc:
        return {"status": SUMMARY_INVALID, "error": f"{exc}"[:300]}, EXIT_INVALID
    if summary["mode"] == "test":
        return {"status": SUMMARY_SKIPPED, "reason": "mode_test"}, EXIT_OK
    # The summary names its repository `repo`; the shared key layout reads `repo_type`.
    s3_uri = corpus_key({**summary, "repo_type": summary["repo"]}, summary_path, None)
    try:
        _upload_with_cli_fallback(summary_path, s3_uri)
    except BaseException as exc:  # noqa: BLE001 - best-effort; never fatal
        print(f"investigation summary upload failed: {exc}"[:300], file=sys.stderr)
        failed = {
            "status": UPLOAD_FAILED,
            "reason": _failure_reason(exc),
            "s3_uri": s3_uri,
        }
        return failed, EXIT_UPLOAD_FAILED
    return {"status": UPLOAD_OK, "s3_uri": s3_uri}, EXIT_OK


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Upload the culprit finder's investigation summary to the eval corpus."
    )
    parser.add_argument("--summary", required=True, help=f"Path to {SUMMARY_FILENAME}.")
    args = parser.parse_args(argv)
    record, code = upload_summary(Path(args.summary))
    print(json.dumps(record))
    return code


if __name__ == "__main__":
    raise SystemExit(main())
