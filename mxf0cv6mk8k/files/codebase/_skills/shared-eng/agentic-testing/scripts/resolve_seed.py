#!/usr/bin/env python3
"""Resolve the scenario a Seed run seeds, and where its seeded file goes.

Usage:
  resolve_seed.py --run-context-uri <s3://.../run.json> --scenario-id <id>
                  [--critique-verdict-uri <uri>] [--work-dir <dir>]

It fetches run.json, test_plan.json, and the optional Critique verdict, and writes
`<work dir>/seed_input.json`, whose path it prints. Without a verdict, Seed seeds
the plan entry into `<id>_seeded_scenario.json`. With one, every upload, a blocked
one included, goes to `<id>_seeded_scenario_critique_reseed_<mode>.json`, named by
the verdict's `mode`, so neither the write-once original nor the other mode's reseed
file is ever overwritten; the scenario is the verdict's `revised_scenario`, else the
one the run an execute verdict reviewed used, else the plan entry, and its
`rationale` is the hint, except a `transient_seed_error` verdict, which gives no hint.
`app` is the scenario's own `app`, else the plan's. `critique_verdict_uri` is the
supplied verdict URI, or `null` without one; it is the reseed signal
`handoff.py upload-seed-recipe` reads, with `critique_mode`, the verdict's `mode`
that named the reseed file, or `null`. Seed reads nothing else from
run.json or test_plan.json. `seeded_uri` is `null` when run.json is unreadable or
has no `run_prefix`, or when a supplied verdict cannot be read or has no `seed` or
`execute` `mode`; then the status is `blocked` and no seeded file can be written.

Edge case: Seed blocks when the verdict does not ask for a reseed (an execute
verdict without `needs_reseed`). The orchestrator never sends Seed such a verdict,
since it reruns only Execute for it, so this is just a preventive guard.

`status` is `ready`, or `blocked` with `reason`, `blocked_by`, and `message`
(the seeded file's `blocked_cause`, `blocked_by`, and `reason`). It exits 0 whenever
seed_input.json is written.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import sys
from pathlib import Path
from typing import Any

RESOLVE_SCENARIO = Path(__file__).resolve().with_name("resolve_scenario.py")
SEED_INPUT = "seed_input.json"
TRANSIENT_SEED_ERROR = "transient_seed_error"


def load_resolve_scenario():
    spec = importlib.util.spec_from_file_location("resolve_scenario", RESOLVE_SCENARIO)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


rs = load_resolve_scenario()


RESEED_MODES = ("seed", "execute")


def build(
    context: dict | None,
    scenario_id: str,
    download: rs.Download,
    work_dir: Path,
    critique_verdict_uri: str | None = None,
    fetch_error: str | None = None,
) -> dict:
    prefix = context.get("run_prefix") if isinstance(context, dict) else None
    if not isinstance(prefix, str) or not prefix.strip("/"):
        prefix = None
    seed_input: dict[str, Any] = {
        "status": "ready",
        "reason": None,
        "blocked_by": None,
        "message": None,
        "seeded_uri": (
            f"{prefix.rstrip('/')}/{scenario_id}{rs.SEEDED_SUFFIX}"
            if prefix and not critique_verdict_uri
            else None
        ),
        "critique_verdict_uri": critique_verdict_uri or None,
        "critique_mode": None,
        "scenario": None,
        "app": None,
        "hint": None,
    }
    try:
        if context is None:
            raise rs.setup_block(f"Seed could not read run.json: {fetch_error}")
        if not isinstance(context, dict):
            raise rs.setup_block("run.json is not a JSON object.")
        plan_uri = context.get("plan_uri")
        if not isinstance(plan_uri, str) or not plan_uri:
            raise rs.setup_block("run.json has no plan_uri.")
        if prefix is None:
            raise rs.setup_block("run.json has no run_prefix.")
        plan = rs.fetch_json(
            download, plan_uri, work_dir / "test_plan.json", "test plan"
        )
        rs.plan_entry(plan, scenario_id)
        verdict = None
        if critique_verdict_uri:
            verdict = rs.fetch_json(
                download,
                critique_verdict_uri,
                work_dir / "critique_verdict.json",
                "Critique verdict",
            )
            mode = verdict.get("mode") if isinstance(verdict, dict) else None
            if mode in RESEED_MODES:
                seed_input.update(
                    seeded_uri=f"{prefix.rstrip('/')}/{rs.reseed_name(scenario_id, mode)}",
                    critique_mode=mode,
                )
            verdict = rs.check_verdict(verdict, scenario_id)
        if verdict and not rs.needs_reseed_file(verdict):
            raise rs.setup_block(
                "The Critique verdict does not ask for a reseed (an execute verdict "
                "without needs_reseed); the orchestrator should rerun only Execute."
            )
        reviewed = rs.reviewed_run(download, context, verdict, scenario_id, work_dir)
        scenario, _ = rs.verdict_scenario(verdict, plan, scenario_id, reviewed)
        rationale = verdict.get("rationale") if verdict else None
        if verdict and verdict.get("category") == TRANSIENT_SEED_ERROR:
            rationale = None
        seed_input.update(
            scenario=scenario,
            app=scenario.get("app") or plan.get("app"),
            hint=(
                rationale if isinstance(rationale, str) and rationale.strip() else None
            ),
        )
    except rs.Blocked as block:
        seed_input.update(
            status="blocked",
            reason=block.reason,
            blocked_by=block.blocked_by,
            message=block.message,
        )
    return seed_input


def parser() -> argparse.ArgumentParser:
    root = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    root.add_argument("--run-context-uri", required=True)
    root.add_argument("--scenario-id", required=True)
    root.add_argument("--critique-verdict-uri")
    root.add_argument("--work-dir")
    return root


def main(argv: list[str] | None = None) -> int:
    args = parser().parse_args(argv)
    setup_run = rs.load_setup_run()
    context, fetch_error = None, None
    try:
        run_id = setup_run.run_id_from(os.environ)
        run_json = setup_run.fetch(os.environ, args.run_context_uri, [])[0]
        context = json.loads(run_json.read_text())
    except (ValueError, OSError) as error:
        fetch_error = str(error)
        run_id = os.environ.get("RUN_ID", "run")
    work_dir = Path(
        args.work_dir or setup_run.default_run_dir(run_id) / f"seed-{args.scenario_id}"
    )
    work_dir.mkdir(parents=True, exist_ok=True)
    seed_input = build(
        context,
        args.scenario_id,
        setup_run.download,
        work_dir,
        args.critique_verdict_uri,
        fetch_error,
    )
    out = work_dir / SEED_INPUT
    out.write_text(json.dumps(seed_input, indent=2) + "\n")
    print(out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
