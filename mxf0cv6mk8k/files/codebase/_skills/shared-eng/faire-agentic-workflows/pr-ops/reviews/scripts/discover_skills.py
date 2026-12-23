#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.13"
# dependencies = ["pyyaml>=6.0", "wcmatch>=10.1"]
# ///
r"""
discover_skills.py — Discover AI review skills to run for a PR from SKILL.md frontmatter.

Scans `<repo>/.agents/skills/**/SKILL.md` (bundled and vendored skills live under that tree),
evaluates deterministic triggers against changed files and PR diff, and prints a JSON manifest
to stdout for downstream steps.

Usage:
    python3 discover_skills.py --changed-files <path> --diff <path> --repo-dir <path>
                               [--out-path <path>]

Arguments:
    --changed-files      Text file with one changed path per line (repo-relative, forward
                         slashes recommended). Blank lines are ignored.
    --diff               PR diff text (e.g. `git diff <base>...<head>`).
    --repo-dir           Path to the repository root (skills read from
                         `.agents/skills/**/SKILL.md` beneath it). The orchestrator
                         restores this tree from the PR base revision before this
                         script runs (CREV-279); do not point it at an unrestored
                         PR-head checkout.
    --out-path           Optional path to write the `{"selected_skills": [...]}` JSON
                         manifest. When provided, the same payload emitted to stdout is
                         persisted on disk so downstream ops can consume it via file
                         handoff (avoids passing nested structures through `args`).

Exit codes:
    0 — Success (JSON printed to stdout).
    1 — Fatal error: invalid arguments or unreadable inputs.

Matching semantics:
    - **Where fields live**: every review field below is read from
      `metadata.subject-reviewer.<field>` first, then from the legacy top-level
      `<field>` (see `skill_frontmatter.review_field`).
    - **File globs** (`file_review_triggers`): minimatch/bash-style globs, matched
      case-sensitively against the full repo-relative POSIX path (not just the basename).
      For example, `src/**/*.py` matches `src/main.py`, `src/a/b.py`, and `src/a/b/c/d.py`.
      The dialect (wildcards, `**`, braces, extglobs) is documented in `file_globs`,
      which review skills' `scope_filter: paths` globs share.
    - **Content regexes** (`content_review_triggers`): each pattern is compiled with `re`
      and tested with `re.search` against the full diff string (multiline). Invalid patterns
      log a warning (with exception details) and are skipped; other patterns on the same skill
      still apply.

Dependencies:
    stdlib + PyYAML + wcmatch. Runtime deps are declared in the PEP 723 inline
    metadata block above and resolved by `uv run --script` (invoked via the
    shebang). A sidecar `discover_skills.py.lock` pins the resolution.
"""

from __future__ import annotations

import argparse
import json
import logging
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from file_globs import compile_glob
from skill_frontmatter import (
    iter_skill_paths,
    load_frontmatter,
    review_field,
    use_in_faire_review,
)
from skill_owner import extract_product_area

logger = logging.getLogger(__name__)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _normalize_changed_line(line: str) -> str:
    """Strip whitespace and normalize to POSIX separators. Empty-normalized lines are falsy."""
    return line.strip().replace("\\", "/")


def _coerce_str_list(value: Any, field_name: str, path: Path) -> list[str] | None:
    if value is None:
        return []
    if isinstance(value, list) and all(isinstance(x, str) for x in value):
        return list(value)
    logger.warning(
        "Skipping %s: %s must be a list of strings when present",
        path,
        field_name,
    )
    return None


@dataclass(frozen=True)
class SkillSpec:
    """Validated per-skill inputs after frontmatter coercion."""

    path: Path
    skill_id: str
    review_model: str | None
    review_model_params: tuple[tuple[str, str], ...] | None
    product_area: str | None
    always_review: bool
    file_patterns: tuple[str, ...]
    content_patterns: tuple[str, ...]


def _build_skill_spec(path: Path, meta: dict[str, Any]) -> SkillSpec | None:
    """Validate frontmatter and return a SkillSpec, or None if the skill should be skipped."""
    name = meta.get("name")
    if not isinstance(name, str) or not name.strip():
        logger.warning("Skipping %s: missing or invalid `name` in frontmatter", path)
        return None

    file_patterns = _coerce_str_list(
        review_field(meta, "file_review_triggers"), "file_review_triggers", path
    )
    if file_patterns is None:
        return None
    content_patterns = _coerce_str_list(
        review_field(meta, "content_review_triggers"), "content_review_triggers", path
    )
    if content_patterns is None:
        return None

    return SkillSpec(
        path=path,
        skill_id=name.strip(),
        review_model=_review_model(meta),
        review_model_params=_review_model_params(meta),
        product_area=extract_product_area(meta),
        always_review=review_field(meta, "always_review") is True,
        file_patterns=tuple(file_patterns),
        content_patterns=tuple(content_patterns),
    )


def _review_model(meta: dict[str, Any]) -> str | None:
    rm = review_field(meta, "review_model")
    if rm is None:
        return None
    if isinstance(rm, str):
        return rm
    logger.warning("Ignoring non-string review_model on skill frontmatter")
    return None


def _review_model_params(meta: dict[str, Any]) -> tuple[tuple[str, str], ...] | None:
    """Coerce `review_model_params` frontmatter to (name, value) pairs.

    Values may be strings, booleans, or numbers in YAML; they are stringified
    the way provider catalogs spell them ("true", not "True") because
    faire-agent forwards them as Cursor ModelSelection params, which are
    always strings. Which names and values a model accepts is validated at
    execution time against the authenticated catalog, not here.
    """
    raw = review_field(meta, "review_model_params")
    if raw is None:
        return None
    if not isinstance(raw, dict):
        logger.warning("Ignoring non-mapping review_model_params on skill frontmatter")
        return None
    pairs: list[tuple[str, str]] = []
    for key, value in raw.items():
        name = str(key).strip()
        # Only str/bool/int/float are param material. yaml.safe_load also
        # produces dates, datetimes, and other tagged scalars from unquoted
        # values — stringifying those would smuggle a malformed value into a
        # provider parameter that only fails at execution time, so the whole
        # mapping is dropped here instead.
        if not name or not isinstance(value, (str, bool, int, float)):
            logger.warning(
                "Ignoring review_model_params: entry %r must be a non-empty "
                "name with a string, boolean, or number value",
                key,
            )
            return None
        if isinstance(value, bool):
            pairs.append((name, "true" if value else "false"))
        else:
            pairs.append((name, str(value)))
    return tuple(pairs) or None


def _evaluate_file_patterns(
    patterns: set[str], changed_paths: list[str], owning_paths: dict[str, Path]
) -> dict[str, bool]:
    """Compile each file glob once, match all changed paths, and skip invalid globs."""
    hits: dict[str, bool] = {}
    for pattern in patterns:
        try:
            compiled = compile_glob(pattern)
        except Exception:
            logger.warning(
                "Skipping invalid file glob on %s: %r",
                owning_paths.get(pattern, "<unknown>"),
                pattern,
                exc_info=True,
            )
            hits[pattern] = False
            continue
        hits[pattern] = any(compiled.match(path) for path in changed_paths)
    return hits


def _evaluate_content_patterns(
    patterns: set[str], diff_text: str, owning_paths: dict[str, Path]
) -> dict[str, bool]:
    """Compile each regex once, search the diff once. Invalid patterns warn and resolve False."""
    hits: dict[str, bool] = {}
    for pattern in patterns:
        try:
            cre = re.compile(pattern)
        except re.error:
            logger.warning(
                "Skipping invalid content regex on %s: %r",
                owning_paths.get(pattern, "<unknown>"),
                pattern,
                exc_info=True,
            )
            hits[pattern] = False
            continue
        hits[pattern] = cre.search(diff_text) is not None
    return hits


def _reasons_for_spec(
    spec: SkillSpec,
    file_pattern_hits: dict[str, bool],
    content_pattern_hits: dict[str, bool],
) -> list[str]:
    """Merged trigger reasons for a skill (order: always, file globs, content regexes, deduped)."""
    reasons: list[str] = []
    seen: set[str] = set()

    def _add(reason: str) -> None:
        if reason not in seen:
            reasons.append(reason)
            seen.add(reason)

    if spec.always_review:
        _add("always_review")
    for pattern in spec.file_patterns:
        if file_pattern_hits.get(pattern, False):
            _add(f"file:{pattern}")
    for pattern in spec.content_patterns:
        if content_pattern_hits.get(pattern, False):
            _add(f"content:{pattern}")
    return reasons


def discover(
    changed_files_path: Path,
    diff_path: Path,
    repo_dir: Path,
) -> list[dict[str, Any]]:
    changed_strs = [
        normalized
        for line in changed_files_path.read_text(encoding="utf-8").splitlines()
        if (normalized := _normalize_changed_line(line))
    ]
    diff_text = diff_path.read_text(encoding="utf-8")

    specs: list[SkillSpec] = []
    for path in iter_skill_paths(repo_dir):
        meta = load_frontmatter(path)
        if meta is None:
            continue
        if not use_in_faire_review(meta, path):
            logger.info("Skipping %s: use_in_faire_review is false", path)
            continue
        spec = _build_skill_spec(path, meta)
        if spec is not None:
            specs.append(spec)

    # Evaluate each unique pattern exactly once, reused across all skills.
    file_patterns: set[str] = set()
    file_owner: dict[str, Path] = {}
    content_patterns: set[str] = set()
    content_owner: dict[str, Path] = {}
    for spec in specs:
        for p in spec.file_patterns:
            file_patterns.add(p)
            file_owner.setdefault(p, spec.path)
        for p in spec.content_patterns:
            content_patterns.add(p)
            content_owner.setdefault(p, spec.path)

    file_pattern_hits = _evaluate_file_patterns(file_patterns, changed_strs, file_owner)
    content_pattern_hits = _evaluate_content_patterns(
        content_patterns, diff_text, content_owner
    )

    selected: list[dict[str, Any]] = []
    for spec in specs:
        reasons = _reasons_for_spec(spec, file_pattern_hits, content_pattern_hits)
        if not reasons:
            continue
        selected.append(
            {
                "id": spec.skill_id,
                "path": str(spec.path),
                "review_model": spec.review_model,
                "review_model_params": (
                    dict(spec.review_model_params) if spec.review_model_params else None
                ),
                "product_area": spec.product_area,
                "triggered_by": reasons,
            }
        )
    return selected


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--changed-files",
        required=True,
        type=Path,
        help="Path to file listing changed paths, one per line",
    )
    parser.add_argument(
        "--diff",
        required=True,
        type=Path,
        help="Path to PR diff file",
    )
    parser.add_argument(
        "--repo-dir",
        required=True,
        type=Path,
        help="Path to checked-out PR repository root",
    )
    parser.add_argument(
        "--out-path",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to write the selected-skills manifest as JSON. "
            "Mirrors stdout; intended as the file-handoff target for "
            "downstream ops that cannot consume nested structures via args."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    changed_files_path: Path = args.changed_files
    diff_path: Path = args.diff
    repo_dir: Path = args.repo_dir

    try:
        if not changed_files_path.is_file():
            logger.error("Changed files path is not a file: %s", changed_files_path)
            return 1
        if not diff_path.is_file():
            logger.error("Diff path is not a file: %s", diff_path)
            return 1
        if not repo_dir.is_dir():
            logger.error("Repo dir is not a directory: %s", repo_dir)
            return 1

        selected = discover(
            changed_files_path=changed_files_path,
            diff_path=diff_path,
            repo_dir=repo_dir,
        )
        payload = {"selected_skills": selected}
        out_path: Path | None = args.out_path
        if out_path is not None:
            out_path.parent.mkdir(parents=True, exist_ok=True)
            out_path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")
        json.dump(payload, sys.stdout, indent=2)
        sys.stdout.write("\n")
    except OSError:
        logger.exception("Fatal I/O error during discovery")
        return 1
    except SystemExit:
        raise
    except Exception:
        logger.exception("Unexpected fatal error during discovery")
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
