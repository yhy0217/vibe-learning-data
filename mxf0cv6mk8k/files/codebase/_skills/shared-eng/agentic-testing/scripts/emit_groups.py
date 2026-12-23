#!/usr/bin/env python3
"""Emit agentic_testing.failure.completed once per member of failure-groups.json, in the Group stage.

Each failing check and blocked scenario the Group stage placed becomes one
`faire metrics lifecycle` call tagged with its group kind, so the dashboard can count
failures against the defects they come from. The first member of each product and setup
group also carries `lead:true`, so counting leads counts groups, and every member of a product
group with a confirmed_defect check carries `confirmed:true`. Each metrics.json the CLI
writes is uploaded with handoff.py. Metrics never fail the run: anything that goes wrong
is a warning on stderr and exit status 0.

Usage: emit_groups.py <failure-groups.json> --test-run <test_run.json> --run-json <run.json>
           --repo <repo> --state-dir <dir> [--dry-run]
"""
import argparse
import json
import shutil
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(
    0,
    str(
        Path(__file__).resolve().parents[1]
        / "skills"
        / "agentic-testing-group-failures"
        / "scripts"
    ),
)
import emit_results  # noqa: E402
from failure_groups import latest_review  # noqa: E402

NAME = "emit_groups"
CONFIRMED = "confirmed_defect"


def classifications(test_run):
    """Map (scenario_id, check_id) to the check's latest failure_reviews classification."""
    found = {}
    for row in test_run.get("scenarios") or []:
        for index, check in enumerate(row.get("checks") or [], start=1):
            if check.get("verdict") == "fail":
                review = latest_review(row, index)
                found[(row.get("id"), index)] = (
                    review.get("classification") or "unconfirmed"
                )
    return found


def members(groups, classes):
    """Yield (member, kind, tags, reason, message) for every member the file places."""
    for group in groups.get("product_groups") or []:
        placed = group.get("members") or []
        keys = [(m.get("scenario_id"), m.get("check_id")) for m in placed]
        confirmed = any(classes.get(key) == CONFIRMED for key in keys)
        for index, (member, key) in enumerate(zip(placed, keys)):
            tags = {
                "group_id": group.get("id"),
                "tier": group.get("tier"),
                "classification": classes.get(key),
                "confirmed": "true" if confirmed else None,
                "lead": "true" if index == 0 else None,
            }
            yield member, "product", tags, None, group.get("defect")
    for group in groups.get("setup_groups") or []:
        for index, member in enumerate(group.get("members") or []):
            tags = {
                "group_id": group.get("id"),
                "blocked_by": group.get("blocked_by"),
                "lead": "true" if index == 0 else None,
            }
            yield member, "setup", tags, group.get("reason"), None
    for entry in groups.get("excluded") or []:
        tags = {"classification": entry.get("classification")}
        yield entry, "excluded", tags, None, None


def command(faire, member, kind, extra, reason, message, run, repo, state_dir):
    sid = member["scenario_id"]
    check = member.get("check_id")
    tags = {
        "repo": repo,
        "agent_version": "unified",
        "run_type": run["run_type"],
        "run_id": run["run_id"],
        "pr_number": str(run.get("PR") or "N/A"),
        "subject": str(run.get("subject") or "N/A"),
        "scenario_id": sid,
        "group_kind": kind,
        **extra,
    }
    argv = [
        faire, "metrics", "lifecycle", "--event", "completed",
        "--metric", "agentic_testing.failure", "--scope-id", kind,
        "--instance-id", f"failure:{sid}:{check if check is not None else 'blocked'}",
        "--state-dir", str(state_dir),
    ]  # fmt: skip
    for name, value in tags.items():
        if value:
            argv += ["--tag", f"{name}={value}"]
    if reason:
        argv += ["--reason", reason]
    if message:
        argv += ["--message", str(message).strip()]
    if run.get("source_sha"):
        argv += ["--attribute", f"commit_sha={run['source_sha']}"]
    return argv


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("groups", type=Path)
    parser.add_argument("--test-run", type=Path, required=True)
    parser.add_argument("--run-json", type=Path, required=True)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--state-dir", type=Path, required=True)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)

    faire = "faire" if args.dry_run else shutil.which("faire")
    if not faire:
        print(f"{NAME}: faire is not on PATH; groups skipped", file=sys.stderr)
        return 0
    try:
        run = json.loads(args.run_json.read_text())
        groups = json.loads(args.groups.read_text())
        test_run = json.loads(args.test_run.read_text())
        classes = classifications(test_run)
        commands = [
            command(faire, *placed, run, args.repo, args.state_dir)
            for placed in members(groups, classes)
        ]
    except (OSError, ValueError, KeyError, TypeError, AttributeError) as error:
        print(f"{NAME}: could not read the groups: {error!r}", file=sys.stderr)
        return 0
    if args.dry_run:
        print(json.dumps(commands, indent=2))
        return 0
    emit_results.send(commands, run.get("resources_prefix"), NAME)
    return 0


if __name__ == "__main__":
    sys.exit(main())
