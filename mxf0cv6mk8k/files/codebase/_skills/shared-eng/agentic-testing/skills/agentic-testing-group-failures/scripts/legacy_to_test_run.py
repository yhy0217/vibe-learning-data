#!/usr/bin/env python3
"""Convert a legacy frontend agentic E2E run into the files the Group stage reads.

Runs before the shared pipeline wrote one result.json per test under
<results_dir>/<test_id>/ and listed the tests in testCases.json. This writes
<out_dir>/test_run.json with one row per test and one check per row, so an
archived run can be regrouped with the agentic-testing-group-failures skill.

Usage: legacy_to_test_run.py <results_dir> <testCases.json> <out_dir>

Mapping, per the legacy statuses in the frontend's test-result-classification.md:
  PASSED                                  passed, one pass check
  FAILED, PARTIAL                         failed, one fail check whose evidence is the error and notes
  BLOCKED, TIMEOUT, TEST_SETUP_TEARDOWN_FAILED
                                          blocked, with the error as message,
                                          and blocked_by infra, reason timeout for TIMEOUT
  no result.json                          blocked, "No result.json was recorded"
  unreadable or non-object result.json    blocked, "result.json could not be read"
A missing or unreadable result.json and TEST_SETUP_TEARDOWN_FAILED get blocked_by
infra and reason setup. A blocked row whose blocker names missing seeded data,
as the run databases record it, gets blocked_by data_seeder, reason
data_incorrect and a message starting with "fixture_seed_data: ". Other blocks
keep no pair, since the legacy statuses do not say which group they belong to. A
BLOCKED row with blocker_code NOT_ATTEMPTED_TIME_BUDGET also gets blocked_by infra and
reason timeout, which wins over any other pair.
Legacy runs kept no failure_reviews, so every failing check groups as unconfirmed.
"""
import argparse
import json
import sys
from collections import Counter
from pathlib import Path

FINISHED = {
    "PASSED": ("passed", "pass"),
    "FAILED": ("failed", "fail"),
    "PARTIAL": ("failed", "fail"),
}
MISSING = "No result.json was recorded"
TIMEOUT = {"blocked_by": "infra", "reason": "timeout"}
SETUP = {"blocked_by": "infra", "reason": "setup"}
SEED = {"blocked_by": "data_seeder", "reason": "data_incorrect"}
UNREADABLE = "result.json could not be read"
SEED_TAG = "fixture_seed_data"
SEED_BLOCKERS = ("missing seeded data", "missing_seeded_data")
TIME_BUDGET = "NOT_ATTEMPTED_TIME_BUDGET"


def seed_blocked(blocker):
    return str(blocker or "").strip().lower() in SEED_BLOCKERS


def notes_of(result):
    observations = result.get("observations")
    notes = observations.get("notes") if isinstance(observations, dict) else None
    return notes if isinstance(notes, str) else None


def row_for(test_id, result):
    if not isinstance(result, dict):
        reason = MISSING if result is None else UNREADABLE
        return {
            "id": test_id,
            "status": "blocked",
            "message": reason,
            **SETUP,
            "checks": [{"verdict": "blocked", "evidence": reason}],
        }
    status = str(result.get("status") or "").upper()
    error = result.get("error") if isinstance(result.get("error"), str) else ""
    notes = notes_of(result)
    evidence = " ".join(part for part in (error, notes) if part)
    row = {"id": test_id, "failure_reviews": [], "observations": notes}
    if status in FINISHED:
        row_status, verdict = FINISHED[status]
        checks = [{"verdict": verdict, "evidence": evidence}]
        return {**row, "status": row_status, "checks": checks}
    seeded = seed_blocked(result.get("blocker"))
    reason = error or f"Legacy status {status or 'missing'}"
    if seeded:
        reason = f"{SEED_TAG}: {reason}"
    row = {**row, "status": "blocked", "message": reason}
    if status == "TEST_SETUP_TEARDOWN_FAILED":
        row.update(SETUP)
    if seeded:
        row.update(SEED)
    if timed_out(status, result):
        row.update(TIMEOUT)
    return {**row, "checks": [{"verdict": "blocked", "evidence": evidence or reason}]}


def read_result(path):
    if not path.is_file():
        return None
    try:
        result = json.loads(path.read_text())
    except (OSError, UnicodeDecodeError, json.JSONDecodeError):
        return UNREADABLE
    return UNREADABLE if result is None else result


def timed_out(status, result):
    code = str(result.get("blocker_code") or "").upper()
    return status == "TIMEOUT" or (status == "BLOCKED" and code == TIME_BUDGET)


def convert(results_dir, test_cases):
    rows = []
    for case in test_cases.get("test_cases") or []:
        test_id = case.get("test_id")
        path = Path(results_dir) / str(test_id) / "result.json"
        rows.append(row_for(test_id, read_result(path)))
    return {"scenarios": rows}


def main(argv=None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("results_dir", type=Path)
    parser.add_argument("test_cases", type=Path)
    parser.add_argument("out_dir", type=Path)
    args = parser.parse_args(argv)
    run = convert(args.results_dir, json.loads(args.test_cases.read_text()))
    args.out_dir.mkdir(parents=True, exist_ok=True)
    (args.out_dir / "test_run.json").write_text(json.dumps(run, indent=2) + "\n")
    print(json.dumps(Counter(row["status"] for row in run["scenarios"]), indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
