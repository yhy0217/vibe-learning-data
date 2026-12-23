#!/usr/bin/env python3
"""Check one Critique verdict and print the decision to apply and the stage event to emit.

Usage:
  check_critique_verdict.py --mode plan|seed|execute [--scenario-id <id>] \
      --verdict-uri <critique verdict URI, or ""> --run-json <run.json> --work-dir <dir> \
      [--execute-result-uri <the reviewed execute/<id>/attempt-<n>/result.json>]

The orchestrator runs this after every Critique returns, and never runs
`critique_helpers.py validate` itself. The script downloads what `validate` needs for
the mode and passes it the right flags:
- `plan`: the verdict only.
- `seed`: the scenario's entry in `run.json`'s `plan_uri` as `--scenario`.
- `execute`: `--execute-result-uri` as `--original-result`, and the `scenario` of the
  `resolved.json` that result names (else the one beside it) as `--scenario`.
The verdict's `mode` and `scenario_id` must also match the request.

It prints one JSON object:
- `valid`, `problems`: the validate result.
- `decision`, `category`: the verdict's own, or null when it is not valid.
- `applied_decision`: `decision` when the verdict is valid and `run.json`'s
  `critique_apply` is `true`; otherwise `accept`, so shadow mode and every failure
  fail open.
- `verdict_path`: the downloaded verdict; `emit_critique_checks` is true for a valid
  `execute` verdict.
- `stage`: the `critique` `stage.completed` event, and `lifecycle_args`, the same event
  as `faire metrics lifecycle` arguments to add to the run's flags. A valid verdict is
  `passed` with its `category` as reason, its `decision` tag, and one log
  `--attribute skill_note_<n>="<target_skill> · <rule>: <suggestion>"` per
  `suggested_skill_fix` note, `<n>` counting from 1. An invalid verdict, or any failure of this script, is `failed`
  with reason `execution_error` and tag `decision=accept`. Only an empty
  `--verdict-uri`, a Critique that wrote no file, is `output_missing`.

It always exits 0. Standard library only.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any, Callable

SCRIPTS = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPTS))
sys.path.insert(
    0, str(SCRIPTS.parent / "skills" / "agentic-testing-critique" / "scripts")
)
import critique_helpers  # noqa: E402
import handoff  # noqa: E402

MODES = ("plan", "seed", "execute")
FAIL_OPEN = "accept"
MESSAGE_LIMIT = 300

Download = Callable[[str, Path], None]


class CannotCheck(Exception):
    pass


def s3_download(uri: str, path: Path) -> None:
    handoff.download(uri, str(path), None)


def fetch(download: Download, uri: Any, path: Path) -> Any:
    if not isinstance(uri, str) or not uri:
        raise CannotCheck(f"no URI for {path.name}")
    try:
        download(uri, path)
        return json.loads(path.read_text())
    except (OSError, ValueError, SystemExit) as error:
        raise CannotCheck(f"cannot read {uri}: {error}") from error


def one_line(text: str) -> str:
    text = " ".join(str(text).split())
    return text if len(text) <= MESSAGE_LIMIT else text[: MESSAGE_LIMIT - 1] + "…"


def plan_scenario(plan: Any, scenario_id: str) -> Any:
    scenarios = plan.get("scenarios") if isinstance(plan, dict) else None
    for scenario in scenarios if isinstance(scenarios, list) else []:
        if isinstance(scenario, dict) and scenario.get("id") == scenario_id:
            return scenario
    raise CannotCheck(f"the plan has no scenario {scenario_id}")


def validate_inputs(args, run: dict, work: Path, download: Download):
    """The `--scenario` and `--original-result` objects `validate` needs for the mode."""
    if args.mode == "plan":
        return None, None
    if args.mode == "seed":
        plan = fetch(download, run.get("plan_uri"), work / "test_plan.json")
        return plan_scenario(plan, args.scenario_id), None
    sid = args.scenario_id
    original = fetch(download, args.execute_result_uri, work / f"{sid}_result.json")
    if not isinstance(original, dict):
        raise CannotCheck("the Execute result is not a JSON object")
    resolved_uri = original.get("resolved_uri") or (
        args.execute_result_uri.rsplit("/", 1)[0] + "/resolved.json"
    )
    resolved = fetch(download, resolved_uri, work / f"{sid}_resolved.json")
    scenario = resolved.get("scenario") if isinstance(resolved, dict) else None
    if not isinstance(scenario, dict):
        raise CannotCheck(f"{resolved_uri} has no scenario")
    return scenario, original


def request_problems(args, verdict: Any) -> list[str]:
    if not isinstance(verdict, dict):
        return []
    found = []
    if verdict.get("mode") != args.mode:
        found.append(
            f"the verdict's mode is {verdict.get('mode')!r}, not {args.mode!r}"
        )
    expected = None if args.mode == "plan" else args.scenario_id
    if verdict.get("scenario_id") != expected:
        found.append(
            f"the verdict's scenario_id is {verdict.get('scenario_id')!r}, not {expected!r}"
        )
    return found


def skill_notes(verdict: dict) -> list[str]:
    notes = verdict.get("suggested_skill_fix")
    return [
        one_line(f"{n.get('target_skill')} · {n.get('rule')}: {n.get('suggestion')}")
        for n in (notes if isinstance(notes, list) else [])
        if isinstance(n, dict)
    ]


def stage_event(args, valid: bool, verdict: Any, applied: str, failure: str) -> dict:
    scenario_tag = {} if args.mode == "plan" else {"scenario_id": args.scenario_id}
    instance = (
        "critique:plan"
        if args.mode == "plan"
        else f"critique:{args.mode}:{args.scenario_id}"
    )
    if valid:
        decision = verdict["decision"]
        how = "applied" if applied == decision else "not applied: critique_apply=false"
        stage = {
            "outcome": "passed",
            "reason": verdict.get("category"),
            "message": one_line(
                f"{args.mode.capitalize()} critique recommended {decision} "
                f"({verdict.get('category')}; {how})"
            ),
            "tags": {"mode": args.mode, **scenario_tag, "decision": decision},
            "attributes": {
                f"skill_note_{n}": note
                for n, note in enumerate(skill_notes(verdict), start=1)
            },
        }
    else:
        stage = {
            "outcome": "failed",
            "reason": "output_missing" if not args.verdict_uri else "execution_error",
            "message": one_line(f"{failure} (fail open as accept)"),
            "tags": {"mode": args.mode, **scenario_tag, "decision": FAIL_OPEN},
            "attributes": {},
        }
    return {"scope_id": "critique", "instance_id": instance, **stage}


def lifecycle_args(stage: dict) -> list[str]:
    argv = [
        "--event", "completed", "--metric", "agentic_testing.stage",
        "--scope-id", stage["scope_id"], "--instance-id", stage["instance_id"],
        "--outcome", stage["outcome"],
    ]  # fmt: skip
    if stage["reason"]:
        argv += ["--reason", stage["reason"]]
    argv += ["--message", stage["message"]]
    for name, value in stage["tags"].items():
        argv += ["--tag", f"{name}={value}"]
    for name, value in stage["attributes"].items():
        argv += ["--attribute", f"{name}={value}"]
    return argv


def check(args, download: Download) -> dict:
    work = Path(args.work_dir)
    verdict, problems, failure, run = None, [], "", {}
    verdict_path = work / (
        "plan_critique_verdict.json"
        if args.mode == "plan"
        else f"{args.scenario_id}_{args.mode}_critique_verdict.json"
    )
    try:
        work.mkdir(parents=True, exist_ok=True)
        loaded = json.loads(Path(args.run_json).read_text())
        if not isinstance(loaded, dict):
            raise CannotCheck("run.json is not a JSON object")
        run = loaded
        if args.mode != "plan" and not args.scenario_id:
            raise CannotCheck(f"--mode {args.mode} needs --scenario-id")
        if not args.verdict_uri:
            raise CannotCheck("Critique wrote no verdict")
        verdict = fetch(download, args.verdict_uri, verdict_path)
        scenario, original = validate_inputs(args, run, work, download)
        problems = request_problems(args, verdict) + critique_helpers.validate_critique(
            verdict, scenario, original
        )
        if problems:
            failure = f"Critique verdict failed validation: {'; '.join(problems)}"
    except Exception as error:  # noqa: BLE001 - every failure fails open as accept
        failure = (
            str(error)
            if isinstance(error, CannotCheck)
            else f"check_critique_verdict could not check the verdict: {error!r}"
        )
        problems = problems or [failure]
    valid = not failure
    apply = run.get("critique_apply") is True
    decision = verdict.get("decision") if valid else None
    applied = decision if valid and apply else FAIL_OPEN
    stage = stage_event(args, valid, verdict, applied, failure)
    return {
        "valid": valid,
        "problems": problems,
        "mode": args.mode,
        "scenario_id": None if args.mode == "plan" else args.scenario_id,
        "decision": decision,
        "applied_decision": applied,
        "category": verdict.get("category") if valid else None,
        "critique_apply": apply,
        "verdict_path": str(verdict_path) if verdict is not None else None,
        "emit_critique_checks": valid and args.mode == "execute",
        "stage": stage,
        "lifecycle_args": lifecycle_args(stage),
    }


def main(argv: list[str] | None = None, download: Download | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--mode", choices=MODES, required=True)
    parser.add_argument("--scenario-id")
    parser.add_argument("--verdict-uri", default="")
    parser.add_argument("--run-json", required=True)
    parser.add_argument("--work-dir", required=True)
    parser.add_argument("--execute-result-uri")
    args = parser.parse_args(argv)
    result = check(args, download or s3_download)
    print(json.dumps(result, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
