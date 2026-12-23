"""Stands in for today's scripts that reach GitHub or PR Bot, at the command line.

The engine runs a script as `<python> <script> --flag value ...`. Tests put
this file between the two: a script named in STUB_COMMANDS is logged to
STUB_LOG and answered from STUB_DIR instead of running; every other script
runs unchanged with this interpreter.

A stubbed command prints STUB_DIR/<name>.json (or `{}`), copies
STUB_DIR/<name>/<file> to each `--*-out` path whose file name matches, and
exits 1 when its name is in STUB_FAIL.
"""

from __future__ import annotations

import json
import os
import shutil
import sys
from pathlib import Path

TOKEN_VARS = (
    "GH_TOKEN",
    "GITHUB_TOKEN",
    "GH_ENTERPRISE_TOKEN",
    "GITHUB_ENTERPRISE_TOKEN",
)


def _names(var: str) -> set[str]:
    return {n for n in os.environ.get(var, "").split(",") if n}


def main() -> int:
    script, args = sys.argv[1], sys.argv[2:]
    name = Path(script).stem
    if name not in _names("STUB_COMMANDS"):
        os.execv(sys.executable, [sys.executable, script, *args])  # nosec B606

    flags = dict(zip(args[::2], args[1::2], strict=False))
    with open(os.environ["STUB_LOG"], "a", encoding="utf-8") as log:
        log.write(
            json.dumps(
                {
                    "name": name,
                    "args": flags,
                    "github_token": any(os.environ.get(v) for v in TOKEN_VARS),
                    "pr_bot_key": bool(os.environ.get("PR_BOT_API_KEY")),
                }
            )
            + "\n"
        )
    stub_dir = Path(os.environ["STUB_DIR"])
    for flag, value in flags.items():
        source = stub_dir / name / Path(value).name
        if flag.endswith("-out") and source.is_file():
            Path(value).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source, value)
    if name in _names("STUB_FAIL"):
        print(f"{name} failed (stub)", file=sys.stderr)
        return 1
    answer = stub_dir / f"{name}.json"
    print(answer.read_text(encoding="utf-8") if answer.is_file() else "{}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
