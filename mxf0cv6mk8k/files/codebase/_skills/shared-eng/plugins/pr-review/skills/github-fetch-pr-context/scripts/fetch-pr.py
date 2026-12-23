#!/usr/bin/env python3
"""Fetch GitHub PR context and write structured files for downstream review skills.

Writes three files to .faire-reviews/.pr-context/{repo}/{number}/:
  - context.md       — structured metadata, bot comments, review comments, commits
  - diff_links.md    — per-file deep links into the diff view (loaded only when linking)
  - diff.patch       — raw unified diff

Output is Markdown by design, not a parseable data format. These files are
consumed by an agent that reads them straight into context; Markdown
discourages it from reaching for a parser (jq/yaml) the way JSON/YAML would.
Emitting Markdown needs no third-party dependency, so this runs on a bare
system Python 3 with no pip install. Free-text bodies are wrapped in a code
fence sized past any backtick run they contain (see _fence), so an arbitrary
comment body cannot break out of its block.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

# Bots whose comments never explain why a reviewer was tagged — pure CI/SOX
# status noise that costs tokens without informing the review.
NOISY_BOT_AUTHORS = frozenset({"trunk-io", "faire-buildkite-pipelines"})

_CURSOR_FOOTER_DIV_RE = re.compile(
    r"\n*<div>\s*<a href=\"https://cursor\.com/.*?</div>\s*",
    re.DOTALL,
)
_ATL_ORIGIN_RE = re.compile(r"\?atlOrigin=[A-Za-z0-9_\-=%]+")
_CURSOR_MARKER_RE = re.compile(r"<!-- CURSOR_AGENT_PR_BODY_(BEGIN|END) -->\n?")


def _strip_pr_description_boilerplate(body: str | None) -> str | None:
    """Remove Cursor-agent boilerplate and opaque tracking params from a PR body.

    These add no review signal but tokenize poorly (srcset URLs, base64-ish
    atlOrigin params). Stripping them is the single largest token win on
    agent-authored PRs.
    """
    if not body:
        return body
    body = _CURSOR_MARKER_RE.sub("", body)
    body = _CURSOR_FOOTER_DIV_RE.sub("\n", body)
    body = _ATL_ORIGIN_RE.sub("", body)
    return body.strip()


def _gh(
    args: list[str], *, input_data: str | None = None
) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["gh", *args],
        capture_output=True,
        text=True,
        check=False,
        input=input_data,
    )


def _gh_or_die(args: list[str], *, label: str) -> str:
    result = _gh(args)
    if result.returncode != 0:
        print(f"Error ({label}): {result.stderr.strip()}", file=sys.stderr)
        sys.exit(1)
    return result.stdout


def _resolve_output_dir(repo: str, number: int) -> Path:
    """Determine the output directory using the same heuristic as checkout.sh."""
    faire_dir = Path.home() / "faire"
    if faire_dir.is_dir():
        base = faire_dir / ".faire-reviews"
    else:
        base = Path(".faire-reviews")
    return base / ".pr-context" / repo / str(number)


def _extract_modules(changed_files: list[str], repo: str, rules: dict) -> list[str]:
    """Extract unique modules from file paths using per-repo rules."""
    repo_name = repo.split("/")[-1] if "/" in repo else repo
    rule = rules.get(repo_name, rules.get("default", {"segment_depth": 1}))

    prefix = rule.get("prefix", "")
    depth = rule.get("segment_depth", 1)
    fallback_depth = rule.get("fallback_depth", depth)
    auto_include = rule.get("auto_include", [])

    modules: set[str] = set()
    for path in changed_files:
        if prefix and path.startswith(prefix):
            parts = path.split("/")
            # prefix segments + depth segments
            prefix_parts = len(prefix.rstrip("/").split("/"))
            end = prefix_parts + depth
            if end <= len(parts):
                modules.add("/".join(parts[:end]))
            elif fallback_depth and fallback_depth < len(parts):
                modules.add("/".join(parts[:fallback_depth]))
        else:
            parts = path.split("/")
            d = fallback_depth if prefix else depth
            if d <= len(parts):
                modules.add("/".join(parts[:d]))

    modules.update(auto_include)
    return sorted(modules)


def _load_module_rules(skill_dir: Path) -> dict:
    """Load module extraction rules from references/module-rules.json."""
    rules_path = skill_dir / "references" / "module-rules.json"
    if rules_path.exists():
        with open(rules_path) as f:
            return json.load(f)
    return {"default": {"segment_depth": 1}}


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode()).hexdigest()


def _field(value: object) -> str:
    """Render a scalar field value for a `- key: value` line."""
    if value is None:
        return ""
    if isinstance(value, bool):
        return "true" if value else "false"
    return str(value)


def _fence(text: str) -> str:
    """Wrap arbitrary free text in a fenced block whose fence is longer than any
    backtick run inside the text, so a comment body (which may itself contain
    ``` fences) cannot break out of its block."""
    longest = max((len(m) for m in re.findall(r"`+", text)), default=0)
    ticks = "`" * max(3, longest + 1)
    return f"{ticks}\n{text}\n{ticks}"


def _body_block(body: str | None) -> str:
    return _fence(body) if body else "(empty)"


def _render_context(context: dict) -> str:
    """Render the PR context as Markdown for an agent to read into context.

    Field labels mirror the keys downstream skills reference (e.g.
    review_comments[].is_resolved, commits[].author_date).
    """
    out: list[str] = [
        f"# PR #{context['number']} — {context['repo']}",
        "",
        f"- title: {_field(context['title'])}",
        f"- author: {_field((context.get('author') or {}).get('login'))}",
        f"- base_branch: {_field(context['base_branch'])}",
        f"- base_sha: {_field(context['base_sha'])}",
        f"- head_sha: {_field(context['head_sha'])}",
        "",
        "## description",
        "",
        _fence(context["description"]) if context.get("description") else "(none)",
        "",
        "## changed_files",
        "",
    ]
    out += [f"- {p}" for p in context["changed_files"]] or ["(none)"]
    out += ["", "## modules", ""]
    out += [f"- {m}" for m in context["modules"]] or ["(none)"]

    out += ["", "## bot_comments", ""]
    if context["bot_comments"]:
        for i, c in enumerate(context["bot_comments"]):
            out += [
                f"### bot_comments[{i}]",
                f"- id: {_field(c['id'])}",
                f"- author: {_field(c['author'])}",
                "",
                _body_block(c.get("body")),
                "",
            ]
    else:
        out += ["(none)", ""]

    out += ["## review_comments", ""]
    if context["review_comments"]:
        for i, c in enumerate(context["review_comments"]):
            out += [
                f"### review_comments[{i}]",
                f"- id: {_field(c['id'])}",
                f"- path: {_field(c['path'])}",
                f"- line: {_field(c['line'])}",
                f"- author: {_field(c['author'])}",
                f"- in_reply_to_id: {_field(c['in_reply_to_id'])}",
                f"- created_at: {_field(c['created_at'])}",
                f"- is_resolved: {_field(c['is_resolved'])}",
                f"- is_outdated: {_field(c['is_outdated'])}",
                "",
                _body_block(c.get("body")),
                "",
            ]
    else:
        out += ["(none)", ""]

    out += ["## commits", ""]
    if context["commits"]:
        out += [
            f"- {c['sha']}  {_field(c['author_date'])}  {_field(c['message_first_line'])}"
            for c in context["commits"]
        ]
    else:
        out += ["(none)"]

    return "\n".join(out) + "\n"


def _render_diff_links(diff_links: dict) -> str:
    out = ["# diff links", ""]
    if diff_links:
        out += [f"- `{path}` → {url}" for path, url in diff_links.items()]
    else:
        out += ["(none)"]
    return "\n".join(out) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser(description="Fetch GitHub PR context")
    parser.add_argument("number", type=int, help="PR number")
    parser.add_argument("repo", help="owner/repo (e.g. Faire/backend)")
    parser.add_argument("--output-dir", help="Override output directory")
    args = parser.parse_args()

    owner_repo = args.repo
    number = args.number
    repo_name = owner_repo.split("/")[-1]

    # Resolve output directory
    if args.output_dir:
        out_dir = Path(args.output_dir)
    else:
        out_dir = _resolve_output_dir(repo_name, number)
    out_dir.mkdir(parents=True, exist_ok=True)

    # Fetch PR metadata, issue-level comments, review threads, and commits in a
    # single GraphQL round trip. The raw diff still needs a separate REST call
    # because GraphQL doesn't return a unified patch.
    owner, name = owner_repo.split("/", 1)
    graphql_query = """
query($owner: String!, $name: String!, $number: Int!) {
  repository(owner: $owner, name: $name) {
    pullRequest(number: $number) {
      number
      title
      body
      baseRefName
      baseRefOid
      headRefOid
      author { login }
      files(first: 100) {
        nodes { path }
      }
      comments(first: 100) {
        nodes {
          databaseId
          body
          author { login __typename }
        }
      }
      reviewThreads(first: 100) {
        nodes {
          isResolved
          isOutdated
          comments(first: 100) {
            nodes {
              databaseId
              path
              line
              body
              createdAt
              author { login }
              replyTo { databaseId }
            }
          }
        }
      }
      commits(first: 250) {
        nodes {
          commit { oid committedDate messageHeadline }
        }
      }
    }
  }
}
"""
    graphql_str = _gh_or_die(
        [
            "api",
            "graphql",
            "-F",
            f"owner={owner}",
            "-F",
            f"name={name}",
            "-F",
            f"number={number}",
            "-f",
            f"query={graphql_query}",
        ],
        label="graphql pr context",
    )
    graphql_data = json.loads(graphql_str)
    pr_node = (
        graphql_data.get("data", {}).get("repository", {}).get("pullRequest") or {}
    )

    # Fetch raw diff (still a separate REST call — GraphQL doesn't expose patches).
    diff_text = _gh_or_die(
        ["pr", "diff", str(number), "-R", owner_repo],
        label="pr diff",
    )

    # Bot comments — issue-level comments where author is a Bot, excluding
    # CI/SOX status bots whose bodies are pure URLs and re-listed file paths.
    bot_comments = [
        {
            "id": c["databaseId"],
            "author": (c.get("author") or {}).get("login"),
            "body": c["body"],
        }
        for c in (pr_node.get("comments") or {}).get("nodes", []) or []
        if (c.get("author") or {}).get("__typename") == "Bot"
        and (c.get("author") or {}).get("login") not in NOISY_BOT_AUTHORS
    ]

    # Review comments — flatten reviewThreads into the same shape as before,
    # annotated with the parent thread's resolution state.
    review_comments: list[dict] = []
    for thread in (pr_node.get("reviewThreads") or {}).get("nodes", []) or []:
        is_resolved = bool(thread.get("isResolved"))
        is_outdated = bool(thread.get("isOutdated"))
        for c in (thread.get("comments") or {}).get("nodes", []) or []:
            reply_to = c.get("replyTo") or {}
            review_comments.append(
                {
                    "id": c["databaseId"],
                    "path": c.get("path"),
                    "line": c.get("line"),
                    "body": c.get("body"),
                    "author": (c.get("author") or {}).get("login"),
                    "in_reply_to_id": reply_to.get("databaseId"),
                    "created_at": c.get("createdAt"),
                    "is_resolved": is_resolved,
                    "is_outdated": is_outdated,
                }
            )

    # Short 12-char SHAs are unambiguous at repo scale (matches `git log
    # --oneline`) and save ~10 tokens per commit vs. full 40-char hex.
    commits = [
        {
            "sha": n["commit"]["oid"][:12],
            "author_date": n["commit"]["committedDate"],
            "message_first_line": n["commit"]["messageHeadline"],
        }
        for n in (pr_node.get("commits") or {}).get("nodes", []) or []
    ]

    changed_files = [
        f["path"] for f in (pr_node.get("files") or {}).get("nodes", []) or []
    ]

    # Load module rules and extract modules
    skill_dir = Path(__file__).resolve().parent.parent
    module_rules = _load_module_rules(skill_dir)
    modules = _extract_modules(changed_files, owner_repo, module_rules)

    # Generate diff links
    diff_links = {}
    for file_path in changed_files:
        sha = _sha256(file_path)
        diff_links[file_path] = (
            f"https://github.com/{owner_repo}/pull/{number}/changes#diff-{sha}"
        )

    # Build context. diff_links is written to a separate file because each link
    # contains a 64-char sha256 hex string — tokenization-hostile — and the
    # interactive review only needs links for the few files it flags.
    context = {
        "number": pr_node["number"],
        "repo": owner_repo,
        "title": pr_node["title"],
        "author": pr_node.get("author") or {},
        "base_branch": pr_node["baseRefName"],
        "base_sha": pr_node["baseRefOid"],
        "head_sha": pr_node["headRefOid"],
        "description": _strip_pr_description_boilerplate(pr_node.get("body")),
        "changed_files": changed_files,
        "modules": modules,
        "bot_comments": bot_comments,
        "review_comments": review_comments,
        "commits": commits,
    }

    # Write outputs
    context_path = out_dir / "context.md"
    diff_links_path = out_dir / "diff_links.md"
    diff_path = out_dir / "diff.patch"

    with open(context_path, "w") as f:
        f.write(_render_context(context))
    with open(diff_links_path, "w") as f:
        f.write(_render_diff_links(diff_links))
    with open(diff_path, "w") as f:
        f.write(diff_text)

    # Print the context directory path for the calling skill
    print(str(out_dir))


if __name__ == "__main__":
    main()
