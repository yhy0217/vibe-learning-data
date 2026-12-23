#!/usr/bin/env python3
"""Emit the e2e culprit-finder final run-outcome record for gradability.

Terminal, never-blocking observer. Reads stable contract files written
earlier in the run and writes <workspace>/tmp/final-run-outcome.json (also
printed to stdout for the op's typed outputs):

- ./tmp/repo-resolution.json `inputs` — canonicalized run identity
  (repo_type, commit_sha, e2e_project, trigger_from), written by resolve_repos.
- <artifacts_path>/deduped-results.json — grouped per-bucket findings.
- <artifacts_path>/revert-dispatch-plan.json — planned and completed revert /
  re-jail action outcomes.
- ./tmp/run-context.json `inputs.mode` — the execution mode, read here (rather
  than passed as a flag) because the after_run hook cannot template `{{ mode }}`
  into its args when mode is absent from inputs on a default-mode run. See
  _resolve_mode.

The record is flow-agnostic — the same shape a non-Samurai flow can emit — so
runs are gradable and comparable by PR fate on `revert_pr_url`. It reads only
stable V2 contract files, so it stays a read-only observer that never constrains
the pipeline's internal scratch/debug structure.

The full per-run record (incl. run_id/commit_sha) is the stdout JSON above, surfaced as a
DD log by the after_run hook. Run metrics are not emitted here; the orchestrator emits them.

Usage: summarize_run_outcome.py [--mode <m>] [--workspace <dir>] [--flow <f>] [--workflow-name <n>]
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import upload_eval_fixture  # noqa: E402
from contracts import (  # noqa: E402
    action_count_defaults,
)

SCHEMA_VERSION = 2
EVENT_TYPE = "e2e_culprit_outcome"
_MISSING = {"", "none", "null"}
_ACTION_COUNT_FIELDS = action_count_defaults()
DEFAULT_DEDUPED = "deduped-results.json"
DEFAULT_ACTION_PLAN = "revert-dispatch-plan.json"
FINAL_RUN_OUTCOME = "final-run-outcome.json"

# Post-verdict reporting/dispatch-notification ops. They run AFTER the
# revert/no_action verdict is decided, and their failures are already tracked via
# action counts / reverts[].status. A hiccup here (e.g. a Slack post) must NOT
# mark the run's *analysis* incomplete —
# otherwise it poisons the healthy-run ratio and false-pages a human.
_TERMINAL_OPS = frozenset(
    {
        "notify_culprit_finder",
        "prepare_revert_notifications",
        "notify_revert_actions",
        "verify_revert_dispatch",
    }
)

NOTIFICATION_RESULT_FILENAME = "notification-result.json"


def _load_json(path: Path):
    try:
        return json.loads(path.read_text())
    except (OSError, ValueError):
        return None


def _clean(value):
    """Canonicalize placeholder strings ("", "None", "null") to None."""
    if not isinstance(value, str):
        return value or None
    stripped = value.strip()
    return None if stripped.lower() in _MISSING else stripped


def build_reverts(action_plan: object) -> list[dict]:
    """Action plan -> [{culprit_sha, revert_pr_url, samurai_task_url}]."""
    entries = (
        action_plan.get("revert_entries", []) if isinstance(action_plan, dict) else []
    )
    out: list[dict] = []
    for entry in entries:
        if not isinstance(entry, dict):
            continue
        culprit_sha = _clean(entry.get("commit_sha"))
        if not culprit_sha:
            continue
        out.append(
            {
                "culprit_sha": culprit_sha,
                "revert_pr_url": _clean(entry.get("revertPr")),
                "samurai_task_url": _clean(entry.get("samurai_task_url")),
                "status": _clean(entry.get("status")),
            }
        )
    return out


def _resolve_mode(explicit_mode: str | None, tmp: Path) -> str:
    """Resolve the run's execution mode for the record.

    Precedence: explicit ``--mode`` flag > run-context.json ``inputs.mode`` >
    ``"production"``. The after_run hook deliberately does NOT template
    ``{{ mode }}`` into its args: on a default-mode run ``mode`` is absent from
    inputs and the executor's StrictUndefined renderer would raise, silently
    dropping the record. Instead mode is read here from the run context the
    framework writes before the hook. NOTE: if that best-effort write ever
    failed, a shadow/local run would degrade to "production" classification —
    acceptable and rare.
    """
    if explicit_mode:
        return explicit_mode
    run_context = _load_json(tmp / "run-context.json") or {}
    return (run_context.get("inputs") or {}).get("mode") or "production"


def _resolve_artifacts_path(args: argparse.Namespace, tmp: Path, inputs: dict) -> Path:
    artifacts_path = _clean(inputs.get("artifacts_path"))
    if not artifacts_path:
        return tmp
    path = Path(artifacts_path)
    if path.is_absolute() or not args.workspace:
        return path
    return Path(args.workspace) / path


def _load_deduped_results(args: argparse.Namespace, tmp: Path, inputs: dict) -> dict:
    artifacts_path = _resolve_artifacts_path(args, tmp, inputs)
    candidates = [artifacts_path / DEFAULT_DEDUPED, tmp / DEFAULT_DEDUPED]
    for path in candidates:
        loaded = _load_json(path)
        if isinstance(loaded, dict):
            return loaded
    return {}


def _load_action_plan(args: argparse.Namespace, tmp: Path, inputs: dict) -> dict:
    artifacts_path = _resolve_artifacts_path(args, tmp, inputs)
    candidates = [artifacts_path / DEFAULT_ACTION_PLAN, tmp / DEFAULT_ACTION_PLAN]
    for path in candidates:
        loaded = _load_json(path)
        if isinstance(loaded, dict):
            return loaded
    return {}


def _load_notification_result(
    args: argparse.Namespace, tmp: Path, inputs: dict
) -> dict:
    artifacts_path = _resolve_artifacts_path(args, tmp, inputs)
    candidates = [
        artifacts_path / NOTIFICATION_RESULT_FILENAME,
        tmp / NOTIFICATION_RESULT_FILENAME,
    ]
    for path in candidates:
        loaded = _load_json(path)
        if isinstance(loaded, dict):
            return loaded
    return {}


def _notification_posted(mode: str, notification_result: dict) -> bool | None:
    """Whether notify_culprit_finder's single findings post actually fired.

    None for `mode == "test"` (the op's `when` skips it outright, so a missing
    file there is expected, not a silent failure) and for a run with no Slack
    source thread, which posts nothing by design; True/False otherwise, read
    from the `thread_ts` notify_culprit_finder writes on a real post.
    """
    if mode == "test" or notification_result.get("no_source_thread") is True:
        return None
    return bool(_clean(notification_result.get("thread_ts")))


def _list_from(payload: dict, key: str) -> list:
    value = payload.get(key)
    return value if isinstance(value, list) else []


def _entry_success(entry: object, success_keys: tuple[str, ...]) -> bool:
    if not isinstance(entry, dict):
        return False
    if str(entry.get("status") or "").lower() == "completed":
        return True
    return any(_clean(entry.get(key)) for key in success_keys)


def _entry_failed(entry: object, success_keys: tuple[str, ...], mode: str) -> bool:
    if not isinstance(entry, dict) or mode != "production":
        return False
    if str(entry.get("status") or "").lower() == "failed":
        return True
    status = str(entry.get("status") or "").lower()
    return status not in {"", "planned", "dry_run"} and not _entry_success(
        entry, success_keys
    )


def build_action_counts(deduped: dict, action_plan: dict, mode: str) -> dict:
    counts = dict(_ACTION_COUNT_FIELDS)
    revert_commits = _list_from(deduped, "revert_commits")
    re_jail_tests = _list_from(deduped, "re_jail_tests")
    followups = _list_from(deduped, "followups")
    revert_entries = _list_from(action_plan, "revert_entries")
    re_jail_entries = _list_from(action_plan, "re_jail_entries")

    revert_success_count = sum(
        1
        for entry in revert_entries
        if _entry_success(entry, ("revertPr", "samurai_task_url"))
    )
    re_jail_pr_count = sum(
        1 for entry in re_jail_entries if _entry_success(entry, ("reJailPr",))
    )
    failed_revert_count = sum(
        1
        for entry in revert_entries
        if _entry_failed(entry, ("revertPr", "samurai_task_url"), mode)
    )
    failed_re_jail_count = sum(
        1 for entry in re_jail_entries if _entry_failed(entry, ("reJailPr",), mode)
    )
    followup_counts = Counter(
        str(entry.get("action", {}).get("type"))
        for entry in followups
        if isinstance(entry, dict) and isinstance(entry.get("action"), dict)
    )
    followup_reason_counts = Counter(
        _clean(entry.get("action", {}).get("reason"))
        for entry in followups
        if isinstance(entry, dict) and isinstance(entry.get("action"), dict)
    )
    followup_reason_counts.pop(None, None)

    counts["planned_action_count"] = len(revert_commits)
    counts["attempted_action_count"] = len(revert_entries)
    counts["revert_pr_count"] = revert_success_count
    counts["slack_notification_count"] = (
        revert_success_count if mode == "production" else 0
    )
    counts["re_jail_count"] = len(re_jail_tests)
    counts["re_jail_test_count"] = sum(
        len(entry.get("tests", []))
        for entry in re_jail_tests
        if isinstance(entry, dict) and isinstance(entry.get("tests"), list)
    )
    counts["re_jail_pr_count"] = re_jail_pr_count
    counts["non_action_count"] = len(followups)
    counts["non_action_counts_by_outcome"] = dict(sorted(followup_counts.items()))
    counts["non_action_reasons"] = dict(sorted(followup_reason_counts.items()))
    counts["failed_action_count"] = failed_revert_count + failed_re_jail_count
    return counts


def _pipeline_failure(tmp: Path) -> tuple[str, str] | None:
    """The earliest op that ran and genuinely failed, or None.

    Scans run-context.json in the run's actual execution order and returns the
    first op with ``success is False`` that was NOT merely skipped. Skipped nodes
    (``skipped: true`` — a ``when:`` condition, unsatisfied deps, or an upstream
    on_error:stop halt) carry a generic skip reason, not the root cause, so they
    are passed over; the genuinely-failed op that triggered the halt is reported
    instead. Reading the run's own execution order (rather than a hardcoded op
    list) keeps this in sync with the profile DAG as it changes.

    This separates "no_action because the pipeline failed before a verdict" from
    "no_action because the analysis ran clean and found no culprit" — otherwise
    an infra/tooling failure reads as a clean no-culprit verdict and poisons
    grading. run-context.json is written by the after_run hook on every terminal
    path, including should_stop halts.
    """
    ctx = _load_json(tmp / "run-context.json") or {}
    results = ctx.get("results") or {}
    order = [op for op in (ctx.get("execution_order") or []) if op in results]
    order += [op for op in results if op not in order]
    for op in order:
        if op in _TERMINAL_OPS:
            # Post-verdict reporting/dispatch ops don't gate analysis completeness.
            continue
        result = results.get(op)
        if not isinstance(result, dict):
            continue
        if result.get("success") is False and not result.get("skipped"):
            error = (result.get("error") or "").strip()
            reason = error.splitlines()[-1][:300] if error else "unknown"
            return op, reason
    return None


# Dominant follow-up reason wins, most-actionable first. Values are bucket-result
# `action.reason`; the tag renders them as followup_<reason> (dashes -> _).
_NO_ACTION_FOLLOWUP_PRIORITY = (
    "investigation-incomplete",
    "regression-unlocalized",
    "infra",
    "inconclusive",
    "intermittent",
)
_RESOLVED_REVERT_PREFIX = "resolved_"

# The revert skill's stage 4 records a commit here, instead of planning a revert,
# when a human closed an earlier revert PR for it.
_PREVIOUSLY_DECLINED = "previously_declined"


def _classify_no_action_reason(
    action: str,
    failure: tuple[str, str] | None,
    action_counts: dict,
    reverts: list[dict],
    skipped_reverts: list[dict] | None = None,
    invalid_result_count: int = 0,
    investigation_missing: bool = False,
) -> str | None:
    """Single, low-cardinality reason a run ended in ``no_action``.

    Returns ``None`` unless ``action == "no_action"``. A run can span
    several buckets; this collapses to the MOST-ACTIONABLE reason (the full
    per-reason tally is preserved in ``non_action_reasons``). Priority:

    - ``pipeline_failure`` — failed before reaching a verdict (``analysis_status``
      incomplete; ``failure_stage`` names the op).
    - ``investigation_missing`` — the inline (main/smoke)
      investigation op reported operation-level success but never produced a
      usable finding: a crash/timeout the executor swallowed instead of
      surfacing as a failed op (CREL-10), or a finding that failed
      investigation-result.schema.json validation. Same rationale as
      ``invalid_bucket_results`` below -- an op's own success flag is not
      proof the analysis actually ran, so this must outrank
      ``no_culprit_found`` or the failure reads as a clean negative.
    - revert path (a culprit was found): ``revert_failed`` (dispatch failed),
      ``revert_already_handled`` (already reverted / duplicate / no-op),
      ``revert_blocked`` (eligibility guard / no PR opened), else
      ``revert_previously_declined`` (an earlier revert PR for this commit was
      closed unmerged, so no new one was opened). Keyed on
      ``reverts[].status`` — NOT ``failed_action_count``, which lumps
      blocked/resolved in with failed.
    - ``followup_<reason>`` — dominant follow-up ``action.reason``.
      ``followup_other`` = a follow-up with no recognized reason; a high rate of
      it means the analysis step is omitting ``action.reason`` (watch it).
    - ``invalid_bucket_results`` — every bucket's result failed contract
      validation (stage 4's ``invalid_result_count`` > 0 and nothing else
      produced a verdict). ``run_culprit_finder`` has ``on_error: continue``
      and still reports operation-level success even when a result file it
      writes is schema-invalid, so `_pipeline_failure` never sees
      this as a failed op -- without this branch it silently collapses into
      `no_culprit_found`, which reads as "the analysis ran clean and found
      nothing" even when a bucket's analysis found a concrete culprit that
      got thrown away for a formatting mistake (e.g. a misnamed
      action.commit_sha field). This must outrank `no_culprit_found` for
      that reason: it means the analysis produced something, not nothing.
    - ``no_culprit_found`` — clean scan, nothing to act on.
    """
    if action != "no_action":
        return None
    if failure:
        return "pipeline_failure"
    if investigation_missing:
        return "investigation_missing"
    if reverts or action_counts.get("planned_action_count"):
        statuses = {
            str(revert.get("status") or "").lower()
            for revert in reverts
            if isinstance(revert, dict)
        }
        if "failed" in statuses:
            return "revert_failed"
        if any(status.startswith(_RESOLVED_REVERT_PREFIX) for status in statuses):
            return "revert_already_handled"
        # revert_blocked outranks revert_previously_declined: a blocked entry still
        # needs a human, while a declined one is settled.
        if "blocked" in statuses:
            return "revert_blocked"
        if any(
            _clean(skip.get("reason")) == _PREVIOUSLY_DECLINED
            for skip in (skipped_reverts or [])
            if isinstance(skip, dict)
        ):
            return "revert_previously_declined"
        return "revert_blocked"
    reasons = action_counts.get("non_action_reasons") or {}
    for reason in _NO_ACTION_FOLLOWUP_PRIORITY:
        if reasons.get(reason):
            return f"followup_{reason.replace('-', '_')}"
    if action_counts.get("non_action_count"):
        return "followup_other"
    if invalid_result_count:
        return "invalid_bucket_results"
    return "no_culprit_found"


def build_outcome(args: argparse.Namespace, tmp: Path, run_id: str, now: str) -> dict:
    inputs = (_load_json(tmp / "repo-resolution.json") or {}).get("inputs", {})
    mode = _resolve_mode(args.mode, tmp)
    deduped = _load_deduped_results(args, tmp, inputs)
    action_plan = _load_action_plan(args, tmp, inputs)
    notification_result = _load_notification_result(args, tmp, inputs)
    reverts = build_reverts(action_plan)
    action_counts = build_action_counts(deduped, action_plan, mode)
    skipped_reverts = _list_from(action_plan, "skipped_reverts")

    completed_reverts = [
        revert
        for revert in reverts
        if revert["revert_pr_url"] or revert["samurai_task_url"]
    ]
    # `action` is the mode-INDEPENDENT decision: a completed revert (production)
    # and a planned revert (shadow/local dry run) are the same decision — a
    # revert. Whether it was executed lives in reverted_count / revert_pr_count;
    # the run's mode lives in the `mode` field.
    if completed_reverts or (reverts and mode != "production"):
        action = "revert"
    elif _list_from(action_plan, "re_jail_entries"):
        action = "re-jail"
    else:
        # no candidates, or a production attempt that opened no PR
        # (reused / branch_exists / failed).
        action = "no_action"

    # Only a no_action outcome can be a hidden infra failure; a revert means the
    # analysis reached a verdict.
    failure = None if action != "no_action" else _pipeline_failure(tmp)
    # A run halted with no op reporting success=False (no external stop request,
    # timeout, or kill signal via an actual failed op) must not read as a clean
    # no-culprit scan: it never got the chance to reach one.
    if action == "no_action" and failure is None:
        run_context = _load_json(tmp / "run-context.json") or {}
        if run_context.get("halted"):
            action = "cancelled"
    invalid_result_count = (
        deduped.get("invalid_result_count") if isinstance(deduped, dict) else 0
    ) or 0
    investigation_missing = bool(
        action_plan.get("investigation_missing")
        if isinstance(action_plan, dict)
        else False
    )
    no_action_reason = _classify_no_action_reason(
        action,
        failure,
        action_counts,
        reverts,
        skipped_reverts,
        invalid_result_count,
        investigation_missing,
    )

    return {
        "event_type": EVENT_TYPE,
        "schema_version": SCHEMA_VERSION,
        "run_id": run_id or None,
        "flow": args.flow,
        "workflow_name": args.workflow_name,
        "repo_type": _clean(inputs.get("repo_type")),
        "e2e_project": _clean(inputs.get("e2e_project")),
        "commit_sha": _clean(inputs.get("commit_sha")),
        "trigger_from": _clean(inputs.get("trigger_from")),
        "mode": mode,
        "generated_at": now,
        "action": action,
        "analysis_status": (
            "incomplete" if (failure or action == "cancelled") else "complete"
        ),
        "failure_stage": failure[0] if failure else None,
        "failure_reason": failure[1] if failure else None,
        "escalated_to_human": action in ("no_action", "cancelled"),
        "no_action_reason": no_action_reason,
        "reverted_count": len(completed_reverts),
        "skipped_revert_count": len(skipped_reverts),
        "skipped_reverts": skipped_reverts,
        "result_count": (
            deduped.get("result_count") if isinstance(deduped, dict) else None
        ),
        "invalid_result_count": invalid_result_count,
        "investigation_missing": investigation_missing,
        "notification_posted": _notification_posted(mode, notification_result),
        "reverts": reverts,
        "re_jails": (
            action_plan.get("re_jail_entries", [])
            if isinstance(action_plan, dict)
            else []
        ),
        **action_counts,
    }


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Emit the culprit-finder run-outcome record."
    )
    parser.add_argument(
        "--mode",
        default=None,
        help="Execution mode override; when omitted, read from run-context.json "
        "inputs.mode, defaulting to production. See _resolve_mode.",
    )
    parser.add_argument("--flow", default="samurai")
    parser.add_argument(
        "--workflow-name",
        default="e2e_culprit_finder",
        help="Low-cardinality workflow name tag for telemetry.",
    )
    parser.add_argument(
        "--workspace",
        default="",
        help="Anchor for the tmp/ directory; defaults to the current directory.",
    )
    parser.add_argument(
        "--artifacts-s3-path",
        default="",
        help="Where the run read its input. Supplied by the hook so it is known "
        "even when the run failed before writing repo-resolution.json; falls "
        "back to that file's inputs. Sets the eval corpus bucket.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = _parse_args(argv)
    tmp = Path(args.workspace) / "tmp" if args.workspace else Path("./tmp")
    tmp.mkdir(parents=True, exist_ok=True)

    run_id = os.environ.get("SAMURAI_REQUEST_TOKEN", "")
    now = datetime.now(timezone.utc).isoformat()
    outcome = build_outcome(args, tmp, run_id, now)

    outcome_path = tmp / FINAL_RUN_OUTCOME
    outcome_path.write_text(json.dumps(outcome, indent=2) + "\n")

    # Emit the record before the upload's network call, so the hook has it even
    # if this process is cut short.
    print(json.dumps(outcome, indent=2), flush=True)

    # Copy the outcome to the S3 eval corpus in the bucket the input came from.
    # The CLI arg carries that path for runs that failed before writing
    # repo-resolution.json. Best-effort and never fatal; leaves the file above
    # and this record untouched, and reports on its own metric.
    inputs = (_load_json(tmp / "repo-resolution.json") or {}).get("inputs") or {}
    upload_eval_fixture.maybe_upload(
        outcome,
        outcome_path,
        _clean(args.artifacts_s3_path) or _clean(inputs.get("artifacts_s3_path")),
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
