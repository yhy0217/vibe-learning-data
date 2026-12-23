#!/usr/bin/env python3
"""Apply artifact amendments from proposal.json to spec files (PRD/FRD/EDD/test-spec)."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from _amendment_lib import apply_amendments
from _path_helpers import add_path_flags, validate_spec_dir


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--proposal", required=True, help="proposal.json path")
    parser.add_argument(
        "--artifact",
        choices=["prd", "frd", "edd", "test_spec"],
        default=None,
        help="Apply amendments for a single artifact type only (enables parallel dispatch)",
    )
    add_path_flags(parser)
    args = parser.parse_args()

    if not args.spec_dir:
        print("Error: --spec-dir is required", file=sys.stderr)
        sys.exit(1)

    spec_dir = validate_spec_dir(args.spec_dir)
    proposal_path = Path(args.proposal)

    if not proposal_path.exists():
        print(f"Error: proposal not found: {proposal_path}", file=sys.stderr)
        sys.exit(1)

    with open(proposal_path) as f:
        proposal = json.load(f)

    result = apply_amendments(proposal, spec_dir, artifact_filter=args.artifact)

    summary = {
        "amended": result.amended,
        "skipped": result.skipped,
        "backups": result.backups,
        "outcomes": [
            {
                "artifact": o.artifact,
                "index": o.index,
                "action": o.action,
                "status": o.status,
                "detail": o.detail,
            }
            for o in result.outcomes
        ],
    }
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
