#!/usr/bin/env python3
"""
resolve_target_id.py — Resolve the canonical artifact-directory key for a
code review run.

Single source of truth for the `target_id` string that every downstream
orchestrator stage interpolates into its artifact paths. Two input shapes
are accepted:

  - PR mode:  --pr-number <n>                       → emits "pr_<n>"
  - SHA mode: --commit-sha <sha> --base-sha <sha>   → emits "sha_<short_12>"

The script is pure: no subprocess, no filesystem I/O beyond stdout JSON.
The orchestrator's contract is full 40-char SHAs — `checkout_sha`
enforces that strictly because `git fetch origin <sha>` only accepts
full object IDs. This script keeps a looser ≥12 hex-char check because
its only job is to slice the slug; the strict format check belongs at
the boundary that actually consumes SHAs.

Defense-in-depth: even though the orchestrator's `input_schema` uses
`oneOf` to gate this at entry, this script re-validates the same
constraint and raises a specific error if both or neither are supplied.
The `oneOf` schema check and this re-validation together cover input
validation: the schema rejects malformed input at entry, and this
script rejects it again with a specific error if anything slips
through.

Output (stdout JSON, single line for orchestrator wiring):

    {"target_id": "pr_<n>"}
or  {"target_id": "sha_<short_12>"}

Exit codes:
    0 — Success.
    1 — Invalid input (both or neither path supplied; non-hex SHA).
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from typing import Any

logger = logging.getLogger(__name__)

SHORT_SHA_LEN = 12


class TargetIdError(ValueError):
    """Raised when the input dict cannot resolve to a target_id."""


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _is_hex(s: str) -> bool:
    if not s:
        return False
    try:
        int(s, 16)
    except ValueError:
        return False
    return True


def resolve_target_id(
    *,
    pr_number: int | None = None,
    commit_sha: str | None = None,
    base_sha: str | None = None,
) -> str:
    """Resolve the canonical artifact-directory key for a review run.

    Exactly one of `pr_number` or the `(commit_sha, base_sha)` pair must
    be supplied. Returns either `pr_<n>` (PR mode) or `sha_<short_12>`
    (SHA mode, from the head SHA truncated to 12 hex chars).

    Raises:
        TargetIdError: if both paths are supplied, neither is supplied,
            or `commit_sha`/`base_sha` is not a hex string of length
            >= 12.
    """
    pr_set = pr_number is not None
    sha_set = commit_sha is not None or base_sha is not None

    if pr_set and sha_set:
        raise TargetIdError(
            "Both PR-mode (`pr_number`) and SHA-mode "
            "(`commit_sha`/`base_sha`) inputs were supplied. Exactly one "
            "input path is required."
        )
    if not pr_set and not sha_set:
        raise TargetIdError(
            "Neither PR-mode (`pr_number`) nor SHA-mode "
            "(`commit_sha` and `base_sha`) inputs were supplied. Exactly "
            "one input path is required."
        )

    if pr_set:
        # `pr_set` is True iff `pr_number is not None`, so the narrowing is safe.
        return f"pr_{pr_number}"

    # SHA mode: both commit_sha and base_sha must be present.
    if commit_sha is None or base_sha is None:
        raise TargetIdError(
            "SHA mode requires both `commit_sha` and `base_sha`; got "
            f"commit_sha={commit_sha!r}, base_sha={base_sha!r}."
        )
    if not _is_hex(commit_sha):
        raise TargetIdError(f"`commit_sha` is not a hex string: {commit_sha!r}")
    if not _is_hex(base_sha):
        raise TargetIdError(f"`base_sha` is not a hex string: {base_sha!r}")
    if len(commit_sha) < SHORT_SHA_LEN:
        raise TargetIdError(
            f"`commit_sha` must be at least {SHORT_SHA_LEN} hex chars; "
            f"got {commit_sha!r} (len={len(commit_sha)})."
        )
    return f"sha_{commit_sha[:SHORT_SHA_LEN]}"


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    # Args are accepted as strings (not int for `--pr-number`) so the
    # orchestrator's Jinja template can pass `""` for unsupplied fields.
    # Empty strings are normalized to `None` in `main`. argparse `type=int`
    # would reject `""` with exit code 2 before we ever saw it.
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--pr-number",
        type=str,
        default=None,
        help="PR number (PR mode). Mutually exclusive with --commit-sha/--base-sha.",
    )
    parser.add_argument(
        "--commit-sha",
        type=str,
        default=None,
        help="Head commit SHA, full hex (SHA mode). Pair with --base-sha.",
    )
    parser.add_argument(
        "--base-sha",
        type=str,
        default=None,
        help="Base commit SHA, full hex (SHA mode). Pair with --commit-sha.",
    )
    return parser.parse_args(argv)


def _normalize(value: str | None) -> str | None:
    """Empty strings from Jinja `default('')` are semantically `unset`."""
    if value is None:
        return None
    stripped = value.strip()
    return stripped or None


def _coerce_pr_number(value: str) -> int | None:
    """Parse a PR number that may arrive as an int-like string (`"30561"`)
    or a whole-number float string (`"30561.0"`).

    The agent runtime declares the profile's `pr_number` input as
    `type: number`, so when the live merge-webhook path renders it into
    this script's `--pr-number` argument it can arrive as `"30561.0"`.
    A PR number is conceptually an integer, so accept the whole-number
    float form and reject only genuine non-integers (`"30561.5"`, `"abc"`).
    Returns None when the value cannot be coerced to a whole number.
    """
    try:
        as_float = float(value)
    except ValueError:
        return None
    if not as_float.is_integer():
        return None
    return int(as_float)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    pr_raw = _normalize(args.pr_number)
    commit_raw = _normalize(args.commit_sha)
    base_raw = _normalize(args.base_sha)

    pr_number: int | None
    if pr_raw is None:
        pr_number = None
    else:
        pr_number = _coerce_pr_number(pr_raw)
        if pr_number is None:
            logger.error("`--pr-number` is not a whole number: %r", pr_raw)
            return 1

    try:
        target_id = resolve_target_id(
            pr_number=pr_number,
            commit_sha=commit_raw,
            base_sha=base_raw,
        )
    except TargetIdError as e:
        logger.error("%s", e)
        return 1
    except Exception:
        logger.exception("Unexpected fatal error during target_id resolution")
        return 1

    payload: dict[str, Any] = {"target_id": target_id}
    json.dump(payload, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
