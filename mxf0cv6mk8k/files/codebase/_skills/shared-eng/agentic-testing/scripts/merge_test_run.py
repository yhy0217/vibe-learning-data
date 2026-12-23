#!/usr/bin/env python3
"""Collect one run's stage results and merge them into the canonical test_run.json.

Usage:
  merge_test_run.py --run-json <run.json> --coordination <coordination file>
                    [--plan-dir <dir>] [--checkout <dir>]

The Report stage's Collect and Merge steps. It reads `plan_dir` and every prefix
from run.json, and each scenario's Report inputs from the coordination file's
`scenarios.<scenario_id>` entry: `execute_attempt_prefix` (or `none`),
`critique_uris`, `final_critique_decision`, `retried`, and `execute_return`, the
slim Execute return. A scenario with none of the first four is found in S3: its
Execute prefix is the highest `attempt-<n>`, its seeded file the `seed` reseed file
when it exists, else the original, and its Critique files
`critique/<scenario_id>_seed_critique_verdict.json` and
`critique/<scenario_id>_execute_critique_verdict.json` when present.

It downloads into `<plan_dir>` everything the renderer reads, tries each download
once, and keeps going when one fails. It writes `test_run.json`, one row per planned
scenario, and rewrites `test_plan.json` with each run's resolved scenario and its
seeding status. Only a missing run.json, a checkout not at `source_sha`, or a
`test_plan.json` that does not download is `blocked`, with exit 1. It prints JSON.

Rows, in this order:
- A scenario the plan blocked is `blocked` with its `blocked_reason` as `message`,
  `scenario` and `unreachable`, and every row `blocked`; nothing is downloaded.
- Each scenario's Execute result is `<plan_dir>/run/<scenario_id>/result.json`, from
  the final attempt prefix. Its `status`, `message`, `blocked_by`, `reason`,
  `failure_reviews`, and `steps` rows are copied unchanged, with a non-null `video`
  and its `device`. On a `blocked` result, as the canonical contract requires,
  every judged step becomes `blocked`; its `evidence` starts with the verdict it
  had and the row's `blocked_by` and `reason`, as not trusted. On an `execute` `relabel`, the execute verdict's
  `revised_result` replaces `status`, `reason`, `blocked_by`, `message`, and `steps`,
  and a `blocked` one gets the same step rewrite.
  Without Critique fields, the relabel is the execute verdict's own `decision`.
- Without one, a scenario with `data` whose seeded file is not `created` is
  seed-blocked: the seed's `reason` as `message`, its `blocked_by` and
  `blocked_cause`, else `data_seeder` and `seed_failed`.
- Any other is blocked with the slim Execute return's `message`, `blocked_by`, and
  `reason` when it is `blocked`, else "No Execute evidence was recorded", `infra`,
  and `setup`. A blocked row has one `steps` row per planned step with an
  `expected_result`: its `step_number`, counting from 1, that `expected_result`,
  and verdict `blocked`.

Every row's `observations` is the Execute result's string, else `""`, with
`— Critique: <rationale>` appended for the seed, then the execute, Critique file;
on an empty string it is just `Critique: <rationale>`. `critique_decisions` is the
passed `final_critique_decision`, each stage `none` when missing.

A row's `skill_notes` lists each seed, then execute, Critique note on another skill,
`{mode, target_skill, rule, suggestion}`, from its `suggested_skill_fix` list; it is
left out when there are none. The plan Critique file's notes go in
test_run.json's top-level `skill_notes` the same way. Each execute Critique file's
`discrepancies` are added to test_plan.json's `discrepancies`, skipping an entry
whose `claim` and `code_does` are already there. Unless run.json's `critique_apply`
is `true`, the merge adds no Critique rationale, skill note, discrepancy, or seed
`revised_scenario`.

The resolved.json the result names replaces the plan entry with its `scenario` and
names the seeded file; with none, `retried` picks the `seed` reseed file, else the
original. With neither a resolved scenario nor an Execute prefix, the seed verdict's
non-null `revised_scenario` is the plan entry. The seeded file is saved to
`<plan_dir>/seeded/<scenario_id>_seeded_scenario.json`.
A scenario with `data` and no `blocked_reason` gets that file's `seeded_data_status`,
or a blocked "No seeded data was recorded" one without it; a `created` file also
gives its `steps` when no resolved scenario replaced the entry.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import re
import shutil
import subprocess  # nosec B404 - fixed git argv, no shell
import sys
from pathlib import Path
from typing import Any, Callable

RESOLVE_SCENARIO = Path(__file__).resolve().with_name("resolve_scenario.py")


def load_resolve_scenario():
    spec = importlib.util.spec_from_file_location("resolve_scenario", RESOLVE_SCENARIO)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


rs = load_resolve_scenario()

Download = Callable[[str, Path], None]
ListAttempts = Callable[[str], list]

CRITIQUE_FIELDS = (
    "execute_attempt_prefix",
    "critique_uris",
    "final_critique_decision",
    "retried",
)
CRITIQUE_STAGES = ("seed", "execute")
NOTE_FIELDS = ("target_skill", "rule", "suggestion")
CRITIQUE_DECISIONS = {"accept", "relabel", "patch_plan", "reseed"}
RELABEL_FIELDS = ("status", "reason", "blocked_by", "message", "steps")
COPIED_FIELDS = ("status", "message", "blocked_by", "reason", "failure_reviews")
BLOCKED_STEP_VERDICTS = ("blocked", "inconclusive")
PLAN_BLOCK = ("scenario", "unreachable")
SEED_BLOCK = ("data_seeder", "seed_failed")
NO_EVIDENCE = ("No Execute evidence was recorded", "infra", "setup")
NO_SEEDED_FILE = {"status": "blocked", "reason": "No seeded data was recorded"}
ATTEMPT = re.compile(r"PRE attempt-([0-9]+)/")
DOWNLOAD_ERRORS = (OSError, ValueError, SystemExit)


def read_json(path: Path) -> Any:
    try:
        return json.loads(path.read_text())
    except (OSError, ValueError):
        return None


def safe_id(scenario_id: Any) -> bool:
    return (
        isinstance(scenario_id, str)
        and bool(scenario_id)
        and scenario_id not in (".", "..")
        and Path(scenario_id).name == scenario_id
    )


class Collector:
    """Tries each download once and records the ones that failed."""

    def __init__(self, download: Download):
        self.download = download
        self.missing: list[str] = []

    def get(self, uri: str, path: Path) -> bool:
        try:
            self.download(uri, path)
        except DOWNLOAD_ERRORS:
            self.missing.append(uri)
            return False
        return True

    def get_json(self, uri: str, path: Path) -> Any:
        return read_json(path) if self.get(uri, path) else None


def passes_critique_fields(entry: dict) -> bool:
    return any(field in entry for field in CRITIQUE_FIELDS)


def attempt_prefix(
    entry: dict,
    resources_prefix: str,
    scenario_id: str,
    list_attempts: ListAttempts,
    collector: Collector,
) -> str | None:
    """The final Execute prefix: the passed one, else the highest attempt in S3."""
    if passes_critique_fields(entry):
        prefix = entry.get("execute_attempt_prefix")
        if not isinstance(prefix, str) or prefix in ("", "none"):
            return None
        return prefix.rstrip("/") + "/"
    folder = f"{resources_prefix}/execute/{scenario_id}/"
    try:
        attempts = list_attempts(folder)
    except DOWNLOAD_ERRORS:
        collector.missing.append(folder)
        return None
    return f"{folder}attempt-{max(attempts)}/" if attempts else None


def critique_files(
    entry: dict, resources: str, collector: Collector, plan_dir: Path, sid: str
):
    """The `seed` and `execute` Critique files, by mode.

    They are the files `critique_uris` names, else the fixed verdict files in S3.
    """
    if not passes_critique_fields(entry):
        files = {}
        for stage in CRITIQUE_STAGES:
            verdict = collector.get_json(
                f"{resources}/critique/{sid}_{stage}_critique_verdict.json",
                plan_dir / "critique_verdicts" / f"{sid}_{stage}.json",
            )
            if isinstance(verdict, dict) and verdict.get("mode") == stage:
                files[stage] = verdict
        return files
    uris = entry.get("critique_uris")
    if isinstance(uris, dict):
        uris = list(uris.values())
    files = {}
    for index, uri in enumerate(uris if isinstance(uris, list) else []):
        if not isinstance(uri, str) or not uri:
            continue
        verdict = collector.get_json(
            uri, plan_dir / "critique_verdicts" / f"{sid}_{index}.json"
        )
        mode = verdict.get("mode") if isinstance(verdict, dict) else None
        if mode in CRITIQUE_STAGES:
            files[mode] = verdict
    return files


def skill_notes(verdict: Any) -> list[dict]:
    """A Critique file's `suggested_skill_fix` list as notes, each with its `mode`."""
    if not isinstance(verdict, dict):
        return []
    fix = verdict.get("suggested_skill_fix")
    notes = fix if isinstance(fix, list) else []
    return [
        {"mode": verdict.get("mode"), **{field: note[field] for field in NOTE_FIELDS}}
        for note in notes
        if isinstance(note, dict)
        and all(
            isinstance(note.get(field), str) and note[field].strip()
            for field in NOTE_FIELDS
        )
    ]


def with_notes(row: dict, files: dict) -> dict:
    notes = [
        note for stage in CRITIQUE_STAGES for note in skill_notes(files.get(stage))
    ]
    return {**row, "skill_notes": notes} if notes else row


def execute_discrepancies(files: dict) -> list[dict]:
    entries = (files.get("execute") or {}).get("discrepancies")
    entries = entries if isinstance(entries, list) else []
    return [
        {
            "claim": entry["claim"],
            "code_does": entry["code_does"],
            "consequence": entry.get("consequence"),
        }
        for entry in entries
        if isinstance(entry, dict)
        and isinstance(entry.get("claim"), str)
        and entry["claim"].strip()
        and isinstance(entry.get("code_does"), str)
        and entry["code_does"].strip()
    ]


def add_discrepancies(existing: Any, found: list[dict]) -> list:
    merged = list(existing) if isinstance(existing, list) else []
    seen = {
        (entry.get("claim"), entry.get("code_does"))
        for entry in merged
        if isinstance(entry, dict)
    }
    for entry in found:
        key = (entry["claim"], entry["code_does"])
        if key not in seen:
            seen.add(key)
            merged.append(entry)
    return merged


def critique_applied(context: dict) -> bool:
    """Critique output reaches the report only when run.json's `critique_apply` is `true`."""
    return context.get("critique_apply") is True


def critique_decisions(entry: dict) -> dict:
    decisions = entry.get("final_critique_decision")
    decisions = decisions if isinstance(decisions, dict) else {}
    return {
        stage: (
            decisions.get(stage)
            if decisions.get(stage) in CRITIQUE_DECISIONS
            else "none"
        )
        for stage in CRITIQUE_STAGES
    }


def with_rationale(observations: Any, files: dict) -> str:
    text = observations if isinstance(observations, str) else ""
    for stage in CRITIQUE_STAGES:
        rationale = (files.get(stage) or {}).get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            continue
        note = f"Critique: {rationale.strip()}"
        text = f"{text} — {note}" if text else note
    return text


def blocked_row(scenario: dict, message: Any, blocked_by: Any, reason: Any) -> dict:
    return {
        "status": "blocked",
        "message": message,
        "blocked_by": blocked_by,
        "reason": reason,
        "failure_reviews": [],
        "steps": [
            {
                "step_number": number,
                "expected_result": step["expected_result"],
                "verdict": "blocked",
            }
            for number, step in enumerate(scenario.get("steps") or [], start=1)
            if isinstance(step, dict) and step.get("expected_result")
        ],
    }


def seed_blocked_row(scenario: dict, seeded: Any) -> dict:
    """A seed-blocked row: the seed's `reason`, `blocked_by`, and `blocked_cause`."""
    status = seeded.get("seeded_data_status") if isinstance(seeded, dict) else None
    status = status if isinstance(status, dict) else NO_SEEDED_FILE
    return blocked_row(
        scenario,
        status.get("reason") or NO_SEEDED_FILE["reason"],
        status.get("blocked_by") or SEED_BLOCK[0],
        status.get("blocked_cause") or SEED_BLOCK[1],
    )


def no_evidence_row(scenario: dict, slim: Any) -> dict:
    if isinstance(slim, dict) and slim.get("status") == "blocked":
        return blocked_row(
            scenario,
            slim.get("message") or NO_EVIDENCE[0],
            slim.get("blocked_by") or NO_EVIDENCE[1],
            slim.get("reason") or NO_EVIDENCE[2],
        )
    return blocked_row(scenario, *NO_EVIDENCE)


def unjudged_step(step: Any, row: dict) -> Any:
    """A blocked row's step: a judged verdict becomes `blocked`, kept in `evidence`."""
    if not isinstance(step, dict) or step.get("verdict") in BLOCKED_STEP_VERDICTS:
        return step
    cause = ": ".join(str(row[key]) for key in ("blocked_by", "reason") if row.get(key))
    kept = (
        f"Was {step.get('verdict')} before the block"
        f"{f' ({cause})' if cause else ''}; not trusted."
    )
    evidence = step.get("evidence")
    return {
        **step,
        "verdict": "blocked",
        "evidence": f"{kept} {evidence}" if evidence else kept,
    }


def unjudge_blocked(row: dict) -> None:
    if row.get("status") == "blocked" and isinstance(row.get("steps"), list):
        row["steps"] = [unjudged_step(step, row) for step in row["steps"]]


def execute_row(result: dict) -> dict:
    row = {field: result.get(field) for field in COPIED_FIELDS}
    if not isinstance(row["failure_reviews"], list):
        row["failure_reviews"] = []
    row["steps"] = result.get("steps") if isinstance(result.get("steps"), list) else []
    unjudge_blocked(row)
    if result.get("video") is not None:
        row["video"] = result["video"]
    if "device" in result:
        row["device"] = result["device"]
    return row


def is_created(seeded: Any) -> bool:
    status = seeded.get("seeded_data_status") if isinstance(seeded, dict) else None
    return isinstance(status, dict) and status.get("status") == "created"


def seeded_steps(seeded: dict) -> Any:
    scenario = seeded.get("scenario")
    return scenario.get("steps") if isinstance(scenario, dict) else None


def fallback_seeded_file(entry: dict, run_prefix: str, sid: str, collector, path):
    """Download the seeded file when no resolved.json names one; True when it did.

    Only a seed rerun can leave a scenario with no Execute, so `retried` picks the
    `seed` reseed file. Without Critique fields, the reseed file wins when it exists.
    """
    seed_reseed = f"{run_prefix}/{rs.reseed_name(sid, 'seed')}"
    original = f"{run_prefix}/{sid}{rs.SEEDED_SUFFIX}"
    if passes_critique_fields(entry):
        return collector.get(
            seed_reseed if entry.get("retried") is True else original, path
        )
    try:
        collector.download(seed_reseed, path)
        return True
    except DOWNLOAD_ERRORS:
        return collector.get(original, path)


def merge_scenario(
    scenario: dict,
    entry: dict,
    context: dict,
    plan_dir: Path,
    collector: Collector,
    list_attempts: ListAttempts,
) -> tuple[dict, dict, list[dict]]:
    """Return the scenario's test_run.json row, its rewritten plan entry, and the
    execute Critique's discrepancies."""
    sid = scenario["id"]
    resources = context["resources_prefix"].rstrip("/")
    files = critique_files(entry, resources, collector, plan_dir, sid)
    shown = files if critique_applied(context) else {}
    decisions = critique_decisions(entry)
    if scenario.get("blocked_reason"):
        row = blocked_row(scenario, scenario["blocked_reason"], *PLAN_BLOCK)
        row["observations"] = with_rationale("", shown)
        return (
            {"id": sid, **with_notes(row, shown), "critique_decisions": decisions},
            scenario,
            [],
        )

    run_prefix = context["run_prefix"].rstrip("/")
    collector.get(f"{resources}/critique/{sid}/", plan_dir / "critique" / sid)

    result, resolved = None, None
    prefix = attempt_prefix(entry, resources, sid, list_attempts, collector)
    run_dir = plan_dir / "run" / sid
    shutil.rmtree(run_dir, ignore_errors=True)
    if prefix and collector.get(prefix, run_dir):
        result = read_json(run_dir / "result.json")
        result = result if isinstance(result, dict) else None
    if (
        result
        and isinstance(result.get("resolved_uri"), str)
        and result["resolved_uri"]
    ):
        resolved = collector.get_json(
            result["resolved_uri"], plan_dir / "resolved" / f"{sid}.json"
        )
        resolved = resolved if isinstance(resolved, dict) else None

    planned = dict(scenario)
    overlay = resolved.get("scenario") if resolved else None
    revised = (shown.get("seed") or {}).get("revised_scenario")
    if isinstance(overlay, dict) and overlay.get("id") == sid:
        planned = dict(overlay)
    elif prefix is None and isinstance(revised, dict) and revised.get("id") == sid:
        planned = dict(revised)

    seeded_path = plan_dir / "seeded" / f"{sid}{rs.SEEDED_SUFFIX}"
    seeded_path.unlink(missing_ok=True)
    seeded_uri = resolved.get("seeded_uri") if resolved else None
    if isinstance(seeded_uri, str) and seeded_uri:
        got = collector.get(seeded_uri, seeded_path)
    elif planned.get("data"):
        got = fallback_seeded_file(entry, run_prefix, sid, collector, seeded_path)
    else:
        got = False
    seeded = read_json(seeded_path) if got else None

    if planned.get("data"):
        if is_created(seeded):
            planned["seeded_data_status"] = seeded["seeded_data_status"]
            steps = seeded_steps(seeded)
            if steps is not None and not isinstance(overlay, dict):
                planned["steps"] = steps
        elif isinstance(seeded, dict) and isinstance(
            seeded.get("seeded_data_status"), dict
        ):
            planned["seeded_data_status"] = seeded["seeded_data_status"]
        else:
            planned["seeded_data_status"] = dict(NO_SEEDED_FILE)

    if result is not None:
        row = execute_row(result)
        verdict = files.get("execute") or {}
        revised = verdict.get("revised_result")
        decision = (
            decisions["execute"]
            if passes_critique_fields(entry)
            else verdict.get("decision")
        )
        if decision == "relabel" and isinstance(revised, dict):
            row.update({field: revised.get(field) for field in RELABEL_FIELDS})
            unjudge_blocked(row)
    elif planned.get("data") and not is_created(seeded):
        row = seed_blocked_row(planned, seeded)
    else:
        row = no_evidence_row(planned, entry.get("execute_return"))
    row["observations"] = with_rationale(
        result.get("observations") if result else "", shown
    )
    return (
        {"id": sid, **with_notes(row, shown), "critique_decisions": decisions},
        planned,
        execute_discrepancies(shown),
    )


def merge(
    context: dict,
    coordination: Any,
    plan_dir: Path,
    download: Download,
    list_attempts: ListAttempts,
) -> dict:
    collector = Collector(download)
    plan_path = plan_dir / "test_plan.json"
    plan = collector.get_json(context.get("plan_uri") or "", plan_path)
    if not isinstance(plan, dict):
        return {"status": "blocked", "reason": "test_plan.json did not download"}
    resources = context["resources_prefix"].rstrip("/")
    collector.get(f"{resources}/plan/pr_context.json", plan_dir / "pr_context.json")
    plan_notes = skill_notes(
        collector.get_json(
            f"{resources}/critique/plan_critique_verdict.json",
            plan_dir / "critique_verdicts" / "plan.json",
        )
    )
    plan_notes = plan_notes if critique_applied(context) else []
    entries = coordination.get("scenarios") if isinstance(coordination, dict) else None
    entries = entries if isinstance(entries, dict) else {}
    rows, scenarios, discrepancies = [], [], []
    for scenario in plan.get("scenarios") or []:
        if not isinstance(scenario, dict) or not safe_id(scenario.get("id")):
            scenarios.append(scenario)
            continue
        entry = entries.get(scenario["id"])
        row, planned, found = merge_scenario(
            scenario,
            entry if isinstance(entry, dict) else {},
            context,
            plan_dir,
            collector,
            list_attempts,
        )
        rows.append(row)
        scenarios.append(planned)
        discrepancies += found
    merged = {**plan, "scenarios": scenarios}
    if discrepancies:
        merged["discrepancies"] = add_discrepancies(
            plan.get("discrepancies"), discrepancies
        )
    plan_path.write_text(json.dumps(merged, indent=2) + "\n")
    run = {"scenarios": rows, **({"skill_notes": plan_notes} if plan_notes else {})}
    run_path = plan_dir / "test_run.json"
    run_path.write_text(json.dumps(run, indent=2) + "\n")
    return {
        "status": "ready",
        "test_run": str(run_path),
        "test_plan": str(plan_path),
        "scenarios": len(rows),
        "missing_downloads": collector.missing,
    }


def checkout_sha(checkout: Path) -> str | None:
    try:
        result = subprocess.run(  # nosec B603 B607 - fixed git argv, no shell
            ["git", "-C", str(checkout), "rev-parse", "HEAD"],
            capture_output=True,
            text=True,
        )
    except OSError:
        return None
    return result.stdout.strip() if result.returncode == 0 else None


def gate(context: Any, checkout: str | None) -> str | None:
    if not isinstance(context, dict):
        return "run.json is missing or unreadable"
    for field in ("run_prefix", "resources_prefix", "plan_uri", "source_sha"):
        if not isinstance(context.get(field), str) or not context[field]:
            return f"run.json has no {field}"
    if checkout != context["source_sha"]:
        return "the checkout is not at source_sha"
    return None


def list_s3_attempts(handoff) -> ListAttempts:
    def list_attempts(folder: str) -> list:
        result = handoff.aws("s3", "ls", folder)
        if result.returncode not in (0, 1):
            raise ValueError(result.stderr.strip())
        return [int(n) for n in ATTEMPT.findall(result.stdout)]

    return list_attempts


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--run-json", type=Path, required=True)
    parser.add_argument("--coordination", type=Path, required=True)
    parser.add_argument("--plan-dir", type=Path)
    parser.add_argument("--checkout", type=Path, default=Path("."))
    args = parser.parse_args(argv)
    context = read_json(args.run_json)
    problem = gate(context, checkout_sha(args.checkout))
    if problem is None:
        setup_run = rs.load_setup_run()
        plan_dir = args.plan_dir or Path(context.get("plan_dir") or "")
        if not str(plan_dir) or str(plan_dir) == ".":
            problem = "run.json has no plan_dir"
    if problem:
        print(json.dumps({"status": "blocked", "reason": problem}))
        return 1
    plan_dir.mkdir(parents=True, exist_ok=True)
    result = merge(
        context,
        read_json(args.coordination),
        plan_dir,
        setup_run.download,
        list_s3_attempts(setup_run.load_handoff()),
    )
    print(json.dumps(result))
    return 0 if result["status"] == "ready" else 1


if __name__ == "__main__":
    sys.exit(main())
