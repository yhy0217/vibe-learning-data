#!/usr/bin/env python3
"""Index Cursor + Claude session logs into a manifest for agent classification."""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Optional

_SHARE_LOG_SCRIPTS = (
    Path(__file__).resolve().parents[2] / "data-agent-share-session-log" / "scripts"
)
sys.path.insert(0, str(_SHARE_LOG_SCRIPTS))
try:
    from package_session_log import redact  # noqa: E402
except ImportError as e:  # fail closed: never write prompts without redaction
    raise SystemExit(
        f"cannot import redact() from {_SHARE_LOG_SCRIPTS}/package_session_log.py; "
        "install the whole data-agent plugin"
    ) from e

OUTPUT_DIR = Path("/tmp/data-questions-extract-from-ai-logs")

SNOWFLAKE_TOOL_MARKERS = (
    "snowflake_query",
    "snowflake_query.py",
    '"toolName": "snowflake_query"',
    '"server": "snowflake"',
    "datacli_snowflake",
)

# A plain `/data-agent-ask` first message is organic use, not an eval run.
HARNESS_MARKERS = (
    "/data-agent-intake",
    "Follow .claude/skills/data-agent-ask",
    "data-agent-ask eval",
    "naive baseline",
    "EVAL_MODE:",
    # Faire/data-agent src/data_agent/eval/eval_harness/eval_prompt.py. The first
    # two come from default_ask_prompt(); the last is output_contract(), which
    # every eval prompt carries even with a custom --ask-prompt preamble.
    "skill with the user question below and respond with the full response",
    "FORBIDDEN: evals/, experiments/, src/, scripts/",
    "END your response with this fenced JSON block. It is required",
)
# Labels a pasted config snippet could contain on its own, so default_ask_prompt()'s
# uppercase line-start form must show up for every one of them.
HARNESS_LABELS_ALL = re.compile(r"^RESPONSE_FORMAT:", re.M), re.compile(
    r"^CONTEXT_LEVEL:", re.M
)

# `/data-agent-ask ...` or the plugin-namespaced `/data-agent:data-agent-ask ...`,
# but not a path such as `.claude/skills/data-agent-ask`.
_ASK_COMMAND_RE = re.compile(r"(?<![\w/.-])/(?:[\w-]+:)?data-agent-ask(?![\w-])")
_ASK_NAME_RE = re.compile(r"(?<![\w-])data-agent-ask(?![\w-])")
# Files only the ask skill loads. Only a read of one means the skill ran; an
# Edit, Write, Grep, Glob, or `ls` of it is plugin maintenance.
ASK_FILE_MARKERS = ("data-agent-ask/SKILL.md", "ASK_PLAYBOOK.md")
READ_TOOLS = ("Read", "ReadFile", "read_file")
SHELL_TOOLS = ("Shell", "Bash")
_PATH_KEYS = ("path", "file_path", "target_file")
# Skill-name fields of a Claude Code `Skill` call; older versions used `command`.
_SKILL_NAME_KEYS = ("skill", "name", "command")
# `cat`/`head`/`tail` of a marker within one shell segment, with no `>` redirect.
_SHELL_READ_RE = re.compile(
    r"(?:^|[;&|\n(])\s*(?:cat|head|tail|less|more|bat)\s[^;&|\n>]*?(?:"
    + "|".join(re.escape(m) for m in ASK_FILE_MARKERS)
    + ")"
)
_CLAUDE_SKILL_BASE_RE = re.compile(
    r"Base directory for this skill:\s*\S*data-agent-ask(?![\w-])"
)


def resolve_claude_config_dir() -> Path:
    raw = os.environ.get("CLAUDE_CONFIG_DIR", "").strip()
    if not raw:
        return Path.home() / ".claude"
    if raw.startswith("~/"):
        return Path.home() / raw[2:]
    if raw == "~":
        return Path.home()
    return Path(raw)


def discover_cursor_sessions() -> list[tuple[Path, str]]:
    root = Path.home() / ".cursor" / "projects"
    out: list[tuple[Path, str]] = []
    if not root.is_dir():
        return out
    for project_dir in sorted(root.iterdir()):
        transcripts = project_dir / "agent-transcripts"
        if not transcripts.is_dir():
            continue
        for p in transcripts.rglob("*.jsonl"):
            if "/subagents/" in str(p):
                continue
            if p.name.endswith(".jsonl") and p.parent.name != "subagents":
                out.append((p, project_dir.name))
    return out


def discover_claude_sessions(claude_dir: Path) -> list[tuple[Path, str]]:
    out: list[tuple[Path, str]] = []
    projects = claude_dir / "projects"
    if not projects.is_dir():
        return out
    for project_dir in sorted(projects.iterdir()):
        if not project_dir.is_dir():
            continue
        for p in project_dir.glob("*.jsonl"):
            out.append((p, project_dir.name))
    return out


def snowflake_ran_in_text(text: str) -> bool:
    lower = text.lower()
    return any(marker.lower() in lower for marker in SNOWFLAKE_TOOL_MARKERS)


def is_harness_message(text: str) -> bool:
    lower = text.lower()
    if any(marker.lower() in lower for marker in HARNESS_MARKERS):
        return True
    return all(label.search(text) for label in HARNESS_LABELS_ALL)


def first_user_text_cursor(line: str) -> Optional[str]:
    try:
        obj = json.loads(line)
    except json.JSONDecodeError:
        return None
    if obj.get("role") != "user":
        return None
    content = obj.get("message", {}).get("content", "")
    if isinstance(content, list):
        return content[0].get("text", "") if content else ""
    return str(content) if content else None


def first_user_text_claude(line: str) -> Optional[str]:
    try:
        obj = json.loads(line)
    except json.JSONDecodeError:
        return None
    if obj.get("type") != "user":
        return None
    content = obj.get("message", {}).get("content", "")
    if isinstance(content, list):
        for block in content:
            if isinstance(block, dict) and block.get("type") == "text":
                return block.get("text", "")
        return None
    return content if isinstance(content, str) else None


def truncate(text: str, limit: int = 500) -> str:
    text = re.sub(r"\s+", " ", text).strip()
    return text[:limit]


def extract_eval_question(text: str) -> Optional[str]:
    match = re.search(
        r"QUESTION:\s*(.+?)(?:\n\n|\nReply ONLY:|\n```)",
        text,
        re.DOTALL | re.IGNORECASE,
    )
    if not match:
        return None
    return re.sub(r"\s+", " ", match.group(1)).strip()


def extract_eval_domain(text: str) -> Optional[str]:
    match = re.search(r"DOMAIN:\s*(\S+)", text, re.IGNORECASE)
    return match.group(1).strip() if match else None


# --- Verbatim human-prompt extraction (for word-for-word quoting in reports) ---
# Mirrors the dump-human-prompts skill: strips wrappers, drops tool results /
# harness-injected markers / bare slash commands; keeps commands that carry args.
_USER_QUERY_RE = re.compile(r"<user_query>\s*(.*?)\s*</user_query>", re.DOTALL)
_CONTEXT_WRAPPER_RE = re.compile(r"^<([a-z_]+)>", re.IGNORECASE)
_INJECTED_RE = re.compile(r"^\[Request interrupted by user.*\]$", re.IGNORECASE)
_INJECTED_PREFIXES = (
    "<task-notification>",
    "<local-command-stdout>",
    "<bash-stdout>",
    "<bash-stderr>",
    "<system-reminder>",
)
_BARE_CMD_RE = re.compile(r"^/[A-Za-z0-9:_-]+$")
_CMD_NAME_RE = re.compile(r"<command-name>(.*?)</command-name>", re.DOTALL)
_CMD_MSG_RE = re.compile(r"<command-message>(.*?)</command-message>", re.DOTALL)
_CMD_ARGS_RE = re.compile(r"<command-args>(.*?)</command-args>", re.DOTALL)


def _text_from_blocks(content: list) -> Optional[str]:
    parts = []
    for b in content:
        if not isinstance(b, dict):
            continue
        if b.get("type") == "tool_result":
            return None  # tool output, not a human prompt
        if b.get("type") == "text" and b.get("text"):
            parts.append(b["text"])
    text = "\n".join(parts).strip()
    return text or None


def _clean_claude(text: str) -> Optional[str]:
    s = text.strip()
    if not s or _INJECTED_RE.match(s) or s.startswith(_INJECTED_PREFIXES):
        return None
    if "<command-name>" in s or "<command-message>" in s:
        m = _CMD_NAME_RE.search(s) or _CMD_MSG_RE.search(s)
        cmd = m.group(1).strip() if m else ""
        a = _CMD_ARGS_RE.search(s)
        args = a.group(1).strip() if a else ""
        return f"{cmd} {args}".strip() if (cmd and args) else None
    return s


def _clean_cursor(raw: str) -> Optional[str]:
    s = raw.strip()
    m = _USER_QUERY_RE.search(raw)
    if m:
        t = m.group(1).strip()
        if (
            not t
            or _INJECTED_RE.match(t)
            or t.startswith(_INJECTED_PREFIXES)
            or _BARE_CMD_RE.match(t)
        ):
            return None
        return t
    if (
        _INJECTED_RE.match(s)
        or s.startswith(_INJECTED_PREFIXES)
        or _CONTEXT_WRAPPER_RE.match(s)
        or _BARE_CMD_RE.match(s)
    ):
        return None
    return s


def _user_text(obj: dict[str, Any], source: str) -> Optional[str]:
    """Raw text of a user line (typed or harness-injected); None for tool results."""
    content = (obj.get("message") or {}).get("content")
    if source == "cursor_jsonl":
        if obj.get("role") != "user" or not isinstance(content, list):
            return None
        return _text_from_blocks(content)
    if obj.get("type") != "user" or obj.get("isSidechain") is True:
        return None
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        return _text_from_blocks(content)
    return None


def _human_prompt(obj: dict[str, Any], source: str) -> Optional[str]:
    raw = _user_text(obj, source)
    if raw is None:
        return None
    if source == "cursor_jsonl":
        return _clean_cursor(raw)
    if obj.get("isMeta") is True:
        return None
    return _clean_claude(raw)


def extract_human_prompt(line: str, source: str) -> Optional[str]:
    """Verbatim, cleaned human prompt from one transcript line, or None."""
    try:
        obj = json.loads(line)
    except json.JSONDecodeError:
        return None
    return _human_prompt(obj, source) if isinstance(obj, dict) else None


# --- data-agent-ask detection ---
# Explicit: the prompt starts with `/data-agent-ask`. Cursor keeps it inside
# <user_query>; Claude Code records <command-name>/data-agent-ask</command-name>.
# Auto-invoked: the agent's turn loads the skill. Both products log assistant
# tool calls as `tool_use` blocks; Claude Code also has a `Skill` tool, an
# `attributionSkill` field, and an isMeta "Base directory for this skill:" line.


def starts_with_ask_command(prompt: str) -> bool:
    return bool(_ASK_COMMAND_RE.match(prompt.lstrip()))


def is_bare_ask_command(obj: dict[str, Any], source: str) -> bool:
    """`/data-agent-ask` sent with no question; the next prompt carries it."""
    raw = _user_text(obj, source)
    if not raw:
        return False
    if source == "cursor_jsonl":
        m = _USER_QUERY_RE.search(raw)
        text = (m.group(1) if m else raw).strip()
        return bool(_BARE_CMD_RE.match(text)) and starts_with_ask_command(text)
    if obj.get("isMeta") is True:
        return False
    name = _CMD_NAME_RE.search(raw) or _CMD_MSG_RE.search(raw)
    args = _CMD_ARGS_RE.search(raw)
    return (
        bool(name)
        and starts_with_ask_command(name.group(1))
        and not (args and args.group(1).strip())
    )


def _tool_uses(obj: dict[str, Any], source: str) -> list[dict[str, Any]]:
    role = obj.get("role") if source == "cursor_jsonl" else obj.get("type")
    if role != "assistant":
        return []
    content = (obj.get("message") or {}).get("content")
    if not isinstance(content, list):
        return []
    return [b for b in content if isinstance(b, dict) and b.get("type") == "tool_use"]


def loads_ask_skill(obj: dict[str, Any], source: str) -> bool:
    """This line shows the agent running data-agent-ask (no user text is consulted)."""
    for block in _tool_uses(obj, source):
        name = block.get("name")
        args = block.get("input") or block.get("arguments") or {}
        if not isinstance(args, dict):
            continue
        if name == "Skill":
            skill = " ".join(str(args.get(k) or "") for k in _SKILL_NAME_KEYS)
            if _ASK_NAME_RE.search(skill):
                return True
        if name in READ_TOOLS:
            path = " ".join(str(args.get(k) or "") for k in _PATH_KEYS)
            if any(marker in path for marker in ASK_FILE_MARKERS):
                return True
        if name in SHELL_TOOLS and _SHELL_READ_RE.search(
            str(args.get("command") or "")
        ):
            return True
    if source == "claude_jsonl":
        if _ASK_NAME_RE.search(str(obj.get("attributionSkill") or "")):
            return True
        if obj.get("isMeta") is True and _CLAUDE_SKILL_BASE_RE.search(
            _user_text(obj, source) or ""
        ):
            return True
    return False


def prompt_idx_valid(manifest_row: Optional[dict[str, Any]], idx: Any) -> bool:
    prompts = (manifest_row or {}).get("human_prompts") or []
    return isinstance(idx, int) and 0 <= idx < len(prompts)


def shareable_prompt(manifest_row: Optional[dict[str, Any]], idx: Any) -> Optional[str]:
    """Redacted prompt text if it was asked under data-agent-ask; None otherwise.

    The only accessor render_report.py and push_to_snowflake.py use to copy a
    prompt into the report, Notion, or Snowflake. Rows without `ask_scoped`
    (older manifests) share nothing.
    """
    if not prompt_idx_valid(manifest_row, idx):
        return None
    assert manifest_row is not None
    scoped = manifest_row.get("ask_scoped") or []
    if idx >= len(scoped) or scoped[idx] is not True:
        return None
    return redact(manifest_row["human_prompts"][idx])[0]


def scan_file(
    path: Path, source: str, project: str, *, include_harness: bool
) -> Optional[dict[str, Any]]:
    session_ts = datetime.fromtimestamp(path.stat().st_mtime, tz=timezone.utc)
    first_user_raw: Optional[str] = None
    sql_ran = False
    human_prompts: list[str] = []
    # Prompt index the current agent turn answers; one past the end while a
    # bare `/data-agent-ask` waits for its question.
    turn = 0
    ask_from: Optional[int] = None

    try:
        with path.open(encoding="utf-8", errors="replace") as fh:
            for line in fh:
                if not line.strip():
                    continue
                if source == "cursor_jsonl":
                    text = first_user_text_cursor(line)
                    if (
                        text
                        and first_user_raw is None
                        and "tool_result" not in text[:50]
                    ):
                        first_user_raw = text
                else:
                    text = first_user_text_claude(line)
                    if text and first_user_raw is None:
                        first_user_raw = text
                if snowflake_ran_in_text(line):
                    sql_ran = True
                try:
                    obj = json.loads(line)
                except json.JSONDecodeError:
                    continue
                if not isinstance(obj, dict):
                    continue
                hp = _human_prompt(obj, source)
                activated = False
                if hp:
                    human_prompts.append(hp)
                    turn = len(human_prompts) - 1
                    activated = starts_with_ask_command(hp)
                elif is_bare_ask_command(obj, source):
                    turn = len(human_prompts)
                    activated = True
                activated = activated or loads_ask_skill(obj, source)
                if activated and (ask_from is None or turn < ask_from):
                    ask_from = turn
    except OSError:
        return None

    if first_user_raw is None or not sql_ran:
        return None

    harness = is_harness_message(first_user_raw)
    if harness and not include_harness:
        return None

    sid = path.stem
    if source == "cursor_jsonl" and path.parent.name != "agent-transcripts":
        sid = path.parent.name

    redactions = 0
    redacted_prompts: list[str] = []
    for prompt in human_prompts:
        clean, n = redact(prompt)
        redacted_prompts.append(clean)
        redactions += n
    # Redact before truncating so a secret cut at the limit is still masked.
    redacted_first, n = redact(first_user_raw)
    first_user_message = truncate(redacted_first)
    redactions += n
    # Sticky: once data-agent-ask runs, its follow-ups ("now split by region") count too.
    ask_scoped = [
        ask_from is not None and i >= ask_from for i in range(len(redacted_prompts))
    ]

    row: dict[str, Any] = {
        "session_id": sid,
        "path": str(path),
        "source": source,
        "project": project,
        "timestamp": session_ts.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "month": session_ts.strftime("%Y-%m"),
        "sql_ran": "yes",
        "first_user_message": first_user_message,
        "human_prompts": redacted_prompts,
        "ask_scoped": ask_scoped,
        "data_agent_ask": any(ask_scoped),
        "redactions": redactions,
        "session_kind": "eval_harness" if harness else "organic",
    }
    if harness:
        eval_question = extract_eval_question(first_user_raw)
        if eval_question:
            row["eval_question"] = redact(eval_question)[0]
        domain = extract_eval_domain(first_user_raw)
        if domain:
            row["eval_domain"] = domain
    return row


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Index AI session logs for agent classification"
    )
    parser.add_argument("--after", help="ISO date; only sessions on/after this date")
    parser.add_argument(
        "--include-harness",
        action="store_true",
        help="Include data-agent-ask eval harness sessions (session_kind=eval_harness)",
    )
    args = parser.parse_args()

    after_dt: Optional[datetime] = None
    if args.after:
        after_dt = datetime.fromisoformat(args.after).replace(tzinfo=timezone.utc)

    output_dir = OUTPUT_DIR
    output_dir.mkdir(parents=True, exist_ok=True)
    claude_dir = resolve_claude_config_dir()

    entries: list[dict[str, Any]] = []
    sessions_scanned = 0

    for path, project in discover_cursor_sessions():
        sessions_scanned += 1
        row = scan_file(
            path, "cursor_jsonl", project, include_harness=args.include_harness
        )
        if row:
            ts = datetime.fromisoformat(row["timestamp"].replace("Z", "+00:00"))
            if not after_dt or ts >= after_dt:
                entries.append(row)

    for path, project in discover_claude_sessions(claude_dir):
        sessions_scanned += 1
        row = scan_file(
            path, "claude_jsonl", project, include_harness=args.include_harness
        )
        if row:
            ts = datetime.fromisoformat(row["timestamp"].replace("Z", "+00:00"))
            if not after_dt or ts >= after_dt:
                entries.append(row)

    entries.sort(key=lambda x: x["timestamp"])

    manifest_path = output_dir / "manifest.jsonl"
    with manifest_path.open("w", encoding="utf-8") as fh:
        for row in entries:
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")

    by_month: dict[str, int] = {}
    for row in entries:
        by_month[row["month"]] = by_month.get(row["month"], 0) + 1

    summary: dict[str, Any] = {
        "output_dir": str(output_dir),
        "manifest": str(manifest_path),
        "sessions_scanned": sessions_scanned,
        "candidates": len(entries),
        "include_harness": args.include_harness,
        "organic": sum(1 for e in entries if e.get("session_kind") == "organic"),
        "eval_harness": sum(
            1 for e in entries if e.get("session_kind") == "eval_harness"
        ),
        "data_agent_ask_sessions": sum(1 for e in entries if e.get("data_agent_ask")),
        "redactions": sum(e.get("redactions", 0) for e in entries),
        "months": dict(sorted(by_month.items())),
        "after": args.after,
    }
    (output_dir / "index_summary.json").write_text(
        json.dumps(summary, indent=2) + "\n", encoding="utf-8"
    )
    print(json.dumps(summary, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
