#!/usr/bin/env python3
"""write_empty_unresolved_comments.py — Stand-in for `check_unresolved_comments`.

Runs in place of the `check_unresolved_comments` model step when
`fetch_pr_metadata` reports `blocking_eligible_count == 0`. Writes the file
that step writes, `comments/unresolved_comments.json`, as `{"comments": []}`.

Re-reads `pr_comments.json` first and exits 1 when its `unresolved_gate` holds
any blocking-eligible comment (`gate_eligible_comments.blocking_eligible_count`).

A JSON summary with the replaced step's output names is printed to stdout:

    {"evaluated_count": 0, "unresolved_count": 0}

Exit codes:
    0 — Success.
    1 — Missing/malformed `pr_comments.json`, a blocking-eligible comment in
        its `unresolved_gate`, or a write failure.
    2 — Invalid CLI arguments.
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

from gate_eligible_comments import blocking_eligible_count

logger = logging.getLogger(__name__)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_unresolved_gate(path: Path) -> dict[str, Any]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read PR comments file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"PR comments file is not valid JSON: {path}") from err
    gate = payload.get("unresolved_gate") if isinstance(payload, dict) else None
    if not isinstance(gate, dict):
        raise ValueError(
            f"PR comments file must contain an `unresolved_gate` object: {path}"
        )
    for key in ("review_comments", "issue_comments"):
        if not isinstance(gate.get(key), list):
            raise ValueError(f"`unresolved_gate.{key}` must be a list: {path}")
    return gate


def run(*, pr_comments: Path, unresolved_out: Path) -> dict[str, Any]:
    count = blocking_eligible_count(_read_unresolved_gate(pr_comments))
    if count:
        raise ValueError(
            f"{count} blocking-eligible comment(s) in {pr_comments}; "
            "check_unresolved_comments must evaluate them"
        )
    unresolved_out.parent.mkdir(parents=True, exist_ok=True)
    unresolved_out.write_text(
        json.dumps({"comments": []}, indent=2) + "\n", encoding="utf-8"
    )
    return {"evaluated_count": 0, "unresolved_count": 0}


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pr-comments", required=True, type=Path)
    parser.add_argument("--unresolved-out", required=True, type=Path)
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        result = run(pr_comments=args.pr_comments, unresolved_out=args.unresolved_out)
    except (ValueError, OSError):
        logger.exception("failed to write empty unresolved comments")
        return 1
    json.dump(result, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
