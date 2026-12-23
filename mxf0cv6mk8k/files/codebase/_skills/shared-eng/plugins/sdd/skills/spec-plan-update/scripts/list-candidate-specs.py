#!/usr/bin/env python3
"""list-candidate-specs.py — Enumerate spec dirs and partition by git authorship.

Walks `.specs/*/` in the current working directory, reads each `spec.json` for
its human-readable `name`, asks `git log --author=<email> -- .specs/{id}/` for
the user's most recent commit on each spec, and prints a JSON document that
the SKILL.md Step 0 picker consumes.

Used by `/spec-plan-update` (Full context mode) to render an interactive
selector (ask-user-question skill) when the user does not pass a
`[spec-name]` argument.

Usage:
  python3 list-candidate-specs.py                  # auto-detects user via git config user.email
  python3 list-candidate-specs.py --user me@x.com  # explicit override
  python3 list-candidate-specs.py --specs-root .specs

Output (stdout):
  {
    "user_email": "dmamujee@faire.com",
    "your_specs": [
      {"spec_id": "20260415-...", "name": "...", "path": ".specs/20260415-...",
       "user_last_commit": "2026-04-22T13:11:09+00:00",
       "dir_mtime": "2026-04-26T08:04:01+00:00"}
    ],
    "other_specs": [...],
    "total": 7
  }

Exits:
  0 — success (lists may be empty)
  1 — `.specs/` root missing or unreadable, malformed spec.json
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

from _discover_lib import partition_specs


def _git(*args: str) -> tuple[int, str, str]:
    try:
        result = subprocess.run(
            ["git", *args], capture_output=True, text=True, check=False
        )
    except FileNotFoundError:
        return 127, "", "git not found on PATH"
    return result.returncode, result.stdout.strip(), result.stderr.strip()


def _resolve_user_email(override: str | None) -> str | None:
    if override:
        return override.strip() or None
    code, out, _ = _git("config", "--get", "user.email")
    if code != 0 or not out:
        return None
    return out


def _read_spec_name(spec_dir: Path) -> str:
    """Best-effort: fall back to the directory name if spec.json is unreadable."""
    spec_json = spec_dir / "spec.json"
    if not spec_json.is_file():
        return spec_dir.name
    try:
        data = json.loads(spec_json.read_text())
    except (json.JSONDecodeError, OSError):
        return spec_dir.name
    spec = data.get("spec") if isinstance(data, dict) else None
    if isinstance(spec, dict):
        name = spec.get("name")
        if isinstance(name, str) and name.strip():
            return name.strip()
    return spec_dir.name


def _user_last_commit_iso(spec_dir: Path, email: str | None) -> str | None:
    """Most recent commit date on `spec_dir` authored by `email`, or None."""
    if not email:
        return None
    code, out, _ = _git(
        "log",
        f"--author={email}",
        "--format=%aI",
        "--max-count=1",
        "--",
        str(spec_dir),
    )
    if code != 0 or not out:
        return None
    return out.splitlines()[0].strip() or None


def _dir_mtime_iso(spec_dir: Path) -> str:
    try:
        ts = spec_dir.stat().st_mtime
    except OSError:
        return ""
    return (
        datetime.fromtimestamp(ts, tz=timezone.utc).isoformat().replace("+00:00", "Z")
    )


def _list_spec_dirs(specs_root: Path) -> list[Path]:
    if not specs_root.is_dir():
        return []
    out: list[Path] = []
    for entry in sorted(specs_root.iterdir()):
        if not entry.is_dir():
            continue
        if entry.name.startswith("."):
            continue
        out.append(entry)
    return out


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Enumerate .specs/ directories partitioned by git authorship.",
    )
    parser.add_argument(
        "--specs-root",
        default=".specs",
        help="Path to the .specs root (default: .specs).",
    )
    parser.add_argument(
        "--user",
        default=None,
        help="Override the user email used for authorship checks (default: git config user.email).",
    )
    args = parser.parse_args()

    specs_root = Path(args.specs_root)
    spec_dirs = _list_spec_dirs(specs_root)
    user_email = _resolve_user_email(args.user)

    entries: list[dict] = []
    for spec_dir in spec_dirs:
        entries.append(
            {
                "spec_id": spec_dir.name,
                "name": _read_spec_name(spec_dir),
                "path": str(spec_dir),
                "user_last_commit": _user_last_commit_iso(spec_dir, user_email),
                "dir_mtime": _dir_mtime_iso(spec_dir),
            }
        )

    yours, others = partition_specs(entries)

    output = {
        "user_email": user_email,
        "your_specs": yours,
        "other_specs": others,
        "total": len(entries),
    }
    print(json.dumps(output, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
