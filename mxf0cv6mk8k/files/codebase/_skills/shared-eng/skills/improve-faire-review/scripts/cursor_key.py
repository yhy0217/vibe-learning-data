#!/usr/bin/env python3
"""Find the Cursor API key that faire-agent uses for a profile.

faire-agent reads the variable that a profile's `cursor_api_key_env_var` names,
falls back to CURSOR_API_KEY, and trims whitespace from both. The eval scripts
use this module so that their prerequisite check tests the key the run uses, and
so that a change to the profile's variable name reaches them.

Usage (for run_orchestrator.sh):
    python3 cursor_key.py key <profile.yaml>    # print the key; exit 1 when unset
    python3 cursor_key.py vars <profile.yaml>   # print the variables to export it as
"""
from __future__ import annotations

import argparse
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

FALLBACK_VAR = "CURSOR_API_KEY"
_ME_URL = "https://api.cursor.com/v0/me"
# Matches the top-level scalar only. A regex keeps this module free of PyYAML,
# so run_orchestrator.sh can call it with any python3.
_FIELD_RE = re.compile(
    r"^cursor_api_key_env_var:[ \t]*([\"']?)([A-Za-z_][A-Za-z0-9_]*)\1[ \t]*(?:#.*)?$",
    re.MULTILINE,
)


def key_vars(profile: Path) -> tuple[str, ...]:
    """Return the variables faire-agent checks for ``profile``, in its order."""
    try:
        text = profile.read_text()
    except OSError:
        return (FALLBACK_VAR,)
    match = _FIELD_RE.search(text)
    if match is None or match.group(2) == FALLBACK_VAR:
        return (FALLBACK_VAR,)
    return (match.group(2), FALLBACK_VAR)


def label(profile: Path) -> str:
    return " or ".join(key_vars(profile))


def resolve(profile: Path) -> tuple[str, str] | None:
    """Return ``(variable, key)`` for the first variable in ``key_vars`` that is set."""
    for name in key_vars(profile):
        value = os.environ.get(name, "").strip()
        if value:
            return name, value
    return None


def child_env(profile: Path) -> dict[str, str]:
    """Return ``os.environ`` with the resolved key under every variable in ``key_vars``.

    faire-agent builds before Faire/ai-executor#1304 ignore cursor_api_key_env_var
    and read only CURSOR_API_KEY, so the key goes under both names. Once
    faire-review.manifest.json's min_faire_agent_version includes that change,
    the profile's own variable is enough.
    """
    env = os.environ.copy()
    resolved = resolve(profile)
    if resolved is not None:
        for name in key_vars(profile):
            env[name] = resolved[1]
    return env


def _probe(key: str) -> tuple[bool, str]:
    req = urllib.request.Request(
        _ME_URL,
        headers={"Authorization": f"Bearer {key}"},
        method="GET",
    )
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status == 200, f"HTTP {resp.status}"
    except urllib.error.HTTPError as exc:
        return False, f"HTTP {exc.code}"
    except urllib.error.URLError as exc:
        return False, f"unreachable ({exc.reason})"


def prerequisite_row(profile: Path, unset_detail: str) -> tuple[str, bool, str]:
    """Return a prerequisite-report row: the key's variable and whether Cursor accepts it."""
    resolved = resolve(profile)
    if resolved is None:
        return label(profile), False, unset_detail
    name, key = resolved
    ok, detail = _probe(key)
    return name, ok, f"set ({len(key)} chars), api.cursor.com/v0/me → {detail}"


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("what", choices=("key", "vars"))
    ap.add_argument("profile", type=Path)
    args = ap.parse_args(argv)
    if args.what == "vars":
        print("\n".join(key_vars(args.profile)))
        return 0
    resolved = resolve(args.profile)
    if resolved is None:
        return 1
    print(resolved[1])
    return 0


if __name__ == "__main__":
    sys.exit(main())
