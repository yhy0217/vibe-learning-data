#!/usr/bin/env python3
"""Validate and normalize Issue Router target inputs."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import uuid
from collections.abc import Mapping
from pathlib import Path
from typing import Any

WORKFLOW_INPUT_VERSION = 1
REQUEST_TOKEN_RE = re.compile(r"^smrr_[a-z0-9]+$")
TASK_TOKEN_RE = re.compile(r"^smrt_[a-z0-9]+$")


class TargetError(ValueError):
    """Raised when Issue Router target inputs are unsafe."""


def _normalize(value: str | None) -> str | None:
    if value is None:
        return None
    value = value.strip()
    return value or None


def _parse_bool(value: str) -> bool:
    normalized = value.strip().lower()
    if normalized in {"true", "1"}:
        return True
    if normalized in {"false", "0"}:
        return False
    raise argparse.ArgumentTypeError(f"expected true or false, got {value!r}")


def compute_file_sha256(path: Path) -> str:
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    return f"sha256:{digest}"


def _atomic_write_json(path: Path, payload: Mapping[str, Any]) -> None:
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


def build_workflow_input(
    *,
    input_target_type: str,
    input_target_value: str,
    target_slug: str,
    source: str | None,
    repository_override: str | None,
    caller_context: str,
    dry_run: bool,
    samurai_request_token: str | None = None,
    samurai_task_token: str | None = None,
    invocation_scope: str = "",
) -> dict[str, Any]:
    return {
        "version": WORKFLOW_INPUT_VERSION,
        "input_target_type": input_target_type,
        "input_target_value": input_target_value,
        "target_slug": target_slug,
        "source": source,
        "repository_override": repository_override,
        "caller_context": caller_context,
        "samurai_request_token": samurai_request_token,
        "samurai_task_token": samurai_task_token,
        "invocation_scope": invocation_scope,
        "dry_run": dry_run,
    }


def resolve_target(
    *,
    issue_key: str | None,
    project_id: str | None,
    project_name: str | None,
    source: str | None = None,
    repository: str | None = None,
    context: str | None = None,
    samurai_request_token: str | None = None,
    samurai_task_token: str | None = None,
    dry_run: bool = False,
    stored_answers_root: str | Path = ".stored_answers/route-issue",
) -> dict[str, Any]:
    targets = {
        "ISSUE": _normalize(issue_key),
        "PROJECT_ID": _normalize(project_id),
        "PROJECT_NAME": _normalize(project_name),
    }
    selected = [(kind, value) for kind, value in targets.items() if value]
    if len(selected) != 1:
        raise TargetError(
            "Exactly one of issue_key, project_id, or project_name is required."
        )

    kind, value = selected[0]
    if value is None:
        raise TargetError("Selected target unexpectedly has no value.")
    is_project = kind != "ISSUE"
    if is_project and (value.startswith("http://") or value.startswith("https://")):
        raise TargetError(
            "Project URLs are unsupported; use a UUID or exact project name."
        )

    normalized_source = _normalize(source)
    if normalized_source is not None:
        normalized_source = normalized_source.upper()
        if normalized_source not in {"JIRA", "LINEAR"}:
            raise TargetError(f"Unsupported source: {normalized_source!r}")

    slug = re.sub(r"[^A-Za-z0-9._-]+", "-", value).strip("-").lower()
    if not slug:
        raise TargetError("Target identifier cannot produce an empty artifact slug.")
    if slug in {".", ".."}:
        raise TargetError("Target identifier cannot produce an unsafe artifact slug.")

    request_token = _normalize(samurai_request_token)
    task_token = _normalize(samurai_task_token)
    if request_token is not None and not REQUEST_TOKEN_RE.fullmatch(request_token):
        raise TargetError("samurai_request_token has an invalid format.")
    if task_token is not None and not TASK_TOKEN_RE.fullmatch(task_token):
        raise TargetError("samurai_task_token has an invalid format.")
    has_stable_identity = request_token is not None and task_token is not None
    identity = (
        f"{request_token}\0{task_token}" if has_stable_identity else uuid.uuid4().hex
    )
    invocation_scope = hashlib.sha256(identity.encode()).hexdigest()[:16]

    root = Path(stored_answers_root).resolve()
    artifact_root = (root / slug / invocation_scope).resolve()
    workflow_input_path = (artifact_root / "workflow_input.json").resolve()
    if not workflow_input_path.is_relative_to(root):
        raise TargetError("workflow_input path escapes stored_answers root.")

    workflow_input = build_workflow_input(
        input_target_type="PROJECT" if is_project else "ISSUE",
        input_target_value=value,
        target_slug=slug,
        source=normalized_source,
        repository_override=_normalize(repository),
        caller_context=_normalize(context) or "",
        samurai_request_token=request_token,
        samurai_task_token=task_token,
        invocation_scope=invocation_scope,
        dry_run=dry_run,
    )
    try:
        _atomic_write_json(workflow_input_path, workflow_input)
    except OSError as error:
        raise TargetError(f"Unable to write workflow_input.json: {error}") from error

    return {
        "input_target_type": workflow_input["input_target_type"],
        "input_target_value": workflow_input["input_target_value"],
        "target_slug": slug,
        "invocation_scope": invocation_scope,
        "artifact_root": str(artifact_root),
        "has_stable_identity": has_stable_identity,
        "caller_context": workflow_input["caller_context"],
        "repository_override": workflow_input["repository_override"] or "",
        "workflow_input_path": str(workflow_input_path),
        "workflow_input_integrity": compute_file_sha256(workflow_input_path),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--issue-key", default="")
    parser.add_argument("--project-id", default="")
    parser.add_argument("--project-name", default="")
    parser.add_argument("--source", default="")
    parser.add_argument("--repository", default="")
    parser.add_argument("--context", default="")
    parser.add_argument("--samurai-request-token", default="")
    parser.add_argument("--samurai-task-token", default="")
    parser.add_argument("--dry-run", default="false", type=_parse_bool)
    parser.add_argument(
        "--stored-answers-root",
        default=".stored_answers/route-issue",
    )
    args = parser.parse_args(argv)
    try:
        result = resolve_target(
            issue_key=args.issue_key,
            project_id=args.project_id,
            project_name=args.project_name,
            source=args.source or None,
            repository=args.repository,
            context=args.context,
            samurai_request_token=args.samurai_request_token,
            samurai_task_token=args.samurai_task_token,
            dry_run=args.dry_run,
            stored_answers_root=args.stored_answers_root,
        )
    except TargetError as error:
        print(f"Invalid Issue Router target: {error}", file=sys.stderr)
        return 1
    json.dump(result, sys.stdout)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
