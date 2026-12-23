#!/usr/bin/env python3
"""Submit a GitHub PR review verdict (APPROVE, REQUEST_CHANGES, or COMMENT).

Simple wrapper around the GitHub Reviews API — no diff parsing.
"""
from __future__ import annotations

import argparse
import json
import os
import shlex
import shutil
import subprocess
import sys

VALID_EVENTS = ("APPROVE", "REQUEST_CHANGES", "COMMENT")

# Optional command prefix for GitHub writes, e.g. "op plugin run -- gh".
_WRITE_CMD_ENV = "PR_REVIEW_GH_WRITE_CMD"

# Bodies that say nothing on their own — typically used as filler when the real
# content is in inline comments, where the inline-comments review already
# records the COMMENT verdict and a separate submit is redundant.
_TRIVIAL_COMMENT_BODIES = frozenset(
    {
        "see inline",
        "see comments",
        "see comments inline",
        "see inline comments",
        "comments inline",
        "inline",
    }
)


def gh_write_command() -> list[str]:
    """Return the argv prefix for GitHub writes, `gh` unless overridden.

    Raises ValueError if PR_REVIEW_GH_WRITE_CMD is set but unusable. Messages
    leave out the configured value in case it contains a secret.
    """
    configured = os.environ.get(_WRITE_CMD_ENV, "")
    if not configured.strip():
        return ["gh"]
    try:
        command = shlex.split(configured)
    except ValueError as e:
        raise ValueError(f"{_WRITE_CMD_ENV} is not a valid command: {e}") from e
    if shutil.which(command[0]) is None:
        raise ValueError(
            f"{_WRITE_CMD_ENV} is set, but its executable was not found or is "
            "not executable"
        )
    return command


def fetch_pr_status(repo: str, number: int) -> dict | None:
    """Return the PR's current state and merged flag.

    Returns None if the lookup fails (offline, auth, deleted PR) so the check is
    treated as inconclusive rather than blocking the submit.
    """
    result = subprocess.run(
        [
            "gh",
            "api",
            f"repos/{repo}/pulls/{number}",
            "--jq",
            "{state: .state, merged: .merged}",
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0 or not result.stdout.strip():
        return None
    try:
        return json.loads(result.stdout)
    except json.JSONDecodeError:
        return None


def check_pr_open(repo: str, number: int) -> dict | None:
    """Return a terminal error dict if the PR is already merged or closed."""
    status = fetch_pr_status(repo, number)
    if status is None:
        return None

    if status.get("merged"):
        return {
            "status": "pr_merged",
            "pr_state": status.get("state"),
            "error": (
                f"PR {repo}#{number} is already merged — refusing to submit a "
                "review verdict. A verdict on a merged PR is not actionable."
            ),
        }

    if status.get("state") == "closed":
        return {
            "status": "pr_closed",
            "pr_state": "closed",
            "error": (
                f"PR {repo}#{number} is closed — refusing to submit a review "
                "verdict. Reopen the PR if the review is still wanted."
            ),
        }

    return None


def main() -> None:
    parser = argparse.ArgumentParser(description="Submit a GitHub PR review verdict")
    parser.add_argument("number", type=int, help="PR number")
    parser.add_argument("repo", help="owner/repo (e.g. Faire/backend)")
    parser.add_argument("event", choices=VALID_EVENTS, help="Review event type")
    parser.add_argument("--body", default="", help="Review summary text")
    parser.add_argument(
        "--payload", action="store_true", help="Output the API payload without posting"
    )
    args = parser.parse_args()

    if args.event == "COMMENT":
        normalized = args.body.strip().rstrip(".").lower()
        if not normalized:
            print(
                "Error: a non-empty --body is required for event=COMMENT. "
                "If inline comments were already posted via post-comments.py, the "
                "wrapping review already recorded a COMMENT verdict — skip this step.",
                file=sys.stderr,
            )
            sys.exit(2)
        if normalized in _TRIVIAL_COMMENT_BODIES:
            print(
                f"Error: --body {args.body!r} adds no information beyond the inline "
                "comments already posted. Provide a PR-level summary, or skip the "
                "verdict step entirely (the inline-comments review already recorded "
                "a COMMENT verdict).",
                file=sys.stderr,
            )
            sys.exit(2)

    payload = {
        "event": args.event,
    }
    if args.body:
        payload["body"] = args.body

    endpoint = f"repos/{args.repo}/pulls/{args.number}/reviews"

    if args.payload:
        print(json.dumps({"endpoint": endpoint, "body": payload}, indent=2))
        return

    try:
        write_cmd = gh_write_command()
    except ValueError as e:
        print(json.dumps({"status": "error", "error": str(e)}), file=sys.stderr)
        sys.exit(1)

    state_error = check_pr_open(args.repo, args.number)
    if state_error is not None:
        print(json.dumps(state_error, indent=2), file=sys.stderr)
        print(f"Error: {state_error['error']}", file=sys.stderr)
        sys.exit(1)

    result = subprocess.run(
        [*write_cmd, "api", endpoint, "--method", "POST", "--input", "-"],
        capture_output=True,
        text=True,
        check=False,
        input=json.dumps(payload),
    )

    if result.returncode != 0:
        print(
            json.dumps(
                {
                    "status": "error",
                    "error": result.stderr.strip(),
                }
            ),
            file=sys.stderr,
        )
        sys.exit(1)

    resp = json.loads(result.stdout) if result.stdout.strip() else {}
    print(
        json.dumps(
            {
                "status": "submitted",
                "event": args.event,
                "review_url": resp.get("html_url", ""),
            },
            indent=2,
        )
    )


if __name__ == "__main__":
    main()
