#!/usr/bin/env python3
"""Validate artifact_amendments in proposal.json against current spec artifacts."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from _amendment_lib import validate_amendments
from _path_helpers import add_path_flags, validate_spec_dir


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--proposal", required=True, help="proposal.json path")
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

    result = validate_amendments(proposal, spec_dir)

    for w in result.warnings:
        print(f"⚠️  {w}", file=sys.stderr)

    if not result.ok:
        for e in result.errors:
            print(f"❌ {e}", file=sys.stderr)
        sys.exit(1)

    print("✅ Artifact amendments are valid")


if __name__ == "__main__":
    main()
