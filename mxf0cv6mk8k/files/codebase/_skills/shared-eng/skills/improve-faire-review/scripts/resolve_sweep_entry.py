#!/usr/bin/env python3
r"""Turn one triggered skill from the thumbs-down sweep plan into the input for its edit.

Reads `plan.json` from `sweep_thumbs_down.py`, takes the `skills[]` entry for
--skill-id and turns every downvoted comment, on every PR, into one `suppress`
assertion (the cleaned finding text, tagged with its repo and PR), so one skill edit
answers all of them. Author replies on each PR go into `context.replies`, and with
--diff-dir each PR's changes are saved for the diagnosis to read: every changed file's
name, and the patch of each file a comment is on, cut to the hunks near the commented
lines when it is large. That stays bounded however big the PR is, where `gh pr diff`
refuses diffs over GitHub's limit. Nothing is replayed: the comments were already
posted and downvoted, so they are the evidence.

Output (stdout and --out): `skill_id`, `repo` (the short name of the repo with the most
👎 overall, whose checkout resolves the skill), `prs`, `skipped_prs` (PRs none of whose
comments could be read; a PR whose diff cannot be read keeps `diff: null`),
`unread_comments` (every comment URL, from the sweep or carried, that could not be read;
an open PR keeps tracking them), `assertions` and `context`.

Usage:
    python3 resolve_sweep_entry.py --plan sweep/plan.json --skill-id reduce-test-reruns \\
        --diff-dir work/diffs --out eval_plan.json

Requires `gh` authenticated for the comments' repos.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

from resolve_comment import (
    _clean_body,
    _gh_json,
    _parse_url,
    _resolve_to_finding,
)


def skill_entry(plan: dict, skill_id: str) -> dict:
    for entry in plan.get("skills", []):
        if entry.get("skill_id") == skill_id:
            return entry
    sys.exit(f"Skill `{skill_id}` is not in the plan.")


def group_by_pr(comments: list[dict]) -> list[tuple[str, int, list[dict]]]:
    """(repo, pr_number, its comments) per PR, most 👎 first; ties go to the newest."""
    groups: dict[tuple[str, int], list[dict]] = {}
    for comment in comments:
        groups.setdefault((str(comment["repo"]), int(comment["pr_number"])), []).append(
            comment
        )
    if not groups:
        sys.exit("The skill entry has no downvoted comments.")
    ordered = sorted(
        groups,
        key=lambda k: (
            len(groups[k]),
            max(c.get("created_at") or "" for c in groups[k]),
        ),
        reverse=True,
    )
    return [(repo, pr, groups[(repo, pr)]) for repo, pr in ordered]


def top_repo(comments: list[dict]) -> str:
    """`owner/repo` with the most downvoted comments overall; ties go to the newest."""
    totals: dict[str, list[str]] = {}
    for comment in comments:
        totals.setdefault(str(comment["repo"]), []).append(
            comment.get("created_at") or ""
        )
    if not totals:
        sys.exit("The skill entry has no downvoted comments.")
    return max(totals, key=lambda r: (len(totals[r]), max(totals[r])))


def pick_pr(comments: list[dict]) -> tuple[str, int, list[dict]]:
    """(repo, pr_number, its comments) for the PR with the most 👎; ties go to the newest."""
    return group_by_pr(comments)[0]


MAX_FILE_PATCH_CHARS = 20_000
HUNK_CONTEXT_LINES = 60
MIN_WINDOW_CHARS = 400
MAX_LISTED_FILES = 300
_HUNK_RE = re.compile(r"^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@", re.M)


def _head(text: str) -> str:
    """At most MAX_FILE_PATCH_CHARS of text, cut at a line, with a note when cut."""
    if len(text) <= MAX_FILE_PATCH_CHARS:
        return text
    cut = text[:MAX_FILE_PATCH_CHARS].rsplit("\n", 1)[0]
    return cut + f"\n(… {len(text) - len(cut)} more characters omitted)\n"


def _window(hunk: str, first: int, lines: list[int], budget: int) -> str:
    r"""A hunk larger than `budget`, cut to the rows around each commented line in it.

    Rows are split on `\n` only, as in the GitHub patch, so a form feed or a Unicode
    line separator inside a row does not shift the line numbering. The budget is
    shared by the commented lines; overlapping ranges merge. A row is only added while it
    fits, a long row (a minified or generated line) is cut to a quarter window, and the
    commented row may use a whole window, so the result stays bounded.
    """
    header, _, body = hunk.partition("\n")
    rows = [row + "\n" for row in body.split("\n")]
    if rows and rows[-1] == "\n":
        rows.pop()
    if not rows:
        return header + "\n"
    numbers, current = [], first
    for row in rows:
        numbers.append(current)
        if not row.startswith("-"):
            current += 1
    inside = [n for n in lines if numbers[0] <= n <= numbers[-1]]
    targets = sorted(
        set(inside or [min(lines, key=lambda n: min(abs(n - k) for k in numbers))])
    )
    # Too many comments for a useful window each: keep an evenly spaced subset.
    fit = max(1, (budget - len(header)) // (MIN_WINDOW_CHARS + 120))
    skipped_targets = 0
    if len(targets) > fit:
        skipped_targets = len(targets) - fit
        targets = [targets[k * len(targets) // fit] for k in range(fit)]
    room = max(
        MIN_WINDOW_CHARS,
        (budget - len(header) - 120 * (len(targets) + 1)) // len(targets),
    )
    centers = [
        # A deleted row shares its number with the next kept row; prefer the kept one.
        min(
            range(len(rows)),
            key=lambda k: (abs(numbers[k] - target), rows[k].startswith("-")),
        )
        for target in targets
    ]

    def cut(row: str, cap: int) -> str:
        if len(row) <= cap:
            return row
        return row[:cap] + f"… ({len(row) - cap} characters omitted)\n"

    # The commented row may use the whole window; any other row a quarter of it.
    rows = [
        cut(row, room if k in centers else max(200, room // 4))
        for k, row in enumerate(rows)
    ]
    ranges = []
    for center in centers:
        lo = hi = center
        size = len(rows[center])
        grew = True
        while grew:
            grew = False
            if lo > 0 and size + len(rows[lo - 1]) <= room:
                lo -= 1
                size += len(rows[lo])
                grew = True
            if hi < len(rows) - 1 and size + len(rows[hi + 1]) <= room:
                hi += 1
                size += len(rows[hi])
                grew = True
        if ranges and lo <= ranges[-1][1] + 1:
            ranges[-1] = (ranges[-1][0], max(hi, ranges[-1][1]))
        else:
            ranges.append((lo, hi))
    out, previous = [header + "\n"], -1
    for lo, hi in ranges:
        if lo > previous + 1:
            out.append(f"(… {lo - previous - 1} line(s) of this hunk omitted)\n")
        out.append("".join(rows[lo : hi + 1]))
        previous = hi
    if previous < len(rows) - 1:
        out.append(f"(… {len(rows) - 1 - previous} line(s) of this hunk omitted)\n")
    if skipped_targets:
        out.append(
            f"(… {skipped_targets} more commented line(s) in this hunk not shown)\n"
        )
    windowed = "".join(out)
    marker = "(… cut to the budget)\n"
    if len(windowed) > budget:
        windowed = windowed[: budget - len(marker)].rsplit("\n", 1)[0] + "\n" + marker
    return windowed


def focus_patch(patch: str, lines: list[int]) -> str:
    """The patch, or only its hunks near `lines` (new-file numbers) when it is large.

    The budget is shared evenly by the hunks that contain a commented line, each cut
    around its comment when it is larger than its share; what is left goes to the
    nearest other hunks. Hunks are written in file order. With no line to aim at, the
    head of the patch is kept; when no hunk is near a line, the nearest one is. Either
    way the result stays bounded.
    """
    if len(patch) <= MAX_FILE_PATCH_CHARS:
        return patch
    if not lines:
        return _head(patch)
    starts = [m.start() for m in _HUNK_RE.finditer(patch)] + [len(patch)]
    hunks = []
    for begin, end in zip(starts, starts[1:]):
        m = _HUNK_RE.match(patch, begin)
        first = int(m.group(1))
        last = first + int(m.group(2) or 1)
        distance = min(
            0 if first <= n <= last else min(abs(n - first), abs(n - last))
            for n in lines
        )
        text = patch[begin:end]
        hunks.append((distance, first, text if text.endswith("\n") else text + "\n"))
    if not hunks:
        return _head(patch)
    commented = [h for h in hunks if h[0] == 0] or [min(hunks, key=lambda h: h[0])]
    # Every kept commented hunk gets at least a minimum window: past that, keep an
    # evenly spaced subset of them.
    fit = max(1, MAX_FILE_PATCH_CHARS // (MIN_WINDOW_CHARS + 300))
    if len(commented) > fit:
        commented = [commented[k * len(commented) // fit] for k in range(fit)]
    share = MAX_FILE_PATCH_CHARS // len(commented)
    kept = {
        h[1]: h[2] if len(h[2]) <= share else _window(h[2], h[1], lines, share)
        for h in commented
    }
    size = sum(len(text) for text in kept.values())
    for distance, first, text in sorted(hunks, key=lambda h: h[0]):
        if first in kept or distance > HUNK_CONTEXT_LINES:
            continue
        if size + len(text) > MAX_FILE_PATCH_CHARS:
            break
        kept[first] = text
        size += len(text)
    omitted = len(hunks) - len(kept)
    note = (
        f"(… {omitted} hunk(s) omitted to stay within the budget or far from the commented lines)\n"
        if omitted
        else ""
    )
    return "".join(kept[first] for first in sorted(kept)) + note


def save_pr_diff(
    owner: str,
    repo: str,
    pr_number: int,
    diff_dir: Path,
    assertions: list[dict],
) -> str:
    """Write the PR's changes the diagnosis needs under diff_dir and return the path.

    A comment GitHub marks outdated (its `line` is gone after a rebase or force-push)
    keeps the hunk it was posted on, since its old line numbers do not match the final
    patch.
    """
    commented = commented_lines(assertions)
    pages = _gh_json(
        [
            "api",
            "--paginate",
            "--slurp",
            f"repos/{owner}/{repo}/pulls/{pr_number}/files?per_page=100",
        ]
    )
    files = [f for page in pages for f in page]
    url = f"https://github.com/{owner}/{repo}/pull/{pr_number}/files"
    out = [
        f"# {owner}/{repo}#{pr_number}: {len(files)} changed file(s); full diff: {url}"
    ]
    out += [
        f"#   {f.get('status', '?')} {f.get('filename')}"
        for f in files[:MAX_LISTED_FILES]
    ]
    if len(files) > MAX_LISTED_FILES:
        out.append(f"#   … {len(files) - MAX_LISTED_FILES} more")
    by_name = {f.get("filename"): f for f in files}
    for path in sorted(commented):
        f = by_name.get(path)
        out.append(f"diff --git a/{path} b/{path}")
        if f is None or not f.get("patch"):
            out.append(
                "(no patch from GitHub: not in the PR's files, binary, or too large)"
            )
            continue
        out.append(focus_patch(f["patch"], commented[path]).rstrip("\n"))
    for a in assertions:
        if a.get("outdated") and a.get("diff_hunk"):
            out.append(
                f"# {a['id']} was posted on an earlier commit, on this hunk of {a.get('file_path')}:"
            )
            out.append(_head(a["diff_hunk"]).rstrip("\n"))
    diff_dir.mkdir(parents=True, exist_ok=True)
    path = diff_dir / f"{repo}-{pr_number}.diff"
    path.write_text("\n".join(out) + "\n", encoding="utf-8")
    return str(path)


def assertions_for(
    owner: str,
    repo: str,
    comments: list[dict],
    *,
    first_index: int,
    skill_id: str,
) -> tuple[list[dict], set[int], list[str]]:
    """Assertions for the comments that could be read, their root ids, and the URLs that could not.

    A comment whose finding carries another skill's
    `faire-review-skill-id` trailer is dropped: carried URLs come from an editable PR
    body, so only the skill's own findings may drive its edit.
    """
    assertions: list[dict] = []
    root_ids: set[int] = set()
    unread: list[str] = []
    for comment in sorted(comments, key=lambda c: c.get("created_at") or ""):
        # One deleted or unreadable comment must not drop the others on its PR.
        try:
            _owner, _repo, url_pr, comment_id = _parse_url(comment["url"])
            fetched = _gh_json(
                ["api", f"repos/{owner}/{repo}/pulls/comments/{comment_id}"]
            )
            root, _followed = _resolve_to_finding(owner, repo, fetched)
        except SystemExit as exc:
            print(f"warning: skipping {comment['url']}: {exc}", file=sys.stderr)
            unread.append(comment["url"])
            continue
        if f"faire-review-skill-id: {skill_id})" not in (root.get("body") or ""):
            print(
                f"warning: {comment['url']} is not a `{skill_id}` finding; dropping it",
                file=sys.stderr,
            )
            continue
        index = first_index + len(assertions)
        root_ids.add(int(root["id"]))
        line = root.get("line") or root.get("original_line")
        outdated = root.get("line") is None
        assertions.append(
            {
                "id": f"a{index}",
                "polarity": "suppress",
                "file_path": root.get("path", ""),
                "line_hint": [line, line] if line else None,
                "concern": _clean_body(root.get("body", "")),
                "source": comment["url"],
                "repo": f"{owner}/{repo}",
                "pr_number": int(url_pr),
                "outdated": outdated,
                "diff_hunk": root.get("diff_hunk") if outdated else None,
            }
        )
    return assertions, root_ids, unread


def human_replies(
    owner: str, repo: str, pr_number: int, root_ids: set[int]
) -> list[dict]:
    """Non-bot replies to the downvoted comments, oldest first."""
    pages = _gh_json(
        [
            "api",
            "--paginate",
            "--slurp",
            f"repos/{owner}/{repo}/pulls/{pr_number}/comments?per_page=100",
        ]
    )
    comments = [c for page in pages for c in page]
    replies = []
    for c in comments:
        user = c.get("user") or {}
        if c.get("in_reply_to_id") not in root_ids or user.get("type") == "Bot":
            continue
        replies.append(
            {
                "url": c.get("html_url"),
                "in_reply_to": f"https://github.com/{owner}/{repo}/pull/{pr_number}#discussion_r{c['in_reply_to_id']}",
                "author": user.get("login"),
                "body": (c.get("body") or "").strip(),
            }
        )
    return sorted(replies, key=lambda r: r["url"] or "")


def commented_lines(assertions: list[dict]) -> dict[str, list[int]]:
    """File path -> the current-diff lines the downvoted comments point at.

    An outdated comment's line belongs to an earlier commit, so it adds its file but
    no line.
    """
    lines: dict[str, list[int]] = {}
    for a in assertions:
        if a.get("file_path"):
            current = [] if a.get("outdated") else (a.get("line_hint") or [])
            lines.setdefault(a["file_path"], []).extend(current)
    return lines


def with_carried(comments: list[dict], carried: list[str]) -> list[dict]:
    """The sweep's comments plus those an open improvement PR already covers."""
    seen = {c["url"] for c in comments}
    merged = list(comments)
    for url in carried:
        if url in seen:
            continue
        # The markers live in a PR body anyone can edit: skip one that does not parse.
        try:
            owner, repo, pr_number, _comment_id = _parse_url(url)
        except SystemExit as exc:
            print(f"warning: skipping carried comment {url!r}: {exc}", file=sys.stderr)
            continue
        merged.append({"url": url, "repo": f"{owner}/{repo}", "pr_number": pr_number})
        seen.add(url)
    return merged


def build(
    plan: dict,
    skill_id: str,
    diff_dir: Path | None = None,
    carried: list[str] | None = None,
    carried_rejected: list[str] | None = None,
) -> dict:
    entry = skill_entry(plan, skill_id)
    # A comment counts as rejected only while nobody has downvoted it: the weekly
    # sweep's own comments unless the open PR carries them as downvoted, and the
    # comments carried as rejected unless this (nightly) plan downvotes them.
    plan_urls = {c["url"] for c in entry.get("comments", [])}
    carried_downvoted = set(carried or []) - set(carried_rejected or [])
    if plan.get("signal") == "rejected":
        rejected = (plan_urls - carried_downvoted) | set(carried_rejected or [])
    else:
        rejected = set(carried_rejected or []) - plan_urls
    entry = {
        **entry,
        "comments": with_carried(entry.get("comments", []), carried or []),
    }
    groups = group_by_pr(entry["comments"])
    assertions: list[dict] = []
    replies: list[dict] = []
    prs: list[dict] = []
    skipped: list[dict] = []
    unread: list[str] = []
    for repo_full, pr_number, comments in groups:
        owner, repo = repo_full.split("/", 1)
        found, root_ids, pr_unread = assertions_for(
            owner, repo, comments, first_index=len(assertions) + 1, skill_id=skill_id
        )
        unread += pr_unread
        if not found:
            # Nothing on this PR could be read (another repo, a deleted PR): skip it.
            skipped.append({"repo": repo_full, "pr_number": pr_number})
            continue
        try:
            pr_replies = human_replies(owner, repo, pr_number, root_ids)
        except SystemExit as exc:
            print(
                f"warning: no replies for {repo_full}#{pr_number}: {exc}",
                file=sys.stderr,
            )
            pr_replies = []
        assertions += found
        replies += pr_replies
        diff = None
        if diff_dir is not None:
            try:
                diff = save_pr_diff(owner, repo, pr_number, diff_dir, found)
            except SystemExit as exc:
                print(
                    f"warning: no diff for {repo_full}#{pr_number}: {exc}",
                    file=sys.stderr,
                )
        prs.append(
            {
                "repo": repo_full,
                "pr_number": pr_number,
                "pr_url": f"https://github.com/{repo_full}/pull/{pr_number}",
                "comments": len(comments),
                "diff": diff,
            }
        )
    if not assertions:
        sys.exit(f"No downvoted comment of `{skill_id}` could be read: {skipped}")
    return {
        "skill_id": skill_id,
        "rejected": sorted(
            rejected & ({a["source"] for a in assertions} | set(unread))
        ),
        "repo": top_repo(entry.get("comments", [])).split("/", 1)[1],
        "prs": prs,
        "skipped_prs": skipped,
        "unread_comments": sorted(unread),
        "assertions": assertions,
        "context": {"replies": replies},
    }


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    ap = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    ap.add_argument(
        "--plan",
        required=True,
        type=Path,
        help="plan.json written by sweep_thumbs_down.py or sweep_low_acceptance.py",
    )
    ap.add_argument("--skill-id", required=True, help="the triggered skill to resolve")
    ap.add_argument(
        "--diff-dir",
        type=Path,
        help="save each PR's changed files and commented patches here for the diagnosis",
    )
    ap.add_argument(
        "--carried",
        action="append",
        default=[],
        help="comment URL an open improvement PR already covers; repeatable",
    )
    ap.add_argument(
        "--carried-rejected",
        action="append",
        default=[],
        help="carried comment URL that was rejected rather than downvoted; repeatable",
    )
    ap.add_argument("--out", type=Path, help="also write the eval plan here")
    return ap.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    plan = json.loads(args.plan.read_text(encoding="utf-8"))
    carried = [
        u.strip() for value in args.carried for u in value.split(",") if u.strip()
    ]
    carried_rejected = [
        u.strip()
        for value in args.carried_rejected
        for u in value.split(",")
        if u.strip()
    ]
    eval_plan = build(plan, args.skill_id, args.diff_dir, carried, carried_rejected)
    text = json.dumps(eval_plan, indent=2, ensure_ascii=False) + "\n"
    if args.out is not None:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(text, encoding="utf-8")
    sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
