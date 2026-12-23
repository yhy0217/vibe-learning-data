#!/usr/bin/env python3
"""reemit_same_head_review.py — Deterministically re-emit a prior same-head state.

When faire-review previously reviewed the current head SHA, the branch later
moved to other SHAs (leaving newer Faire Review states), then returned to the
same head, the orchestrator skips expensive review models and invokes this
script instead. It re-posts the matching historical state:

  - approval → submit APPROVE for the current head (same body/422 behavior as
    `approve_pr.py`). If GitHub returns a benign approval 422, fall back to a
    materially different request: an issue comment carrying reemit markers so
    the next run sees a newest trusted same-head state.
  - findings / withhold → post a concise issue comment linking to the parent
    review/comment URL, carrying hidden reemit + reviewed-SHA markers so the
    next run treats this comment as the newest trusted Faire Review state and
    no-ops (no re-emission loop)

Reads `same_head_reemit` from `pr_summary.json` (written by `fetch_pr_metadata`)
and re-validates `already_reviewed` / `needs_reemission` before posting.

Run modes:
  - `production` and `swarm` — post to GitHub.
  - `shadow` and `local` — no-op (exit 0).

JSON summary printed to stdout:
    {"run_mode": "...", "kind": "...", "posted": true|false, "skipped": true|false,
     "action": "approved"|"comment_posted"|"noop"}

`posted` is true only when a trusted Faire Review state was actually written
(APPROVE accepted, or a reemit issue comment accepted). Issue-comment HTTP 422
is a hard failure (exit 1) — it does not advance state, so retries stay honest.
Approval HTTP 422 alone is not success; only the subsequent marker-comment
fallback (a different request) can set `posted=true`.

Exit codes:
    0 — Posted or intentional skip (shadow/local).
    1 — Missing config / malformed summary / network / any failed GitHub write
        (including issue-comment 422).
    2 — Invalid CLI arguments.
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import sys
from pathlib import Path
from typing import Any, Literal

import approve_pr
import comment_signature
import fetch_pr_metadata

logger = logging.getLogger(__name__)

RunMode = Literal["local", "shadow", "production", "swarm"]
VALID_KINDS = frozenset({"approval", "findings", "withhold"})


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _positive_int(value: str) -> int:
    """Parse a positive integer, tolerating a whole-number float string.

    The agent runtime declares the profile's `pr_number` input as
    `type: number`, so the live merge-webhook path can render it into this
    arg as `"30561.0"`. Match sibling posters (`post_acceptance_verdicts`,
    `fetch_pr_metadata` / `checkout_pr` whole-number parsers).
    """
    try:
        as_float = float(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if not as_float.is_integer():
        raise argparse.ArgumentTypeError(f"expected a whole number, got {value!r}")
    parsed = int(as_float)
    if parsed <= 0:
        raise argparse.ArgumentTypeError(f"expected positive integer, got {parsed}")
    return parsed


def reemit_comment_body(*, kind: str, head_sha: str, parent_url: str | None) -> str:
    """Build a re-emission issue comment recognizable as a trusted self-trace."""
    short_sha = head_sha[:12]
    if kind == "withhold":
        what = "withheld approval"
    elif kind == "approval":
        what = "approval"
    else:
        what = "findings"
    if isinstance(parent_url, str) and parent_url:
        link = f"[previous Faire Review state]({parent_url})"
    else:
        link = "a previous Faire Review state"
    lines = [
        f"🤖 *Faire Review (AI)* — {what} for `{short_sha}` were reported in "
        f"{link}. Re-emitting that state for the current head without "
        "re-running review models.",
        "",
        "[//]: # (faire-review-bot)",
    ]
    if kind == "withhold":
        # Keep withhold detection consistent with approve_pr / unresolved skips.
        lines.append(approve_pr.BLOCKED_EXTERNAL_MARKER)
    lines.extend(
        [
            fetch_pr_metadata.REEMIT_MARKER,
            f"{fetch_pr_metadata.REEMIT_KIND_PREFIX}{kind})",
            approve_pr.reviewed_sha_marker(head_sha),
        ]
    )
    return comment_signature.maybe_sign("\n".join(lines) + "\n")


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


def _resolve_reemit_payload(summary: dict[str, Any]) -> dict[str, Any]:
    if summary.get("already_reviewed") is not True:
        raise ValueError("same-head re-emission requires already_reviewed=true")
    if summary.get("needs_reemission") is not True:
        raise ValueError("same-head re-emission requires needs_reemission=true")
    payload = summary.get("same_head_reemit")
    if not isinstance(payload, dict):
        raise ValueError("same_head_reemit payload missing or malformed")
    kind = payload.get("kind")
    head_sha = payload.get("head_sha") or summary.get("head_sha")
    parent_url = payload.get("parent_url")
    if kind not in VALID_KINDS:
        raise ValueError(f"unsupported same_head_reemit.kind: {kind!r}")
    if not isinstance(head_sha, str) or not head_sha:
        raise ValueError("same_head_reemit.head_sha / summary.head_sha required")
    if parent_url is not None and not isinstance(parent_url, str):
        raise ValueError("same_head_reemit.parent_url must be a string or null")
    return {"kind": kind, "head_sha": head_sha, "parent_url": parent_url}


def _post_issue_comment(
    *, owner: str, repo: str, pr_number: int, body: str, token: str
) -> None:
    """POST a reemit issue comment. Non-2xx (including 422) raises.

    Unlike APPROVE reviews — where GitHub 422 often means an equivalent approval
    already exists — an issue-comment 422 means the write did not land. Treating
    it as success would leave `needs_reemission` true forever while reporting a
    green run, so retries must stay honest.
    """
    endpoint = f"/repos/{owner}/{repo}/issues/{pr_number}/comments"
    status, response_body = approve_pr._gh_request(
        method="POST", endpoint=endpoint, token=token, body={"body": body}
    )
    if 200 <= status < 300:
        return
    raise RuntimeError(
        f"GitHub returned HTTP {status} for {endpoint}: "
        f"{response_body.decode('utf-8', errors='replace')[:500]}"
    )


def run(
    *,
    repo: str,
    pr_number: int,
    pr_summary: Path,
    run_mode: RunMode,
    owner: str | None = None,
) -> dict[str, Any]:
    summary = _read_summary(pr_summary)
    payload = _resolve_reemit_payload(summary)
    kind = payload["kind"]
    head_sha = payload["head_sha"]
    parent_url = payload["parent_url"]

    if run_mode not in ("production", "swarm"):
        logger.info(
            "skipping same-head re-emission; run-mode=%s "
            "(only production/swarm post)",
            run_mode,
        )
        return {
            "run_mode": run_mode,
            "kind": kind,
            "posted": False,
            "skipped": True,
            "action": "noop",
        }

    token = os.environ.get("GH_TOKEN")
    if not token:
        raise RuntimeError(
            "Missing GH_TOKEN env var (faire-review App installation token)"
        )
    owner_name = owner or os.environ.get("GITHUB_REPOSITORY_OWNER") or "Faire"

    if kind == "approval":
        approved = approve_pr.approve_pr(
            owner=owner_name,
            repo=repo,
            pr_number=pr_number,
            head_sha=head_sha,
            token=token,
        )
        if approved:
            return {
                "run_mode": run_mode,
                "kind": kind,
                "posted": True,
                "skipped": False,
                "action": "approved",
            }
        # Soft APPROVE 422: leave a marker comment (materially different request)
        # so the next run sees a newest same-head trusted state and no-ops.
        # If the comment write also fails, raise — do not claim success.
        logger.info("approval POST soft-422'd; falling back to reemit marker comment")
        _post_issue_comment(
            owner=owner_name,
            repo=repo,
            pr_number=pr_number,
            body=reemit_comment_body(
                kind="approval", head_sha=head_sha, parent_url=parent_url
            ),
            token=token,
        )
        return {
            "run_mode": run_mode,
            "kind": kind,
            "posted": True,
            "skipped": False,
            "action": "comment_posted",
        }

    _post_issue_comment(
        owner=owner_name,
        repo=repo,
        pr_number=pr_number,
        body=reemit_comment_body(kind=kind, head_sha=head_sha, parent_url=parent_url),
        token=token,
    )
    return {
        "run_mode": run_mode,
        "kind": kind,
        "posted": True,
        "skipped": False,
        "action": "comment_posted",
    }


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--pr-number", required=True, type=_positive_int)
    parser.add_argument("--pr-summary", required=True, type=Path)
    parser.add_argument(
        "--run-mode",
        required=True,
        choices=["local", "shadow", "production", "swarm"],
    )
    parser.add_argument("--owner", default=None)
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        result = run(
            repo=args.repo,
            pr_number=args.pr_number,
            pr_summary=args.pr_summary,
            run_mode=args.run_mode,
            owner=args.owner,
        )
    except (ValueError, RuntimeError, OSError, json.JSONDecodeError):
        logger.exception("same-head re-emission failed")
        return 1
    json.dump(result, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
