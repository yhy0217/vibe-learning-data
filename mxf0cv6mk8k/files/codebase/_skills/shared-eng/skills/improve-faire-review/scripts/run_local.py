#!/usr/bin/env python3
r"""Drive the improve-faire-review local eval workflow in one command.

Resolves a GitHub review-comment URL (or a Slack permalink / pasted text that
contains one), corrects base_sha with git merge-base, checks prerequisites,
writes the gitignored eval log, and optionally runs SHA-mode orchestrator passes.

Does not diagnose the lever, edit prompts, LLM-grade, or push — those stay in
SKILL.md. This script is the mechanical loop around them.

Examples:
    python3 skills/improve-faire-review/scripts/run_local.py \
        https://github.com/Faire/backend/pull/299636#discussion_r4048153284 \
        --concern "invented MySQL join incompatibility from VARCHAR width mismatch" \
        --dry-run

    python3 skills/improve-faire-review/scripts/run_local.py \
        https://faire.slack.com/archives/C0123/p1234567890123456 \
        --concern "the disputed mechanism" --passes 1

    python3 skills/improve-faire-review/scripts/run_local.py \
        --plan .local/improve-faire-review/backend-299636/plan.json \
        --passes 3 --skill-patch /tmp/skill.patch
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

from resolve_comment import (
    _FULL_SHA_RE,
    _parse_url,
    ancestor_base_sha,
    build_plan,
    default_target_repo_dir,
    shared_eng_root,
)

_GH_COMMENT_URL_RE = re.compile(
    r"https?://github\.com/[^/\s]+/[^/\s]+/pull/\d+"
    r"(?:/[^#?\s]*)?"
    r"(?:\?[^#\s]*)?"
    r"#(?:discussion_r|r)\d+",
    re.IGNORECASE,
)
_GH_PR_LINK_RE = re.compile(
    r"https?://github\.com/[^/\s]+/[^/\s]+/pull/\d+",
    re.IGNORECASE,
)
_SLACK_PERMALINK_RE = re.compile(
    r"https?://[a-z0-9.-]+\.slack\.com/archives/(?P<channel>[A-Z0-9]+)/p(?P<p_ts>\d{10,16})"
    r"(?:\?[^ \s]*)?",
    re.IGNORECASE,
)
_SLACK_REPLY_PAGE = 200
_SLACK_REPLY_PAGE_CAP = 50
_SLACK_TOKEN_VARS = ("SLACK_BOT_TOKEN", "SLACK_TOKEN", "SLACK_USER_TOKEN")


def _eprint(*args: object) -> None:
    print(*args, file=sys.stderr)


def parse_slack_permalink(url: str) -> tuple[str, str, str | None]:
    """Return (channel_id, message_ts, thread_ts_or_none) from a Slack permalink."""
    m = _SLACK_PERMALINK_RE.search(url)
    if not m:
        sys.exit(f"Could not parse Slack permalink: {url}")
    p_ts = m["p_ts"]
    if len(p_ts) < 16:
        sys.exit(f"Slack permalink timestamp looks truncated: {url}")
    message_ts = f"{p_ts[:10]}.{p_ts[10:]}"
    parsed = urllib.parse.urlparse(url)
    qs = urllib.parse.parse_qs(parsed.query)
    thread_raw = (qs.get("thread_ts") or [None])[0]
    return m["channel"], message_ts, thread_raw


def extract_github_comment_urls(text: str) -> list[str]:
    found: list[str] = []
    seen: set[str] = set()
    for match in _GH_COMMENT_URL_RE.finditer(text):
        url = match.group(0).rstrip(").,]>\"'")
        if url not in seen:
            seen.add(url)
            found.append(url)
    return found


def slack_token() -> str | None:
    for name in _SLACK_TOKEN_VARS:
        value = os.environ.get(name, "").strip()
        if value:
            return value
    return None


def _slack_message_blob(msg: dict) -> str:
    parts = [msg.get("text") or ""]
    for att in msg.get("attachments") or []:
        if not isinstance(att, dict):
            continue
        for key in ("title", "title_link", "text", "from_url", "fallback"):
            parts.append(str(att.get(key) or ""))
    for block in msg.get("blocks") or []:
        parts.append(json.dumps(block))
    return "\n".join(parts)


def _slack_get_json(url: str, token: str) -> dict:
    req = urllib.request.Request(
        url,
        headers={"Authorization": f"Bearer {token}"},
        method="GET",
    )
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            return json.loads(resp.read().decode())
    except urllib.error.HTTPError as exc:
        sys.exit(f"Slack API HTTP {exc.code} fetching {url.split('?', 1)[0]}")
    except urllib.error.URLError as exc:
        sys.exit(f"Slack API request failed: {exc.reason}")


def _slack_replies(channel: str, ts: str, token: str) -> list[dict]:
    messages: list[dict] = []
    cursor = ""
    for _ in range(_SLACK_REPLY_PAGE_CAP):
        params: dict[str, str] = {
            "channel": channel,
            "ts": ts,
            "inclusive": "true",
            "limit": str(_SLACK_REPLY_PAGE),
        }
        if cursor:
            params["cursor"] = cursor
        query = urllib.parse.urlencode(params)
        payload = _slack_get_json(
            f"https://slack.com/api/conversations.replies?{query}", token
        )
        if not payload.get("ok"):
            sys.exit(
                f"Slack API error: {payload.get('error', 'unknown')} "
                f"(need conversations.replies on {channel})."
            )
        messages.extend(
            m for m in (payload.get("messages") or []) if isinstance(m, dict)
        )
        if not payload.get("has_more"):
            break
        cursor = str((payload.get("response_metadata") or {}).get("next_cursor") or "")
        if not cursor:
            break
    else:
        _eprint(
            f"NOTE: Slack thread {channel} ts={ts} exceeded "
            f"{_SLACK_REPLY_PAGE_CAP} pages; stopped paginating."
        )
    return messages


def fetch_slack_thread_text(permalink: str, token: str) -> str:
    channel, message_ts, thread_ts = parse_slack_permalink(permalink)
    ts = thread_ts or message_ts
    messages = _slack_replies(channel, ts, token)
    # conversations.replies with a reply ts returns only that reply. Re-fetch
    # with the parent thread_ts so a #discussion_r URL in another message is seen.
    if messages:
        parent = str(messages[0].get("thread_ts") or "")
        if parent and parent != ts:
            messages = _slack_replies(channel, parent, token)
    return "\n".join(_slack_message_blob(m) for m in messages)


def classify_inputs(raw: list[str]) -> tuple[list[str], list[str], list[str]]:
    """Split raw inputs into GitHub comment URLs, Slack permalinks, and leftover text."""
    gh_urls: list[str] = []
    slack: list[str] = []
    leftover: list[str] = []
    for item in raw:
        text = item.strip()
        if not text:
            continue
        if _GH_COMMENT_URL_RE.search(text):
            gh_urls.extend(extract_github_comment_urls(text))
            continue
        if _SLACK_PERMALINK_RE.search(text):
            slack.append(text)
            continue
        leftover.append(text)
    return gh_urls, slack, leftover


def resolve_github_urls_from_inputs(
    inputs: list[str],
    extra_text: str | None,
) -> list[str]:
    raw = list(inputs)
    if extra_text:
        raw.append(extra_text)
    gh_urls, slack, leftover = classify_inputs(raw)
    for blob in leftover:
        gh_urls.extend(extract_github_comment_urls(blob))
    if slack:
        token = slack_token()
        for permalink in slack:
            embedded = extract_github_comment_urls(permalink)
            if embedded:
                gh_urls.extend(embedded)
                continue
            if not token:
                if gh_urls:
                    _eprint(
                        f"NOTE: skipping Slack thread {permalink} (no token); "
                        "already have a GitHub comment URL."
                    )
                    continue
                sys.exit(
                    "ERROR: Slack permalink given but no GitHub #discussion_r URL in "
                    "the input, and no SLACK_BOT_TOKEN / SLACK_TOKEN / SLACK_USER_TOKEN "
                    "to fetch the thread.\n"
                    "       Paste the GitHub comment URL, export a Slack token, or pass "
                    "the thread text via --text."
                )
            thread_text = fetch_slack_thread_text(permalink, token)
            found = extract_github_comment_urls(thread_text)
            if not found:
                if gh_urls:
                    _eprint(
                        f"NOTE: no GitHub #discussion_r URL in Slack thread "
                        f"{permalink}; keeping the URL already in hand."
                    )
                    continue
                excerpt = thread_text.strip().replace("\n", " ")[:240]
                sys.exit(
                    "ERROR: no GitHub #discussion_r URL in the Slack thread.\n"
                    f"       permalink: {permalink}\n"
                    f"       excerpt: {excerpt or '(empty)'}"
                )
            gh_urls.extend(found)
            _eprint(f"NOTE: extracted {found[0]} from Slack thread {permalink}")
    # Preserve order, drop dupes.
    ordered: list[str] = []
    seen: set[str] = set()
    for url in gh_urls:
        if url not in seen:
            seen.add(url)
            ordered.append(url)
    if not ordered:
        blob = "\n".join(raw)
        if _GH_PR_LINK_RE.search(blob) and not _GH_COMMENT_URL_RE.search(blob):
            sys.exit(
                "ERROR: found a GitHub PR link but no inline review comment "
                "(#discussion_r / #r). #issuecomment- summaries and "
                "#pullrequestreview- ids are not eval assertions."
            )
    return ordered


def find_faire_agent() -> Path | None:
    env = os.environ.get("FAIRE_AGENT", "").strip()
    candidates: list[Path] = []
    if env:
        candidates.append(Path(env))
    which = shutil.which("faire-agent")
    if which:
        candidates.append(Path(which))
    home = Path.home()
    candidates.extend(
        [
            home / ".local/bin/faire-agent/faire-agent",
            home / ".local/bin/faire-agent",
            Path("/opt/faire-agent/faire-agent"),
            Path("/tmp/faire-agent/faire-agent/faire-agent"),
        ]
    )
    seen: set[Path] = set()
    for cand in candidates:
        try:
            resolved = cand.resolve()
        except OSError:
            continue
        if resolved in seen:
            continue
        seen.add(resolved)
        if resolved.is_file() and os.access(resolved, os.X_OK):
            return resolved
    return None


def locate_orchestrator_wrapper() -> Path:
    return Path(__file__).resolve().parent / "run_orchestrator.sh"


def orchestrator_profile(shared_eng: Path) -> Path:
    return shared_eng / "faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml"


def check_prerequisites(
    *,
    shared_eng: Path,
    target_dir: Path | None,
    require_eval: bool,
) -> list[tuple[str, bool, str]]:
    """Return rows of (name, ok, detail). Fail eval when any required row is false."""
    rows: list[tuple[str, bool, str]] = []

    gh = shutil.which("gh")
    rows.append(("gh", bool(gh), gh or "not on PATH"))
    git = shutil.which("git")
    rows.append(("git", bool(git), git or "not on PATH"))
    uv = shutil.which("uv")
    rows.append(
        ("uv", bool(uv), uv or "not on PATH (orchestrator scripts run under `uv run`)")
    )

    wrapper = locate_orchestrator_wrapper()
    rows.append(
        (
            "run_orchestrator.sh",
            wrapper.is_file() and os.access(wrapper, os.X_OK),
            str(wrapper),
        )
    )
    profile = orchestrator_profile(shared_eng)
    rows.append(("orchestrator profile", profile.is_file(), str(profile)))

    agent = find_faire_agent()
    rows.append(
        (
            "faire-agent",
            agent is not None,
            str(agent) if agent else "not found (set FAIRE_AGENT)",
        )
    )

    anthropic_key = os.environ.get("ANTHROPIC_API_KEY", "").strip()
    rows.append(
        (
            "ANTHROPIC_API_KEY",
            bool(anthropic_key),
            (
                "set"
                if anthropic_key
                else "unset — SHA-mode eval cannot start; dry-run still works"
            ),
        )
    )

    if target_dir is not None:
        rows.append(
            (
                "target checkout",
                target_dir.is_dir() and (target_dir / ".git").exists(),
                str(target_dir),
            )
        )

    for name, ok, detail in rows:
        mark = "ok" if ok else "MISSING"
        _eprint(f"  [{mark}] {name}: {detail}")

    if require_eval:
        failed = [name for name, ok, _ in rows if not ok]
        if failed:
            sys.exit(
                "ERROR: prerequisites failed: "
                + ", ".join(failed)
                + "\n       SHA-mode eval needs ANTHROPIC_API_KEY. "
                "Dry-run with --dry-run to stop after the plan."
            )
    return rows


def slug_for_plan(plan: dict) -> str:
    repo = plan.get("repo") or "repo"
    source = ""
    assertions = plan.get("assertions") or []
    if assertions:
        source = assertions[0].get("source") or ""
    m = re.search(r"/pull/(\d+).*?(?:discussion_r|r)(\d+)", source)
    if m:
        return f"{repo}-{m.group(1)}-r{m.group(2)}"
    short = (plan.get("commit_sha") or "plan")[:12]
    return f"{repo}-{short}"


def default_log_dir(shared_eng: Path) -> Path:
    return shared_eng / ".local" / "improve-faire-review"


def write_eval_log(
    log_path: Path,
    plan: dict,
    prereq_rows: list[tuple[str, bool, str]],
    *,
    dry_run: bool,
) -> None:
    log_path.parent.mkdir(parents=True, exist_ok=True)
    plan_path = log_path.with_suffix(".json")
    plan_path.write_text(json.dumps(plan, indent=2, ensure_ascii=False) + "\n")
    now = datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M:%SZ")
    assertions = plan.get("assertions") or []
    lines = [
        f"# Improve Faire Review — {log_path.stem}",
        "",
        f"- written: {now}",
        f"- dry_run: {str(dry_run).lower()}",
        f"- repo: `{plan.get('repo')}`",
        f"- commit_sha: `{plan.get('commit_sha')}`",
        f"- base_sha: `{plan.get('base_sha')}`",
        f"- plan: `{plan_path}`",
        "",
        "## Assertions",
        "",
    ]
    for assertion in assertions:
        lines.append(
            f"- `{assertion.get('id')}` {assertion.get('polarity')} "
            f"`{assertion.get('file_path')}` {assertion.get('line_hint')}: "
            f"{assertion.get('concern')}"
        )
        if assertion.get("source"):
            lines.append(f"  - source: {assertion['source']}")
    lines.extend(["", "## Prerequisites", ""])
    for name, ok, detail in prereq_rows:
        mark = "ok" if ok else "missing"
        lines.append(f"- {mark}: **{name}** — {detail}")
    lines.extend(
        [
            "",
            "## Runs",
            "",
            "Grade each run against `references/grading.md`. This log records "
            "artifact paths; it does not LLM-judge pass/fail.",
            "",
        ]
    )
    log_path.write_text("\n".join(lines) + "\n")


def append_run(log_path: Path, run_index: int, artifact_dir: str, extra: str) -> None:
    block = [
        f"### Run {run_index}",
        "",
        f"- artifact_dir: `{artifact_dir}`",
        extra.rstrip(),
        "",
    ]
    with log_path.open("a") as handle:
        handle.write("\n".join(block) + "\n")


def summarize_findings(artifact_dir: Path) -> str:
    final = artifact_dir / "conflict" / "surviving_findings.json"
    if not final.is_file():
        return (
            "- surviving_findings.json: **missing** — the run likely failed before "
            "the DAG finished (often an invalid Cursor API key)."
        )
    try:
        payload = json.loads(final.read_text())
    except json.JSONDecodeError:
        return f"- surviving_findings.json: unreadable at `{final}`"
    findings = payload.get("findings") if isinstance(payload, dict) else payload
    if not isinstance(findings, list):
        findings = []
    lines = [
        f"- surviving finding count: **{len(findings)}**",
        f"- final: `{final}`",
    ]
    for finding in findings[:12]:
        if not isinstance(finding, dict):
            continue
        path = finding.get("file_path") or finding.get("path") or "?"
        loc = finding.get("line_range") or finding.get("line") or ""
        skill = finding.get("skill_id") or finding.get("source_skill") or ""
        desc = (
            finding.get("description")
            or finding.get("title")
            or finding.get("message")
            or ""
        )
        desc = " ".join(str(desc).split())[:180]
        lines.append(f"  - [{skill}] {path}:{loc} {desc}")
    if len(findings) > 12:
        lines.append(f"  - … {len(findings) - 12} more")
    if len(findings) == 0:
        lines.append(
            "- note: zero survivors is a strong suppress signal; confirm useful "
            "findings were not dropped with the noise."
        )
    return "\n".join(lines)


def load_plan_file(path: Path) -> dict:
    try:
        plan = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError) as exc:
        sys.exit(f"ERROR: could not read plan {path}: {exc}")
    for key in ("repo", "commit_sha", "base_sha", "assertions"):
        if key not in plan:
            sys.exit(f"ERROR: plan {path} is missing `{key}`")
    return plan


def plan_from_explicit_shas(
    *,
    repo: str,
    commit_sha: str,
    base_sha: str,
    concern: str,
    polarity: str,
    source: str,
    repo_dir: Path | None,
) -> dict:
    commit_sha = commit_sha.strip().lower()
    base_sha = base_sha.strip().lower()
    if not _FULL_SHA_RE.match(commit_sha) or not _FULL_SHA_RE.match(base_sha):
        sys.exit("ERROR: --commit-sha and --base-sha must be full 40-char hex SHAs.")
    corrected, note = ancestor_base_sha(repo_dir, commit_sha, base_sha)
    if note:
        _eprint(f"NOTE: {note}")
    return {
        "repo": repo,
        "commit_sha": commit_sha,
        "base_sha": corrected,
        "assertions": [
            {
                "id": "a1",
                "polarity": polarity,
                "file_path": "",
                "line_hint": None,
                "concern": concern,
                "source": source,
            }
        ],
    }


class OrchestratorPassFailed(RuntimeError):
    """run_orchestrator.sh exited non-zero after creating its artifact directory."""

    def __init__(self, returncode: int, artifact_dir: str) -> None:
        super().__init__(
            f"run_orchestrator.sh exited {returncode}; its artifacts are in {artifact_dir}"
        )
        self.returncode = returncode
        self.artifact_dir = artifact_dir


def run_orchestrator_pass(
    *,
    repo: str,
    commit_sha: str,
    base_sha: str,
    shared_eng: Path,
    target_dir: Path,
    skill_patch: Path | None,
) -> str:
    wrapper = locate_orchestrator_wrapper()
    env = os.environ.copy()
    env["SHARED_ENG"] = str(shared_eng)
    env["TARGET_REPO_DIR"] = str(target_dir)
    if skill_patch is not None:
        env["SKILL_PATCH"] = str(skill_patch)
    proc = subprocess.run(
        [str(wrapper), repo, commit_sha, base_sha],
        capture_output=True,
        text=True,
        check=False,
        env=env,
    )
    if proc.stderr:
        sys.stderr.write(proc.stderr)
        if not proc.stderr.endswith("\n"):
            sys.stderr.write("\n")
    artifact_dir = proc.stdout.strip().splitlines()[-1] if proc.stdout.strip() else ""
    if proc.returncode != 0:
        if artifact_dir:
            raise OrchestratorPassFailed(proc.returncode, artifact_dir)
        sys.exit(f"ERROR: run_orchestrator.sh exited {proc.returncode}")
    if not artifact_dir:
        sys.exit("ERROR: run_orchestrator.sh printed no artifact directory")
    return artifact_dir


def build_arg_parser() -> argparse.ArgumentParser:
    ap = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    ap.add_argument(
        "inputs",
        nargs="*",
        help="GitHub #discussion_r URLs, Slack permalinks, or pasted text containing either.",
    )
    ap.add_argument(
        "--text",
        default=None,
        help="Extra free text (Slack paste, etc.) scanned for GitHub comment URLs.",
    )
    ap.add_argument(
        "--concern",
        default=None,
        help="Disputed mechanism for assertions. Prefer this over the whole comment body.",
    )
    ap.add_argument(
        "--polarity",
        choices=["suppress", "catch"],
        default="suppress",
        help="Assertion polarity (default: suppress).",
    )
    ap.add_argument(
        "--dry-run",
        action="store_true",
        help="Resolve SHAs, check prerequisites, write the eval log; do not run the orchestrator.",
    )
    ap.add_argument(
        "--passes",
        type=int,
        default=None,
        help="SHA-mode orchestrator runs (default: 0 with --dry-run, else 1 diagnostic).",
    )
    ap.add_argument(
        "--skill-patch",
        default=None,
        help="Path to a git diff applied after checkout (SKILL_PATCH for target-repo skill edits).",
    )
    ap.add_argument(
        "--repo-dir",
        default=None,
        help="Target-repo checkout (default: TARGET_REPO_DIR or ../<repo>).",
    )
    ap.add_argument(
        "--shared-eng",
        default=None,
        help="shared-eng checkout that holds the orchestrator profile.",
    )
    ap.add_argument(
        "--log-dir",
        default=None,
        help="Eval log directory (default: <shared-eng>/.local/improve-faire-review).",
    )
    ap.add_argument(
        "--slug",
        default=None,
        help="Log filename stem (default: <repo>-<pr>-r<comment>).",
    )
    ap.add_argument(
        "--plan",
        default=None,
        help="Reuse a previously written plan JSON instead of resolving inputs.",
    )
    ap.add_argument(
        "--repo", default=None, help="Repo short name for --commit-sha/--base-sha."
    )
    ap.add_argument(
        "--commit-sha",
        default=None,
        help="Frozen head SHA when there is no comment URL.",
    )
    ap.add_argument(
        "--base-sha",
        default=None,
        help=(
            "Frozen base SHA. With a comment URL, overrides merge-base (merged-PR "
            "recovery). Without a URL, requires --repo/--commit-sha/--concern."
        ),
    )
    return ap


def resolve_plan(
    args: argparse.Namespace, shared_eng: Path
) -> tuple[dict, Path | None]:
    repo_dir = Path(args.repo_dir) if args.repo_dir else None
    if args.plan:
        plan = load_plan_file(Path(args.plan))
        target = repo_dir or default_target_repo_dir(plan["repo"])
        checkout = target if target.is_dir() else None
        if checkout is not None or args.base_sha:
            corrected, note = ancestor_base_sha(
                checkout,
                plan["commit_sha"],
                plan["base_sha"],
                override=args.base_sha,
            )
            if note:
                _eprint(f"NOTE: {note}")
            plan["base_sha"] = corrected
        concern = (args.concern or "").strip()
        if concern:
            for assertion in plan.get("assertions") or []:
                assertion["concern"] = concern
            _eprint(
                "NOTE: --concern replaced the pasted comment body. Grade against this "
                "mechanism, not every claim in the original finding."
            )
        return plan, checkout if checkout is not None else repo_dir

    urls = resolve_github_urls_from_inputs(args.inputs, args.text)
    if urls:
        if repo_dir is None:
            _, repo, _, _ = _parse_url(urls[0])
            candidate = default_target_repo_dir(repo)
            repo_dir = candidate if candidate.is_dir() else None
        plan = build_plan(
            urls,
            args.polarity,
            repo_dir=repo_dir,
            concern=args.concern,
            base_sha_override=args.base_sha,
        )
        target = repo_dir
        if target is None and plan.get("repo"):
            candidate = default_target_repo_dir(plan["repo"])
            target = candidate if candidate.is_dir() else None
        return plan, target

    if args.commit_sha:
        if not (args.repo and args.base_sha and args.concern):
            sys.exit(
                "ERROR: free-text SHA mode needs --repo, --commit-sha, --base-sha, and --concern."
            )
        target = repo_dir or default_target_repo_dir(args.repo)
        source = args.text or "general feedback"
        plan = plan_from_explicit_shas(
            repo=args.repo,
            commit_sha=args.commit_sha,
            base_sha=args.base_sha,
            concern=args.concern,
            polarity=args.polarity,
            source=source,
            repo_dir=target if target.is_dir() else None,
        )
        return plan, target if target.is_dir() else repo_dir

    sys.exit(
        "ERROR: no GitHub review-comment URL found.\n"
        "       Pass a #discussion_r link, a Slack permalink (with a Slack token "
        "or the GitHub URL in --text), or --repo/--commit-sha/--base-sha/--concern."
    )


def main(argv: list[str] | None = None) -> None:
    args = build_arg_parser().parse_args(argv)
    if args.passes is not None and args.passes < 0:
        sys.exit("ERROR: --passes must be >= 0")

    shared_eng = Path(args.shared_eng) if args.shared_eng else shared_eng_root()
    dry_run = bool(args.dry_run)
    passes = args.passes
    if passes is None:
        passes = 0 if dry_run else 1
    if dry_run:
        passes = 0

    _eprint("== resolve eval plan ==")
    plan, target_dir = resolve_plan(args, shared_eng)

    _eprint("\n== prerequisites ==")
    prereq_rows = check_prerequisites(
        shared_eng=shared_eng,
        target_dir=target_dir,
        require_eval=passes > 0,
    )

    log_dir = Path(args.log_dir) if args.log_dir else default_log_dir(shared_eng)
    slug = args.slug or slug_for_plan(plan)
    log_path = log_dir / f"{slug}.md"
    write_eval_log(log_path, plan, prereq_rows, dry_run=dry_run or passes == 0)
    _eprint(f"\nEval log: {log_path}")
    _eprint(f"Plan JSON: {log_path.with_suffix('.json')}")

    json.dump(plan, sys.stdout, indent=2, ensure_ascii=False)
    print()

    if passes == 0:
        missing = [name for name, ok, _ in prereq_rows if not ok]
        if missing:
            _eprint(
                "NOTE: eval is not ready ("
                + ", ".join(missing)
                + "). Re-run without --dry-run after fixing prerequisites."
            )
        return

    if target_dir is None:
        sys.exit("ERROR: no target checkout; pass --repo-dir or set TARGET_REPO_DIR.")
    skill_patch = Path(args.skill_patch) if args.skill_patch else None
    if skill_patch is not None and not skill_patch.is_file():
        sys.exit(f"ERROR: --skill-patch not found: {skill_patch}")

    _eprint(f"\n== SHA-mode eval ({passes} pass{'es' if passes != 1 else ''}) ==")
    for index in range(1, passes + 1):
        _eprint(f"\n-- pass {index}/{passes} --")
        try:
            artifact = run_orchestrator_pass(
                repo=plan["repo"],
                commit_sha=plan["commit_sha"],
                base_sha=plan["base_sha"],
                shared_eng=shared_eng,
                target_dir=target_dir,
                skill_patch=skill_patch,
            )
        except OrchestratorPassFailed as exc:
            sys.exit(f"ERROR: {exc}")
        summary = summarize_findings(Path(artifact))
        append_run(log_path, index, artifact, summary)
        _eprint(summary)
        print(artifact)

    _eprint(
        f"\nRecorded {passes} run(s) in {log_path}. Grade surviving_findings.json "
        "against the assertions (references/grading.md). Three consecutive semantic "
        "passes are required before push; this script does not push."
    )


if __name__ == "__main__":
    main()
