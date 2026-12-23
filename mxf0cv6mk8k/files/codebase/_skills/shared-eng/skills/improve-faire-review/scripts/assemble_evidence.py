#!/usr/bin/env python3
"""Combine the eval plan, the diagnosis and the captured patch into evidence.json.

Inputs:
  --plan        plan from resolve_sweep_entry.py (repo, prs, assertions)
  --diagnosis   JSON with `diagnosis` and `lever` text (optional `blocked_reason`,
                `generalizes` and `not_addressed`: assertion id -> why the edit skips it)
  --patch       the captured skill patch; empty when the diagnosis changed nothing

Writes --out in the shape open_skill_pr.py reads and prints {"outcome": ...}:
`blocked` when the diagnosis names a `blocked_reason`, `edited` when there is a patch,
otherwise `gave_up`; only an `edited` run marks comments as addressed. Nothing is replayed: the downvoted comments are the evidence. A
missing or incomplete diagnosis file fails the run (fail closed).
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path


def assemble(plan: dict, diagnosis: dict, patch: Path | None) -> dict:
    if diagnosis.get("blocked_reason"):
        outcome = "blocked"
    elif patch is not None and patch.is_file():
        outcome = "edited"
    else:
        outcome = "gave_up"
    not_addressed = diagnosis.get("not_addressed") or {}
    summaries = diagnosis.get("summaries") or {}
    assertions = [a for a in plan.get("assertions", []) if a.get("source")]
    return {
        "skill_id": plan.get("skill_id"),
        "rejected_comments": plan.get("rejected", []),
        "outcome": outcome,
        "repo": plan["repo"],
        "pr_url": None,
        "prs": plan.get("prs", []),
        "unread_comments": plan.get("unread_comments", []),
        "comment_urls": [a["source"] for a in assertions],
        "comments": [
            {
                "url": a["source"],
                "file_path": a.get("file_path"),
                "line_hint": a.get("line_hint"),
                "concern": a.get("concern", ""),
                "addressed": outcome == "edited" and a.get("id") not in not_addressed,
                **(
                    {"summary": str(summaries[a["id"]])}
                    if a.get("id") in summaries
                    else {}
                ),
                **(
                    {"why_not": str(not_addressed[a["id"]])}
                    if a.get("id") in not_addressed
                    else {}
                ),
            }
            for a in assertions
        ],
        "diagnosis": diagnosis.get("diagnosis", ""),
        "lever": diagnosis.get("lever", ""),
        "generalizes": diagnosis.get("generalizes", ""),
        "trimmed": diagnosis.get("trimmed", ""),
        "blocked_reason": diagnosis.get("blocked_reason"),
    }


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    ap = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    ap.add_argument("--plan", required=True, type=Path)
    ap.add_argument("--diagnosis", required=True, type=Path)
    ap.add_argument(
        "--patch", default="", help="captured skill patch; empty means no edit"
    )
    ap.add_argument("--out", required=True, type=Path)
    return ap.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    plan = json.loads(args.plan.read_text(encoding="utf-8"))
    diagnosis = json.loads(args.diagnosis.read_text(encoding="utf-8"))
    if not isinstance(diagnosis, dict):
        sys.exit(f"{args.diagnosis} must be a JSON object")
    if not diagnosis.get("blocked_reason") and not (
        diagnosis.get("diagnosis") and diagnosis.get("lever")
    ):
        sys.exit(
            f"{args.diagnosis} must carry non-empty `diagnosis` and `lever`, or a `blocked_reason`"
        )
    not_addressed = diagnosis.get("not_addressed") or {}
    if not isinstance(not_addressed, dict):
        sys.exit(f"{args.diagnosis} `not_addressed` must map assertion ids to reasons")
    if not isinstance(diagnosis.get("summaries") or {}, dict):
        sys.exit(f"{args.diagnosis} `summaries` must map assertion ids to sentences")
    unknown = sorted(
        set(not_addressed) - {a.get("id") for a in plan.get("assertions", [])}
    )
    if unknown:
        sys.exit(
            f"{args.diagnosis} `not_addressed` names no such assertion: {', '.join(unknown)}"
        )
    evidence = assemble(plan, diagnosis, Path(args.patch) if args.patch else None)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(
        json.dumps(evidence, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    print(json.dumps({"outcome": evidence["outcome"]}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
