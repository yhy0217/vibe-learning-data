"""Shared SKILL.md discovery and YAML frontmatter parsing for the review pipeline.

`discover_skills` reads frontmatter to evaluate review triggers; `compute_review_sets`
reads it to find a skill's `scope_filter`; `build_skill_catalog` reads it to list every
skill for the LLM picker. All go through `load_frontmatter` here so the extraction and
recoverable-error handling stay identical across the pipeline. `discover_skills` and
`build_skill_catalog` share `iter_skill_paths` for the root skill set; only the catalog
adds `iter_module_skill_paths` on top.
"""

from __future__ import annotations

import logging
import os
import re
from pathlib import Path
from typing import Any, Mapping

import yaml

logger = logging.getLogger(__name__)


def iter_skill_paths(repo_root: Path) -> set[Path]:
    """All SKILL.md files under `.agents/skills/` (recursive, deduped by resolved path).

    Follows symlinks: the runner mounts the trusted skill set as symlinked
    directories under `.agents/skills/`.
    """
    base = repo_root / ".agents" / "skills"
    if not base.is_dir():
        return set()
    return {
        p.resolve()
        for p in base.glob("**/SKILL.md", recurse_symlinks=True)
        if p.is_file()
    }


# Trees that never hold module skills; skipping them keeps the walk of a
# consumer monorepo to a few seconds. `.claude` holds local agent worktrees
# (full repo copies) and `.claude/skills` links that point back at
# `.agents/skills`, so it would only add duplicates.
_MODULE_WALK_PRUNE_NAMES = frozenset(
    {
        ".git",
        ".claude",
        "node_modules",
        ".venv",
        "vendor",
        "__pycache__",
        ".tox",
        ".mypy_cache",
        ".stored_answers",
    }
)


def iter_module_skill_paths(repo_root: Path) -> set[Path]:
    """SKILL.md files in nested `<module>/.agents/skills/` dirs (not the root one).

    These are git blobs from the PR base — `restore_trusted_skills` resets every
    nested skill root, not only the root mount — so symlinks are not followed.
    """
    root_skills = (repo_root / ".agents" / "skills").resolve()
    found: set[Path] = set()
    for dirpath, dirnames, _filenames in os.walk(repo_root, followlinks=False):
        dirnames[:] = [d for d in dirnames if d not in _MODULE_WALK_PRUNE_NAMES]
        parent = Path(dirpath)
        if parent.name != ".agents" or "skills" not in dirnames:
            continue
        dirnames.remove("skills")
        skills = parent / "skills"
        if skills.is_symlink() or skills.resolve() == root_skills:
            continue
        found.update(p.resolve() for p in skills.rglob("SKILL.md") if p.is_file())
    return found


def extract_yaml_frontmatter(text: str) -> str | None:
    """Return the YAML frontmatter block if present; else None."""
    if not text.startswith("---"):
        return None
    lines = text.splitlines()
    if not lines or lines[0].strip() != "---":
        return None
    end = None
    for i in range(1, len(lines)):
        if lines[i].strip() == "---":
            end = i
            break
    if end is None:
        return None
    return "\n".join(lines[1:end])


def load_frontmatter(path: Path) -> dict[str, Any] | None:
    """Parse YAML frontmatter from a SKILL.md. Returns None on recoverable errors."""
    try:
        raw = path.read_text(encoding="utf-8")
    except OSError:
        logger.exception("Failed to read %s", path)
        return None

    yaml_block = extract_yaml_frontmatter(raw)
    if yaml_block is None:
        logger.warning("Skipping %s: no YAML frontmatter", path)
        return None

    try:
        data = yaml.safe_load(yaml_block)
    except yaml.YAMLError:
        logger.exception("Skipping %s: malformed YAML frontmatter", path)
        return None

    if not isinstance(data, dict):
        logger.warning("Skipping %s: frontmatter is not a mapping", path)
        return None

    return data


# Faire Review settings live under `metadata.subject-reviewer` so agent harnesses
# don't mistake them for Agent Skills spec fields. Skills written before the block
# existed set the same fields at the top level; both are read, and a field set in
# the block wins over the same field at the top level.
REVIEW_BLOCK_KEY = "subject-reviewer"

# Faire Review fields the block supports. They take the same names as the
# legacy top-level fields so migrating a skill is a pure move. Two fields are
# deliberately left out and stay top-level only: `hidden` (for now), and
# `use_in_faire_review`, which non-review skills set to opt in or out of being
# pulled into a review for domain knowledge, so it should not need a
# reviewer-specific block.
REVIEW_FIELDS = (
    "always_review",
    "include_summary",
    "file_review_triggers",
    "content_review_triggers",
    "review_model",
    "review_model_params",
    "scope_filter",
)

# Fields that exist only inside the block, with no legacy top-level form.
# `subject` is the short display label of the subject and `review_owner_group`
# the GitHub team that decides expert-review findings (VALI-831);
# `enforcement` says how much the reviewer's result affects the PR (VALI-832,
# see `review_enforcement`).
BLOCK_ONLY_REVIEW_FIELDS = ("subject", "review_owner_group", "enforcement")

# `enforcement` values. Mirrors REVIEW_ENFORCEMENT_VALUES in
# verifier_common/frontmatter_allowlist.py, which the lint rejects others with.
#   gate   — today's behavior: comments, summary, and open comments that need
#            action stop Faire Review from approving. The default.
#   shadow — the skill runs and its findings are recorded (stored outputs and
#            PR Bot telemetry with run_mode `shadow`), but nothing visible is
#            posted and it never affects approval. A per-skill version of the
#            orchestrator's `mode: shadow`.
ENFORCEMENT_GATE = "gate"
ENFORCEMENT_SHADOW = "shadow"
REVIEW_ENFORCEMENT_VALUES = (ENFORCEMENT_GATE, ENFORCEMENT_SHADOW)


def review_block(meta: Mapping[str, Any]) -> Mapping[str, Any]:
    """The skill's `metadata.subject-reviewer` mapping, or `{}` when absent.

    A block that is present but not a mapping is ignored (with a warning) so a
    malformed block falls back to the legacy top-level fields instead of
    dropping the skill.
    """
    metadata = meta.get("metadata")
    if not isinstance(metadata, Mapping):
        return {}
    block = metadata.get(REVIEW_BLOCK_KEY)
    if block is None:
        return {}
    if not isinstance(block, Mapping):
        logger.warning(
            "Ignoring non-mapping metadata.%s on skill %r",
            REVIEW_BLOCK_KEY,
            meta.get("name"),
        )
        return {}
    return block


def review_field(meta: Mapping[str, Any], field: str, default: Any = None) -> Any:
    """Resolve a Faire Review field: `metadata.subject-reviewer.<field>` first,
    then the legacy top-level `<field>`, then `default`.

    The raw value is returned; callers keep their own type checks. Block-only
    fields (`BLOCK_ONLY_REVIEW_FIELDS`) are never read from the top level.
    """
    block_only = field in BLOCK_ONLY_REVIEW_FIELDS
    if field not in REVIEW_FIELDS and not block_only:
        raise ValueError(f"Unknown Faire Review field: {field!r}")
    block = review_block(meta)
    if field in block:
        return block[field]
    if block_only:
        return default
    return meta.get(field, default)


# Line breaks (including the ones `str.splitlines()` splits on): a one-line
# label such as `subject` must not be able to add lines to a comment.
_LINE_BREAK_RE = re.compile(r"[\r\n\v\f\x1c-\x1e\x85\u2028\u2029]")


def review_str_field(meta: Mapping[str, Any], field: str) -> str | None:
    """A one-line block field that must be a non-empty string, stripped, or None.

    Any other value, including one with a line break, logs a warning and
    resolves to None, so a malformed value never reaches a comment.
    """
    value = review_field(meta, field)
    if value is None:
        return None
    # Strip first: a YAML block scalar (`subject: >`) ends in a newline that is
    # not part of the label.
    stripped = value.strip() if isinstance(value, str) else ""
    if stripped and not _LINE_BREAK_RE.search(stripped):
        return stripped
    logger.warning(
        "Ignoring non-string or empty %s %r on skill %r",
        field,
        value,
        meta.get("name"),
    )
    return None


def review_enforcement(meta: Mapping[str, Any]) -> str:
    """The skill's `metadata.subject-reviewer.enforcement`: `gate` or `shadow`.

    Defaults to `gate` when unset. Any other value logs a warning and also
    resolves to `gate`, so a typo keeps today's visible behavior instead of
    silently hiding a reviewer; the lint rejects it before it merges.
    """
    value = review_field(meta, "enforcement")
    if value is None:
        return ENFORCEMENT_GATE
    if value in REVIEW_ENFORCEMENT_VALUES:
        return value
    logger.warning(
        "Ignoring invalid enforcement %r on skill %r (expected one of %s); " "using %s",
        value,
        meta.get("name"),
        ", ".join(REVIEW_ENFORCEMENT_VALUES),
        ENFORCEMENT_GATE,
    )
    return ENFORCEMENT_GATE


def use_in_faire_review(
    meta: Mapping[str, Any], source: Path | str | None = None
) -> bool:
    """Whether a skill may be used by Faire Review (`use_in_faire_review`).

    Defaults to True when the field is absent. Only the boolean `false` opts the
    skill out; any other non-boolean value logs a warning and is ignored. It wins
    over `always_review`, trigger matches and the LLM picker.
    """
    # Top-level only: not part of metadata.subject-reviewer (see REVIEW_FIELDS).
    value = meta.get("use_in_faire_review", True)
    if isinstance(value, bool):
        return value
    logger.warning(
        "Ignoring non-boolean use_in_faire_review %r on %s",
        value,
        source if source is not None else "skill frontmatter",
    )
    return True
