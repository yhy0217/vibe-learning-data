"""Shared repo-relative path normalization for the review pipeline.

`filter_generated_files` writes the generated-file list using `normalize_path`,
and `merge_findings` compares finding `file_path`s against that list. Findings can
arrive with unified-diff decorations (a leading `b/`, `./`, or surrounding quotes),
so that comparison uses `normalize_diff_path` to canonicalize them to the same
repo-relative form the list is stored in. Both live here so every consumer agrees.
"""

from __future__ import annotations


def normalize_path(value: str) -> str:
    """Canonical repo-relative path: trim whitespace, POSIX separators.

    For paths that are already repo-relative (changed-file lists, `git check-attr`
    output). Empty-normalized input is falsy.
    """
    return value.strip().replace("\\", "/")


def normalize_diff_path(value: str) -> str:
    """Normalize a path that may carry unified-diff decorations to repo-relative form.

    In addition to `normalize_path`, strips surrounding quotes and a leading `b/`
    (post-image side) or `./`. Use for paths sourced from a diff — e.g. a finding's
    `file_path` — so they match repo-relative entries. This is the canonical diff
    normalization; `diff_changed_lines` delegates to it.
    """
    path = normalize_path(value)
    if len(path) >= 2 and path[0] == path[-1] == '"':
        path = path[1:-1]
    if path.startswith("b/"):
        path = path[2:]
    if path.startswith("./"):
        path = path[2:]
    return path
