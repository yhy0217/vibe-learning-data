"""Pure helpers for the Full-context discovery prefilter in /spec-plan-update.

Side-effect free for unit testing. The CLI script (`discover-related-prs.py`)
shells out to `gh` and orchestrates these helpers.
"""

from __future__ import annotations

import re
from datetime import date, timedelta

# Stopwords stripped from candidate keywords before matching. Common SDD/eng
# verbs that would create false positives if matched alone.
_STOPWORDS: frozenset[str] = frozenset(
    {
        "add",
        "and",
        "api",
        "the",
        "fix",
        "for",
        "from",
        "new",
        "old",
        "task",
        "tasks",
        "this",
        "that",
        "with",
        "into",
        "make",
        "page",
        "step",
        "test",
        "tests",
        "view",
        "feat",
        "spec",
        "specs",
        "code",
        "main",
    }
)

# PR titles matching any of these are skipped before path/keyword matching.
_AUTOMATED_PR_PATTERNS: tuple[str, ...] = (
    r"^chore:\s*bump\b",
    r"^chore\(deps\)",
    r"\brenovate\b",
    r"\bdependabot\b",
    r"^bump\s+\S+\s+to\b",
)


def _norm_repo(repo_url_or_name: str) -> str:
    """Normalize a repo identifier to its short name (e.g. 'backend').

    Accepts:
      - git@github.com:Faire/backend.git -> backend
      - `git@github.com:Faire/backend.git` -> backend  (backtick-quoted from markdown)
      - https://github.com/Faire/backend -> backend
      - Faire/backend -> backend
      - backend -> backend
    """
    s = repo_url_or_name.strip().strip("`")
    if s.endswith(".git"):
        s = s[: -len(".git")]
    if s.startswith("git@"):
        s = s.split(":", 1)[-1]
    if s.startswith("http://") or s.startswith("https://"):
        s = s.split("github.com/", 1)[-1]
    if "/" in s:
        s = s.split("/")[-1]
    return s


def repos_from_handoff(handoff: dict) -> list[str]:
    """Extract the unique short repo names referenced by any task's `repo` field."""
    seen: list[str] = []
    tasks = handoff.get("tasks", {}) if isinstance(handoff, dict) else {}
    if not isinstance(tasks, dict):
        return []
    for entry in tasks.values():
        if not isinstance(entry, dict):
            continue
        repo = entry.get("repo")
        if not isinstance(repo, str) or not repo:
            continue
        short = _norm_repo(repo)
        if short and short not in seen:
            seen.append(short)
    return sorted(seen)


def code_pointer_prefixes(handoff: dict) -> list[str]:
    """Collect unique code_pointers[].target prefixes across all tasks.

    Only file-path-shaped targets are kept (must contain a '/'). Identifier
    targets (e.g. 'generateWebApiAll script') are dropped because they don't
    align with PR file paths.
    """
    out: list[str] = []
    tasks = handoff.get("tasks", {}) if isinstance(handoff, dict) else {}
    if not isinstance(tasks, dict):
        return []
    for entry in tasks.values():
        if not isinstance(entry, dict):
            continue
        for cp in entry.get("code_pointers") or []:
            if not isinstance(cp, dict):
                continue
            target = cp.get("target")
            if not isinstance(target, str) or "/" not in target:
                continue
            target = target.strip()
            if target and target not in out:
                out.append(target)
    return sorted(out)


def path_overlaps(changed_files: list[str], pointer_prefixes: list[str]) -> list[str]:
    """Return the prefixes that any changed file falls under.

    A "prefix" match means: if pointer is `a/b/c.kt`, a changed file equal to
    that path matches; if pointer is `a/b/`, any file under `a/b/` matches.
    For a file-shaped pointer (no trailing slash), matches are exact OR the
    file shares the directory prefix up to the file's parent.
    """
    matched: list[str] = []
    files = [f for f in changed_files if isinstance(f, str)]
    for prefix in pointer_prefixes:
        if not prefix:
            continue
        prefix_dir = prefix if prefix.endswith("/") else prefix.rsplit("/", 1)[0] + "/"
        for f in files:
            if f == prefix or f.startswith(prefix_dir):
                if prefix not in matched:
                    matched.append(prefix)
                break
    return matched


def _tokenize(s: str) -> list[str]:
    """Split a string into lowercase ≥4-char alpha tokens, minus stopwords."""
    if not isinstance(s, str):
        return []
    tokens = re.findall(r"[A-Za-z][A-Za-z0-9]{3,}", s.lower())
    return [t for t in tokens if t not in _STOPWORDS]


def keyword_match(
    haystack: str, *, spec_name: str, task_titles: list[str]
) -> list[str]:
    """Return the set of keywords from spec name + task titles found in haystack.

    Match is case-insensitive substring match on tokens of length ≥4 after
    stripping stopwords. Returns the original-cased keywords from the source.
    """
    if not isinstance(haystack, str) or not haystack:
        return []
    hay_lower = haystack.lower()

    candidates: list[str] = []
    for token in _tokenize(spec_name or ""):
        if token not in candidates:
            candidates.append(token)
    for title in task_titles or []:
        for token in _tokenize(title):
            if token not in candidates:
                candidates.append(token)

    return [t for t in candidates if t in hay_lower]


def is_automated_pr(title: str, body: str) -> bool:
    """Heuristic: skip Renovate/Dependabot/version-bump PRs entirely."""
    text = f"{title or ''}\n{body or ''}".lower()
    return any(re.search(p, text) for p in _AUTOMATED_PR_PATTERNS)


def collect_linked_pr_urls(state: dict) -> set[str]:
    """Extract every pr_url already linked to any task in execution-state.json."""
    out: set[str] = set()
    tasks = state.get("tasks", {}) if isinstance(state, dict) else {}
    if not isinstance(tasks, dict):
        return out
    for entry in tasks.values():
        if not isinstance(entry, dict):
            continue
        urls = entry.get("pr_urls") or []
        if not isinstance(urls, list):
            continue
        for u in urls:
            if isinstance(u, str) and u:
                out.add(u.strip())
    return out


def dedupe_against_state(prs: list[dict], state: dict) -> tuple[list[dict], list[str]]:
    """Drop PRs whose URL is already linked to a task. Returns (kept, skipped_urls)."""
    linked = collect_linked_pr_urls(state)
    kept: list[dict] = []
    skipped: list[str] = []
    for pr in prs:
        url = (
            (pr.get("pr_url") or pr.get("url") or "").strip()
            if isinstance(pr, dict)
            else ""
        )
        if url and url in linked:
            skipped.append(url)
            continue
        kept.append(pr)
    return kept, sorted(skipped)


def compute_window_iso_date(*, days: int, today: date | None = None) -> str:
    """Return the ISO date `today - days` for the `gh search --created '>=...'` filter."""
    if days <= 0:
        raise ValueError(f"days must be > 0, got {days}")
    base = today or date.today()
    return (base - timedelta(days=days)).isoformat()


def compute_repo_authors_window(
    *, repos: list[str], authors: list[str], days: int, today: date | None = None
) -> dict:
    """Build the cartesian product of (author, repo) plus the resolved date filter.

    Used by the CLI to produce one `gh search` invocation per pair, and by the
    output JSON to record exactly what was scanned.
    """
    cleaned_repos = [r for r in repos if isinstance(r, str) and r]
    cleaned_authors = [a for a in authors if isinstance(a, str) and a]
    return {
        "repos": cleaned_repos,
        "authors": cleaned_authors,
        "days": days,
        "since": compute_window_iso_date(days=days, today=today),
        "pairs": [(a, r) for a in cleaned_authors for r in cleaned_repos],
    }


def name_matches_spec(query: str, spec_id: str) -> bool:
    """Match a user-supplied [spec-name] against a spec id.

    Mirrors the spec-apply Step 0a rule: look for `.specs/{name}/` or
    `.specs/*{name}*/`. Implemented as case-insensitive substring match
    so that partial names (e.g. "false-oos") resolve to a fully-qualified
    spec id like "20260415-false-oos-nudge".
    """
    if not isinstance(query, str) or not query:
        return False
    if not isinstance(spec_id, str) or not spec_id:
        return False
    return query.strip().lower() in spec_id.lower()


def partition_specs(specs: list[dict]) -> tuple[list[dict], list[dict]]:
    """Split spec entries into (your_specs, other_specs).

    Each entry must have at least:
      - `spec_id`, `name`, `path`
      - `user_last_commit`: ISO 8601 string or None
      - `dir_mtime`: ISO 8601 string

    `your_specs` = entries with non-null `user_last_commit`, sorted by that
    timestamp descending (most recently touched by the user first).
    `other_specs` = entries with null `user_last_commit`, sorted by
    `dir_mtime` descending (most recently modified directory first).
    """
    yours: list[dict] = []
    others: list[dict] = []
    for entry in specs:
        if not isinstance(entry, dict):
            continue
        if entry.get("user_last_commit"):
            yours.append(entry)
        else:
            others.append(entry)
    yours.sort(key=lambda e: e.get("user_last_commit") or "", reverse=True)
    others.sort(key=lambda e: e.get("dir_mtime") or "", reverse=True)
    return yours, others
