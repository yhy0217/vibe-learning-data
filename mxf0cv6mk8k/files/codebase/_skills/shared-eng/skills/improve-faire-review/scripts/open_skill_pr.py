#!/usr/bin/env python3
r"""Open the draft PR that lands an improve-faire-review skill edit (self-improvement mode).

Nobody is at the Step 6 "show the diff and get a go-ahead" checkpoint when the loop runs
in self-improvement mode from the nightly thumbs-down sweep. This script is the replacement. It resolves the emitting
skill to the checkout that owns it (shared-eng for shared skills, which target checkouts only
symlink; the target repo for its own skills), checks that the patch touches nothing
outside that skill's directory, builds the commit on top of the owner's default branch in a
scratch index without touching any working tree, pushes it to a
`faire-review/improve-<skill>-<date>` branch and opens a draft PR. One open PR per skill;
nothing is ever merged here.

Modes:
    --check-only   resolve the skill and exit 3 while an improvement PR is already open,
                   reporting the comments that PR already covers (`carried`) and whether
                   only the loop has pushed to it (`updatable`).
    --update-open  when an updatable improvement PR is open, replace its branch with the
                   new edit and rewrite its description, so comments that arrive while a
                   PR is open join it.

Outside --check-only an open PR that is not updated prints `already_open` and exits 0:
faire-agent fails any op that exits non-zero, which would drop the outcome the
profile's `note_open_pr` reads.
    --dry-run      validate everything and print the plan without touching git or gh.

`--evidence` is the loop's evidence.json. Required keys: repo, comment_urls, diagnosis,
lever. Optional: comments (each {"url", "file_path", "line_hint", "concern", "addressed",
"why_not"}), which the PR body lists in place of the bare comment_urls, prs and
generalizes. Nothing is replayed, so the body says the edit is untested.
The script writes outcome, pr_url and branch back into the same file, so that one file is
the hand-off to whatever ran the loop.

With --reviewers-from-thumbs-down the reviewers are the people who 👎 the downvoted
comments (bot reactions excluded), at most five, most downvotes first, plus the manager
of the skill's owning pod, each requested on its own; when no downvoter is found the
--reviewer list (default clair-faire, aodanxin) stands in for them, and it is also used
when nobody can be requested. A PR made only of comments the weekly sweep found not acted
on gets the --reviewer list alone. Reviewers are requested only when the PR is opened, so updating an
open PR re-pings nobody. The body names the skill's owning pod, from its `metadata.product_area`
through PR Bot. A dry run looks nothing up.
"""

from __future__ import annotations

import argparse
import json
import os
import posixpath
import re
import subprocess
import sys
import tempfile
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

import yaml
from owning_pod import OwningPod, owning_pod
from resolve_comment import default_target_repo_dir, shared_eng_root

sys.path.insert(
    0, str(shared_eng_root() / "faire-agentic-workflows/pr-ops/reviews/scripts")
)
from skill_frontmatter import iter_module_skill_paths  # noqa: E402

DEFAULT_REVIEWERS = ("clair-faire", "aodanxin")
MAX_DOWNVOTER_REVIEWERS = 5
BRANCH_PREFIX = "faire-review/improve-"
SECTION_CHARS = 280
COMMENT_CHARS = 200
WORD_JOINER = "\u2060"
_DIFF_HEADER_RE = re.compile(r"^diff --git a/(\S+) b/(\S+)$", re.MULTILINE)
_RENAME_RE = re.compile(r"^(?:rename|copy) (?:from|to) ", re.MULTILINE)
_PR_URL_RE = re.compile(r"https://github\.com/\S+/pull/\d+")
REQUIRED_EVIDENCE = ("repo", "comment_urls", "diagnosis", "lever")


def _git(repo_dir: Path, *args: str, env: dict[str, str] | None = None) -> str:
    """Run git in repo_dir and return stdout; exit on failure. `env` carries GIT_INDEX_FILE."""
    proc = subprocess.run(
        ["git", "-C", str(repo_dir), *args],
        capture_output=True,
        text=True,
        check=False,
        env={**os.environ, **(env or {})},
    )
    if proc.returncode != 0:
        sys.exit(f"`git {' '.join(args)}` failed in {repo_dir}:\n{proc.stderr.strip()}")
    return proc.stdout


def _gh(
    repo_dir: Path, *args: str, check: bool = True
) -> subprocess.CompletedProcess[str]:
    """Run gh with repo_dir as cwd so it targets that checkout's origin."""
    proc = subprocess.run(
        ["gh", *args], cwd=repo_dir, capture_output=True, text=True, check=False
    )
    if check and proc.returncode != 0:
        sys.exit(f"`gh {' '.join(args)}` failed:\n{proc.stderr.strip()}")
    return proc


_DISCUSSION_URL_RE = re.compile(
    r"github\.com/([^/]+)/([^/]+)/pull/\d+[^#\s]*#(?:discussion_)?r(\d+)"
)


def thumbs_down_reviewers(
    owner: Path, comment_urls: list[str], limit: int = MAX_DOWNVOTER_REVIEWERS
) -> tuple[list[str], int]:
    """(the `limit` people with the most 👎 on the comments, bots excluded; failed lookups).

    Ties keep the order the comments list them in, which is newest first.
    """
    counts: Counter[str] = Counter()
    failed = 0
    for url in comment_urls:
        match = _DISCUSSION_URL_RE.search(url)
        if match is None:
            print(
                f"warning: no review-comment id in {url}; skipping its 👎",
                file=sys.stderr,
            )
            failed += 1
            continue
        org, repo, comment_id = match.groups()
        listed = _gh(
            owner,
            "api",
            "--paginate",
            f"repos/{org}/{repo}/pulls/comments/{comment_id}/reactions?content=-1&per_page=100",
            "--jq",
            '.[] | select(.user.type == "User") | .user.login',
            check=False,
        )
        if listed.returncode != 0:
            print(
                f"warning: could not list 👎 on {url}: {listed.stderr.strip()}",
                file=sys.stderr,
            )
            failed += 1
            continue
        counts.update(dict.fromkeys(listed.stdout.split(), 1))
    return [login for login, _ in counts.most_common(limit)], failed


def add_labels(owner: Path, pr_url: str, labels: list[str]) -> None:
    """Add labels with the REST endpoint, which creates any the repo does not have yet.

    `gh pr edit --add-label` refuses the whole call when one label is missing, so a new label
    such as `autopilot-ready-for-review` would also drop `faire-review` and `autopilot`.
    """
    match = re.search(r"github\.com/([^/]+)/([^/]+)/pull/(\d+)", pr_url)
    if match is None:
        print(f"warning: cannot label {pr_url}: not a PR URL", file=sys.stderr)
        return
    org, repo, number = match.groups()
    args = ["api", "--method", "POST", f"repos/{org}/{repo}/issues/{number}/labels"]
    for label in labels:
        args += ["-f", f"labels[]={label}"]
    added = _gh(owner, *args, check=False)
    if added.returncode != 0:
        print(
            f"warning: could not label {pr_url}: {added.stderr.strip()}",
            file=sys.stderr,
        )


def request_reviewers(owner: Path, pr_url: str, reviewers: list[str]) -> list[str]:
    """Request each reviewer on its own, so one login gh cannot request does not drop the rest."""
    requested = []
    for reviewer in reviewers:
        added = _gh(
            owner, "pr", "edit", pr_url, "--add-reviewer", reviewer, check=False
        )
        if added.returncode == 0:
            requested.append(reviewer)
        else:
            print(
                f"warning: could not request {reviewer}: {added.stderr.strip()}",
                file=sys.stderr,
            )
    return requested


def request_with_fallback(
    owner: Path, pr_url: str, reviewers: list[str], fallback: list[str]
) -> list[str]:
    requested = request_reviewers(owner, pr_url, reviewers)
    if not requested and reviewers != fallback:
        requested = request_reviewers(owner, pr_url, fallback)
    return requested


def _split_csv(values: list[str] | None) -> list[str]:
    """Repeatable flags that may also carry comma-separated values (profile inputs)."""
    return [
        item.strip()
        for value in values or []
        for item in value.split(",")
        if item.strip()
    ]


def frontmatter_name(path: Path) -> str | None:
    lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
    if not lines or lines[0].strip() != "---":
        return None
    try:
        end = next(i for i in range(1, len(lines)) if lines[i].strip() == "---")
        meta = yaml.safe_load("\n".join(lines[1:end]))
    except (StopIteration, yaml.YAMLError):
        return None
    name = meta.get("name") if isinstance(meta, dict) else None
    return name.strip() if isinstance(name, str) and name.strip() else None


def resolve_skill(skills_root: Path, skill_id: str) -> tuple[Path, str]:
    """(owning checkout, skill dir relative to it) for the skill discovery sees under skills_root.

    Walks `.agents/skills/**/SKILL.md` following symlinks, as skill discovery does, so a
    shared skill symlinked from shared-eng resolves to shared-eng, then the module skills
    nested under `<module>/.agents/skills/` that Faire Review's skill catalog also loads.
    """
    base = skills_root / ".agents" / "skills"
    found: set[Path] = set()
    for dirpath, _dirs, files in os.walk(base, followlinks=True):
        if "SKILL.md" in files:
            real = (Path(dirpath) / "SKILL.md").resolve()
            if frontmatter_name(real) == skill_id:
                found.add(real.parent)
    found.update(
        path.parent
        for path in iter_module_skill_paths(skills_root)
        if frontmatter_name(path) == skill_id
    )
    if len(found) != 1:
        sys.exit(
            f"Expected one skill named `{skill_id}` under {base}, "
            f"found {len(found)}: {sorted(map(str, found))}"
        )
    skill_path = found.pop()
    owner = Path(_git(skill_path, "rev-parse", "--show-toplevel").strip())
    return owner, skill_path.relative_to(owner).as_posix()


def numstat(owner: Path, patch: Path) -> list[tuple[int, int, str]]:
    """(lines added, lines removed, path) per file, as `git apply --numstat` reports them."""
    rows = []
    for line in _git(owner, "apply", "--numstat", str(patch.resolve())).splitlines():
        if line.strip():
            added, removed, path = line.split("\t", 2)
            rows.append(
                (
                    int(added) if added.isdigit() else 0,
                    int(removed) if removed.isdigit() else 0,
                    path,
                )
            )
    return rows


def touched_paths(owner: Path, patch: Path) -> list[str]:
    """Every path the patch names, both sides of each header; renames and copies are refused.

    `git apply --numstat` validates the patch but reports only the destination of a
    rename, which would let a file be moved into the skill from outside it.
    """
    text = patch.read_text(encoding="utf-8", errors="replace")
    if _RENAME_RE.search(text):
        sys.exit(
            "Refusing: the patch renames or copies files; a skill edit changes files in place."
        )
    paths = [path for _added, _removed, path in numstat(owner, patch)]
    for side in _DIFF_HEADER_RE.findall(text):
        paths += [p for p in side if p not in paths]
    return paths


def _inside(path: str, skill_dir: str) -> bool:
    normalized = posixpath.normpath(path)
    if (
        posixpath.isabs(normalized)
        or normalized == ".."
        or normalized.startswith("../")
    ):
        return False
    return normalized.startswith(f"{skill_dir}/")


def check_patch_scope(paths: list[str], skill_dir: str) -> None:
    if not paths:
        sys.exit("The patch touches no files.")
    outside = [p for p in paths if not _inside(p, skill_dir)]
    if outside:
        sys.exit(
            f"Refusing: the self-improvement loop may only edit `{skill_dir}/`, "
            f"but the patch touches {', '.join(outside)}"
        )


def validate_evidence(evidence: dict) -> None:
    missing = [key for key in REQUIRED_EVIDENCE if key not in evidence]
    if missing:
        sys.exit(f"evidence.json is missing {', '.join(missing)}")
    urls = evidence["comment_urls"]
    if not isinstance(urls, list) or not urls:
        sys.exit("evidence.json has no comment_urls")


def default_branch(owner: Path) -> str:
    proc = subprocess.run(
        [
            "git",
            "-C",
            str(owner),
            "symbolic-ref",
            "--short",
            "refs/remotes/origin/HEAD",
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode == 0 and proc.stdout.strip():
        return proc.stdout.strip().removeprefix("origin/")
    return "main"


def branch_name(skill_id: str, now: datetime | None = None) -> str:
    return f"{BRANCH_PREFIX}{skill_id}-{(now or datetime.now(timezone.utc)):%Y%m%d}"


def open_pr_for_skill(owner: Path, skill_id: str) -> str | None:
    """URL of the open improvement PR for exactly this skill, if any.

    The head must be `<prefix><skill>-<YYYYMMDD>`: a bare prefix match would let
    `e2e-culprit-finder` claim `e2e-culprit-finder-code-context`'s PR.
    """
    prefix = f"{BRANCH_PREFIX}{skill_id}-"
    head_re = re.compile(re.escape(prefix) + r"\d{8}")
    listed = _gh(
        owner,
        "pr",
        "list",
        "--state",
        "open",
        "--search",
        f"head:{prefix}",
        "--json",
        "url,headRefName",
        "--limit",
        "20",
    ).stdout
    for pr in json.loads(listed or "[]"):
        if head_re.fullmatch(str(pr.get("headRefName", ""))):
            return str(pr["url"])
    return None


def defuse_mentions(text: str) -> str:
    """Put a word joiner after each mention-like `@`, so the PR body notifies no one.

    The joiner is invisible and works the same inside or outside code spans, so no
    Markdown parsing is needed.
    """
    return re.sub(r"(?<!\w)@(?=[A-Za-z0-9])", "@" + WORD_JOINER, text)


def clip(text: str, limit: int) -> str:
    """Defuse mentions, collapse whitespace and cut at a word boundary to keep a section short."""
    text = defuse_mentions(" ".join(text.split()))
    if len(text) <= limit:
        return text
    cut = text[:limit].rsplit(" ", 1)[0].rstrip(",;:")
    if cut.count("`") % 2:
        cut += "`"
    return cut + "…"


_SENTENCE_END_RE = re.compile(
    r"(?<=[.!?])(?<!\be\.g\.)(?<!\bi\.e\.)(?<!\bvs\.)(?<!\betc\.)\s+(?=[A-Z`(\[])"
)


def first_sentence(text: str, limit: int) -> str:
    """The first sentence of text, defused and cut to `limit`, for a one-line bullet."""
    text = " ".join(text.split())
    return clip(_SENTENCE_END_RE.split(text, maxsplit=1)[0], limit)


def comment_link(url: str) -> str:
    """Point a review-comment URL at the Files changed view, which scrolls to the comment."""
    return re.sub(r"/pull/(\d+)#discussion_r(\d+)$", r"/pull/\1/files#r\2", url)


def comment_line(comment: dict) -> str:
    # The file name is enough to read; the link opens the full path.
    where = posixpath.basename(comment.get("file_path") or "") or "comment"
    hint = comment.get("line_hint")
    lines = hint if isinstance(hint, list) else [hint] if hint else []
    if lines:
        where += f":L{lines[0]}" + (f"-L{lines[-1]}" if lines[-1] != lines[0] else "")
    link = f"- [`{where}`]({comment_link(comment['url'])})"
    summary = comment.get("summary") or first_sentence(
        comment.get("concern") or "", COMMENT_CHARS
    )
    line = f"{link}: {clip(summary, COMMENT_CHARS)}" if summary else link
    if comment.get("why_not"):
        line += f" Reason: {first_sentence(comment['why_not'], COMMENT_CHARS)}"
    return line


def toggle(summary: str, rows: list[str]) -> str:
    """A collapsed list, so long evidence does not push the description off the screen."""
    if not rows:
        return ""
    return (
        f"<details><summary>{summary}</summary>\n\n"
        + "\n".join(rows)
        + "\n\n</details>\n\n"
    )


# How the evidence reads in the PR: the nightly sweep's comments were downvoted;
# the weekly sweep's were not addressed in the same PR, so they count as rejected. One open PR per
# skill collects both, so the wording follows the mix of its comments.
SWEEP_WORDS = {
    (True, False): {
        "kind": "Downvoted comments",
        "title": "downvoted review comments",
        "sweep": "nightly thumbs-down sweep",
    },
    (False, True): {
        "kind": "Rejected comments",
        "title": "rejected review comments",
        "sweep": "weekly low-acceptance sweep",
    },
    (True, True): {
        "kind": "Comments",
        "title": "downvoted and rejected review comments",
        "sweep": "nightly thumbs-down and weekly low-acceptance sweeps",
    },
}


def why_sentence(skill_id: str, pr_count: int, downvoted: int, rejected: int) -> str:
    """Who flagged the comments: downvoted by engineers, rejected, or both."""

    def count(n: int) -> str:
        return f"{n} comment" if n == 1 else f"{n} comments"

    where = (
        f"from the `{skill_id}` skill on {pr_count} PR{'' if pr_count == 1 else 's'}"
    )
    not_addressed = (
        "was not addressed in the same PR, so it counts as rejected (not accepted)."
        if rejected == 1
        else "were not addressed in the same PR, so they count as rejected (not accepted)."
    )
    if not rejected:
        return (
            f"Engineers downvoted {count(downvoted)} that Faire Review posted {where}."
        )
    if not downvoted:
        return f"Faire Review posted {count(rejected)} {where} that {not_addressed}"
    return (
        f"Faire Review posted {count(downvoted + rejected)} {where}: engineers downvoted "
        f"{downvoted}, and {rejected} {not_addressed}"
    )


def sweep_words(urls: list[str], rejected: set[str]) -> dict[str, str]:
    kinds = (any(u not in rejected for u in urls), any(u in rejected for u in urls))
    return SWEEP_WORDS.get(kinds, SWEEP_WORDS[(True, False)])


# A downvoted comment and a rejected one get different markers, so a
# later run of either sweep knows which kind of evidence each carried comment is.
COMMENT_MARKER = "[//]: # (improve-faire-review-comment: {url})"
REJECTED_MARKER = "[//]: # (improve-faire-review-rejected-comment: {url})"
_COMMENT_MARKER_RE = re.compile(
    r"^\[//\]: # \(improve-faire-review-(rejected-)?comment: (\S+)\)[ \t\r]*$", re.M
)


def loop_email(owner: Path) -> str:
    """Email `commit-tree` stamps in this checkout (env or config); empty when none is set."""
    proc = subprocess.run(
        ["git", "-C", str(owner), "var", "GIT_COMMITTER_IDENT"],
        capture_output=True,
        text=True,
        check=False,
    )
    match = re.search(r"<([^>]*)>", proc.stdout) if proc.returncode == 0 else None
    return match.group(1).strip() if match else ""


def open_pr_details(owner: Path, pr_url: str) -> dict:
    """Branch, head, the comment URLs the PR covers, and whether only the loop pushed to it."""
    view = json.loads(
        _gh(
            owner,
            "pr",
            "view",
            pr_url,
            "--json",
            "headRefName,headRefOid,title,body,commits",
        ).stdout
    )
    email = loop_email(owner)
    markers = _COMMENT_MARKER_RE.findall(view.get("body") or "")
    carried = [url for _rejected, url in markers]
    authors = {
        (author.get("email") or "").lower()
        for commit in view.get("commits") or []
        for author in commit.get("authors") or []
    }
    return {
        "branch": view["headRefName"],
        "head": view["headRefOid"],
        "title": view.get("title") or "",
        "body": view.get("body") or "",
        "carried": carried,
        "carried_rejected": [url for rejected, url in markers if rejected],
        # No commits listed (an API hiccup) proves nothing: fail closed.
        # A PR without markers predates them: updating it would forget its comments.
        "updatable": bool(carried)
        and bool(email)
        and bool(authors)
        and authors <= {email.lower()},
    }


def render_body(
    evidence: dict,
    skill_id: str,
    pod: OwningPod | None = None,
    lines: tuple[int, int] | None = None,
) -> str:
    """The draft PR description under `## Why`, `## What` and `## Verification`.

    It follows the cross-engineering PR guidance (backend AGENTS.md): short active
    sentences, the problem first, and no files or review threads in the prose. The
    downvoted comments and the reasoning go in collapsed lists below.
    """
    comments = evidence.get("comments") or [
        {"url": url} for url in evidence["comment_urls"]
    ]
    addressed = [c for c in comments if c.get("addressed") is not False]
    skipped = [c for c in comments if c.get("addressed") is False]
    pr_count = len(evidence.get("prs") or []) or len(
        {c["url"].split("#", 1)[0] for c in comments}
    )
    unread_comments = list(evidence.get("unread_comments") or [])
    generalizes = clip(evidence.get("generalizes") or "", SECTION_CHARS)
    rejected = set(evidence.get("rejected_comments") or [])
    words = sweep_words([c["url"] for c in comments], rejected)
    n_rejected = sum(1 for c in comments if c["url"] in rejected)
    downvoted = len(comments) - n_rejected

    def count(n: int) -> str:
        return f"{n} comment" if n == 1 else f"{n} comments"

    if not skipped:
        covered = (
            "The edit addresses this comment."
            if len(comments) == 1
            else f"The edit addresses all {count(len(comments))}."
        )
    else:
        covered = (
            f"The edit addresses {len(addressed)} of the {count(len(comments))}. "
            f"The list below gives the reason for the other {count(len(skipped))}."
            + (
                " A rejected comment the skill was right about stays as it is."
                if any(c["url"] in rejected for c in skipped)
                else ""
            )
        )
    return (
        "## Why\n\n" + why_sentence(skill_id, pr_count, downvoted, n_rejected) + " "
        f"{clip(evidence['diagnosis'], SECTION_CHARS)}\n\n"
        "## What\n\n"
        f"- {clip(evidence['lever'], SECTION_CHARS)}"
        + (
            f" {first_sentence(evidence['trimmed'], SECTION_CHARS)}"
            if evidence.get("trimmed")
            else ""
        )
        + "\n"
        f"- The edit changes only the `{skill_id}` skill, not Faire Review or other skills."
        + (f" It adds {lines[0]} and removes {lines[1]} line(s)." if lines else "")
        + "\n"
        f"- {covered}\n\n"
        "## Verification\n\n"
        "Nobody replayed reviews to test this edit. Read each comment below and "
        "make sure that the new rule prevents it. Mark the PR ready only if the rule is "
        "general and does not only match these examples.\n\n"
        + toggle(
            f"{words['kind']} this edit addresses ({len(addressed)})",
            [comment_line(c) for c in addressed],
        )
        + toggle(
            f"{words['kind']} this edit does not address ({len(skipped)})",
            [comment_line(c) for c in skipped],
        )
        + toggle(
            f"Comments this run could not read ({len(unread_comments)})",
            [f"- {url}" for url in unread_comments],
        )
        + (
            f"<details><summary>Why it generalizes</summary>\n\n{generalizes}\n\n</details>\n\n"
            if generalizes
            else ""
        )
        + "<sub>The `improve-faire-review` self-improvement loop opened this PR from the "
        f"{words['sweep']}."
        + (
            f" The `{skill_id}` skill belongs to the {pod.name} pod (#{pod.slack_channel}), "
            f"from product area `{pod.product_area}`."
            if pod
            else ""
        )
        + "</sub>\n\n"
        + "\n".join(
            (REJECTED_MARKER if url in rejected else COMMENT_MARKER).format(url=url)
            for url in [c["url"] for c in comments] + unread_comments
        )
        + "\n"
    )


def commit_patch(owner: Path, base: str, patch: Path, message: str) -> str:
    """Commit the patch on top of origin/<base> through a scratch index; returns the SHA."""
    _git(owner, "fetch", "origin", base)
    with tempfile.TemporaryDirectory(prefix="improve-faire-review-") as tmp:
        env = {"GIT_INDEX_FILE": str(Path(tmp) / "index")}
        _git(owner, "read-tree", f"origin/{base}", env=env)
        _git(owner, "apply", "--cached", str(patch.resolve()), env=env)
        tree = _git(owner, "write-tree", env=env).strip()
    return _git(
        owner, "commit-tree", tree, "-p", f"origin/{base}", "-m", message
    ).strip()


def remote_branch_sha(owner: Path, branch: str) -> str | None:
    out = _git(owner, "ls-remote", "--heads", "origin", branch)
    return out.split()[0] if out.strip() else None


def open_pr_for_branch(owner: Path, branch: str) -> str | None:
    listed = _gh(
        owner,
        "pr",
        "list",
        "--state",
        "open",
        "--head",
        branch,
        "--json",
        "url",
        "--limit",
        "1",
    ).stdout
    prs = json.loads(listed or "[]")
    return str(prs[0]["url"]) if prs else None


def push_branch(owner: Path, sha: str, branch: str) -> str | None:
    """Push sha to the loop's branch; returns an open PR's URL instead when one already uses it.

    A branch that exists without a PR is a stranded one from a failed `gh pr create`; it is
    replaced with a lease on the SHA just observed, so a concurrent run cannot be clobbered.
    """
    remote_sha = remote_branch_sha(owner, branch)
    if remote_sha is None:
        _git(owner, "push", "origin", f"{sha}:refs/heads/{branch}")
        return None
    if existing := open_pr_for_branch(owner, branch):
        return existing
    _git(
        owner,
        "push",
        f"--force-with-lease=refs/heads/{branch}:{remote_sha}",
        "origin",
        f"{sha}:refs/heads/{branch}",
    )
    return None


def write_back(evidence_path: Path, evidence: dict, **fields: object) -> None:
    evidence.update(fields)
    evidence_path.write_text(json.dumps(evidence, indent=2) + "\n", encoding="utf-8")


def update_open_pr(
    args: argparse.Namespace,
    evidence: dict,
    owner: Path,
    base: str,
    pr_url: str,
    details: dict,
    title: str,
    body: str,
    files: list[str],
    labels: list[str],
) -> int:
    """Replace the open PR's body and then its branch (leased on its head) with the new edit.

    The body goes first: if the push then fails, the old body is restored and the
    outcome is `land_failed`, so nothing changed. Only if that restore fails too is the
    outcome `push_failed`: the body already lists every comment, so the next run
    folds them in.
    """
    branch = details["branch"]

    def failed(outcome: str, exc: SystemExit) -> None:
        write_back(
            args.evidence,
            evidence,
            outcome=outcome,
            branch=branch,
            pr_url=pr_url,
            error=str(exc),
        )

    try:
        sha = commit_patch(owner, base, args.skill_patch, title)
        # The title follows the comment mix too, which an update can change.
        _gh(owner, "pr", "edit", pr_url, "--title", title, "--body", body)
    except SystemExit as exc:
        failed("land_failed", exc)
        raise
    try:
        _git(
            owner,
            "push",
            f"--force-with-lease=refs/heads/{branch}:{details['head']}",
            "origin",
            f"{sha}:refs/heads/{branch}",
        )
    except SystemExit as exc:
        restored = _gh(
            owner,
            "pr",
            "edit",
            pr_url,
            "--title",
            details["title"] or title,
            "--body",
            details["body"],
            check=False,
        )
        failed("land_failed" if restored.returncode == 0 else "push_failed", exc)
        raise
    # Labels are additive, so this also labels a PR opened before a label existed
    # and retries a label call that failed when the PR was opened.
    if labels:
        add_labels(owner, pr_url, labels)
    write_back(args.evidence, evidence, outcome="updated", pr_url=pr_url, branch=branch)
    print(
        json.dumps(
            {"outcome": "updated", "pr_url": pr_url, "branch": branch, "files": files}
        )
    )
    return 0


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    ap = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    ap.add_argument(
        "--skill-id", required=True, help="Frontmatter `name` of the emitting skill."
    )
    ap.add_argument(
        "--evidence",
        type=Path,
        help="The loop's evidence.json (required unless --check-only).",
    )
    ap.add_argument(
        "--skill-patch",
        type=Path,
        help="The proven git diff, relative to the skill's owning repo (required unless --check-only).",
    )
    ap.add_argument(
        "--skills-root",
        type=Path,
        help="Checkout whose .agents/skills/ discovery reads (default: TARGET_REPO_DIR or ../<repo>).",
    )
    ap.add_argument(
        "--repo",
        help="Target repo short name for the default --skills-root (default: evidence repo).",
    )
    ap.add_argument(
        "--reviewer",
        action="append",
        help=f"GitHub login to request; repeatable or comma-separated (default: {', '.join(DEFAULT_REVIEWERS)}).",
    )
    ap.add_argument(
        "--reviewers-from-thumbs-down",
        action="store_true",
        help="Request the people who 👎 the downvoted comments, at most five, most "
        "downvotes first, plus the owning pod's manager; --reviewer is the fallback "
        "when no downvoter is found.",
    )
    ap.add_argument(
        "--label",
        action="append",
        default=[],
        help="Label to add, best effort; repeatable.",
    )
    ap.add_argument(
        "--check-only",
        action="store_true",
        help="Exit 3 if an improvement PR for the skill is already open.",
    )
    ap.add_argument(
        "--update-open",
        action="store_true",
        help="Fold the edit into an open improvement PR that only the loop has pushed to.",
    )
    ap.add_argument(
        "--dry-run",
        action="store_true",
        help="Validate and print the plan; do not touch git or gh.",
    )
    return ap.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    evidence: dict = {}
    if args.evidence is not None:
        evidence = json.loads(args.evidence.read_text(encoding="utf-8"))
    if not args.check_only:
        if args.evidence is None or args.skill_patch is None:
            sys.exit("--evidence and --skill-patch are required unless --check-only")
        validate_evidence(evidence)
    repo = args.repo or evidence.get("repo")
    skills_root = args.skills_root or (default_target_repo_dir(repo) if repo else None)
    if skills_root is None:
        sys.exit("Pass --skills-root or --repo (or an evidence file with `repo`).")
    owner, skill_dir = resolve_skill(skills_root.resolve(), args.skill_id)

    if args.check_only:
        existing = open_pr_for_skill(owner, args.skill_id)
        details = open_pr_details(owner, existing) if existing else {}
        print(
            json.dumps(
                {
                    "outcome": "already_open" if existing else "clear",
                    "pr_url": existing,
                    "owner": str(owner),
                    "skill_dir": skill_dir,
                    "carried": details.get("carried", []),
                    "carried_rejected": details.get("carried_rejected", []),
                    "updatable": details.get("updatable", False),
                }
            )
        )
        return 3 if existing else 0

    files = touched_paths(owner, args.skill_patch)
    counts = numstat(owner, args.skill_patch)
    lines = (sum(r[0] for r in counts), sum(r[1] for r in counts))
    check_patch_scope(files, skill_dir)
    base = default_branch(owner)
    branch = branch_name(args.skill_id)
    fallback = _split_csv(args.reviewer) or list(DEFAULT_REVIEWERS)
    reviewers, lookup_failures = fallback, 0
    labels = _split_csv(args.label)
    words = sweep_words(
        list(evidence.get("comment_urls") or []),
        set(evidence.get("rejected_comments") or []),
    )
    title = f"[faire-review] Improve `{args.skill_id}` from {words['title']}"
    if args.dry_run:
        body = render_body(evidence, args.skill_id, lines=lines)
        plan = {
            "outcome": "dry_run",
            "owner": str(owner),
            "base": base,
            "branch": branch,
            "files": files,
            "reviewers": reviewers,
            "reviewers_from_thumbs_down": args.reviewers_from_thumbs_down,
            "title": title,
            "body": body,
        }
        print(json.dumps(plan, indent=2))
        return 0
    pod = owning_pod(owner / skill_dir / "SKILL.md")
    rejected = set(evidence.get("rejected_comments") or [])
    downvoted_urls = [
        u for u in evidence.get("comment_urls") or [] if u not in rejected
    ]
    # A PR made only of comments the weekly sweep found rejected goes to the
    # --reviewer list for now: it has no downvoters, and its pod is not asked yet.
    if args.reviewers_from_thumbs_down and downvoted_urls:
        downvoters, lookup_failures = thumbs_down_reviewers(owner, downvoted_urls)
        reviewers = downvoters or fallback
        if pod and pod.manager_login and pod.manager_login not in reviewers:
            reviewers = [*reviewers, pod.manager_login]
    body = render_body(evidence, args.skill_id, pod, lines)

    if existing := open_pr_for_skill(owner, args.skill_id):
        # Only an update needs the PR's details; without --update-open nothing more is read.
        details = open_pr_details(owner, existing) if args.update_open else {}
        # A comment this run could not read keeps its old fix only if the branch stays.
        if (
            args.update_open
            and details["updatable"]
            and not evidence.get("unread_comments")
        ):
            return update_open_pr(
                args,
                evidence,
                owner,
                base,
                existing,
                details,
                title,
                body,
                files,
                labels,
            )
        write_back(args.evidence, evidence, outcome="already_open", pr_url=existing)
        print(json.dumps({"outcome": "already_open", "pr_url": existing}))
        return 0

    try:
        sha = commit_patch(owner, base, args.skill_patch, title)
        existing = push_branch(owner, sha, branch)
    except SystemExit as exc:
        write_back(
            args.evidence,
            evidence,
            outcome="land_failed",
            branch=branch,
            error=str(exc),
        )
        raise
    if existing:
        write_back(args.evidence, evidence, outcome="already_open", pr_url=existing)
        print(json.dumps({"outcome": "already_open", "pr_url": existing}))
        return 0
    create = [
        "pr",
        "create",
        "--draft",
        "--base",
        base,
        "--head",
        branch,
        "--title",
        title,
        "--body",
        body,
    ]
    created = _gh(owner, *create, check=False)
    # gh prints the URL once the PR exists even if a later part of the call fails.
    url_match = _PR_URL_RE.search(created.stdout)
    if url_match is None:
        write_back(
            args.evidence,
            evidence,
            outcome="pr_create_failed",
            branch=branch,
            error=created.stderr.strip(),
        )
        sys.exit(
            f"Pushed {branch} but `gh pr create` failed:\n{created.stderr.strip()}"
        )
    pr_url = url_match.group(0)
    if created.returncode != 0:
        print(
            f"warning: PR created but gh reported: {created.stderr.strip()}",
            file=sys.stderr,
        )
    requested = request_with_fallback(owner, pr_url, reviewers, fallback)
    if labels:
        add_labels(owner, pr_url, labels)
    write_back(args.evidence, evidence, outcome="opened", pr_url=pr_url, branch=branch)
    print(
        json.dumps(
            {
                "outcome": "opened",
                "pr_url": pr_url,
                "branch": branch,
                "files": files,
                "reviewers": reviewers,
                "reviewers_requested": requested,
                "reviewer_lookup_failures": lookup_failures,
            }
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
