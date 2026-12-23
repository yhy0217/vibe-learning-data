#!/usr/bin/env python3
"""
record_mq_culprit_results.py — the `record` operation of the `mq_culprit_finalize` profile.

Picks the final per-PR verdicts for a merge-queue batch, writes one result file per PR where
backend's `analyze-mq-failure` upload script expects them, runs that script, and prints the
outcome as JSON for the caller. It posts nothing to Slack: the caller owns any messaging.

The escalation's verdicts are used when they hold exactly one verdict for each PR in the batch.
Otherwise the first analysis's verdicts are used.

Prints to stdout:

    {
      "culprits": [{"pr_number": 1, "confidence": "high"}],
      "decision_source": "agent_escalation" | "agent",
      "escalation": "yes" | "no" | "failed",
      "verdicts": [...],
      "upload": {"exit_code": 0, "output": "..."}
    }

Exit codes:
    0 — The outcome was printed, including when the upload failed (see `upload.exit_code`).
    1 — No usable verdicts: the first analysis doesn't cover every PR in the batch.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import subprocess  # nosec B404
import sys
from pathlib import Path
from typing import Any

UPLOAD_SCRIPT = (
    ".agents/skills/analyze-mq-failure/scripts/upload_analysis_results_to_s3.sh"
)
RESULT_FIELDS = ("pr", "pr_number", "is_culprit", "confidence", "justification")


def parse_pr_numbers(raw: str) -> list[int]:
    return [int(part) for part in raw.replace(" ", "").split(",") if part]


def covers_batch(verdicts: list[dict[str, Any]], pr_numbers: list[int]) -> bool:
    numbers = [v.get("pr_number") if isinstance(v, dict) else None for v in verdicts]
    if not all(isinstance(n, int) for n in numbers):
        return False
    return sorted(numbers) == sorted(pr_numbers)


def is_outside_batch(verdict: Any, batch: set[int]) -> bool:
    if not isinstance(verdict, dict):
        return False
    number = verdict.get("pr_number")
    return isinstance(number, int) and number not in batch


def restrict_to_batch(
    verdicts: list[dict[str, Any]], pr_numbers: list[int]
) -> list[dict[str, Any]]:
    """Drop verdicts for PRs outside the batch, which an analysis can pick up from the batch data.

    Malformed entries are kept, so covers_batch still rejects them.
    """
    batch = set(pr_numbers)
    dropped = [v["pr_number"] for v in verdicts if is_outside_batch(v, batch)]
    if dropped:
        print(
            f"Ignoring verdicts for PRs outside the batch: {dropped}", file=sys.stderr
        )
    return [v for v in verdicts if not is_outside_batch(v, batch)]


def choose_verdicts(
    pr_numbers: list[int],
    first: list[dict[str, Any]],
    escalation: list[dict[str, Any]],
    escalation_attempted: bool,
) -> tuple[list[dict[str, Any]], str, str]:
    """Return (verdicts, decision_source, escalation status)."""
    if escalation and covers_batch(escalation, pr_numbers):
        return escalation, "agent_escalation", "yes"
    return first, "agent", "failed" if escalation_attempted or escalation else "no"


def write_results(
    results_dir: Path, verdicts: list[dict[str, Any]], decision_source: str
) -> list[dict[str, Any]]:
    results_dir.mkdir(parents=True, exist_ok=True)
    written = []
    for verdict in verdicts:
        result = {key: verdict[key] for key in RESULT_FIELDS if key in verdict}
        result["decision_source"] = decision_source
        (results_dir / f"{verdict['pr_number']}.json").write_text(
            json.dumps(result, indent=2)
        )
        written.append(result)
    return written


def run_upload(backend_dir: Path, test_run_id: str, count: int) -> dict[str, Any]:
    try:
        completed = (
            subprocess.run(  # nosec B603 - fixed script path, args from the profile
                [UPLOAD_SCRIPT, test_run_id, str(count)],
                cwd=backend_dir,
                capture_output=True,
                text=True,
                check=False,
            )
        )
    except OSError as error:
        return {"exit_code": -1, "output": f"Could not run {UPLOAD_SCRIPT}: {error}"}
    output = "\n".join(
        part.strip() for part in (completed.stdout, completed.stderr) if part.strip()
    )
    return {"exit_code": completed.returncode, "output": output}


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--backend-dir", required=True, type=Path)
    parser.add_argument("--test-run-id", required=True)
    parser.add_argument(
        "--pr-numbers", required=True, help="Comma separated PR numbers"
    )
    parser.add_argument(
        "--first-verdicts", required=True, help="JSON array from mq_culprit_analyze"
    )
    parser.add_argument(
        "--escalation-verdicts",
        default="[]",
        help="JSON array from the escalate operation",
    )
    parser.add_argument(
        "--escalation-attempted", default="false", choices=["true", "false"]
    )
    args = parser.parse_args(argv)

    pr_numbers = parse_pr_numbers(args.pr_numbers)
    first = restrict_to_batch(json.loads(args.first_verdicts), pr_numbers)
    if not covers_batch(first, pr_numbers):
        print(
            f"First-analysis verdicts cover PRs {[v.get('pr_number') if isinstance(v, dict) else v for v in first]}, "
            f"expected {sorted(pr_numbers)}",
            file=sys.stderr,
        )
        return 1

    verdicts, decision_source, escalation = choose_verdicts(
        pr_numbers,
        first,
        restrict_to_batch(json.loads(args.escalation_verdicts), pr_numbers),
        args.escalation_attempted == "true",
    )
    results_dir = args.backend_dir / ".tmp" / "mq_failure_analysis" / args.test_run_id
    written = write_results(results_dir, verdicts, decision_source)
    upload = run_upload(args.backend_dir, args.test_run_id, len(written))
    if upload["exit_code"] != 0:
        print(
            f"Upload failed with exit code {upload['exit_code']}: {upload['output']}",
            file=sys.stderr,
        )

    print(
        json.dumps(
            {
                "culprits": [
                    {"pr_number": v["pr_number"], "confidence": v.get("confidence")}
                    for v in written
                    if v.get("is_culprit")
                ],
                "decision_source": decision_source,
                "escalation": escalation,
                "verdicts": written,
                "upload": upload,
            },
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
