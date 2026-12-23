"""file_globs.py — Shared path-glob dialect for review-skill frontmatter.

`discover_skills` matches `file_review_triggers` globs to decide whether a skill
runs; `review_filters` matches `scope_filter: paths` globs to decide which changed
files it may comment on. Both go through this module so a skill author learns one
syntax and the two never drift.

Semantics — minimatch/bash-style, matched case-sensitively against the full
repo-relative POSIX path (not just the basename):

  - ``*``     matches any characters except ``/`` (a single path segment).
  - ``?``     matches any single character except ``/``.
  - ``**``    matches zero or more path segments (any characters including ``/``).
  - ``{a,b}`` expands alternatives.
  - ``@(a|b)``, ``?(a|b)``, ``*(a|b)``, ``+(a|b)``, ``!(a|b)`` extglobs are
    supported within path segments.

Because the whole path is matched, a bare ``*.kt`` matches only a repo-root file;
use ``**/*.kt`` to match at any depth. ``**`` matching zero segments means
``**/src/test/**`` also matches a root-level ``src/test/...`` path.
"""

from __future__ import annotations

import logging
from typing import Any, Iterable

from wcmatch import glob as wcglob

logger = logging.getLogger(__name__)

GLOB_FLAGS = (
    wcglob.GLOBSTAR | wcglob.EXTGLOB | wcglob.BRACE | wcglob.DOTGLOB | wcglob.FORCEUNIX
)


def compile_glob(pattern: str) -> Any:
    """Compile a path-aware minimatch-style glob for repeated matching."""
    return wcglob.compile(pattern, flags=GLOB_FLAGS)


def compile_globs(patterns: Iterable[str], source: object) -> list[Any]:
    """Compile every glob in ``patterns``, skipping invalid ones with a warning.

    ``source`` is included in the warning to identify what declared the bad
    pattern (a SKILL.md path, a filter key). One malformed glob never invalidates
    the rest of the list.
    """
    compiled: list[Any] = []
    for pattern in patterns:
        try:
            compiled.append(compile_glob(pattern))
        except Exception:
            logger.warning(
                "Skipping invalid glob on %s: %r", source, pattern, exc_info=True
            )
    return compiled
