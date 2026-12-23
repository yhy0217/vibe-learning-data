"""Skill ownership helpers for Faire Review comment attribution.

Ownership is the skill's `metadata.product_area` (the owning pod). Discovery
and review-set computation stamp it onto each selected-skill entry; comment
posting looks it up by skill id so engineers can route feedback to that pod.

The same manifest carries the skill's top-level `hidden` flag, which
keeps the skill's summary off the PR (see `load_hidden_skills`), and its
`enforcement`, which keeps a `shadow` skill's findings off the PR and out of
approval (see `load_shadow_skills` and `split_shadow_findings`).
"""

from __future__ import annotations

import json
import logging
import re
from pathlib import Path
from typing import Any, Iterator, Mapping

logger = logging.getLogger(__name__)

_SKILL_LIST_KEYS = ("merged_skills", "selected_skills", "skills")
# Characters that could close or break out of a hidden Markdown trailer line
# (`[//]: # (faire-review-product-area: <value>)`) or split lines under
# `str.splitlines()`.
_UNSAFE_PRODUCT_AREA_RE = re.compile(r"[\r\n\v\f\x1c-\x1e\x85\u2028\u2029)]")


def _clean_product_area(raw: Any) -> str | None:
    if not isinstance(raw, str):
        return None
    value = raw.strip()
    if not value:
        return None
    if _UNSAFE_PRODUCT_AREA_RE.search(value):
        logger.warning("ignoring unsafe product_area containing line break or ')'")
        return None
    return value


def extract_product_area(meta: Mapping[str, Any]) -> str | None:
    """Return `metadata.product_area` when it is a safe non-empty string.

    Top-level `product_area` is ignored — Faire skill conventions nest
    ownership under `metadata`, and Faire Review trigger fields live at the
    top level. Wrong types, blank strings, and values containing line breaks or
    `)` (which could inject hidden Markdown trailers) resolve to None.
    """
    metadata = meta.get("metadata")
    if not isinstance(metadata, Mapping):
        return None
    return _clean_product_area(metadata.get("product_area"))


def extract_hidden(meta: Mapping[str, Any]) -> bool:
    """Return True only when the top-level `hidden` is the boolean `true`.

    Strings such as `"true"` do not count, so a malformed value never hides a
    summary by accident.
    """
    return meta.get("hidden") is True


def load_product_areas(path: Path | None) -> dict[str, str]:
    """Map skill id → product_area from a selected-skills manifest.

    Accepts the shapes emitted by `discover_skills`, `merge_skill_selections`,
    and `compute_review_sets` (object with `merged_skills` / `selected_skills`
    / `skills`, or a bare array). Missing files, unreadable files, and
    malformed JSON return an empty map — posting is fail-open so a bad
    manifest never blocks comments.

    Each well-formed entry is keyed by both its `id` and the sanitized
    findings-file stem (`/` → `_`) so lookups work for either.
    """
    product_areas: dict[str, str] = {}
    for skill_id, entry in _manifest_entries(path, "owners"):
        area = _clean_product_area(entry.get("product_area"))
        if area is None:
            continue
        product_areas[skill_id] = area
        product_areas[skill_id.replace("/", "_")] = area
    return product_areas


def load_hidden_skills(path: Path | None) -> frozenset[str]:
    """Ids of the skills whose manifest entry sets `hidden: true`.

    Same manifest shapes, keying (`id` and findings-file stem), and fail-open
    behavior as `load_product_areas`: a missing or malformed manifest returns
    an empty set, so a summary is shown rather than lost.
    """
    hidden: set[str] = set()
    for skill_id, entry in _manifest_entries(path, "hidden-summary flags"):
        if entry.get("hidden") is True:
            hidden.add(skill_id)
            hidden.add(skill_id.replace("/", "_"))
    return frozenset(hidden)


def load_skill_paths(path: Path | None) -> dict[str, str]:
    """Map skill id → its SKILL.md path as the manifest records it.

    Same manifest shapes, keying (`id` and findings-file stem), and fail-open
    behavior as `load_product_areas`.
    """
    paths: dict[str, str] = {}
    for skill_id, entry in _manifest_entries(path, "skill links"):
        skill_path = entry.get("path")
        if isinstance(skill_path, str) and skill_path.strip():
            paths[skill_id] = skill_path.strip()
            paths[skill_id.replace("/", "_")] = skill_path.strip()
    return paths


def load_shadow_skills(path: Path | None) -> frozenset[str]:
    """Ids of the skills whose manifest entry sets `enforcement: "shadow"`.

    `compute_review_sets` stamps `enforcement` from the trusted SKILL.md. Same
    manifest shapes and keying (`id` and findings-file stem) as
    `load_product_areas`. Fail-open like the rest of this module: a missing or
    malformed manifest returns an empty set, so findings are treated as `gate`
    and shown rather than silently dropped.
    """
    shadow: set[str] = set()
    for skill_id, entry in _manifest_entries(path, "shadow enforcement"):
        if entry.get("enforcement") == "shadow":
            shadow.add(skill_id)
            shadow.add(skill_id.replace("/", "_"))
    return frozenset(shadow)


def split_shadow_findings(
    findings: list[dict[str, Any]], shadow_skill_ids: frozenset[str]
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """Split findings into `(gate, shadow)` by the producing skill's id.

    A finding without a usable `skill_id` counts as `gate`, so it is shown.
    Input order is kept in both lists.
    """
    gate: list[dict[str, Any]] = []
    shadow: list[dict[str, Any]] = []
    for finding in findings:
        skill_id = finding.get("skill_id") if isinstance(finding, dict) else None
        if isinstance(skill_id, str) and skill_id.strip() in shadow_skill_ids:
            shadow.append(finding)
        else:
            gate.append(finding)
    return gate, shadow


def lookup_product_area(skill_id: str, product_areas: Mapping[str, str]) -> str | None:
    """Resolve a skill id (or findings-file stem) to a product_area."""
    if not skill_id:
        return None
    area = product_areas.get(skill_id)
    if area:
        return area
    return product_areas.get(skill_id.replace("/", "_"))


def _manifest_entries(
    path: Path | None, omitted: str
) -> Iterator[tuple[str, Mapping[str, Any]]]:
    """Yield `(normalized skill id, entry)` for each well-formed manifest entry.

    `omitted` names what is left out when the manifest cannot be read, for the
    warning.
    """
    if path is None:
        return
    if not path.is_file():
        logger.warning("Skills manifest is not a file; omitting %s: %s", omitted, path)
        return
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError:
        logger.warning(
            "Failed to read skills manifest; omitting %s: %s",
            omitted,
            path,
            exc_info=True,
        )
        return
    except json.JSONDecodeError:
        logger.warning(
            "Skills manifest is not valid JSON; omitting %s: %s",
            omitted,
            path,
            exc_info=True,
        )
        return

    for entry in _skill_entries(payload):
        if not isinstance(entry, dict):
            continue
        skill_id = entry.get("id")
        if not isinstance(skill_id, str) or not skill_id.strip():
            continue
        yield skill_id.strip(), entry


def _skill_entries(payload: Any) -> list[Any]:
    if isinstance(payload, list):
        return payload
    if isinstance(payload, dict):
        for key in _SKILL_LIST_KEYS:
            entries = payload.get(key)
            if isinstance(entries, list):
                return entries
    return []
