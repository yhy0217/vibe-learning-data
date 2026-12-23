#!/usr/bin/env python3
"""Emit agentic_testing.scenario.completed once per planned scenario, in Teardown.

Each row of <plan_dir>/test_run.json (status, reason, blocked_by, message) becomes one
`faire metrics lifecycle` call. A planned scenario with no row takes those fields from
its Execute result, <plan_dir>/run/<id>/result.json, and with neither is an infra block. Each
metrics.json the CLI writes is uploaded with handoff.py. Metrics never fail the run:
anything that goes wrong is a warning on stderr and exit status 0.

Usage: emit_results.py <plan_dir> --run-json <run.json> --repo <repo> --state-dir <dir>
           [--dry-run]
"""
import argparse
import json
import shutil
import subprocess  # nosec B404 - fixed argv, no shell
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_report  # noqa: E402

HANDOFF = Path(__file__).resolve().parent / "handoff.py"
NO_RESULT = {
    "status": "blocked",
    "blocked_by": "infra",
    "reason": "setup",
    "message": "No result was recorded for this scenario",
}
# `reached` is the furthest stage a scenario got to; a timeout names none, so it is `execute`.
# `unreachable` is blocked in Plan (the plan scenario has `blocked_reason`) or in Execute
# (its entry state could not be reached), so the plan decides it, not the reason.
STOPPED_AT_PLAN = {"setup", "build_failed", "missing_localization"}
STOPPED_AT_SEED = {"missing_capability", "seed_failed"}
CRITIQUE_STAGES = ("seed", "execute")
CRITIQUE_DECISIONS = {"accept", "relabel", "patch_plan", "reseed"}


def critique_tags(row):
    """The `critique_seed` and `critique_execute` tags of a row.

    `critique_decisions` holds each stage's applied decision; a stage with no
    Critique, or a row without the field, is `none`.
    """
    decisions = row.get("critique_decisions")
    if not isinstance(decisions, dict):
        decisions = {}
    tags = {}
    for stage in CRITIQUE_STAGES:
        decision = str(decisions.get(stage) or "").strip()
        tags[f"critique_{stage}"] = (
            decision if decision in CRITIQUE_DECISIONS else "none"
        )
    return tags


def reached(reason, plan_blocked=False):
    if reason in STOPPED_AT_PLAN or (reason == "unreachable" and plan_blocked):
        return "plan"
    return "seed" if reason in STOPPED_AT_SEED else "execute"


def load(plan_dir, name):
    path = plan_dir / name
    return (
        (json.loads(path.read_text()).get("scenarios") or []) if path.exists() else []
    )


RESULT_FIELDS = ("status", "reason", "blocked_by", "message")


def execute_result(plan_dir, scenario_id):
    """The status fields of the scenario's Execute result.json, or the infra block."""
    path = plan_dir / "run" / scenario_id / "result.json"
    try:
        result = json.loads(path.read_text())
    except (OSError, ValueError):
        return {**NO_RESULT, "id": scenario_id}
    if not isinstance(result, dict) or not result.get("status"):
        return {**NO_RESULT, "id": scenario_id}
    return {"id": scenario_id, **{key: result.get(key) for key in RESULT_FIELDS}}


def scenario_rows(plan_dir):
    rows = load(plan_dir, "test_run.json")
    have = {row["id"] for row in rows}
    planned = load(plan_dir, "test_plan.json")
    return rows + [
        execute_result(plan_dir, s["id"]) for s in planned if s["id"] not in have
    ]


def plan_blocked_ids(plan_dir):
    """Ids of the scenarios Plan blocked: their plan entry has a `blocked_reason`."""
    return {
        s["id"] for s in load(plan_dir, "test_plan.json") if s.get("blocked_reason")
    }


def command(faire, row, run, repo, state_dir, plan_blocked=frozenset()):
    blocked_by, reason = check_report.scenario_tags(row)
    tags = {
        "repo": repo,
        "agent_version": "unified",
        "run_type": run["run_type"],
        "run_id": run["run_id"],
        "pr_number": str(run.get("PR") or "N/A"),
        "scenario_id": row["id"],
        "status": check_report.metric_status(row),
        "reached": reached(reason, row["id"] in plan_blocked),
        "blocked_by": blocked_by,
        **critique_tags(row),
    }
    argv = [
        faire, "metrics", "lifecycle", "--event", "completed",
        "--metric", "agentic_testing.scenario", "--scope-id", row["id"],
        "--instance-id", f"scenario:{row['id']}", "--state-dir", str(state_dir),
    ]  # fmt: skip
    for name, value in tags.items():
        if value:
            argv += ["--tag", f"{name}={value}"]
    if reason:
        argv += ["--reason", reason]
    if row.get("message"):
        argv += ["--message", str(row["message"]).strip()]
    if run.get("source_sha"):
        argv += ["--attribute", f"commit_sha={run['source_sha']}"]
    return argv


def run_quietly(argv, what, name="emit_results"):
    """Return the command's stdout, or None after a warning if it did not succeed."""
    try:
        result = subprocess.run(  # nosec B603 - fixed argv, no shell
            argv, capture_output=True, text=True, timeout=120
        )
    except (OSError, subprocess.SubprocessError) as error:
        print(f"{name}: {what} did not run: {error}", file=sys.stderr)
        return None
    if result.returncode:
        print(f"{name}: {what} exited {result.returncode}", file=sys.stderr)
        return None
    return result.stdout


def send(commands, prefix, name="emit_results"):
    """Run each lifecycle call and upload the metrics.json it wrote under its key."""
    for call in commands:
        stdout = run_quietly(call, "faire metrics lifecycle", name)
        line = next((x for x in (stdout or "").splitlines() if "METRICS_" in x), "")
        if prefix and line:
            path = Path(line.split(" ", 1)[1].strip())
            run_quietly(
                [sys.executable, str(HANDOFF), "upload", prefix,
                 f"metrics/{path.parent.name}/metrics.json", str(path)],
                "uploading metrics.json", name,
            )  # fmt: skip


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("plan_dir", type=Path)
    parser.add_argument("--run-json", type=Path, required=True)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--state-dir", type=Path, required=True)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)

    faire = "faire" if args.dry_run else shutil.which("faire")
    if not faire:
        print("emit_results: faire is not on PATH; results skipped", file=sys.stderr)
        return 0
    try:
        run = json.loads(args.run_json.read_text())
        plan_blocked = plan_blocked_ids(args.plan_dir)
        commands = [
            command(faire, row, run, args.repo, args.state_dir, plan_blocked)
            for row in scenario_rows(args.plan_dir)
        ]
    except (OSError, ValueError, KeyError, TypeError, AttributeError) as error:
        print(f"emit_results: could not read the run: {error!r}", file=sys.stderr)
        return 0
    if args.dry_run:
        print(json.dumps(commands, indent=2))
        return 0
    send(commands, run.get("resources_prefix"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
