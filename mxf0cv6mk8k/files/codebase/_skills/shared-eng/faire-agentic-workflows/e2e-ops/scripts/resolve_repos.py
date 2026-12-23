#!/usr/bin/env python3
"""Resolve the investigation, test, and infra repo paths for the culprit finder.

Each repo is the first of <workspace>/analyze/<repo>, <workspace>/<repo>,
<workspace>/../<repo>, analyze/<repo>, <repo>, ../<repo>, $HOME/<repo>,
/workspace/<repo>, /<repo> that contains a .git dir (the required repos fall
back to /<repo> with a warning on stderr). --workspace is the parent of the app
checkouts; without it, the first three are skipped. The bisect, test,
crafting-terraform, and platform-configs repos are un-shallowed and fetched;
optionally checks out and pulls a branch, then optionally checks out a commit
in the investigation repo, and writes repo-resolution.json.

It never prompts and never runs longer than _TOTAL_BUDGET_SECONDS: git gets no
stdin, credential prompts are off, and once the budget is spent the remaining
git calls are skipped. The JSON is written before any fetch, so a run that is
cut short still leaves the resolved paths on disk.

Usage: resolve_repos.py (--repo-type <repo_type> | --repo <repo>) [--branch <branch>] [--commit-sha <sha>] [--artifacts-path <dir>] [--workspace <dir>] [--budget-seconds <n>]
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess  # nosec B404 - fixed git invocation, no shell
import sys
import time
from pathlib import Path

from workflow_inputs import (
    NON_INTERACTIVE_ENV,
    normalize_artifacts_path,
    normalize_optional,
    resolve_run_id,
)

DEFAULT_TMP_DIRNAME = "tmp"
REPO_RESOLUTION_FILENAME = "repo-resolution.json"
DEFAULT_REPO_FALLBACK_TEMPLATE = "/{repo}"
DEFAULT_CANDIDATE_TEMPLATES = (
    "analyze/{repo}",
    "{repo}",
    "../{repo}",
    "{home}/{repo}",
    "/workspace/{repo}",
    DEFAULT_REPO_FALLBACK_TEMPLATE,
)


def _candidates(repo: str, workspace: str = "") -> list[str]:
    home = os.environ.get("HOME", "")
    paths: list[str] = []
    if workspace:
        root = Path(workspace)
        paths.extend(
            (str(root / "analyze" / repo), str(root / repo), str(root.parent / repo))
        )
    paths.extend(t.format(repo=repo, home=home) for t in DEFAULT_CANDIDATE_TEMPLATES)
    seen: set[str] = set()
    unique: list[str] = []
    for path in paths:
        if path and path not in seen:
            seen.add(path)
            unique.append(path)
    return unique


def find_repo(repo: str, workspace: str = "") -> str:
    """First candidate containing a .git dir (relative form), else "/<repo>"."""
    for candidate in _candidates(repo, workspace):
        if Path(candidate, ".git").is_dir():
            return candidate
    return DEFAULT_REPO_FALLBACK_TEMPLATE.format(repo=repo)


def find_repo_optional(repo: str, workspace: str = "") -> str:
    """realpath of the first candidate containing a .git dir, else ""."""
    for candidate in _candidates(repo, workspace):
        if Path(candidate, ".git").is_dir():
            return os.path.realpath(candidate)
    return ""


def find_first_repo_optional(repos: tuple[str, ...], workspace: str = "") -> str:
    """realpath of the first matching repo name, else ""."""
    for repo in repos:
        path = find_repo_optional(repo, workspace)
        if path:
            return path
    return ""


_FETCH_TIMEOUT_SECONDS = 180
_SLOW_GIT_TIMEOUT_SECONDS = 600
# Whole-script budget. Each git call is also capped by what is left of it.
_TOTAL_BUDGET_SECONDS = 420
_deadline: float | None = None
# Shallow-fetch depth in commits, sized to span a failure's last-pass/first-fail gap.
_FETCH_DEPTH = 200


def _git(
    args: list[str], cwd: str, timeout: float = _FETCH_TIMEOUT_SECONDS
) -> subprocess.CompletedProcess | None:
    """Run a git command, swallowing errors so resolution never hard-fails.

    git has no stdin and credential prompts are off, so a question fails fast
    instead of waiting. ``timeout`` bounds a stalled call, and no call runs past
    the script's total budget. A timed-out, skipped or failed-to-start call
    returns None.
    """
    if _deadline is not None:
        remaining = _deadline - time.monotonic()
        if remaining <= 0:
            return None
        timeout = min(timeout, remaining)
    try:
        return subprocess.run(  # nosec B603 B607 - fixed git argv, no shell, inputs from profile
            ["git", *args],
            cwd=cwd,
            capture_output=True,
            text=True,
            check=False,
            timeout=timeout,
            stdin=subprocess.DEVNULL,
            env=NON_INTERACTIVE_ENV,
        )
    except (OSError, subprocess.TimeoutExpired):
        return None


def _is_shallow(cwd: str) -> bool:
    res = _git(["rev-parse", "--is-shallow-repository"], cwd)
    return bool(res and res.returncode == 0 and res.stdout.strip() == "true")


def _unshallow_and_fetch(cwd: str) -> None:
    if _is_shallow(cwd):
        print(
            f"Repository {cwd} is shallow, fetching deeper history...", file=sys.stderr
        )
        deepen = _git(["fetch", f"--deepen={_FETCH_DEPTH}"], cwd)
        if not deepen or deepen.returncode != 0:
            # Bounded fallback: set an absolute depth rather than unshallowing
            # the whole history.
            _git(
                ["fetch", f"--depth={_FETCH_DEPTH}"],
                cwd,
                timeout=_SLOW_GIT_TIMEOUT_SECONDS,
            )
    _git(["fetch", "origin"], cwd)


def _checkout_and_pull_branch(cwd: str, branch: str) -> None:
    _git(["fetch", "origin", branch], cwd)
    checkout = _git(["checkout", branch], cwd)
    if not checkout or checkout.returncode != 0:
        checkout = _git(["checkout", "-B", branch, f"origin/{branch}"], cwd)
    if checkout and checkout.returncode == 0:
        pull = _git(["pull", "--ff-only", "origin", branch], cwd)
        if pull and pull.returncode == 0:
            return
    _git(["checkout", "main"], cwd)


def _fetch_commit(cwd: str, commit_sha: str) -> None:
    # On a shallow repo, bound the fetch depth around the commit. A full repo
    # already has it; --depth would truncate that repo to shallow.
    if _is_shallow(cwd):
        _git(["fetch", f"--depth={_FETCH_DEPTH}", "origin", commit_sha], cwd)
    else:
        _git(["fetch", "origin", commit_sha], cwd)


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Resolve culprit-finder investigation/test/infra repo paths."
    )
    parser.add_argument(
        "--repo-type",
        default="",
        help="Investigation repo name (e.g. backend, frontend).",
    )
    parser.add_argument(
        "--repo",
        default="",
        help="Alias for --repo-type used by Samurai triggers.",
    )
    parser.add_argument(
        "--commit-sha",
        default="",
        help="Commit to detach-checkout in the investigation repo; empty skips checkout.",
    )
    parser.add_argument(
        "--branch",
        default="",
        help="Branch to checkout and pull in the investigation repo; empty skips branch sync.",
    )
    parser.add_argument(
        "--artifacts-s3-path",
        default="",
        help="S3 or local artifact directory/prefix for the E2E run artifacts.",
    )
    parser.add_argument(
        "--artifacts-path",
        default="",
        help="Local directory for downloaded artifacts; defaults to ./tmp when unset.",
    )
    parser.add_argument(
        "--e2e-project",
        default="",
        help="Canonical E2E project name; accepts the Samurai project alias.",
    )
    parser.add_argument(
        "--trigger-from",
        default="",
        help="Canonical trigger source URL; accepts the Samurai buildkite_url alias.",
    )
    parser.add_argument(
        "--budget-seconds",
        type=int,
        default=_TOTAL_BUDGET_SECONDS,
        help="Total time the git calls may take before the rest are skipped. "
        "Lower it when the caller's shell tool times out sooner.",
    )
    parser.add_argument(
        "--workspace",
        default="",
        help="Directory that contains the app checkouts (parent of shared-eng). "
        "First search root for repos, and the anchor for tmp/repo-resolution.json. "
        "Without it, that copy goes to ./tmp only when --artifacts-path is unset. "
        "The file is always written to --artifacts-path when given.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    global _deadline
    args = _parse_args(argv)
    _deadline = time.monotonic() + max(args.budget_seconds, 0)
    repo_type = normalize_optional(args.repo_type) or normalize_optional(args.repo)
    commit_sha = normalize_optional(args.commit_sha)
    branch = normalize_optional(args.branch)
    artifacts_s3_path = normalize_optional(args.artifacts_s3_path)
    artifacts_path = normalize_artifacts_path(args.artifacts_path)
    e2e_project = normalize_optional(args.e2e_project)
    trigger_from = normalize_optional(args.trigger_from)

    if not repo_type:
        raise SystemExit(
            "repo_type is required (provide --repo-type or Samurai --repo alias)"
        )

    # summarize_run_outcome.py reads <workspace>/tmp; the skills read <artifacts_path>.
    # With only --artifacts-path, write there alone: the current directory may be a
    # read-only checkout, and a stray ./tmp helps nobody.
    has_artifacts_path = bool(normalize_optional(args.artifacts_path))
    resolution_paths: list[Path] = []
    if args.workspace or not has_artifacts_path:
        base = Path(args.workspace) if args.workspace else Path(".")
        resolution_paths.append(base / DEFAULT_TMP_DIRNAME / REPO_RESOLUTION_FILENAME)
    if has_artifacts_path:
        artifacts_file = Path(artifacts_path) / REPO_RESOLUTION_FILENAME
        if all(artifacts_file.resolve() != p.resolve() for p in resolution_paths):
            resolution_paths.append(artifacts_file)

    workspace = args.workspace or ""
    shared_eng_path = str(Path(__file__).resolve().parents[3])
    repo_to_bisect_path = os.path.realpath(find_repo(repo_type, workspace))
    repo_test_code_path = os.path.realpath(find_repo("frontend", workspace))
    repo_backend_path = os.path.realpath(find_repo("backend", workspace))

    inputs = {
        "repo_type": repo_type,
        "commit_sha": commit_sha,
        "branch": branch,
        "artifacts_s3_path": artifacts_s3_path,
        "artifacts_path": artifacts_path,
        "e2e_project": e2e_project,
        "trigger_from": trigger_from,
        "run_id": resolve_run_id(),
    }

    written: list[Path] = []

    def _write_resolution(infra: dict[str, str | None]) -> dict:
        written.clear()
        resolution = {
            "inputs": inputs,
            "shared_eng_path": shared_eng_path,
            "repo_to_bisect_path": repo_to_bisect_path,
            "repo_test_code_path": repo_test_code_path,
            "repo_backend_path": repo_backend_path,
            "infra_repo_paths": infra,
        }
        text = json.dumps(resolution, indent=2) + "\n"
        for path in resolution_paths:
            # Never fatal: the JSON is also printed on stdout.
            try:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text)
                written.append(path)
            except OSError as error:
                print(f"WARNING: could not write {path}: {error}", file=sys.stderr)
        return resolution

    # Written now with no infra paths, then again below once they resolve, so a
    # fetch that exhausts the script time budget still leaves an identified run.
    _write_resolution({"crafting_terraform": None, "platform_config": None})

    for name, path in (
        ("bisect", repo_to_bisect_path),
        ("test-code", repo_test_code_path),
    ):
        if not Path(path, ".git").is_dir():
            print(
                f"WARNING: {name} repo not found at {path}; clone it or use gh api",
                file=sys.stderr,
            )

    # The investigation repo comes first: it is the one that must end up on the
    # commit under investigation, even if the budget runs out on the infra repos.
    for repo_path in (repo_to_bisect_path, repo_test_code_path):
        _unshallow_and_fetch(repo_path)

    if branch:
        _checkout_and_pull_branch(repo_to_bisect_path, branch)

    if commit_sha:
        _fetch_commit(repo_to_bisect_path, commit_sha)
        checkout = _git(
            ["checkout", commit_sha, "--detach"],
            repo_to_bisect_path,
            timeout=_SLOW_GIT_TIMEOUT_SECONDS,
        )
        if not checkout or checkout.returncode != 0:
            print(
                f"WARNING: could not check out {commit_sha}; staying on the default branch",
                file=sys.stderr,
            )
            _git(
                ["checkout", "main"],
                repo_to_bisect_path,
                timeout=_SLOW_GIT_TIMEOUT_SECONDS,
            )

    crafting_terraform_path = find_repo_optional("crafting-terraform", workspace)
    platform_config_path = find_repo_optional("platform-configs", workspace)

    for name, path, fallback in (
        ("crafting-terraform", crafting_terraform_path, "gh CLI"),
        ("platform-configs", platform_config_path, "gh CLI or skip"),
    ):
        if not path:
            print(f"{name} not found locally; use {fallback}", file=sys.stderr)
            continue
        print(f"Found {name} at {path}", file=sys.stderr)
        _unshallow_and_fetch(path)

    resolution = _write_resolution(
        {
            "crafting_terraform": crafting_terraform_path or None,
            "platform_config": platform_config_path or None,
        }
    )
    if written:
        print("Wrote " + ", ".join(str(path) for path in written), file=sys.stderr)
    print(json.dumps(resolution, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
