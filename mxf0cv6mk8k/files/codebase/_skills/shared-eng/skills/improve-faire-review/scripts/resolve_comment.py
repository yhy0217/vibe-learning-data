#!/usr/bin/env python3
"""Resolve one or more GitHub review-comment URLs into an eval plan.

Each inline review comment the orchestrator posts is anchored to a commit and lives on a
PR with a base SHA. This script recovers that frozen diff and the clean finding text so the
improve-faire-review loop can re-run the orchestrator in SHA mode and check whether the
noise is gone.

Usage:
    python3 resolve_comment.py <comment-url> [<comment-url> ...]
    python3 resolve_comment.py <comment-url> --concern "the disputed mechanism"
    python3 resolve_comment.py <comment-url> --repo-dir ../backend

A comment URL looks like:
    https://github.com/Faire/backend/pull/12345#discussion_r987654321

All comments are expected to be on the same PR/diff (the loop calibrates against one frozen
diff). The script warns if the anchored commits differ.

Output: a JSON eval plan on stdout (repo, commit_sha, base_sha, assertions[]), plus a
human-readable summary on stderr. Polarity defaults to "suppress" — these are almost always
noise findings you want gone.

base_sha is corrected with `git merge-base` when the PR's current base is not an ancestor
of the comment commit (common after rebase). Pass --repo-dir or set TARGET_REPO_DIR; the
default is the sibling checkout ../<repo> relative to shared-eng.

Requires the `gh` CLI, authenticated for the target repo. merge-base correction needs a
local checkout of that repo.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
from pathlib import Path

# Severity emoji that opened comment bodies before the badge + alert layout;
# sweeps still resolve comments posted with it.
_SEVERITY_EMOJI = "❗🔴🟠🟡"
# Header of the GitHub Alert that follows the badge row and a blank line.
_ALERT_HEADER_RE = re.compile(r"^> \[!(?:CAUTION|WARNING|TIP|NOTE)\]$")
_FENCE_RE = re.compile(r"^(`{3,}|~{3,})")
# Comments with labeled fields leave the suggested action unquoted and fold a
# long description into a toggle (`post_github_comments._format_finding`).
_ACTION_LABEL_RE = re.compile(r"^\*\*Suggested action:\*\*", re.MULTILINE)
_DETAILS_RE = re.compile(
    r"^<details>\n<summary><b>([^<\n]+)</b></summary>\n\n(.*?)\n\n</details>$",
    re.MULTILINE | re.DOTALL,
)
# Hidden HTML-comment trailers the orchestrator appends to identify its comments.
_TRAILER_RE = re.compile(r"^\s*\[//\]: # \(faire-review-[^)]*\)\s*$")
# Row of badges the orchestrator puts first in the body (`_format_badges` in
# faire-agentic-workflows' `post_github_comments`).
_SMALL_FOOTER_RE = re.compile(
    r"\n<sub>(?:\*Owned by the `[^`\n]+` pod\*|\[Feedback\? #ai-code-review\])"
)
_BADGE_ROW_RE = re.compile(
    r"\A\s*(?:(?:<a [^>]*>)?<picture>.*?</picture>(?:</a>)?\s*)+", re.DOTALL
)
# Inline review comments only. Do not capture issuecomment- / pullrequestreview- ids —
# those hit different GitHub resources and are not eval assertions.
_COMMENT_ID_RE = re.compile(r"(?:discussion_r|#r)(\d+)")
_FULL_SHA_RE = re.compile(r"^[0-9a-f]{40}$")
_EMPTY_DIFF_HINT = (
    "ERROR: merge-base collapsed to commit_sha, so the diff is empty — nothing to review.\n"
    "       The PR is likely already merged (commit_sha is contained in the current base).\n"
    "       Re-run with --base-sha set to the historical fork point (the commit the PR\n"
    "       branched from). Keep the comment URL; --base-sha overrides merge-base on that\n"
    "       path and does not switch into free-text SHA mode.\n"
    "         python3 skills/improve-faire-review/scripts/run_local.py <comment-url> \\\n"
    '           --base-sha <fork> --concern "..." --dry-run\n'
    "       Candidate for a single-commit PR:\n"
    "         git -C <target-repo> rev-parse <commit_sha>^"
)


def shared_eng_root() -> Path:
    """skills/improve-faire-review/scripts -> shared-eng root is three levels up from the script dir."""
    script_dir = Path(__file__).resolve().parent
    candidate = script_dir.parent.parent.parent
    profile = candidate / "faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml"
    if profile.is_file():
        return candidate
    proc = subprocess.run(
        ["git", "-C", str(script_dir), "rev-parse", "--show-toplevel"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode == 0 and proc.stdout.strip():
        return Path(proc.stdout.strip())
    return candidate


def default_target_repo_dir(repo: str) -> Path:
    env = os.environ.get("TARGET_REPO_DIR")
    if env:
        return Path(env).expanduser()
    return shared_eng_root().parent / repo


def _git(repo_dir: Path, *args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", "-C", str(repo_dir), *args],
        capture_output=True,
        text=True,
        check=False,
    )


def _full_sha(value: str, *, what: str) -> str:
    lowered = value.strip().lower()
    if not _FULL_SHA_RE.match(lowered):
        sys.exit(f"ERROR: {what} must be a full 40-char hex SHA.")
    return lowered


def _ensure_commits(repo_dir: Path, *shas: str) -> None:
    needs_fetch = any(
        _git(repo_dir, "cat-file", "-e", f"{sha}^{{commit}}").returncode != 0
        for sha in shas
    )
    if not needs_fetch:
        return
    fetched = _git(repo_dir, "fetch", "--quiet", "origin", *shas)
    if fetched.returncode != 0:
        listed = " ".join(shas)
        sys.exit(
            f"ERROR: missing commit(s) in {repo_dir} and "
            f"`git fetch origin {listed}` failed.\n"
            f"{fetched.stderr.strip()}"
        )


def ancestor_base_sha(
    repo_dir: Path | None,
    commit_sha: str,
    base_sha: str,
    *,
    override: str | None = None,
) -> tuple[str, str | None]:
    """Return (base_sha, correction_note).

    SHA mode rejects a base that is not an ancestor of commit_sha. After rebase the PR's
    current baseRefOid is often not an ancestor; merge-base is the real fork point.
    Pass override= to skip merge-base (merged-PR recovery via --base-sha).
    """
    if override:
        override = _full_sha(override, what="--base-sha")
        commit_sha = commit_sha.strip().lower()
        if not _FULL_SHA_RE.match(commit_sha):
            sys.exit("ERROR: commit_sha must be a full 40-char hex SHA.")
        if override == commit_sha:
            sys.exit(_EMPTY_DIFF_HINT)
        if repo_dir is not None and repo_dir.is_dir():
            if _git(repo_dir, "rev-parse", "--is-inside-work-tree").returncode == 0:
                _ensure_commits(repo_dir, commit_sha, override)
                if (
                    _git(
                        repo_dir, "merge-base", "--is-ancestor", override, commit_sha
                    ).returncode
                    != 0
                ):
                    sys.exit(
                        f"ERROR: --base-sha {override} is not an ancestor of {commit_sha}."
                    )
        return override, f"using --base-sha override {override}"

    if not commit_sha or not base_sha:
        return base_sha, None
    if repo_dir is None or not repo_dir.is_dir():
        return base_sha, (
            "skipped merge-base correction (no target checkout); SHA mode may reject "
            "a non-ancestor base_sha. Pass --repo-dir or set TARGET_REPO_DIR."
        )
    if _git(repo_dir, "rev-parse", "--is-inside-work-tree").returncode != 0:
        return base_sha, (
            f"skipped merge-base correction ({repo_dir} is not a git checkout); "
            "SHA mode may reject a non-ancestor base_sha."
        )

    _ensure_commits(repo_dir, commit_sha, base_sha)

    if (
        _git(repo_dir, "merge-base", "--is-ancestor", base_sha, commit_sha).returncode
        == 0
    ):
        return base_sha, None

    mb = _git(repo_dir, "merge-base", base_sha, commit_sha)
    new_base = mb.stdout.strip()
    if mb.returncode != 0 or not _FULL_SHA_RE.match(new_base):
        sys.exit(
            f"ERROR: base_sha {base_sha} is not an ancestor of {commit_sha} and "
            f"`git merge-base` failed in {repo_dir}.\n{mb.stderr.strip()}"
        )
    if new_base == commit_sha:
        sys.exit(_EMPTY_DIFF_HINT)
    note = (
        f"base_sha {base_sha} is not an ancestor of commit_sha; "
        f"using merge-base {new_base}"
    )
    return new_base, note


def _gh_json(args: list[str]) -> dict:
    proc = subprocess.run(["gh", *args], capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        sys.exit(f"`gh {' '.join(args)}` failed:\n{proc.stderr.strip()}")
    return json.loads(proc.stdout)


def _parse_url(url: str) -> tuple[str, str, int, int]:
    m = re.search(r"github\.com/(?P<owner>[^/]+)/(?P<repo>[^/]+)/pull/(?P<pr>\d+)", url)
    if not m:
        sys.exit(f"Could not parse owner/repo/pr from URL: {url}")
    cid_match = _COMMENT_ID_RE.search(url)
    if not cid_match:
        sys.exit(
            f"Could not find an inline review-comment id (#discussion_r / #r) in URL: {url}\n"
            "Pass the full link to a specific inline comment. Top-level #issuecomment- "
            "summaries and #pullrequestreview- ids are not eval assertions."
        )
    return m["owner"], m["repo"], int(m["pr"]), int(cid_match.group(1))


def _fence_after(marker: str, line: str) -> str:
    """Return the open code fence marker after `line`; `marker` is the one before."""
    match = _FENCE_RE.match(line)
    if not match:
        return marker
    if not marker:
        return match.group(1)
    closes = (
        match.group(1)[0] == marker[0]
        and len(match.group(1)) >= len(marker)
        and not line[match.end() :].strip()
    )
    return "" if closes else marker


def _unquote(text: str) -> str:
    """Drop the blockquote markers of the last quoted block outside fenced code.

    Comments whose alert holds only the problem and whose fields have no labels
    put the suggested action in a blockquote after the plain-prose details.
    Quoted lines in the details stay as written.
    """
    if _ACTION_LABEL_RE.search(text):
        return text
    lines = text.split("\n")
    marker, block = "", range(0)
    start: int | None = None
    for i, line in enumerate(lines):
        if not marker and line.startswith(">"):
            start = i if start is None else start
            block = range(start, i + 1)
        else:
            start = None
        marker = _fence_after(marker, line)
    for i in block:
        lines[i] = lines[i][2:] if lines[i].startswith("> ") else lines[i][1:]
    return "\n".join(lines)


def _open_details(text: str) -> str:
    """Show a field folded into a `<details>` toggle behind its bold label."""

    def label(match: re.Match[str]) -> str:
        sep = "\n\n" if _FENCE_RE.match(match[2]) else " "
        return f"**{match[1]}:**{sep}{match[2]}"

    return _DETAILS_RE.sub(label, text)


def _read_fields(text: str) -> str:
    """Return the fields below the alert as plain text."""
    return _open_details(_unquote(text))


def _unwrap_alert(text: str) -> str:
    """Drop the badge row and the alert quoting under it.

    A body with no badges is returned unchanged, so an alert a person wrote is
    left alone. A P3 comment has badges and no alert.
    """
    body = _BADGE_ROW_RE.sub("", text, count=1)
    lines = body.split("\n")
    has_badges = is_p3 = body != text
    # Comments posted before the single badge row have a `<kbd>` badge line here.
    if len(lines) > 2 and lines[0].startswith("<kbd>") and not lines[1]:
        is_p3 = lines[0].startswith("<kbd>P3</kbd> ")
        lines = lines[2:]
        has_badges = True
    if not has_badges:
        return body
    if not _ALERT_HEADER_RE.match(lines[0]):
        return _read_fields("\n".join(lines)) if is_p3 else body
    end = 1
    while end < len(lines) and lines[end].startswith(">"):
        end += 1
    finding = [ln[2:] if ln.startswith("> ") else ln[1:] for ln in lines[1:end]]
    rest = "\n".join(lines[end:]).strip()
    return "\n".join(finding) + (f"\n\n{_read_fields(rest)}" if rest else "")


def _clean_body(body: str) -> str:
    """Strip the orchestrator's badges, alert, attribution, and hidden trailers."""
    body = body.split("\n---\n", 1)[0]
    body = _SMALL_FOOTER_RE.split(body, maxsplit=1)[0]
    lines = [ln for ln in body.splitlines() if not _TRAILER_RE.match(ln)]
    text = _unwrap_alert("\n".join(lines).strip())
    if text and text[0] in _SEVERITY_EMOJI:
        text = text[1:].strip()
    return text


def _resolve_to_finding(owner: str, repo: str, comment: dict) -> tuple[dict, bool]:
    """Follow in_reply_to_id back to the original finding.

    People often link the reply they care about (a human question or a bot rebuttal)
    rather than the orchestrator's own comment. The thing we want to suppress is the
    root finding, so walk up the reply chain to it.
    """
    followed = False
    seen: set[int] = set()
    while comment.get("in_reply_to_id") and comment["in_reply_to_id"] not in seen:
        parent_id = comment["in_reply_to_id"]
        seen.add(parent_id)
        comment = _gh_json(["api", f"repos/{owner}/{repo}/pulls/comments/{parent_id}"])
        followed = True
    return comment, followed


def build_plan(
    urls: list[str],
    polarity: str = "suppress",
    *,
    repo_dir: Path | None = None,
    concern: str | None = None,
    base_sha_override: str | None = None,
) -> dict:
    """Fetch comments and return an eval plan with an ancestor base_sha."""
    assertions: list[dict] = []
    repo_short = None
    commit_shas: set[str] = set()
    pr_base_shas: set[str] = set()
    long_body = False

    for i, url in enumerate(urls):
        owner, repo, pr, comment_id = _parse_url(url)
        repo_short = repo
        comment = _gh_json(["api", f"repos/{owner}/{repo}/pulls/comments/{comment_id}"])
        comment, followed = _resolve_to_finding(owner, repo, comment)
        pr_view = _gh_json(
            [
                "pr",
                "view",
                str(pr),
                "--repo",
                f"{owner}/{repo}",
                "--json",
                "baseRefOid,headRefOid,baseRefName,number",
            ]
        )
        commit_sha = comment.get("original_commit_id") or comment.get("commit_id") or ""
        pr_base = pr_view.get("baseRefOid", "")
        commit_shas.add(commit_sha)
        pr_base_shas.add(pr_base)

        author = comment.get("user", {}).get("login", "?")
        line = comment.get("line") or comment.get("original_line")
        raw_concern = _clean_body(comment.get("body", ""))
        if len(raw_concern) > 240:
            long_body = True
        used_concern = concern.strip() if concern and concern.strip() else raw_concern
        assertions.append(
            {
                "id": f"a{i + 1}",
                "polarity": polarity,
                "file_path": comment.get("path", ""),
                "line_hint": [line, line] if line else None,
                "concern": used_concern,
                "source": url,
            }
        )
        follow_note = (
            "  (followed reply chain to the original finding)" if followed else ""
        )
        print(
            f"  [{i + 1}] {comment.get('path')}:{line}  ({author}){follow_note}\n"
            f"      {used_concern[:140]}",
            file=sys.stderr,
        )
        if "faire-review" not in author:
            why = "the reply chain led to" if followed else "the linked comment is"
            print(
                f"      NOTE: {why} a '{author}' comment, not faire-review[bot] — confirm "
                "this is the orchestrator's finding, not a human/other-bot comment.",
                file=sys.stderr,
            )

    if len(commit_shas) > 1 or len(pr_base_shas) > 1:
        sys.exit(
            "ERROR: the supplied comments do not share one frozen diff "
            f"(commits={sorted(commit_shas)}, bases={sorted(pr_base_shas)}). "
            "Re-run with comments from a single (commit_sha, base_sha) pair, or build "
            "separate eval plans per diff."
        )

    commit_sha = next(iter(commit_shas), "")
    pr_base = next(iter(pr_base_shas), "")
    if repo_dir is None and repo_short:
        candidate = default_target_repo_dir(repo_short)
        repo_dir = candidate if candidate.is_dir() else None
    base_sha, base_note = ancestor_base_sha(
        repo_dir, commit_sha, pr_base, override=base_sha_override
    )
    if base_note:
        print(f"NOTE: {base_note}", file=sys.stderr)

    if concern and concern.strip():
        print(
            "NOTE: --concern replaced the pasted comment body. Grade against this "
            "mechanism, not every claim in the original finding.",
            file=sys.stderr,
        )
    elif long_body:
        print(
            "NOTE: concern is the full comment body. Pass --concern with the disputed "
            "mechanism (the false claim, not the whole finding) so the eval does not "
            "over-suppress.",
            file=sys.stderr,
        )

    return {
        "repo": repo_short,
        "commit_sha": commit_sha,
        "base_sha": base_sha,
        "assertions": assertions,
    }


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("urls", nargs="+", help="GitHub inline review-comment URL(s)")
    ap.add_argument(
        "--polarity",
        choices=["suppress", "catch"],
        default="suppress",
        help="Assertion polarity for all comments (default: suppress).",
    )
    ap.add_argument(
        "--concern",
        default=None,
        help=(
            "Narrow assertion concern to the disputed mechanism. Default copies the "
            "whole comment, which is usually too broad."
        ),
    )
    ap.add_argument(
        "--repo-dir",
        default=None,
        help=(
            "Target-repo checkout used for merge-base correction "
            "(default: TARGET_REPO_DIR or ../<repo>)."
        ),
    )
    ap.add_argument(
        "--base-sha",
        default=None,
        help=(
            "Historical fork-point SHA. Overrides merge-base — use when the PR is "
            "already merged and merge-base collapses to commit_sha."
        ),
    )
    args = ap.parse_args(argv)

    repo_dir = Path(args.repo_dir) if args.repo_dir else None
    plan = build_plan(
        args.urls,
        args.polarity,
        repo_dir=repo_dir,
        concern=args.concern,
        base_sha_override=args.base_sha,
    )
    print(
        "\nSHA pair for SHA-mode eval. base_sha is an ancestor of commit_sha "
        "(merge-base corrected when the checkout is available).\n",
        file=sys.stderr,
    )
    json.dump(plan, sys.stdout, indent=2, ensure_ascii=False)
    print()


if __name__ == "__main__":
    main()
