"""Every script invocation shown in Builder docs must match the script's real CLI.

The skills are the agent's instructions: a command block naming a flag that
argparse does not define is a runtime failure for anyone who follows it, and
`validate_references.py --content-file x` was worse than a crash — it treated the
flag as a directory and exited 0 having checked nothing.

This walks every ```bash block in the plugin, resolves the script each `python3
...py` line invokes, and asserts the long flags used appear in that script's
--help output.
"""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

import pytest

PLUGIN_ROOT = Path(__file__).resolve().parents[2]

# `python3 ${CLAUDE_SKILL_DIR}/scripts/foo.py \` plus its continued argument lines.
_INVOCATION = re.compile(r"python3\s+(\S+\.py)((?:\s*\\\s*\n|[^\n])*)")
_LONG_FLAG = re.compile(r"--[a-zA-Z0-9][\w-]*")

_help_cache: dict[Path, set[str]] = {}


def _real_flags(script: Path) -> set[str] | None:
    """Return the long flags a script's argparse accepts, or None if it has no --help."""
    if script not in _help_cache:
        result = subprocess.run(
            [sys.executable, str(script), "--help"],
            capture_output=True,
            text=True,
            cwd=script.parent,
            check=False,
        )
        _help_cache[script] = (
            set(_LONG_FLAG.findall(result.stdout)) if result.returncode == 0 else None
        )
    return _help_cache[script]


def _skill_dir(doc: Path) -> Path:
    """Resolve ${CLAUDE_SKILL_DIR} for a doc: its nearest ancestor holding a SKILL.md."""
    candidate = doc.parent
    while candidate != PLUGIN_ROOT:
        if (candidate / "SKILL.md").exists():
            return candidate
        candidate = candidate.parent
    return doc.parent


def _resolve_script(raw: str, doc: Path) -> Path | None:
    """Resolve a documented script path, or None when it is not a real file."""
    expanded = raw.replace("${CLAUDE_SKILL_DIR}", str(_skill_dir(doc)))
    path = Path(expanded)
    if not path.is_absolute():
        path = (_skill_dir(doc) / expanded).resolve()
    return path if path.is_file() else None


def _documented_invocations() -> list[tuple[Path, Path, set[str]]]:
    found: list[tuple[Path, Path, set[str]]] = []
    for doc in sorted(PLUGIN_ROOT.rglob("*.md")):
        if ".venv" in doc.parts:
            continue
        for match in _INVOCATION.finditer(doc.read_text(encoding="utf-8")):
            script = _resolve_script(match.group(1), doc)
            if script:
                found.append((doc, script, set(_LONG_FLAG.findall(match.group(2)))))
    return found


INVOCATIONS = _documented_invocations()


def test_docs_contain_script_invocations() -> None:
    """Guard against the regex silently matching nothing after a docs refactor."""
    assert INVOCATIONS


@pytest.mark.parametrize(
    "doc,script,used_flags",
    INVOCATIONS,
    ids=[f"{d.relative_to(PLUGIN_ROOT)}::{s.name}" for d, s, _ in INVOCATIONS],
)
def test_documented_flags_exist(doc: Path, script: Path, used_flags: set[str]) -> None:
    real_flags = _real_flags(script)
    if real_flags is None:
        # No argparse (positional-only scripts) — nothing to verify against.
        assert (
            not used_flags
        ), f"{script.name} takes no flags but doc passes {used_flags}"
        return

    unknown = sorted(used_flags - real_flags)
    assert not unknown, (
        f"{doc.relative_to(PLUGIN_ROOT)} tells the agent to run {script.name} with "
        f"{unknown}, which its argparse does not define. Fix the doc or add the flag."
    )
