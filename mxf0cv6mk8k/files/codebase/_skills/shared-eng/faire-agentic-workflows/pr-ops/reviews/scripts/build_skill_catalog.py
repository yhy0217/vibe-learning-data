#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.13"
# dependencies = ["pyyaml>=6.0"]
# ///
r"""
build_skill_catalog.py — List every skill's name, description and path in one catalog.

Feeds `select_context_skills` (CREV-523). The picker LLM used to `Glob`
`.agents/skills/**/SKILL.md` and `Read` each frontmatter itself — about 255 tool
calls per review before it could choose. This script does that walk once,
without a model, and the catalog is inlined into the picker's prompt.

Two skill sets go into the catalog, both parsed with the shared `load_frontmatter`:
    - Root skills: the same `iter_skill_paths` walk `discover_skills` uses (follows
      the runner's symlinked skill mounts, dedupes by resolved path).
    - Module skills: `<module>/.agents/skills/**/SKILL.md` anywhere below the root
      (`iter_module_skill_paths`) — mostly feature specs that give the reviewer
      feature context. `discover_skills` does not scan these.

Usage:
    python3 build_skill_catalog.py --repo-dir <path>

Arguments:
    --repo-dir    Path to the repository root. The orchestrator restores every
                  skill tree in it from the PR base revision before this script
                  runs (CREV-279).

Stdout:
    {"skill_count": N, "skipped_count": N, "catalog": "<catalog JSON text>"}

    `catalog` is valid JSON with one skill per line, sorted by `path`:

        {"skills": [{"name": "<str>",
                     "description": "<str>" | null,
                     "path": "<absolute resolved path to SKILL.md>"}]}

    A repo with no skills gives `{"skills": []}`. The catalog is inlined into the
    prompt because the picker's `Read` tool returns nothing for a file this size.

Entry policy:
    - A skill whose frontmatter is missing or malformed, or has no string `name`,
      is skipped with a WARNING: the picker's `id` must equal `name`, so such a
      skill can never be merged downstream anyway.
    - A missing or non-string `description` is written as null; the skill stays in
      the catalog so the picker sees the same set as when it globbed the tree.
    - Two skills with the same `name` both stay, with a WARNING: the paths differ,
      and `merge_skill_selections` dedupes picks by `id` anyway.

Exit codes:
    0 — Success (catalog written, including the empty case).
    1 — Fatal error: invalid `--repo-dir` or I/O error reading the skills.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

from skill_frontmatter import (
    iter_module_skill_paths,
    iter_skill_paths,
    load_frontmatter,
    use_in_faire_review,
)

logger = logging.getLogger(__name__)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _catalog_entry(path: Path) -> dict[str, Any] | None:
    meta = load_frontmatter(path)
    if meta is None:
        return None
    if not use_in_faire_review(meta, path):
        logger.info("Skipping %s: use_in_faire_review is false", path)
        return None
    name = meta.get("name")
    if not isinstance(name, str) or not name.strip():
        logger.warning("Skipping %s: missing or invalid `name` in frontmatter", path)
        return None
    description = meta.get("description")
    if not isinstance(description, str):
        logger.warning(
            "Keeping %s with null `description` (missing or not a string)", path
        )
        description = None
    return {"name": name, "description": description, "path": str(path)}


def build_catalog(repo_dir: Path) -> tuple[list[dict[str, Any]], int]:
    """Return `(entries sorted by path, skipped_count)`."""
    entries: list[dict[str, Any]] = []
    skipped = 0
    seen: dict[str, str] = {}
    for path in sorted(iter_skill_paths(repo_dir) | iter_module_skill_paths(repo_dir)):
        entry = _catalog_entry(path)
        if entry is None:
            skipped += 1
            continue
        if entry["name"] in seen:
            logger.warning(
                "Skill name %r is used by both %s and %s",
                entry["name"],
                seen[entry["name"]],
                entry["path"],
            )
        seen.setdefault(entry["name"], entry["path"])
        entries.append(entry)
    return entries, skipped


def render_catalog(entries: list[dict[str, Any]]) -> str:
    """Valid JSON with one skill per line.

    ~330 skills pretty-printed would be ~1,600 lines; one line per skill keeps
    the inlined catalog compact and easy to scan.
    """
    if not entries:
        return '{"skills": []}\n'
    lines = ",\n".join(f"  {json.dumps(entry)}" for entry in entries)
    return '{"skills": [\n' + lines + "\n]}\n"


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--repo-dir",
        required=True,
        type=Path,
        help="Path to the repository root",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    repo_dir: Path = args.repo_dir
    try:
        if not repo_dir.is_dir():
            logger.error("Repo dir is not a directory: %s", repo_dir)
            return 1
        entries, skipped = build_catalog(repo_dir)
    except OSError:
        logger.exception("Fatal I/O error building the skill catalog")
        return 1
    except Exception:
        logger.exception("Unexpected fatal error building the skill catalog")
        return 1

    json.dump(
        {
            "skill_count": len(entries),
            "skipped_count": skipped,
            "catalog": render_catalog(entries),
        },
        sys.stdout,
    )
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
