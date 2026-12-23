#!/usr/bin/env python3
"""Shared helpers for route_issue workflow scripts."""

from __future__ import annotations

import json
import os
import re
import sys
import uuid
from collections.abc import Mapping
from pathlib import Path
from typing import Any

REPO_QUESTION_PATTERN = re.compile(r"which repository", re.IGNORECASE)
CONTINUE_QUESTION_PATTERN = re.compile(
    r"continue, be replaced, or stop|approved work continue",
    re.IGNORECASE,
)
# Title bracket tags that ground repository selection. `[FS]` is Faire Source, not frontend.
TITLE_REPO_TAGS: dict[str, str] = {
    "[BE]": "backend",
    "[FE]": "frontend",
    "[iOS]": "ios",
    "[Android]": "android",
    "[Datascience]": "datascience",
}
SOURCE_KINDS = frozenset({"UNTRUSTED_ISSUE", "UNTRUSTED_TOOL", "TRUSTED_CALLER"})
DEFAULT_ISSUE_SOURCE_KIND = "UNTRUSTED_ISSUE"
_PRESERVED_SOURCE_ORDER = (
    "title",
    "description",
    "status",
    "labels",
    "project_summary",
)


def load_json_object(path: Path) -> dict[str, Any]:
    payload = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(payload, dict):
        raise ValueError(f"{path.name} must contain a JSON object")
    return payload


def atomic_write_json(path: Path, payload: Mapping[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temp_path = path.with_name(f".{path.stem}.{os.getpid()}.{uuid.uuid4().hex}.tmp")
    try:
        with temp_path.open("w", encoding="utf-8") as stream:
            json.dump(payload, stream, indent=2)
            stream.write("\n")
        temp_path.replace(path)
    except BaseException:
        if temp_path.exists():
            temp_path.unlink()
        raise


def emit_json(payload: Mapping[str, Any]) -> None:
    json.dump(payload, sys.stdout)
    sys.stdout.write("\n")


def _is_contracted_source(source: Mapping[str, Any]) -> bool:
    return (
        isinstance(source.get("id"), str)
        and bool(source["id"])
        and source.get("kind") in SOURCE_KINDS
        and isinstance(source.get("text"), str)
    )


def _extract_linear_dump_text(
    source: Mapping[str, Any],
) -> tuple[str | None, str | None]:
    """Extract title and description strings from a raw Linear MCP dump object."""
    title: str | None = None
    for key in ("title", "name"):
        value = source.get(key)
        if isinstance(value, str) and value.strip():
            title = value
            break

    description: str | None = None
    for key in ("description", "body", "content"):
        value = source.get(key)
        if isinstance(value, str):
            description = value
            break
    return title, description


def _is_linear_dump_source(source: Mapping[str, Any]) -> bool:
    if source.get("type") in {"linear_issue", "linear_project"}:
        return True
    if source.get("kind") in SOURCE_KINDS:
        return False
    return any(
        key in source for key in ("title", "description", "name", "body", "content")
    )


def _target_name_is_issue_key_only(name: str, target_id: str) -> bool:
    return name.strip().casefold() == target_id.strip().casefold()


def _resolve_title_text(
    *,
    contracted_title_text: str | None,
    extracted_title: str | None,
    target_name: str | None,
    target_id: str,
) -> str | None:
    if isinstance(contracted_title_text, str) and contracted_title_text.strip():
        return contracted_title_text
    for candidate in (extracted_title, target_name):
        if not isinstance(candidate, str) or not candidate.strip():
            continue
        if _target_name_is_issue_key_only(candidate, target_id):
            continue
        return candidate
    return None


def _normalize_project_issues(project_issues: Any) -> list[dict[str, Any]]:
    if not isinstance(project_issues, list):
        return []
    normalized: list[dict[str, Any]] = []
    for entry in project_issues:
        if isinstance(entry, str) and entry.strip():
            normalized.append({"id": entry.strip(), "labels": []})
            continue
        if not isinstance(entry, Mapping):
            continue
        issue = dict(entry)
        labels = issue.get("labels")
        issue["labels"] = labels if isinstance(labels, list) else []
        normalized.append(issue)
    return normalized


def normalize_source_material(source_material: Mapping[str, Any]) -> dict[str, Any]:
    """Rewrite malformed fetch output into the contracted source_material shape."""
    if source_material.get("fetch_complete") is not True:
        return dict(source_material)

    normalized = dict(source_material)
    raw_sources = source_material.get("sources")
    sources = raw_sources if isinstance(raw_sources, list) else []

    contracted_sources: dict[str, dict[str, str]] = {}
    extracted_title: str | None = None
    extracted_description: str | None = None

    for source in sources:
        if not isinstance(source, Mapping):
            continue
        if _is_contracted_source(source):
            source_id = source["id"]
            if source_id not in contracted_sources:
                contracted_sources[source_id] = {
                    "id": source_id,
                    "kind": str(source["kind"]),
                    "text": source["text"],
                }
            continue

        if _is_linear_dump_source(source):
            title, description = _extract_linear_dump_text(source)
            if extracted_title is None and title is not None:
                extracted_title = title
            if extracted_description is None and description is not None:
                extracted_description = description
            continue

        source_id = source.get("id")
        text = source.get("text")
        if source_id in {"title", "description"} and isinstance(text, str):
            contracted_sources[source_id] = {
                "id": source_id,
                "kind": DEFAULT_ISSUE_SOURCE_KIND,
                "text": text,
            }

    target = normalized.get("target")
    target_dict = dict(target) if isinstance(target, Mapping) else {}
    target_id = target_dict.get("id") if isinstance(target_dict.get("id"), str) else ""
    target_name = (
        target_dict.get("name") if isinstance(target_dict.get("name"), str) else ""
    )

    contracted_title_text = None
    if "title" in contracted_sources:
        contracted_title_text = contracted_sources["title"].get("text")

    resolved_title = _resolve_title_text(
        contracted_title_text=contracted_title_text,
        extracted_title=extracted_title,
        target_name=target_name,
        target_id=target_id,
    )
    if resolved_title is not None:
        contracted_sources["title"] = {
            "id": "title",
            "kind": DEFAULT_ISSUE_SOURCE_KIND,
            "text": resolved_title,
        }
    else:
        contracted_sources.pop("title", None)

    if "description" not in contracted_sources:
        contracted_sources["description"] = {
            "id": "description",
            "kind": DEFAULT_ISSUE_SOURCE_KIND,
            "text": extracted_description if extracted_description is not None else "",
        }

    title_text = resolved_title or ""

    ordered_sources: list[dict[str, str]] = []
    for source_id in _PRESERVED_SOURCE_ORDER:
        if source_id in contracted_sources:
            ordered_sources.append(contracted_sources.pop(source_id))

    def _source_sort_key(source_id: str) -> tuple[int, int | str]:
        prefix = "project_issue-"
        if source_id.startswith(prefix):
            suffix = source_id[len(prefix) :]
            if suffix.isdigit():
                return (0, int(suffix))
        if source_id.startswith("comment-"):
            suffix = source_id[len("comment-") :]
            if suffix.isdigit():
                return (1, int(suffix))
        return (2, source_id)

    ordered_sources.extend(
        contracted_sources[source_id]
        for source_id in sorted(contracted_sources, key=_source_sort_key)
    )
    normalized["sources"] = ordered_sources

    if title_text.strip():
        target_name = title_text
    elif not target_name.strip():
        for candidate in (extracted_title, target_id):
            if isinstance(candidate, str) and candidate.strip():
                target_name = candidate
                break
    normalized["target"] = {"id": target_id, "name": target_name}
    normalized.setdefault("version", 1)
    if normalized.get("fetch_complete") is True:
        raw_project_issues = normalized.get("project_issues")
        if not isinstance(raw_project_issues, list):
            raw_project_issues = []
        normalized["project_issues"] = _normalize_project_issues(raw_project_issues)
        normalized.setdefault("labels", [])
    return normalized


def stamp_labels_source(source_material: Mapping[str, Any]) -> dict[str, Any]:
    """Append a labels source when labels are present but the mirror source is missing."""
    merged = dict(source_material)
    labels = source_material.get("labels", [])
    if not isinstance(labels, list):
        return merged
    normalized_labels = [
        label for label in labels if isinstance(label, str) and label.strip()
    ]
    if not normalized_labels:
        return merged
    sources = list(source_material.get("sources") or [])
    if any(
        isinstance(source, Mapping) and source.get("id") == "labels"
        for source in sources
    ):
        return merged
    sources.append(
        {
            "id": "labels",
            "kind": "UNTRUSTED_ISSUE",
            "text": " ".join(normalized_labels),
        }
    )
    merged["sources"] = sources
    return merged


def strip_ungrounded_repo(signals: Mapping[str, Any]) -> dict[str, Any]:
    """Clear repo evidence when repo_quote does not ground the repo value."""
    repo = signals.get("repo")
    if not isinstance(repo, str) or not repo.strip():
        return dict(signals)
    repo_source_id = signals.get("repo_source_id")
    repo_quote = signals.get("repo_quote")
    if not isinstance(repo_source_id, str) or not isinstance(repo_quote, str):
        return dict(signals)
    sources = signals.get("sources")
    if not isinstance(sources, list):
        return dict(signals)
    source_texts = {
        source["id"]: source["text"]
        for source in sources
        if isinstance(source, Mapping)
        and isinstance(source.get("id"), str)
        and isinstance(source.get("text"), str)
    }
    if repo_source_id not in source_texts:
        return dict(signals)
    if repo_quote not in source_texts[repo_source_id]:
        return dict(signals)
    if repo_grounded_in_quote(repo.strip(), repo_quote):
        return dict(signals)
    updated = dict(signals)
    updated["repo"] = None
    updated["repo_source_id"] = None
    updated["repo_quote"] = None
    return updated


def repo_grounded_in_quote(repo: str, repo_quote: str) -> bool:
    """Return whether repo_quote grounds the normalized repo value."""
    normalized_repo = repo.strip().lower()
    if not normalized_repo:
        return False
    lowered_quote = repo_quote.lower()
    whole_token_pattern = rf"(?<![\w:./-]){re.escape(normalized_repo)}(?![\w:./-])"
    if re.search(whole_token_pattern, lowered_quote):
        return True
    # Path segments like Faire/backend#281596: allow / and # as separators, not word chars.
    path_segment_pattern = rf"(^|[^a-z0-9_]){re.escape(normalized_repo)}([^a-z0-9_]|$)"
    if re.search(path_segment_pattern, lowered_quote):
        return True
    for tag, mapped_repo in TITLE_REPO_TAGS.items():
        if mapped_repo == normalized_repo and tag in repo_quote:
            return True
    return False
