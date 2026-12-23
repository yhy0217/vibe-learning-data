#!/usr/bin/env python3
"""Emit agentic_testing.critique_check.completed once per check_verdicts entry of an execute Critique.

Each entry of an `execute` verdict's `check_verdicts` becomes one
`faire metrics lifecycle` call tagged with the entry's `category` and `action`, so the
dashboard can count Critique's per-check judgements. A plan or seed verdict has no
`check_verdicts` and sends nothing. Each metrics.json the CLI writes is
uploaded with handoff.py. Metrics never fail the run: anything that goes wrong is a warning
on stderr and exit status 0.

Usage: emit_critique_checks.py <critique verdict.json> --run-json <run.json> --repo <repo>
           --state-dir <dir> [--dry-run]
"""
import argparse
import json
import shutil
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import emit_results  # noqa: E402

NAME = "emit_critique_checks"
MODE = "execute"


def entries(verdict):
    """Yield each execute check_verdicts entry that has a positive integer check_id."""
    if verdict.get("mode") != MODE:
        return
    for entry in verdict.get("check_verdicts") or []:
        check = entry.get("check_id") if isinstance(entry, dict) else None
        if isinstance(check, int) and not isinstance(check, bool) and check > 0:
            yield entry
        else:
            print(f"{NAME}: skipped a check_verdicts entry: {entry!r}", file=sys.stderr)


def command(faire, verdict, entry, run, repo, state_dir):
    sid = verdict.get("scenario_id")
    check = entry["check_id"]
    tags = {
        "repo": repo,
        "agent_version": "unified",
        "run_type": run["run_type"],
        "run_id": run["run_id"],
        "pr_number": str(run.get("PR") or "N/A"),
        "subject": str(run.get("subject") or "N/A"),
        "mode": MODE,
        "scenario_id": sid,
        "check_id": str(check),
        "category": entry.get("category"),
        "action": entry.get("action"),
    }
    argv = [
        faire, "metrics", "lifecycle", "--event", "completed",
        "--metric", "agentic_testing.critique_check", "--scope-id", MODE,
        "--instance-id", f"critique_check:{MODE}:{sid}:{check}",
        "--state-dir", str(state_dir),
    ]  # fmt: skip
    for name, value in tags.items():
        if value:
            argv += ["--tag", f"{name}={value}"]
    if run.get("source_sha"):
        argv += ["--attribute", f"commit_sha={run['source_sha']}"]
    return argv


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("verdict", type=Path)
    parser.add_argument("--run-json", type=Path, required=True)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--state-dir", type=Path, required=True)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)

    faire = "faire" if args.dry_run else shutil.which("faire")
    if not faire:
        print(f"{NAME}: faire is not on PATH; Critique checks skipped", file=sys.stderr)
        return 0
    try:
        run = json.loads(args.run_json.read_text())
        verdict = json.loads(args.verdict.read_text())
        commands = [
            command(faire, verdict, entry, run, args.repo, args.state_dir)
            for entry in entries(verdict)
        ]
    except (OSError, ValueError, KeyError, TypeError, AttributeError) as error:
        print(f"{NAME}: could not read the verdict: {error!r}", file=sys.stderr)
        return 0
    if args.dry_run:
        print(json.dumps(commands, indent=2))
        return 0
    emit_results.send(commands, run.get("resources_prefix"), NAME)
    return 0


if __name__ == "__main__":
    sys.exit(main())
