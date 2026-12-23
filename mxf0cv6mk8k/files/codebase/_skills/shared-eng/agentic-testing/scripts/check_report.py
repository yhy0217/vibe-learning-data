#!/usr/bin/env python3
"""Verify a rendered report against the run it was compiled from.

Reads <plan_dir>/test_run.json and <plan_dir>/report/execution-report.html and asserts the
page exists, then walks every pass, fail, and invalid_check check's cited
artifacts (and an invalid_check's proof frames), plus each scenario's video, and
confirms each one was actually copied to <plan_dir>/report/screenshots/<scenario_id>/.

A missing copy means the path in test_run.json does not resolve to a real file
on disk. That is reported, not silently dropped, so the caller can name the
file rather than substituting a different screenshot.

V3 may also compare scenario rows with the plan, metrics, and PR comment:

  check_report.py <plan_dir> --run-id <id> --metrics-dir <dir>
  check_report.py <plan_dir> --comment <file> --report-url <url> --sha <PR head SHA>

The comment must be exactly what render_comment.py renders for the same run.

The status rules live in agentic-testing/references/verdict-semantics.md.
"""
import argparse
import json
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import render_comment  # noqa: E402

BLOCKED_REASONS = {
    "infra": ("setup", "startup", "build_failed", "timeout"),
    "data_seeder": ("missing_capability", "seed_failed", "data_incorrect"),
    "scenario": ("unreachable", "missing_localization"),
}
STATUS_REASONS = {"failed": "criteria_not_met", "inconclusive": "inconclusive"}


def scenario_tags(row):
    """The `(blocked_by, reason)` a scenario's completion carries. Only a blocked
    row chooses; the other statuses have a fixed reason and no `blocked_by`. A timeout
    is a blocked row with reason `timeout`, and has no `blocked_by` on the metric. Both
    are None for a passed scenario and for a blocked row without a valid pair."""
    status = row.get("status")
    if status == "blocked":
        blocked_by, reason = row.get("blocked_by"), row.get("reason")
        if isinstance(blocked_by, str) and reason in BLOCKED_REASONS.get(
            blocked_by, ()
        ):
            return (None, reason) if reason == "timeout" else (blocked_by, reason)
        return None, None
    return None, STATUS_REASONS.get(status)


def metric_status(row):
    """The scenario status the metric carries: a timed-out row is `timed_out`."""
    if row.get("status") == "blocked" and row.get("reason") == "timeout":
        return "timed_out"
    return row.get("status")


def missing_copies(plan_dir, run):
    report_dir = plan_dir / "report"
    missing = []
    for scenario in run.get("scenarios") or []:
        sid = scenario["id"]
        video = scenario.get("video")
        if (
            video
            and not (report_dir / "screenshots" / sid / Path(video).name).is_file()
        ):
            missing.append(f"{sid}: {video}")
        for check in judged_rows(scenario):
            if check.get("verdict") not in ("pass", "fail", "invalid_check"):
                continue
            proof = check.get("unsound_proof") or {}
            cited = [(sid, item) for item in check.get("artifacts") or []]
            cited += [
                (proof.get("scenario_id") or sid, item)
                for item in proof.get("artifacts") or []
            ]
            for source_sid, artifact in cited:
                name = Path(artifact).name
                if not (report_dir / "screenshots" / source_sid / name).is_file():
                    missing.append(f"{source_sid}: {name}")
    return missing


def judged_rows(row):
    """A run row's judged rows: `steps` in the step and expected result shape, else the old `checks`."""
    return row.get("steps") or row.get("checks") or []


def derived_status(checks):
    verdicts = {check.get("verdict") for check in checks}
    if "fail" in verdicts:
        return "failed"
    if "blocked" in verdicts:
        return "blocked"
    if verdicts & {"inconclusive", "invalid_check"}:
        return "inconclusive"
    return "passed"


def v3_problems(plan_dir, run_id, metrics_dir):
    plan = json.loads((plan_dir / "test_plan.json").read_text())
    run = json.loads((plan_dir / "test_run.json").read_text())
    planned = [scenario["id"] for scenario in plan.get("scenarios") or []]
    rows = run.get("scenarios") or []
    counts = Counter(row.get("id") for row in rows)
    problems = []
    problems += [f"{sid}: missing row" for sid in planned if not counts[sid]]
    problems += [f"{sid}: duplicate row" for sid, count in counts.items() if count > 1]
    problems += [f"{sid}: unplanned row" for sid in counts if sid not in planned]

    for row in rows:
        sid, status = row.get("id"), row.get("status")
        checks = judged_rows(row)
        if status == "blocked":
            if not str(row.get("message") or "").strip():
                problems.append(f"{sid}: blocked without a message")
            if any(
                check.get("verdict") not in ("blocked", "inconclusive")
                for check in checks
            ):
                problems.append(f"{sid}: blocked with a judged check")
        elif not checks or status != derived_status(checks):
            problems.append(f"{sid}: status does not match checks")
        if status == "inconclusive":
            message = row.get("message")
            if (
                not isinstance(message, str)
                or not message.strip()
                or "\n" in message
                or "\r" in message
                or len(message.strip()) > 120
            ):
                problems.append(f"{sid}: invalid inconclusive message")

    completions = {}
    for path in metrics_dir.rglob("metrics.json") if metrics_dir else []:
        try:
            document = json.loads(path.read_text())
        except (OSError, ValueError):
            continue
        for event in document.get("events") or []:
            # `faire metrics lifecycle` nests run_id, scenario_id, status, blocked_by,
            # and reason under `tags`, and message under `attributes`.
            tags = event.get("tags") or event
            if (
                event.get("metric") == "agentic_testing.scenario.completed"
                and tags.get("run_id") == run_id
            ):
                completions.setdefault(tags.get("scenario_id"), []).append(
                    {**(event.get("attributes") or {}), **tags}
                )
    warnings = [
        f"{sid}: missing scenario metric"
        for sid in planned
        if metrics_dir and sid not in completions
    ]
    for row in rows:
        sid = row.get("id")
        events = completions.get(sid) or []
        blocked_by, reason = scenario_tags(row)
        if row.get("status") == "blocked" and not reason:
            warnings.append(f"{sid}: blocked without a valid blocked_by and reason")
        if not events or not reason:
            continue
        for tag, expected in (("reason", reason), ("blocked_by", blocked_by)):
            if expected and not any(event.get(tag) == expected for event in events):
                warnings.append(f"{sid}: scenario metric {tag} is not {expected}")
        if not any(str(event.get("message") or "").strip() for event in events):
            warnings.append(f"{sid}: scenario metric has no message")
    return run, problems, warnings


def comment_problems(plan_dir, comment, report_url, sha):
    """The comment must be exactly what render_comment.py renders from these rows.

    That one comparison covers what the contract asks of the comment: every planned
    scenario once with its status, a blocked or inconclusive scenario's reason, and the
    totals.
    """
    expected = (
        render_comment.render_plan_dir(plan_dir, report_url, sha).rstrip().splitlines()
    )
    actual = comment.rstrip().splitlines()
    if actual == expected:
        return []
    differs = next(
        (n for n, (a, e) in enumerate(zip(actual, expected), 1) if a != e),
        min(len(actual), len(expected)) + 1,
    )
    return [
        f"comment is not the render_comment.py output (first difference on line {differs})"
    ]


def main(argv=None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("plan_dir", type=Path)
    parser.add_argument("--run-id")
    parser.add_argument(
        "--metrics-dir",
        type=Path,
        help="check each scenario metric against its row; only after emit_results.py ran",
    )
    parser.add_argument("--comment", type=Path)
    parser.add_argument("--report-url")
    parser.add_argument("--sha")
    args = parser.parse_args(argv)
    if args.metrics_dir and not args.run_id:
        parser.error("--metrics-dir needs --run-id")
    if args.comment and not (args.report_url and args.sha):
        parser.error("--comment needs --report-url and --sha")
    if args.comment:
        problems = comment_problems(
            args.plan_dir, args.comment.read_text(), args.report_url, args.sha
        )
        print(json.dumps({"ok": not problems, "problems": problems}, indent=2))
        return int(bool(problems))
    if args.run_id:
        run, problems, warnings = v3_problems(
            args.plan_dir, args.run_id, args.metrics_dir
        )
        if not (args.plan_dir / "report" / "execution-report.html").is_file():
            problems.append("missing report/execution-report.html")
        warnings += [
            f"missing copy {item}" for item in missing_copies(args.plan_dir, run)
        ]
        print(
            json.dumps(
                {"ok": not problems, "problems": problems, "warnings": warnings},
                indent=2,
            )
        )
        return int(bool(problems))

    plan_dir = args.plan_dir
    run = json.loads((plan_dir / "test_run.json").read_text())
    report_dir = plan_dir / "report"
    html = report_dir / "execution-report.html"
    if not html.is_file():
        print("FAILED", html, "missing report/execution-report.html")
        return 1

    missing = missing_copies(plan_dir, run)

    if missing:
        print("FAILED", html, "missing_copies", len(missing))
        for row in missing:
            print("MISSING", row)
        return 1
    print("OK", html, "missing_copies", 0)
    return 0


if __name__ == "__main__":
    sys.exit(main())
