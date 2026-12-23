#!/usr/bin/env python3
"""Profile adapter: list a skill's new downvoted comments on its open improvement PR.

Used when that PR cannot be updated in place because someone other than the loop has
pushed to it: the new comments are posted as a PR comment instead, so they are not lost
when the sweep window moves on. Comments the PR already covers (`--carried`) or already
lists in one of its comments are left out, so a rerun does not post them twice.

Stdout: {"posted": bool, "new_comments": n}
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path

from resolve_sweep_entry import skill_entry

_COMMENT_URL_RE = re.compile(
    r"https://github\.com/[^/\s]+/[^/\s]+/pull/\d+#discussion_r\d+(?!\d)"
)


def new_comment_urls(
    plan: dict, skill_id: str, carried: list[str], posted: str
) -> list[str]:
    """The skill's comments the PR neither covers nor already lists in one of its comments."""
    seen = set(carried) | set(_COMMENT_URL_RE.findall(posted))
    return [
        c["url"]
        for c in skill_entry(plan, skill_id).get("comments", [])
        if c["url"] not in seen
    ]


def posted_text(pr_url: str) -> str:
    """Every existing comment on the PR, so a URL posted by an earlier run is not posted again."""
    proc = subprocess.run(
        ["gh", "pr", "view", pr_url, "--json", "comments", "--jq", ".comments[].body"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        sys.exit(f"`gh pr view` failed on {pr_url}:\n{proc.stderr.strip()}")
    return proc.stdout


def sweep_name(plan: dict) -> str:
    return (
        "low-acceptance sweep"
        if plan.get("signal") == "rejected"
        else "thumbs-down sweep"
    )


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    ap.add_argument(
        "--plan",
        required=True,
        type=Path,
        help="plan.json written by sweep_thumbs_down.py or sweep_low_acceptance.py",
    )
    ap.add_argument("--skill-id", required=True)
    ap.add_argument("--pr-url", required=True, help="the open improvement PR")
    ap.add_argument(
        "--carried",
        action="append",
        default=[],
        help="comment URL the PR already covers; repeatable",
    )
    args = ap.parse_args(argv)
    carried = [
        u.strip() for value in args.carried for u in value.split(",") if u.strip()
    ]
    plan = json.loads(args.plan.read_text(encoding="utf-8"))
    urls = new_comment_urls(plan, args.skill_id, carried, posted_text(args.pr_url))
    if urls:
        body = (
            f"The {sweep_name(plan)} found {len(urls)} more `{args.skill_id}` comment(s) "
            + (
                "that were not addressed in the same PR, so they count as rejected. "
                if plan.get("signal") == "rejected"
                else "that engineers downvoted. "
            )
            + "This run did not update the PR (someone other than the loop pushed to it, the "
            "diagnosis made no edit, or a comment could not be read); please fold these in "
            "by hand:\n\n" + "\n".join(f"- {u}" for u in urls) + "\n"
        )
        proc = subprocess.run(
            ["gh", "pr", "comment", args.pr_url, "--body", body],
            capture_output=True,
            text=True,
            check=False,
        )
        if proc.returncode != 0:
            sys.exit(f"`gh pr comment` failed on {args.pr_url}:\n{proc.stderr.strip()}")
    print(json.dumps({"posted": bool(urls), "new_comments": len(urls)}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
