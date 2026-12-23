#!/usr/bin/env python3
"""synthesize_same_head_findings.py — Empty findings for a same-head no-op run.

On a same-head run that matches the newest trusted Faire Review state (no
branch-away-and-back reemission pending), no new commits means no new
findings to surface — `check_unresolved_comments` and `approve_pr` still run
(they are not gated on `already_reviewed`), but they need
`conflict/surviving_findings.json` / `conflict/filtered_findings.json` to
exist. This writes both as `{"findings": []}` deterministically, no model
calls, after re-validating the same-head/no-reemission state from
`pr_summary.json` so a `when:` misconfiguration fails loudly instead of
writing a false "no findings" result.

JSON summary printed to stdout: `{"findings_count": 0}`.

Exit codes:
    0 — Success.
    1 — Missing/malformed `pr_summary.json`, or the state does not match a
        same-head/no-reemission run.
    2 — Invalid CLI arguments.
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_summary(path: Path) -> dict[str, Any]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read PR summary: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"PR summary is not valid JSON: {path}") from err
    if not isinstance(payload, dict):
        raise ValueError(f"PR summary root must be a JSON object: {path}")
    return payload


def _validate_same_head_no_reemission(summary: dict[str, Any]) -> None:
    if summary.get("already_reviewed") is not True:
        raise ValueError("synthesizing empty findings requires already_reviewed=true")
    if summary.get("needs_reemission") is True:
        raise ValueError(
            "synthesizing empty findings requires needs_reemission=false "
            "(that path uses reemit_same_head_review instead)"
        )


def _write_empty_findings(path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"findings": []}, indent=2) + "\n", encoding="utf-8")


def run(*, pr_summary: Path, surviving_out: Path, filtered_out: Path) -> dict[str, Any]:
    summary = _read_summary(pr_summary)
    _validate_same_head_no_reemission(summary)
    _write_empty_findings(surviving_out)
    _write_empty_findings(filtered_out)
    return {"findings_count": 0}


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pr-summary", required=True, type=Path)
    parser.add_argument("--surviving-out", required=True, type=Path)
    parser.add_argument("--filtered-out", required=True, type=Path)
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        result = run(
            pr_summary=args.pr_summary,
            surviving_out=args.surviving_out,
            filtered_out=args.filtered_out,
        )
    except (ValueError, OSError, json.JSONDecodeError):
        logger.exception("failed to synthesize same-head findings")
        return 1
    json.dump(result, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
