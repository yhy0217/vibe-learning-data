#!/usr/bin/env python3
"""Print the corpus key of each curated eval case in replay-cases.yaml.

The eval workflow feeds these keys to run_eval_replay.py. Loading validates the
file, so a malformed or unvetted case fails here rather than after a replay.
"""

from __future__ import annotations

import datetime as dt
import re
import sys
from pathlib import Path

import yaml

REQUIRED = ("key", "repo", "project", "decision", "corroboration", "expires")
DECISIONS = {"revert", "no_action"}
_KEY_SEGMENTS = 8
_DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


def _key_parts(key: str) -> dict:
    """Return the repo, sha, and project a corpus key encodes, or raise."""
    segments = key.split("/")
    if (
        len(segments) != _KEY_SEGMENTS
        or segments[0] != "samurai-evals"
        or segments[5] != "production"
        or segments[7] != "final-run-outcome.json"
    ):
        raise ValueError(f"malformed corpus key: {key!r}")
    return {"repo": segments[2], "sha": segments[3], "project": segments[4]}


def validate_case(case: object, idx: int) -> None:
    """Raise ValueError if ``case`` is not a well-formed, vetted case."""
    if not isinstance(case, dict):
        raise ValueError(f"case {idx}: expected a mapping")
    for field in REQUIRED:
        if not case.get(field):
            raise ValueError(f"case {idx}: missing {field!r}")
    parts = _key_parts(case["key"])
    for field in ("repo", "project"):
        if case[field] != parts[field]:
            raise ValueError(
                f"case {idx}: {field} {case[field]!r} does not match the key's "
                f"{parts[field]!r}"
            )
    if case["decision"] not in DECISIONS:
        raise ValueError(
            f"case {idx}: decision {case['decision']!r} not in {sorted(DECISIONS)}"
        )
    if case["decision"] == "revert" and not case.get("culprit"):
        raise ValueError(f"case {idx}: a revert case needs 'culprit'")
    if case["decision"] == "no_action" and not case.get("reason"):
        raise ValueError(f"case {idx}: a no_action case needs 'reason'")
    expires = case["expires"]
    if isinstance(expires, dt.date):
        return
    if not (isinstance(expires, str) and _DATE.match(expires)):
        raise ValueError(f"case {idx}: expires {expires!r} is not YYYY-MM-DD")
    dt.datetime.strptime(expires, "%Y-%m-%d")


def load_cases(path: str | Path) -> list[dict]:
    """Parse and validate ``path``, returning its non-empty list of cases."""
    with open(path) as handle:
        data = yaml.safe_load(handle)
    if not isinstance(data, dict) or not isinstance(data.get("cases"), list):
        raise ValueError(f"{path}: expected a top-level 'cases' list")
    cases = data["cases"]
    if not cases:
        raise ValueError(f"{path}: no cases")
    seen: set[str] = set()
    for idx, case in enumerate(cases):
        validate_case(case, idx)
        if case["key"] in seen:
            raise ValueError(f"case {idx}: duplicate key {case['key']}")
        seen.add(case["key"])
    return cases


def main(argv: list[str] | None = None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    if len(argv) != 1:
        print("usage: list_replay_cases.py <replay-cases.yaml>", file=sys.stderr)
        return 2
    try:
        cases = load_cases(argv[0])
    except (OSError, yaml.YAMLError, ValueError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1
    for case in cases:
        print(case["key"])
    return 0


if __name__ == "__main__":
    sys.exit(main())
