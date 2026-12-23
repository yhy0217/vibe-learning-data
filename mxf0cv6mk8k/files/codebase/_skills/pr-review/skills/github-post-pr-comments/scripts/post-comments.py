#!/usr/bin/env python3
"""Resolve code snippets to exact GitHub PR diff line numbers and post comments.

Modes:
  --dry-run   Resolve snippets, report matches/errors, post nothing.
  --submit    Resolve + post inline comments and thread replies.
  --payload   Resolve + output the API request bodies without posting.

Reads JSON from stdin. See SKILL.md for the input schema.
"""
from __future__ import annotations

import argparse
import difflib
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
from dataclasses import dataclass, field

# Optional command prefix for GitHub writes, e.g. "op plugin run -- gh".
_WRITE_CMD_ENV = "PR_REVIEW_GH_WRITE_CMD"

# ---------------------------------------------------------------------------
# Diff parsing
# ---------------------------------------------------------------------------


@dataclass
class DiffLine:
    """A single line within a unified diff hunk."""

    content: str  # line text without the leading +/-/space
    raw: str  # original line from the diff (with prefix)
    line_type: str  # "add", "delete", or "context"
    new_line: int | None = None  # RIGHT side line number (for add/context)
    old_line: int | None = None  # LEFT side line number (for delete/context)


@dataclass
class FileDiff:
    """Parsed diff for a single file."""

    path: str
    lines: list[DiffLine] = field(default_factory=list)
    is_binary: bool = False


_HUNK_RE = re.compile(r"^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@")


def parse_diff(diff_text: str) -> dict[str, FileDiff]:
    """Parse a unified diff into per-file structures with line numbers."""
    files: dict[str, FileDiff] = {}
    current: FileDiff | None = None
    old_line = 0
    new_line = 0

    for raw_line in diff_text.split("\n"):
        # New file section
        if raw_line.startswith("diff --git "):
            current = None  # reset, wait for +++ to set path
            continue

        # Extract file path from +++ header (most reliable)
        if raw_line.startswith("+++ "):
            path = raw_line[4:]
            if path == "/dev/null":
                current = None
                continue
            if path.startswith("b/"):
                path = path[2:]
            current = FileDiff(path=path)
            files[path] = current
            continue

        if raw_line.startswith("--- "):
            continue

        if current is None:
            continue

        # Binary file marker
        if raw_line.startswith("Binary files "):
            current.is_binary = True
            continue

        # Hunk header
        m = _HUNK_RE.match(raw_line)
        if m:
            old_line = int(m.group(1))
            new_line = int(m.group(2))
            continue

        # No newline marker — skip
        if raw_line.startswith("\\"):
            continue

        # Diff content lines
        if raw_line.startswith("+"):
            content = raw_line[1:]
            current.lines.append(
                DiffLine(
                    content=content,
                    raw=raw_line,
                    line_type="add",
                    new_line=new_line,
                )
            )
            new_line += 1
        elif raw_line.startswith("-"):
            content = raw_line[1:]
            current.lines.append(
                DiffLine(
                    content=content,
                    raw=raw_line,
                    line_type="delete",
                    old_line=old_line,
                )
            )
            old_line += 1
        elif raw_line.startswith(" "):
            content = raw_line[1:]
            current.lines.append(
                DiffLine(
                    content=content,
                    raw=raw_line,
                    line_type="context",
                    new_line=new_line,
                    old_line=old_line,
                )
            )
            old_line += 1
            new_line += 1

    return files


# ---------------------------------------------------------------------------
# Snippet matching
# ---------------------------------------------------------------------------


def _get_context(
    lines: list[DiffLine], idx: int, radius: int = 3
) -> tuple[list[str], list[str]]:
    """Return context lines before and after a given index."""
    before = [lines[i].raw for i in range(max(0, idx - radius), idx)]
    after = [lines[i].raw for i in range(idx + 1, min(len(lines), idx + radius + 1))]
    return before, after


def _resolve_line(dl: DiffLine) -> tuple[int, str]:
    """Return (line_number, side) for a DiffLine."""
    if dl.line_type == "add":
        return dl.new_line, "RIGHT"
    elif dl.line_type == "delete":
        return dl.old_line, "LEFT"
    else:
        # context lines: default to RIGHT
        return dl.new_line, "RIGHT"


def match_snippet(
    file_diff: FileDiff,
    snippet: str,
    candidate: int | None = None,
) -> dict:
    """Match a snippet against a file's diff lines.

    Returns a dict with either:
      - status "matched" + resolved_line + resolved_side
      - status "ambiguous" + candidates list
      - status "no_match" + near_matches list (and an "error" hint when the
        snippet shape rules out any match, e.g. multi-line snippets)
    """
    if "\n" in snippet.strip("\n"):
        return {
            "status": "no_match",
            "error": (
                "Multi-line snippets are not supported. Provide a single "
                "distinguishing line from the diff; retrying with a longer "
                "snippet will not help."
            ),
            "near_matches": [],
        }

    snippet_stripped = snippet.strip()
    matches: list[tuple[int, DiffLine]] = []

    for idx, dl in enumerate(file_diff.lines):
        if snippet_stripped in dl.content.strip():
            matches.append((idx, dl))

    if len(matches) == 1:
        idx, dl = matches[0]
        line_num, side = _resolve_line(dl)
        return {
            "status": "matched",
            "resolved_line": line_num,
            "resolved_side": side,
        }

    if len(matches) > 1:
        if candidate is not None and 0 <= candidate < len(matches):
            idx, dl = matches[candidate]
            line_num, side = _resolve_line(dl)
            return {
                "status": "matched",
                "resolved_line": line_num,
                "resolved_side": side,
            }

        candidates = []
        for ci, (idx, dl) in enumerate(matches):
            line_num, side = _resolve_line(dl)
            ctx_before, ctx_after = _get_context(file_diff.lines, idx)
            candidates.append(
                {
                    "candidate_index": ci,
                    "line": dl.content,
                    "line_number": line_num,
                    "side": side,
                    "context_before": ctx_before,
                    "context_after": ctx_after,
                }
            )
        return {
            "status": "ambiguous",
            "candidates": candidates,
        }

    # No match — find near-matches
    all_contents = [dl.content.strip() for dl in file_diff.lines]
    close = difflib.get_close_matches(snippet_stripped, all_contents, n=5, cutoff=0.4)
    near_matches = []
    for match_text in close:
        for dl in file_diff.lines:
            if dl.content.strip() == match_text:
                line_num, side = _resolve_line(dl)
                near_matches.append(
                    {
                        "line": dl.content,
                        "line_number": line_num,
                        "side": side,
                    }
                )
                break
    return {
        "status": "no_match",
        "near_matches": near_matches,
    }


# ---------------------------------------------------------------------------
# Core resolve logic
# ---------------------------------------------------------------------------


def resolve_comments(input_data: dict, files: dict[str, FileDiff]) -> dict:
    """Resolve all comments and return structured output."""
    comments = input_data.get("comments", [])
    results = []
    has_errors = False

    for comment in comments:
        # Thread reply — no resolution needed
        if "in_reply_to" in comment:
            results.append(
                {
                    "type": "reply",
                    "in_reply_to": comment["in_reply_to"],
                    "body": comment["body"],
                    "status": "matched",
                }
            )
            continue

        # New inline comment — resolve snippet
        file_path = comment.get("file", "")
        snippet = comment.get("snippet", "")
        body = comment.get("body", "")
        candidate = comment.get("candidate")

        if file_path not in files:
            # Check if the file is in the diff at all
            available = sorted(files.keys())
            close_files = difflib.get_close_matches(
                file_path, available, n=3, cutoff=0.4
            )
            has_errors = True
            results.append(
                {
                    "type": "inline",
                    "file": file_path,
                    "snippet": snippet,
                    "body": body,
                    "status": "no_match",
                    "error": "File not found in diff",
                    "similar_files": close_files,
                }
            )
            continue

        file_diff = files[file_path]

        if file_diff.is_binary:
            has_errors = True
            results.append(
                {
                    "type": "inline",
                    "file": file_path,
                    "snippet": snippet,
                    "body": body,
                    "status": "no_match",
                    "error": "File is binary — cannot place inline comments",
                }
            )
            continue

        result = match_snippet(file_diff, snippet, candidate)
        entry = {
            "type": "inline",
            "file": file_path,
            "snippet": snippet,
            "body": body,
            **result,
        }

        if result["status"] != "matched":
            has_errors = True

        results.append(entry)

    return {
        "status": "has_errors" if has_errors else "ready",
        "comments": results,
    }


# ---------------------------------------------------------------------------
# GitHub API posting
# ---------------------------------------------------------------------------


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


def _gh_api(
    write_cmd: list[str], endpoint: str, *, method: str = "POST", body: dict
) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [*write_cmd, "api", endpoint, "--method", method, "--input", "-"],
        capture_output=True,
        text=True,
        check=False,
        input=json.dumps(body),
    )


def fetch_pr_status(repo: str, pr_number: int) -> dict | None:
    """Return the PR's current state, merged flag and head SHA.

    Returns None if the lookup fails (offline, auth, deleted PR) so callers can
    treat the check as inconclusive rather than blocking.
    """
    result = subprocess.run(
        [
            "gh",
            "api",
            f"repos/{repo}/pulls/{pr_number}",
            "--jq",
            "{state: .state, merged: .merged, head_sha: .head.sha}",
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


def check_pr_mergeable_state(
    repo: str, pr_number: int
) -> tuple[dict | None, dict | None]:
    """Fetch PR status and return (status, error).

    ``error`` is a terminal result dict when the PR is already merged or
    otherwise closed — commenting on it is pointless and duplicates land on a
    dead thread. ``status`` is None when the lookup was inconclusive.
    """
    status = fetch_pr_status(repo, pr_number)
    if status is None:
        return None, None

    if status.get("merged"):
        return status, {
            "status": "pr_merged",
            "pr_state": status.get("state"),
            "error": (
                f"PR {repo}#{pr_number} is already merged — refusing to post "
                "comments. Review comments on a merged PR are not actionable. "
                "If you genuinely need to comment, do it manually on GitHub."
            ),
        }

    if status.get("state") == "closed":
        return status, {
            "status": "pr_closed",
            "pr_state": "closed",
            "error": (
                f"PR {repo}#{pr_number} is closed — refusing to post comments. "
                "Reopen the PR if the review is still wanted."
            ),
        }

    return status, None


def build_payloads(input_data: dict, resolved: dict) -> dict:
    """Build the API payloads from resolved comments."""
    review_comments = []
    reply_payloads = []

    for comment in resolved["comments"]:
        if comment["type"] == "reply":
            reply_payloads.append(
                {
                    "endpoint": f"repos/{input_data['repo']}/pulls/{input_data['pr_number']}/comments/{comment['in_reply_to']}/replies",
                    "body": {"body": comment["body"]},
                }
            )
        elif comment["status"] == "matched":
            review_comments.append(
                {
                    "path": comment["file"],
                    "line": comment["resolved_line"],
                    "side": comment["resolved_side"],
                    "body": comment["body"],
                }
            )

    review_payload = None
    if review_comments:
        review_payload = {
            "endpoint": f"repos/{input_data['repo']}/pulls/{input_data['pr_number']}/reviews",
            "body": {
                "commit_id": input_data["head_sha"],
                "event": "COMMENT",
                "body": "",
                "comments": review_comments,
            },
        }

    return {
        "review": review_payload,
        "replies": reply_payloads,
    }


def submit(input_data: dict, resolved: dict) -> dict:
    """Post the review and replies to GitHub."""
    try:
        write_cmd = gh_write_command()
    except ValueError as e:
        return {"status": "error", "error": str(e)}

    expected_sha = input_data["head_sha"]
    status, state_error = check_pr_mergeable_state(
        input_data["repo"], input_data["pr_number"]
    )
    if state_error is not None:
        return state_error

    current_sha = status.get("head_sha") if status else None
    if current_sha is not None and current_sha != expected_sha:
        return {
            "status": "stale_diff",
            "expected_head_sha": expected_sha,
            "current_head_sha": current_sha,
            "error": (
                f"PR head has moved from {expected_sha} to {current_sha} since "
                f"context was fetched. The diff in {input_data.get('diff_path', '')} "
                "is stale and resolved line numbers may not exist on the new commit. "
                "Re-run /pr-review:github-fetch-pr-context and re-review."
            ),
        }

    payloads = build_payloads(input_data, resolved)
    results = {"posted_inline_comments": 0, "posted_replies": 0, "errors": []}

    # Post review with inline comments
    if payloads["review"]:
        r = _gh_api(
            write_cmd,
            payloads["review"]["endpoint"],
            body=payloads["review"]["body"],
        )
        if r.returncode != 0:
            results["errors"].append(
                {
                    "type": "review",
                    "error": r.stderr.strip(),
                }
            )
        else:
            resp = json.loads(r.stdout) if r.stdout.strip() else {}
            results["posted_inline_comments"] = len(
                payloads["review"]["body"]["comments"]
            )
            results["review_url"] = resp.get("html_url", "")

    # Post thread replies
    for reply in payloads["replies"]:
        r = _gh_api(write_cmd, reply["endpoint"], body=reply["body"])
        if r.returncode != 0:
            results["errors"].append(
                {
                    "type": "reply",
                    "endpoint": reply["endpoint"],
                    "error": r.stderr.strip(),
                }
            )
        else:
            results["posted_replies"] += 1

    results["status"] = "submitted" if not results["errors"] else "partial"
    results["review_created"] = results["posted_inline_comments"] > 0
    return results


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Post PR comments with snippet-based line resolution"
    )
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument(
        "--dry-run",
        action="store_true",
        help="Resolve snippets, report results, post nothing",
    )
    mode.add_argument("--submit", action="store_true", help="Resolve and post comments")
    mode.add_argument(
        "--payload",
        action="store_true",
        help="Resolve and output API payloads without posting",
    )
    args = parser.parse_args()

    input_data = json.load(sys.stdin)

    # Read and parse the diff
    diff_path = input_data.get("diff_path", "")
    if not diff_path:
        print(json.dumps({"status": "error", "error": "diff_path is required"}))
        sys.exit(1)

    try:
        with open(diff_path) as f:
            diff_text = f.read()
    except FileNotFoundError:
        print(
            json.dumps(
                {"status": "error", "error": f"Diff file not found: {diff_path}"}
            )
        )
        sys.exit(1)

    files = parse_diff(diff_text)
    resolved = resolve_comments(input_data, files)

    if args.dry_run:
        _, state_error = check_pr_mergeable_state(
            input_data["repo"], input_data["pr_number"]
        )
        if state_error is not None:
            print(json.dumps(state_error, indent=2))
            print(f"Error: {state_error['error']}", file=sys.stderr)
            sys.exit(1)
        print(json.dumps(resolved, indent=2))
        return

    if args.payload:
        if resolved["status"] == "has_errors":
            print(json.dumps(resolved, indent=2))
            sys.exit(1)
        payloads = build_payloads(input_data, resolved)
        print(json.dumps(payloads, indent=2))
        return

    if args.submit:
        if resolved["status"] == "has_errors":
            print(json.dumps(resolved, indent=2), file=sys.stderr)
            print("Error: unresolved comments — run --dry-run first", file=sys.stderr)
            sys.exit(1)
        result = submit(input_data, resolved)
        print(json.dumps(result, indent=2))
        if result["status"] in ("error", "pr_merged", "pr_closed"):
            print(f"Error: {result['error']}", file=sys.stderr)
            sys.exit(1)
        if result["status"] == "stale_diff":
            print(f"Error: {result['error']}", file=sys.stderr)
            sys.exit(1)
        if result["status"] != "submitted":
            sys.exit(1)


if __name__ == "__main__":
    main()
