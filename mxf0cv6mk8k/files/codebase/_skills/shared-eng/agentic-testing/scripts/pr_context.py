#!/usr/bin/env python3
"""Write a run's pr_context.json, the PR facts Plan and Report read, or print its folder.

Usage:
  pr_context.py write --repo <repo> --pr <PR> --sha <PR_HEAD_SHA>
  pr_context.py dir --repo <repo> --pr <PR>

Both read the run's plan_dir from run.json (setup_run.py fetch). `write` reads the PR
from pull.json in the run directory (next to plan_dir), saved as
references/github-context.md says, and exits non-zero, writing nothing, when the PR's
head is no longer PR_HEAD_SHA: a commit pushed after the label stops the run instead of
leaving Plan to analyze an older commit. The file is written once: when it already exists for
the same commit, `write` leaves it as it is, keeping the `pr_analysis` merged into it and
the `timestamp` Plan's duration starts from, and when it exists for another commit,
`write` refuses. It prints the path. `pr_title` and `pr_body`
are text anyone who can edit the PR controls, so `untrusted_fields` names them.
Standard library only.
"""

from __future__ import annotations

import argparse
import datetime
import json
import os
import re
import sys
import tempfile
from pathlib import Path
from typing import Mapping, Sequence

sys.path.insert(0, str(Path(__file__).resolve().parent))
import setup_run  # noqa: E402

PR_PATTERN = re.compile(r"[0-9]+")
SHA_PATTERN = re.compile(r"[0-9a-f]{40}")
REPO_PATTERN = re.compile(r"[a-z][a-z0-9-]*")
CONTEXT_FILE = "pr_context.json"
UNTRUSTED_FIELDS = ["pr_title", "pr_body"]


def plan_dir(env: Mapping[str, str], repo: str, pr: str) -> Path:
    run_id = setup_run.run_id_from(env)
    locator = f"{setup_run.run_prefix_for(repo, pr, run_id)}/run.json"
    run_json = setup_run.fetch(env, locator, [])[0]
    value = json.loads(run_json.read_text()).get("plan_dir")
    if not value:
        raise ValueError(f"{run_json} has no plan_dir")
    return Path(value)


def build_context(repo: str, pr: str, sha: str, pull: Mapping) -> dict:
    head = (pull.get("head") or {}).get("sha")
    if head != sha:
        raise ValueError(
            f"PR {pr}'s head is {head}, not {sha}: a commit landed after the label"
        )
    now = datetime.datetime.now(datetime.timezone.utc)
    return {
        "repo": f"Faire/{repo}",
        "pr_number": pr,
        "pr_url": pull.get("html_url") or "",
        "pr_title": pull.get("title") or "",
        "pr_body": pull.get("body") or "",
        "author": (pull.get("user") or {}).get("login") or "",
        "head_branch": (pull.get("head") or {}).get("ref") or "",
        "base_branch": (pull.get("base") or {}).get("ref") or "main",
        "head_sha": sha,
        "timestamp": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "untrusted_fields": UNTRUSTED_FIELDS,
    }


def write(env: Mapping[str, str], repo: str, pr: str, sha: str) -> Path:
    if not REPO_PATTERN.fullmatch(repo):
        raise ValueError(f"invalid repo name: {repo!r}")
    if not PR_PATTERN.fullmatch(pr):
        raise ValueError(f"PR must be digits, got {pr!r}")
    if not SHA_PATTERN.fullmatch(sha):
        raise ValueError("PR_HEAD_SHA must be 40 lowercase hex characters")
    folder = plan_dir(env, repo, pr)
    pull = setup_run.load_pull(folder.parent / setup_run.PULL_FILE)
    context = build_context(repo, pr, sha, pull)
    path = folder / CONTEXT_FILE
    try:
        created = create_once(path, json.dumps(context, indent=2) + "\n")
    except OSError as error:
        raise ValueError(f"cannot write {path}: {error}") from error
    return path if created else existing(path, sha)


def create_once(path: Path, text: str) -> bool:
    """Write text to a new file at path; False when path already exists."""
    path.parent.mkdir(parents=True, exist_ok=True)
    handle, temporary = tempfile.mkstemp(dir=path.parent, prefix=f".{path.name}.")
    try:
        with os.fdopen(handle, "w") as out:
            out.write(text)
        os.link(temporary, path)
    except FileExistsError:
        return False
    finally:
        Path(temporary).unlink(missing_ok=True)
    return True


def existing(path: Path, sha: str) -> Path:
    """The written-once context at path, when it is for sha."""
    try:
        written = json.loads(path.read_text()).get("head_sha")
    except (OSError, json.JSONDecodeError, AttributeError) as error:
        raise ValueError(f"{path} exists but cannot be read: {error}") from error
    if written != sha:
        raise ValueError(f"{path} is already written for {written}, not {sha}")
    return path


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    commands = parser.add_subparsers(dest="command", required=True)
    write_parser = commands.add_parser("write")
    write_parser.add_argument("--repo", required=True)
    write_parser.add_argument("--pr", required=True)
    write_parser.add_argument("--sha", required=True)
    dir_parser = commands.add_parser("dir")
    dir_parser.add_argument("--repo", required=True)
    dir_parser.add_argument("--pr", required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "write":
            print(write(os.environ, args.repo, args.pr, args.sha))
        else:
            print(plan_dir(os.environ, args.repo, args.pr))
    except ValueError as error:
        print(f"pr_context: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
