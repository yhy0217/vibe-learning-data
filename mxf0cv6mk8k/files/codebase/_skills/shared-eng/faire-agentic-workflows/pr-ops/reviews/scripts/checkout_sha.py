#!/usr/bin/env python3
"""
checkout_sha.py — Check out a frozen `(base_sha, commit_sha)` pair for SHA-input
mode (historical analysis / eval calibration).

Mirrors the shape of `checkout_pr.py` but is driven entirely by `git`
subprocesses. Designed for the SHA-input mode of the code review
orchestrator: the eval harness supplies both SHAs upfront, and this
script:

  1. `git cat-file -e <sha>^{commit}` for both inputs. When both commits
     already exist locally (for example, a snapshot commit that a local
     review made and never pushed), skip the fetch. Otherwise,
     `git fetch --quiet origin <commit_sha> <base_sha>` — single targeted
     fetch of both objects atomically. GitHub's
     `uploadpack.allowReachableSHA1InWant` makes this work for any SHA
     reachable from any ref (which historical landed SHAs always are).
  2. `git rev-parse <input>` — canonicalize both inputs to full hex.
     Short SHAs are accepted as input and canonicalized here so
     downstream stages see only full-width SHAs.
  3. `git merge-base --is-ancestor <base_sha> <commit_sha>` —
     non-ancestor inputs (reversed pairs, unrelated histories) exit 1
     with a precise error message naming both SHAs. This catches
     Snowflake-data-quality issues at the cheapest possible point —
     before any model call.
  4. `git checkout --quiet --detach <commit_sha>` — detached HEAD makes
     the read-only nature of an eval run explicit and avoids creating
     synthetic local branches.
  5. Verify HEAD: `git rev-parse HEAD` matches the canonicalized
     `commit_sha`; raise on mismatch.

After a successful run, the script writes a JSON document to stdout so
downstream stages (specifically `fetch_sha_metadata`) can read the
canonicalized SHAs back without re-running rev-parse:

    {"commit_sha": "<full_hex>", "base_sha": "<full_hex>"}

Failing loudly here is the right choice — the input-validation rule
explicitly carves this out: bad SHA inputs are upstream of any model
call and we want to spend zero compute on garbage data.

Usage:
    python3 checkout_sha.py --commit-sha <sha> --base-sha <sha>

Exit codes:
    0 — Success.
    1 — `git` subprocess failed, non-ancestor base, HEAD mismatch after
        checkout, or invalid arguments.
"""

from __future__ import annotations

import argparse
import json
import logging
import subprocess  # nosec B404
import sys

logger = logging.getLogger(__name__)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _run(argv: list[str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(  # nosec B603
        argv, check=True, text=True, capture_output=True
    )


def _run_unchecked(argv: list[str]) -> subprocess.CompletedProcess[str]:
    """Run a subprocess without raising on non-zero exit (used for the
    ancestor check, which uses exit codes as boolean signals)."""
    return subprocess.run(  # nosec B603
        argv, check=False, text=True, capture_output=True
    )


def _git_commit_exists_locally(ref: str) -> bool:
    """True when `ref` (full SHA, short SHA, or ref name) resolves to a
    commit in the local object store. Does not contact origin."""
    return (
        _run_unchecked(["git", "cat-file", "-e", f"{ref}^{{commit}}"]).returncode == 0
    )


def _git_fetch(commit_sha: str, base_sha: str) -> None:
    """Single targeted fetch of both objects atomically."""
    _run(["git", "fetch", "--quiet", "origin", commit_sha, base_sha])


def _git_rev_parse(ref: str) -> str:
    """Canonicalize a (possibly short) ref to its full hex SHA."""
    return _run(["git", "rev-parse", ref]).stdout.strip()


def _git_is_ancestor(base_sha: str, commit_sha: str) -> bool:
    """`git merge-base --is-ancestor` exit codes:
    0 — base is an ancestor of commit (good).
    1 — base is NOT an ancestor of commit (input error).
    other — actual subprocess failure (let it raise).
    """
    result = _run_unchecked(
        ["git", "merge-base", "--is-ancestor", base_sha, commit_sha]
    )
    if result.returncode == 0:
        return True
    if result.returncode == 1:
        return False
    # Any other exit code is a genuine git failure — surface as CalledProcessError.
    raise subprocess.CalledProcessError(
        result.returncode, result.args, result.stdout, result.stderr
    )


def _git_checkout_detach(commit_sha: str) -> None:
    _run(["git", "checkout", "--quiet", "--detach", commit_sha])


def _current_head_sha() -> str:
    return _git_rev_parse("HEAD")


def checkout(commit_sha: str, base_sha: str) -> tuple[str, str]:
    """Run the full SHA checkout flow.

    Returns the canonicalized `(commit_sha, base_sha)` pair so the caller
    can surface them to downstream stages.

    Raises:
        subprocess.CalledProcessError: if any underlying `git` call fails.
        RuntimeError: if `base_sha` is not an ancestor of `commit_sha`,
            or if HEAD does not match after `git checkout --detach`.
    """
    # Step 1: fetch both objects atomically, unless both are already local.
    # Local-only commits (never pushed) cannot be fetched, so the skip is
    # required for them. If a fetch runs and either object is unreachable,
    # this fails before we do any local work.
    if _git_commit_exists_locally(commit_sha) and _git_commit_exists_locally(base_sha):
        logger.info(
            "Skipped git fetch: commit_sha %s and base_sha %s exist locally",
            commit_sha,
            base_sha,
        )
    else:
        _git_fetch(commit_sha, base_sha)

    # Step 2: canonicalize both inputs. Short SHAs are accepted here.
    canonical_commit = _git_rev_parse(commit_sha)
    canonical_base = _git_rev_parse(base_sha)

    # Step 3: ancestor check. Reversed pairs and unrelated histories both
    # fail this. Loud, immediate, upstream of any model call.
    if not _git_is_ancestor(canonical_base, canonical_commit):
        raise RuntimeError(
            f"base_sha {canonical_base!r} is not an ancestor of "
            f"commit_sha {canonical_commit!r}; check that the inputs "
            "are not reversed and that they share history."
        )

    # Step 4: detached checkout — read-only by construction.
    _git_checkout_detach(canonical_commit)

    # Step 5: verify HEAD is what we asked for.
    actual = _current_head_sha()
    if actual != canonical_commit:
        raise RuntimeError(
            f"`git checkout --detach` reported success but current HEAD "
            f"is {actual!r}, expected {canonical_commit!r} "
            "(canonicalized commit_sha)"
        )

    return canonical_commit, canonical_base


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--commit-sha",
        required=True,
        help="Head commit SHA (full or short).",
    )
    parser.add_argument(
        "--base-sha",
        required=True,
        help="Base commit SHA (full or short).",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        canonical_commit, canonical_base = checkout(args.commit_sha, args.base_sha)
    except subprocess.CalledProcessError as e:
        logger.error(
            "subprocess failed: %s\nstderr: %s",
            " ".join(e.cmd),
            (e.stderr or "").strip(),
        )
        return 1
    except RuntimeError as e:
        logger.error("%s", e)
        return 1
    except Exception:
        logger.exception("Unexpected fatal error during SHA checkout")
        return 1

    json.dump(
        {"commit_sha": canonical_commit, "base_sha": canonical_base},
        sys.stdout,
        indent=2,
    )
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
