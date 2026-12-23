#!/usr/bin/env python3
"""Find this chat's session log, remove secrets, write a .jsonl and a .zip."""

from __future__ import annotations

import argparse
import json
import os
import re
import zipfile
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator, Optional

DEFAULT_OUT_DIR = (
    Path(os.environ.get("TMPDIR") or "/tmp") / "data-agent-share-session-log"
)
DEFAULT_CLOUD_DIR = Path("/tmp/cursor/cloud-agent-transcripts")

USER_QUERY = re.compile(r"<user_query>\s*(.*?)\s*</user_query>", re.DOTALL)
SECRETS = (
    re.compile(
        r"-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----"
    ),
    re.compile(r"sk-[A-Za-z0-9_-]{20,}"),
    re.compile(r"xox[a-z]-[A-Za-z0-9-]{10,}"),
    re.compile(r"gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}"),
    re.compile(r"(?i)bearer\s+[A-Za-z0-9._~+/=-]{20,}"),
    re.compile(r"AKIA[0-9A-Z]{16}"),
    re.compile(r"eyJ[\w-]{10,}\.[\w-]{10,}\.[\w-]{10,}"),
)
# `key: value`, `key=value`, and JSON (also JSON escaped inside a JSON string).
LABELED = re.compile(
    r"(?i)((?:api[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|"
    r"secret[_-]?access[_-]?key|private[_-]?key|password)[\\\"']*\s*[:=]\s*[\\\"']*)"
    r"[^\s\"'\\,}]{8,}"
)
# Password inside a connection string: scheme://user:password@host. Greedy up to
# the last `@` in the token, since passwords may contain `@` and `/`.
URL_PASSWORD = re.compile(r"(?i)\b([a-z][a-z0-9+.-]*://[^\s:/@\"']+:)[^\s\"']+(@)")
# Cowork stores under Application Support/Claude; those project slugs appear in ~/.claude too.
COWORK_MARKERS = (
    "Application-Support-Claude",
    "scratch-workspaces",
    "local-agent-mode-sessions",
)


def redact(text: str) -> tuple[str, int]:
    text, count = LABELED.subn(r"\1[REDACTED]", text)
    text, n = URL_PASSWORD.subn(r"\1[REDACTED]\2", text)
    count += n
    for pattern in SECRETS:
        text, n = pattern.subn("[REDACTED]", text)
        count += n
    return text, count


def first_user_text(path: Path) -> str:
    """First user message, whitespace-collapsed (empty if none)."""
    raw = path.read_text(encoding="utf-8", errors="replace")
    if path.suffix == ".jsonl":
        for line in raw.splitlines():
            try:
                obj = json.loads(line)
            except json.JSONDecodeError:
                continue
            if obj.get("role") == "user" or obj.get("type") == "user":
                content = (obj.get("message") or {}).get("content", "")
                if isinstance(content, list):
                    content = "\n".join(
                        b.get("text", "")
                        for b in content
                        if isinstance(b, dict) and b.get("type") == "text"
                    )
                raw = str(content)
                break
    match = USER_QUERY.search(raw)
    return re.sub(r"\s+", " ", match.group(1) if match else raw).strip()


def claude_product(path: Path) -> str:
    """claude for Claude Code; claude_cowork when the path looks like the desktop Cowork app."""
    joined = "/".join(path.parts)
    if any(marker in joined for marker in COWORK_MARKERS):
        return "claude_cowork"
    return "claude"


def default_claude_app_dirs() -> list[Path]:
    """Desktop Claude / Cowork data dirs (macOS Application Support, Linux XDG)."""
    home = Path.home()
    env = os.environ.get("CLAUDE_APP_SUPPORT_DIR")
    if env:
        return [Path(env).expanduser()]
    return [
        home / "Library" / "Application Support" / "Claude",
        Path(os.environ.get("XDG_CONFIG_HOME") or home / ".config") / "Claude",
    ]


def transcripts(
    cursor_dir: Path,
    claude_dir: Path,
    cloud_dir: Path,
    claude_app_dirs: Optional[list[Path]] = None,
) -> Iterator[tuple[Path, str, str]]:
    """Yield (path, project, product). product: cursor|claude|claude_cowork|cursor_cloud."""
    if cursor_dir.is_dir():
        for path in cursor_dir.glob("*/agent-transcripts/**/*.jsonl"):
            if "subagents" not in path.parts and "compaction" not in path.parts:
                yield path, path.relative_to(cursor_dir).parts[0], "cursor"
    projects = claude_dir / "projects"
    if projects.is_dir():
        for path in projects.glob("*/*.jsonl"):
            yield path, path.parent.name, claude_product(path)
    for app_dir in claude_app_dirs or []:
        if not app_dir.is_dir():
            continue
        for path in app_dir.glob(
            "local-agent-mode-sessions/**/.claude/projects/*/*.jsonl"
        ):
            yield path, path.parent.name, "claude_cowork"
    if cloud_dir.is_dir():
        for path in [*cloud_dir.rglob("transcript.json"), *cloud_dir.rglob("*.jsonl")]:
            if "subagents" not in path.parts:
                yield path, path.parent.name, "cursor_cloud"


def pick(
    cursor_dir: Path,
    claude_dir: Path,
    cloud_dir: Path,
    needle: str,
    cwd: str,
    claude_app_dirs: Optional[list[Path]] = None,
) -> Optional[dict[str, Any]]:
    """Best log: needle match, then same project, then newest."""
    slug = cwd.strip("/").replace("/", "-")
    needle = re.sub(r"\s+", " ", needle).strip().lower()
    best = None
    for path, project, product in transcripts(
        cursor_dir, claude_dir, cloud_dir, claude_app_dirs
    ):
        text = first_user_text(path)
        hit = bool(needle and text) and needle[:80] in text.lower()
        key = (hit, bool(slug) and slug == project, path.stat().st_mtime)
        if best is None or key > best[0]:
            best = (key, path, text, hit, product)
    if best is None:
        return None
    _, path, text, hit, product = best
    return {
        "path": path,
        "snippet": text[:240],
        "match": "needle" if hit else "mtime_fallback",
        "product": product,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--needle", default="", help="First user_query of this chat")
    parser.add_argument("--cwd", default="")
    parser.add_argument(
        "--cursor-dir",
        default=os.environ.get("CURSOR_PROJECTS_DIR")
        or str(Path.home() / ".cursor" / "projects"),
        help="Cursor projects root (default: ~/.cursor/projects or CURSOR_PROJECTS_DIR)",
    )
    parser.add_argument(
        "--claude-dir",
        default=os.environ.get("CLAUDE_CONFIG_DIR") or str(Path.home() / ".claude"),
        help="Claude Code config root (default: ~/.claude or CLAUDE_CONFIG_DIR)",
    )
    parser.add_argument(
        "--cloud-dir",
        default=os.environ.get("CURSOR_CLOUD_TRANSCRIPTS_DIR")
        or str(DEFAULT_CLOUD_DIR),
        help="Cursor Cloud transcripts root (default: /tmp/cursor/cloud-agent-transcripts)",
    )
    parser.add_argument(
        "--claude-app-dir",
        action="append",
        default=None,
        help="Claude desktop / Cowork app-support dir (repeatable). Default: macOS Application Support + XDG.",
    )
    parser.add_argument(
        "--out-dir",
        default=os.environ.get("DATA_AGENT_SESSION_LOG_DIR") or str(DEFAULT_OUT_DIR),
        help="Where to write the redacted log and zip",
    )
    args = parser.parse_args()

    cursor_dir = Path(args.cursor_dir).expanduser()
    claude_dir = Path(args.claude_dir).expanduser()
    cloud_dir = Path(args.cloud_dir).expanduser()
    out_dir = Path(args.out_dir).expanduser()
    claude_app_dirs = (
        [Path(p).expanduser() for p in args.claude_app_dir]
        if args.claude_app_dir
        else default_claude_app_dirs()
    )

    chosen = pick(
        cursor_dir, claude_dir, cloud_dir, args.needle, args.cwd, claude_app_dirs
    )
    if chosen is None:
        print(json.dumps({"ok": False, "error": "no session log found"}))
        return 1

    src: Path = chosen["path"]
    body, redactions = redact(src.read_text(encoding="utf-8", errors="replace"))
    out_dir.mkdir(parents=True, exist_ok=True)
    name = f"session-{datetime.now(timezone.utc):%Y%m%dT%H%M%SZ}"
    text_path = out_dir / f"{name}{src.suffix}"
    zip_path = out_dir / f"{name}.zip"
    text_path.write_text(body, encoding="utf-8")
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.write(text_path, text_path.name)

    print(
        json.dumps(
            {
                "ok": True,
                "transcript_path": str(src),
                "first_user_snippet": chosen["snippet"],
                "match": chosen["match"],
                "product": chosen["product"],
                "redactions": redactions,
                "text_path": str(text_path),
                "zip_path": str(zip_path),
                "size_bytes": zip_path.stat().st_size,
            },
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
