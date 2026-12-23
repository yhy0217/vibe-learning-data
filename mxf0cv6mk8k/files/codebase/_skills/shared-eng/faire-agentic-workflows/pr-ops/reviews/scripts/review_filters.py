"""review_filters.py — Opt-in scope filters for the code review orchestrator.

A *scope filter* narrows the set of changed files a single review skill is applied
to. A skill opts in through its SKILL.md frontmatter, either with path globs:

    scope_filter:
      paths:
        - "**/src/test/**/*.kt"

or with a named filter that encodes a rule globs cannot express:

    scope_filter:
      localization: true

Each key is either ``paths`` or the name of a registered filter. A skill's **review
set** is the changed (reviewable) files that satisfy *every* enabled key — enabling
more keys narrows the set (intersection), while the globs within ``paths`` union
(a file is in scope when *any* of them matches). When a skill enables nothing it
has no review set and reviews the full reviewable file list, exactly as before
this feature existed.

``paths`` covers the common case and needs no code change here: it is the escape
hatch for any skill that owns a known slice of the tree. Named filters exist for
questions a pattern cannot answer, typically because they inspect the checked-out
working tree — e.g. "does this file's project define a localization target?".
Because a filter only ever activates for a skill that explicitly opts in, encoding
a domain-specific rule here does not make the orchestrator (which reviews every
repo) less generic.

Keys:
  - ``paths``: a list of path globs in the `file_globs` dialect — the same syntax
    as `file_review_triggers`, matched case-sensitively against the full
    repo-relative POSIX path. Because the whole path is matched, use ``**/*.kt``
    rather than ``*.kt`` to match at any depth. A value that yields no usable glob
    — not a list, empty, holding a non-string, or with every pattern failing to
    compile — disables the key with a warning rather than scoping the skill to
    nothing. An invalid glob alongside valid ones is skipped on its own.
  - ``localization``: files that belong to a project with an Nx localization
    target. A project is localized when its root directory holds a ``lang``
    subdirectory, so a changed file is localized when any of its ancestor
    directories (its own directory up to the repo root) contains a ``lang``
    directory.
"""

from __future__ import annotations

import logging
from pathlib import Path, PurePosixPath
from typing import Any, Callable, NamedTuple

from file_globs import compile_globs
from repo_paths import normalize_path

logger = logging.getLogger(__name__)

LOCALIZATION = "localization"
PATHS = "paths"
_LANG_DIR_NAME = "lang"


def enabled_filter_keys(scope_filter: Any) -> list[str]:
    """Keys enabled in a skill's ``scope_filter``, in sorted order for determinism.

    A key is enabled when it is registered and its value is usable: truthy for a
    named filter, at least one compilable glob for ``paths``. A ``None`` or
    non-mapping ``scope_filter`` yields no keys. Unknown keys and malformed values
    are dropped with a warning so a typo never silently scopes a review to zero
    files — the skill stays unrestricted instead.
    """
    if not isinstance(scope_filter, dict):
        if scope_filter is not None:
            logger.warning("Ignoring non-mapping scope_filter: %r", scope_filter)
        return []
    enabled: list[str] = []
    for key, value in scope_filter.items():
        registered = _FILTERS.get(key)
        if registered is None:
            logger.warning("Ignoring unknown scope_filter key: %r", key)
            continue
        if registered.enabled(value):
            enabled.append(str(key))
    return sorted(enabled)


def _ancestor_localized(rel_dir: str, repo_root: Path, cache: dict[str, bool]) -> bool:
    """Whether ``rel_dir`` or any ancestor (up to the repo root) holds a ``lang/`` dir."""
    if rel_dir in cache:
        return cache[rel_dir]
    localized = (repo_root / rel_dir / _LANG_DIR_NAME).is_dir()
    if not localized and rel_dir not in (".", ""):
        parent = str(PurePosixPath(rel_dir).parent)
        localized = _ancestor_localized(parent, repo_root, cache)
    cache[rel_dir] = localized
    return localized


def localized_files(reviewable_files: list[str], repo_dir: Path) -> set[str]:
    """Subset of ``reviewable_files`` that belong to a localized project.

    A file is localized when any ancestor directory (its own directory up to the
    repo root) contains a ``lang/`` subdirectory. Returned paths are normalized
    repo-relative.
    """
    repo_root = repo_dir.resolve()
    cache: dict[str, bool] = {}
    matched: set[str] = set()
    for raw in reviewable_files:
        path = normalize_path(raw)
        if not path:
            continue
        parent = str(PurePosixPath(path).parent)
        if _ancestor_localized(parent, repo_root, cache):
            matched.add(path)
    return matched


def glob_patterns(value: Any) -> list[str]:
    """Usable glob patterns from a ``paths`` value, or an empty list with a warning.

    Requires a non-empty list of non-blank strings: YAML makes it easy to write a
    bare string or a list with a stray null, and either would otherwise be matched
    against as if it were a pattern.
    """
    if not isinstance(value, list) or not value:
        logger.warning("Ignoring scope_filter `paths` that is not a non-empty list")
        return []
    patterns = [p.strip() for p in value if isinstance(p, str) and p.strip()]
    if len(patterns) != len(value):
        logger.warning(
            "Ignoring scope_filter `paths` with non-string or blank entries: %r", value
        )
        return []
    return patterns


def compiled_glob_patterns(value: Any) -> list[Any]:
    """Compiled globs for a ``paths`` value; empty when none are usable.

    Empty covers both a malformed value (`glob_patterns`) and a well-formed list
    whose every pattern fails to compile. Enablement keys off this rather than the
    list shape: a `paths` that yields no compilable glob must leave the skill
    unrestricted, not scope it to zero files and get it dropped from the run.

    Enablement and matching each call this, so a skill's patterns compile twice per
    run — a handful of globs, deliberately paid to keep the module free of cached
    state that a caller could observe out of order.
    """
    return compile_globs(glob_patterns(value), "scope_filter `paths`")


def glob_matched_files(value: Any, reviewable_files: list[str]) -> set[str]:
    """Subset of ``reviewable_files`` matching any glob in a ``paths`` value.

    Invalid individual globs are skipped with a warning, so one bad pattern
    narrows the review set while its valid siblings still apply. Returned paths are
    normalized repo-relative.
    """
    compiled = compiled_glob_patterns(value)
    if not compiled:
        return set()
    return {
        path
        for raw in reviewable_files
        if (path := normalize_path(raw)) and any(glob.match(path) for glob in compiled)
    }


class _Filter(NamedTuple):
    """How one ``scope_filter`` key decides enablement and matching.

    ``enabled`` screens the frontmatter value before the key counts as active;
    ``files`` receives that same value plus the review inputs.
    """

    enabled: Callable[[Any], bool]
    files: Callable[[Any, list[str], Path], set[str]]


def _localization_files(
    _value: Any, reviewable_files: list[str], repo_dir: Path
) -> set[str]:
    return localized_files(reviewable_files, repo_dir)


def _paths_files(value: Any, reviewable_files: list[str], _repo_dir: Path) -> set[str]:
    return glob_matched_files(value, reviewable_files)


# Registered keys. A skill's ``scope_filter`` may only enable keys present here;
# `enabled_filter_keys` screens out everything else.
_FILTERS: dict[str, _Filter] = {
    LOCALIZATION: _Filter(enabled=bool, files=_localization_files),
    PATHS: _Filter(
        enabled=lambda value: bool(compiled_glob_patterns(value)), files=_paths_files
    ),
}


def files_for_filter(
    key: str, value: Any, reviewable_files: list[str], repo_dir: Path
) -> set[str]:
    """Reviewable files matching a single enabled ``scope_filter`` key."""
    registered = _FILTERS.get(key)
    if registered is None:
        # `enabled_filter_keys` already screened unknown keys, so reaching here
        # is a programming error. Fail closed to an empty set rather than
        # silently matching everything.
        logger.warning("No matcher registered for scope_filter key: %r", key)
        return set()
    return registered.files(value, reviewable_files, repo_dir)


def compute_review_set(
    scope_filter: Any, reviewable_files: list[str], repo_dir: Path
) -> set[str] | None:
    """Files a skill with ``scope_filter`` may review, or ``None`` when unrestricted.

    ``None`` means the skill enabled nothing usable and reviews the full reviewable
    list. Otherwise the result is the intersection of each enabled key's matching
    files (enabling more keys narrows the set).
    """
    keys = enabled_filter_keys(scope_filter)
    if not keys:
        return None
    result = {normalize_path(f) for f in reviewable_files if normalize_path(f)}
    for key in keys:
        result = result & files_for_filter(
            key, scope_filter[key], reviewable_files, repo_dir
        )
    return result
