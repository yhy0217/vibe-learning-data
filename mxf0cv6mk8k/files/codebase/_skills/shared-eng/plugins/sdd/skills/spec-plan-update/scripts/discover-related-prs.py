#!/usr/bin/env python3
"""
discover-related-prs.py — Surface recent PRs related to a spec.

For each (author, repo) pair derived from `handoff.json`, query GitHub via
`gh search prs` over the lookback window, drop PRs already linked to a task,
drop automated bumps, and keep PRs that overlap the spec's code_pointers or
mention spec/task keywords.

Usage:
  python3 discover-related-prs.py \
    --spec-dir .specs/{spec_id} \
    --days 14 \
    --authors dmamujee,quinn

Output (stdout): JSON conforming to the contract in the "Full context inline
discovery" section of plugins/sdd/skills/spec-plan-update/SKILL.md.

Exits:
  0 — success (candidates may be empty)
  1 — handoff.json missing / malformed, or `gh search` failed
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path

from _discover_lib import (
    code_pointer_prefixes,
    compute_repo_authors_window,
    dedupe_against_state,
    is_automated_pr,
    keyword_match,
    path_overlaps,
    repos_from_handoff,
)
from _path_helpers import add_path_flags, validate_spec_dir


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Surface recent PRs related to a spec but not linked to any task."
    )
    add_path_flags(parser)
    parser.add_argument(
        "--days",
        type=int,
        default=14,
        help="Lookback window in days (default: 14).",
    )
    parser.add_argument(
        "--authors",
        required=True,
        help="Comma-separated GitHub handles to query.",
    )
    parser.add_argument(
        "--state",
        choices=["merged", "open", "both"],
        default="both",
        help="PR state filter for `gh search` (default: both, which covers drafts via `--state open`).",
    )
    parser.add_argument(
        "--gh-org",
        default="Faire",
        help="GitHub org owning the spec repos (default: Faire).",
    )
    parser.add_argument(
        "--deep-scan",
        action="store_true",
        help=(
            "Fetch each PR's review comments and commit messages and include "
            "that text in the keyword-match haystack. Adds N+M `gh` calls per "
            "PR (slow on large hauls). Off by default."
        ),
    )
    return parser.parse_args()


def _load_json(path: Path) -> dict:
    try:
        with open(path, "r") as f:
            return json.load(f)
    except FileNotFoundError:
        print(f"Error: {path} not found.", file=sys.stderr)
        sys.exit(1)
    except json.JSONDecodeError as e:
        print(f"Error: Invalid JSON in {path}: {e}", file=sys.stderr)
        sys.exit(1)


def _gh_search(
    *, author: str, org: str, repo: str, since: str, state: str
) -> list[dict]:
    """Run `gh search prs` once. Returns parsed JSON list (may be empty)."""
    # gh search prs uses --state {open|closed} and --merged (boolean) separately.
    # "merged" is not a valid --state value; pass --merged + --state closed instead.
    cmd = [
        "gh",
        "search",
        "prs",
        "--author",
        author,
        "--repo",
        f"{org}/{repo}",
        "--created",
        f">={since}",
        "--limit",
        "100",
        "--json",
        "number,title,body,url,author,createdAt,updatedAt,repository,state",
    ]
    if state == "merged":
        cmd += ["--state", "closed", "--merged"]
    else:
        cmd += ["--state", state]
    try:
        result = subprocess.run(cmd, capture_output=True, text=True, check=False)
    except FileNotFoundError:
        print("Error: `gh` CLI not found on PATH.", file=sys.stderr)
        sys.exit(1)
    if result.returncode != 0:
        print(
            f"Error: gh search failed for author={author} repo={org}/{repo}: {result.stderr.strip()}",
            file=sys.stderr,
        )
        sys.exit(1)
    raw = result.stdout.strip()
    if not raw:
        return []
    try:
        parsed = json.loads(raw)
    except json.JSONDecodeError as e:
        print(f"Error: gh returned non-JSON output: {e}", file=sys.stderr)
        sys.exit(1)
    return parsed if isinstance(parsed, list) else []


def _gh_pr_files(*, org: str, repo: str, number: int) -> list[str]:
    """Fetch the changed file list for a PR via `gh pr view --json files`."""
    cmd = [
        "gh",
        "pr",
        "view",
        str(number),
        "-R",
        f"{org}/{repo}",
        "--json",
        "files",
    ]
    try:
        result = subprocess.run(cmd, capture_output=True, text=True, check=False)
    except FileNotFoundError:
        print("Error: `gh` CLI not found on PATH.", file=sys.stderr)
        sys.exit(1)
    if result.returncode != 0:
        return []
    try:
        parsed = json.loads(result.stdout or "{}")
    except json.JSONDecodeError:
        return []
    files = parsed.get("files") or []
    out: list[str] = []
    for f in files:
        if isinstance(f, dict) and isinstance(f.get("path"), str):
            out.append(f["path"])
    return out


def _gh_pr_deep_corpus(*, org: str, repo: str, number: int) -> str:
    """Fetch review comments + commit messages for a PR; return concatenated text.

    Best-effort: returns an empty string when `gh` errors or returns malformed
    JSON. Used only to enrich the keyword-match haystack when --deep-scan is on.
    """
    cmd = [
        "gh",
        "pr",
        "view",
        str(number),
        "-R",
        f"{org}/{repo}",
        "--json",
        "comments,reviews,commits",
    ]
    try:
        result = subprocess.run(cmd, capture_output=True, text=True, check=False)
    except FileNotFoundError:
        return ""
    if result.returncode != 0:
        return ""
    try:
        parsed = json.loads(result.stdout or "{}")
    except json.JSONDecodeError:
        return ""

    parts: list[str] = []
    for c in parsed.get("comments") or []:
        if isinstance(c, dict) and isinstance(c.get("body"), str):
            parts.append(c["body"])
    for r in parsed.get("reviews") or []:
        if isinstance(r, dict) and isinstance(r.get("body"), str):
            parts.append(r["body"])
    for commit in parsed.get("commits") or []:
        if not isinstance(commit, dict):
            continue
        msg = commit.get("messageHeadline") or ""
        body = commit.get("messageBody") or ""
        if isinstance(msg, str) and msg:
            parts.append(msg)
        if isinstance(body, str) and body:
            parts.append(body)
    return "\n".join(parts)


def _normalize_pr(raw: dict, *, org: str, repo: str) -> dict:
    """Map `gh search prs` JSON onto our flatter candidate shape."""
    author = raw.get("author") or {}
    author_login = author.get("login") if isinstance(author, dict) else None
    repository = raw.get("repository") or {}
    repo_short = (
        repository.get("name")
        if isinstance(repository, dict) and isinstance(repository.get("name"), str)
        else repo
    )
    return {
        "pr_url": raw.get("url") or "",
        "number": raw.get("number"),
        "repo": repo_short,
        "org": org,
        "author": author_login or "",
        "title": raw.get("title") or "",
        "body": raw.get("body") or "",
        "state": (raw.get("state") or "").lower(),
        "created_at": raw.get("createdAt"),
        "updated_at": raw.get("updatedAt"),
    }


def main() -> None:
    args = parse_args()

    if args.spec_dir is None:
        print("Error: --spec-dir is required.", file=sys.stderr)
        sys.exit(1)
    spec_dir = validate_spec_dir(args.spec_dir)

    handoff_path = spec_dir / ".local" / "spec-apply" / "handoff.json"
    if not handoff_path.is_file():
        print(
            f"Error: handoff.json not found at {handoff_path}. Run /spec-apply (init mode) first.",
            file=sys.stderr,
        )
        sys.exit(1)
    handoff = _load_json(handoff_path)

    state_path = spec_dir / "execution-state.json"
    state = _load_json(state_path) if state_path.is_file() else {"tasks": {}}

    spec_json = _load_json(spec_dir / "spec.json")
    if spec_json.get("execution_engine") == "orca":
        orca_snapshot_path = (
            spec_dir / ".local" / "spec-plan-update" / "orca-state-snapshot.json"
        )
        if orca_snapshot_path.is_file():
            orca_state = _load_json(orca_snapshot_path)
            orca_tasks = orca_state.get("tasks", {})
            if isinstance(orca_tasks, dict):
                merged_tasks = dict(state.get("tasks", {}))
                for tid, rec in orca_tasks.items():
                    if tid not in merged_tasks:
                        merged_tasks[tid] = rec
                    else:
                        existing_urls = set(merged_tasks[tid].get("pr_urls") or [])
                        new_urls = rec.get("pr_urls") or []
                        for u in new_urls:
                            if u not in existing_urls:
                                merged_tasks[tid].setdefault("pr_urls", []).append(u)
                state = {"tasks": merged_tasks}

    spec_id = spec_json.get("id") or handoff.get("spec_id") or spec_dir.name
    spec_name = spec_json.get("name") or handoff.get("feature") or ""

    repos = repos_from_handoff(handoff)
    if not repos:
        print(
            "Error: handoff.json has no task `repo` fields to derive a repo set.",
            file=sys.stderr,
        )
        sys.exit(1)
    pointer_prefixes = code_pointer_prefixes(handoff)
    task_titles = [
        t.get("title", "")
        for t in (handoff.get("tasks") or {}).values()
        if isinstance(t, dict)
    ]

    authors = [a.strip() for a in args.authors.split(",") if a.strip()]
    if not authors:
        print("Error: --authors must include at least one handle.", file=sys.stderr)
        sys.exit(1)

    if args.days <= 0:
        print("Error: --days must be > 0.", file=sys.stderr)
        sys.exit(1)

    plan = compute_repo_authors_window(repos=repos, authors=authors, days=args.days)
    state_filters = ["merged", "open"] if args.state == "both" else [args.state]

    raw_prs: list[dict] = []
    seen_urls: set[str] = set()
    for author, repo in plan["pairs"]:
        for st in state_filters:
            for raw in _gh_search(
                author=author,
                org=args.gh_org,
                repo=repo,
                since=plan["since"],
                state=st,
            ):
                normalized = _normalize_pr(raw, org=args.gh_org, repo=repo)
                url = normalized["pr_url"]
                if not url or url in seen_urls:
                    continue
                seen_urls.add(url)
                raw_prs.append(normalized)

    deduped, skipped_already_linked = dedupe_against_state(raw_prs, state)
    after_automated: list[dict] = []
    skipped_automated = 0
    for pr in deduped:
        if is_automated_pr(pr.get("title", ""), pr.get("body", "")):
            skipped_automated += 1
            continue
        after_automated.append(pr)

    # Tiered filtering: skip the keyword/path gate when the volume is already
    # small enough to send everything to the subagent for grading. Only apply
    # the gate when the haul exceeds NO_FILTER_THRESHOLD, then hard-cap the
    # output at HARD_CAP (= 20 subagent batches at 10 PRs/batch).
    NO_FILTER_THRESHOLD = 50
    HARD_CAP = 200
    apply_filter = len(after_automated) > NO_FILTER_THRESHOLD

    enriched: list[dict] = []
    for pr in after_automated:
        files = _gh_pr_files(
            org=pr.get("org") or args.gh_org,
            repo=pr.get("repo"),
            number=pr.get("number"),
        )
        matched_paths = path_overlaps(files, pointer_prefixes)
        haystack_parts = [pr.get("title", ""), pr.get("body", "")]
        if args.deep_scan:
            extra = _gh_pr_deep_corpus(
                org=pr.get("org") or args.gh_org,
                repo=pr.get("repo"),
                number=pr.get("number"),
            )
            if extra:
                haystack_parts.append(extra)
        haystack = "\n".join(haystack_parts)
        matched_keywords = keyword_match(
            haystack, spec_name=spec_name, task_titles=task_titles
        )
        enriched.append(
            {
                **pr,
                "files": files,
                "matched_paths": matched_paths,
                "matched_keywords": matched_keywords,
            }
        )

    skipped_no_signal = 0
    capped_from: int | None = None
    if apply_filter:
        filtered: list[dict] = []
        for pr in enriched:
            if not pr["matched_paths"] and not pr["matched_keywords"]:
                skipped_no_signal += 1
                continue
            filtered.append(pr)
        if len(filtered) > HARD_CAP:
            capped_from = len(filtered)
            filtered.sort(key=lambda p: p.get("updated_at") or "", reverse=True)
            filtered = filtered[:HARD_CAP]
            filter_applied = "keyword_path_capped"
            print(
                (
                    f"WARNING: {capped_from} PRs matched signal filters; "
                    f"truncated to {HARD_CAP} most-recently-updated. "
                    "Re-run with a narrower window (--days 7) or fewer authors "
                    "to avoid silent truncation."
                ),
                file=sys.stderr,
            )
        else:
            filter_applied = "keyword_path"
        gated = filtered
    else:
        filter_applied = "none"
        gated = enriched

    candidates: list[dict] = [
        {
            "pr_url": pr["pr_url"],
            "repo": pr["repo"],
            "author": pr["author"],
            "title": pr["title"],
            "body": pr["body"],
            "files": pr["files"],
            "matched_paths": pr["matched_paths"],
            "matched_keywords": pr["matched_keywords"],
            "state": pr["state"],
            "created_at": pr.get("created_at"),
            "updated_at": pr.get("updated_at"),
        }
        for pr in gated
    ]

    output = {
        "spec_id": spec_id,
        "window_days": args.days,
        "since": plan["since"],
        "authors": authors,
        "repos": repos,
        "filter_applied": filter_applied,
        "deep_scan": bool(args.deep_scan),
        "candidates": candidates,
        "skipped_already_linked": skipped_already_linked,
        "skipped_automated": skipped_automated,
        "skipped_no_signal": skipped_no_signal,
        "capped_from": capped_from,
        "hard_cap": HARD_CAP,
    }
    print(json.dumps(output, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
