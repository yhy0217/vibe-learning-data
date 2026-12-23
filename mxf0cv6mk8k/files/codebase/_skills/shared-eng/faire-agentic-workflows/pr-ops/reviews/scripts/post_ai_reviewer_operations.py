#!/usr/bin/env python3
"""
post_ai_reviewer_operations.py — post per-operation telemetry to PR Bot.

Reads the operations dump emitted by `faire-agent execute-profile --output`
(specifically the top-level `operations` dict, keyed by `operation_id`),
flattens it into one row per DAG operation plus one row per fan-out
iteration, and posts the rows to PR Bot's
`POST /external/ai-reviewer/operations` endpoint in batches.

Skill-level metadata (skill_id / skill_path / skill_review_model /
skill_triggered_by) is populated only for the `perform_reviews` operation's
iterations, by index-aligning the operation's `iterations[]` list with the
`merged_skills[]` list from `selected_skills_merged.json` (which the
orchestrator writes during `merge_skill_selections`). Index-alignment
matches the runner's contract: parallel-fan-out iterations are emitted in
input order under the same `for_var`, so iterations[i] corresponds to
items[i].

Outcome fields (every operation and iteration row carries these):

    - `success` — whether that DAG op or fan-out child completed without
      error (boolean on all rows).
    - `skipped` / `skip_reason` — optional; ops skipped by `when:` still
      emit a row so analysts can see what did not run.
    - Fan-out parents additionally carry `iteration_count`,
      `successful_iterations`, and `failed_iterations`. The ai-executor
      dump's `successful` / `failed` keys are iteration *counts*, not
      synonyms for operation-level `success`.

`input_tokens`, `output_tokens`, and `cached_input_tokens` are first-class
fields; reserved keys are not duplicated in `data`.

PR Bot rejects the whole request when one row's `data` serializes to more
than 256 KiB, so an oversized `data` is shrunk instead of failing the run.
The largest top-level values are zlib-compressed first, each replaced by
`{"zlib_base64": ..., "format": "text" | "json", "bytes": N}`. Snowflake reads
one back with:

    decompress_string(base64_decode_binary(data:<key>:zlib_base64::string), 'ZLIB')

Only if compression is not enough is a value replaced by
`{"omitted": true, "bytes": N, "sha256": ...}`, largest first, so the
row's other fields still land.

A JSON summary is printed to stdout for orchestrator-output wiring:

    {"run_id": "...", "run_mode": "shadow", "sent": N, "batches": B,
     "received": N, "emitted": E, "dropped": D}

Exit codes:
    0 — Rows posted successfully (including empty operation sets — the
        orchestrator may invoke this script after a hard pre-DAG failure).
    1 — Missing config, malformed inputs, or API/request failure.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import logging
import math
import os
import sys
import urllib.error
import urllib.request
import uuid
import zlib
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Literal, TypedDict, get_args

logger = logging.getLogger(__name__)

API_PATH = "/external/ai-reviewer/operations"
MAX_ROWS_PER_REQUEST = 500
MAX_DATA_BYTES = 256 * 1024
HTTP_TIMEOUT_SECONDS = 30
PR_BOT_API_KEY_ENV = "PR_BOT_API_KEY"  # nosec B105

# The orchestrator op_id that fans out one iteration per skill — we resolve
# skill-level metadata for these iteration rows by index-aligning with
# `selected_skills_merged.json`. Other fan-out ops (`grade_finding`, future
# loops) emit iteration rows without skill_* fields.
PERFORM_REVIEWS_OP_ID = "perform_reviews"

# Top-level operation keys consumed by the row builder. Anything else under
# `operations[op_id]` rides through as part of the row's `data` blob so we
# don't lose forward-compat metadata (e.g. extracted outputs, future runner
# fields). Keep this list in lockstep with `OperationResult.to_dict()` in
# ai-executor's `profiles/workflow_state.py`.
OPERATION_RESULT_RESERVED_KEYS = frozenset(
    {
        "success",
        "skipped",
        "skip_reason",
        "error",
        "duration_ms",
        "total_cost_usd",
        "input_tokens",
        "cached_input_tokens",
        "output_tokens",
        "iteration_count",
        "iterations",
        "successful",  # Fan-out only: count of iterations with success=True
        "failed",  # Fan-out only: count of iterations with success=False
        "verification_attempts",
        "content",
        "operation_id",
    }
)

# Same logic for iteration rows, minus the fan-out-specific fields.
ITERATION_RESULT_RESERVED_KEYS = frozenset(
    {
        "success",
        "skipped",
        "skip_reason",
        "error",
        "duration_ms",
        "total_cost_usd",
        "input_tokens",
        "cached_input_tokens",
        "output_tokens",
        "verification_attempts",
        "content",
        "operation_id",
    }
)

RunMode = Literal["shadow", "production", "swarm"]
RUN_MODES = frozenset(get_args(RunMode))


class APIResponseSummary(TypedDict):
    received: int
    emitted: int
    dropped: int


class PostSummary(TypedDict):
    run_id: str
    run_mode: RunMode
    sent: int
    batches: int
    received: int
    emitted: int
    dropped: int


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_json_object(path: Path, label: str) -> dict[str, Any]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read {label} file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"{label} file is not valid JSON: {path}") from err
    if not isinstance(payload, dict):
        raise ValueError(f"{label} file root must be a JSON object: {path}")
    return payload


def _read_operations(path: Path) -> dict[str, dict[str, Any]]:
    """Read the `operations` dict from a `--output operations.json` dump.

    Returns an empty dict (not an error) when the file exists but predates
    the ai-executor PR that started writing the `operations` key — that
    keeps `post_ai_reviewer_operations.py` graceful during the rollout window
    where launchers and ai-executor releases land at different times.
    """
    payload = _read_json_object(path, "operations")
    operations = payload.get("operations")
    if operations is None:
        logger.warning(
            "Operations dump is missing top-level `operations` key — likely "
            "an older ai-executor build. Emitting zero rows."
        )
        return {}
    if not isinstance(operations, dict):
        raise ValueError(f"Operations dump `operations` must be a JSON object: {path}")
    normalized: dict[str, dict[str, Any]] = {}
    for op_id, op_result in operations.items():
        if not isinstance(op_id, str) or not op_id:
            raise ValueError(f"Operations dump has non-string op_id key: {op_id!r}")
        if not isinstance(op_result, dict):
            raise ValueError(
                f"Operations dump entry for {op_id!r} must be a JSON object"
            )
        normalized[op_id] = op_result
    return normalized


def _read_merged_skills(path: Path | None) -> list[dict[str, Any]]:
    """Read `merged_skills` from `selected_skills_merged.json`.

    Returns an empty list when path is None (caller decides whether that's
    an error based on whether `perform_reviews` produced iterations).
    """
    if path is None:
        return []
    payload = _read_json_object(path, "merged-skills")
    skills = payload.get("merged_skills")
    if not isinstance(skills, list):
        raise ValueError(f"`merged_skills` must be an array in: {path}")
    normalized: list[dict[str, Any]] = []
    for idx, skill in enumerate(skills):
        if not isinstance(skill, dict):
            raise ValueError(f"`merged_skills[{idx}]` must be a JSON object in: {path}")
        normalized.append(skill)
    return normalized


def _finite_float(value: Any, *, field_label: str) -> float:
    """Coerce to float and reject NaN/Infinity (non-standard JSON)."""
    try:
        coerced = float(value)
    except (TypeError, ValueError) as err:
        raise ValueError(f"{field_label} must be numeric, got {value!r}") from err
    if not math.isfinite(coerced):
        raise ValueError(f"{field_label} must be a finite number, got {value!r}")
    return coerced


def _json_dumps_strict(payload: Any) -> str:
    """Serialize JSON for HTTP bodies, rejecting NaN/Infinity tokens."""
    try:
        return json.dumps(payload, separators=(",", ":"), allow_nan=False)
    except ValueError as err:
        raise ValueError(
            "Telemetry payload contains non-finite numeric values"
        ) from err


def _truncate_for_column(text: str | None, *, max_chars: int) -> str | None:
    """Truncate a long string for VARCHAR columns, preserving original in `data`.

    The Snowflake schema reserves the full error/skip_reason text for the
    VARIANT `data` blob; the dedicated VARCHAR columns are truncated to
    keep query response sizes predictable.
    """
    if text is None:
        return None
    if len(text) <= max_chars:
        return text
    return text[: max_chars - 1] + "…"


def _attach_diagnostic_fields_to_data(
    extras: dict[str, Any], source: dict[str, Any]
) -> dict[str, Any]:
    """Copy full `error` / `skip_reason` into `data` after column truncation.

    These keys are reserved for top-level VARCHAR columns (truncated for
    query size). The VARIANT `data` blob keeps the runner's full strings
    for debugging and Snowflake analysis.
    """
    data = dict(extras)
    if source.get("error") is not None:
        data["error"] = str(source["error"])
    if source.get("skip_reason") is not None:
        data["skip_reason"] = str(source["skip_reason"])
    return data


def _serialized_size(payload: Any) -> int:
    return len(_json_dumps_strict(payload).encode("utf-8"))


def _value_bytes(value: Any) -> tuple[bytes, str]:
    if isinstance(value, str):
        # `replace` keeps lone surrogates (valid in `json.dumps` input) from raising.
        return value.encode("utf-8", errors="replace"), "text"
    return _json_dumps_strict(value).encode("utf-8"), "json"


def _compressed_value(value: Any) -> dict[str, Any]:
    raw, value_format = _value_bytes(value)
    return {
        "zlib_base64": base64.b64encode(zlib.compress(raw, 9)).decode("ascii"),
        "format": value_format,
        "bytes": len(raw),
    }


def _omitted_value(value: Any) -> dict[str, Any]:
    raw, _ = _value_bytes(value)
    return {
        "omitted": True,
        "bytes": len(raw),
        "sha256": hashlib.sha256(raw).hexdigest(),
    }


def _fit_data_blob(data: dict[str, Any], *, row_label: str) -> dict[str, Any]:
    """Shrink `data` under `MAX_DATA_BYTES` by compressing, then omitting, values."""
    original_size = _serialized_size(data)
    if original_size <= MAX_DATA_BYTES:
        return data

    fitted = dict(data)
    for shrink in (_compressed_value, _omitted_value):
        # Sorted per pass: the omit pass ranks values by their compressed size.
        largest_first = sorted(
            fitted, key=lambda key: _serialized_size(fitted[key]), reverse=True
        )
        for key in largest_first:
            stub = shrink(data[key])
            if _serialized_size(stub) >= _serialized_size(fitted[key]):
                continue
            fitted[key] = stub
            if _serialized_size(fitted) <= MAX_DATA_BYTES:
                logger.warning(
                    "%s: `data` was %d bytes, over the %d-byte cap; "
                    "%s values to fit (last key: %s)",
                    row_label,
                    original_size,
                    MAX_DATA_BYTES,
                    "compressed" if shrink is _compressed_value else "omitted",
                    key,
                )
                return fitted
    # Every value is now a stub (under 200 bytes) or smaller than one, so only
    # thousands of keys could still exceed the cap.
    raise ValueError(
        f"{row_label}: `data` has too many keys to fit {MAX_DATA_BYTES} bytes"
    )


def _serialize_data_blob(
    extras: dict[str, Any], *, row_label: str
) -> dict[str, Any] | None:
    """Drop empty, validate JSON, and fit under PR Bot's size cap.

    Returns None when there's nothing to send so the row's `data` field
    becomes NULL in Snowflake (cleaner than `{}`).
    """
    if not extras:
        return None
    # json.dumps will raise on non-serializable values — let it; producer
    # ships only ai-executor-emitted dicts which round-trip clean. Any
    # exception here surfaces as a `_build_*_row` error so the operator
    # sees the offending op rather than a silent drop.
    return _fit_data_blob(extras, row_label=row_label)


def _build_operation_row(
    op_id: str,
    op_result: dict[str, Any],
    *,
    repo: str,
    pr_number: int,
    sha: str,
    run_id: str,
    run_mode: RunMode,
    created_at: str,
) -> dict[str, Any]:
    has_iterations = isinstance(op_result.get("iterations"), list)
    extras = {
        key: value
        for key, value in op_result.items()
        if key not in OPERATION_RESULT_RESERVED_KEYS
    }
    row: dict[str, Any] = {
        "run_id": run_id,
        "run_mode": run_mode,
        "repo": repo,
        "pr_number": pr_number,
        "sha": sha,
        "created_at": created_at,
        "row_type": "operation",
        "operation_id": op_id,
        "success": bool(op_result.get("success", False)),
    }

    if "skipped" in op_result and op_result["skipped"] is not None:
        row["skipped"] = bool(op_result["skipped"])
    if "skip_reason" in op_result and op_result["skip_reason"] is not None:
        row["skip_reason"] = _truncate_for_column(
            str(op_result["skip_reason"]), max_chars=256
        )
    if "error" in op_result and op_result["error"] is not None:
        row["error"] = _truncate_for_column(str(op_result["error"]), max_chars=4096)
    if "duration_ms" in op_result and op_result["duration_ms"] is not None:
        row["duration_ms"] = int(op_result["duration_ms"])
    if "total_cost_usd" in op_result and op_result["total_cost_usd"] is not None:
        row["total_cost_usd"] = _finite_float(
            op_result["total_cost_usd"], field_label=f"{op_id}.total_cost_usd"
        )
    if "input_tokens" in op_result and op_result["input_tokens"] is not None:
        row["input_tokens"] = int(op_result["input_tokens"])
    if (
        "cached_input_tokens" in op_result
        and op_result["cached_input_tokens"] is not None
    ):
        row["cached_input_tokens"] = int(op_result["cached_input_tokens"])
    if "output_tokens" in op_result and op_result["output_tokens"] is not None:
        row["output_tokens"] = int(op_result["output_tokens"])

    # Fan-out parents only: aggregate how many child iterations succeeded vs
    # failed. Non-fan-out ops omit these columns (NULL in Snowflake) so the
    # analyst contract `WHERE row_type='iteration' OR iteration_count IS NULL`
    # avoids double-counting parent total_cost_usd. Operation-level `success`
    # (set above) is independent — a parent can be success=False while some
    # iterations succeeded, or success=True with partial iteration failures.
    if has_iterations:
        iterations = op_result["iterations"]
        row["iteration_count"] = int(op_result.get("iteration_count", len(iterations)))

        successful_iteration_count = op_result.get("successful")
        if successful_iteration_count is None:
            successful_iteration_count = sum(
                1 for it in iterations if it.get("success")
            )
        row["successful_iterations"] = int(successful_iteration_count)

        failed_iteration_count = op_result.get("failed")
        if failed_iteration_count is None:
            failed_iteration_count = max(
                0, row["iteration_count"] - row["successful_iterations"]
            )
        row["failed_iterations"] = int(failed_iteration_count)

    data = _serialize_data_blob(
        _attach_diagnostic_fields_to_data(extras, op_result), row_label=op_id
    )
    if data is not None:
        row["data"] = data
    return row


def _build_iteration_row(
    iteration: dict[str, Any],
    *,
    parent_op_id: str,
    iteration_index: int,
    skill: dict[str, Any] | None,
    repo: str,
    pr_number: int,
    sha: str,
    run_id: str,
    run_mode: RunMode,
    created_at: str,
) -> dict[str, Any]:
    extras = {
        key: value
        for key, value in iteration.items()
        if key not in ITERATION_RESULT_RESERVED_KEYS
    }
    row: dict[str, Any] = {
        "run_id": run_id,
        "run_mode": run_mode,
        "repo": repo,
        "pr_number": pr_number,
        "sha": sha,
        "created_at": created_at,
        "row_type": "iteration",
        "operation_id": iteration.get("operation_id")
        or f"{parent_op_id}[{iteration_index}]",
        "parent_operation_id": parent_op_id,
        "iteration_index": iteration_index,
        "success": bool(iteration.get("success", False)),
    }

    if "skipped" in iteration and iteration["skipped"] is not None:
        row["skipped"] = bool(iteration["skipped"])
    if "skip_reason" in iteration and iteration["skip_reason"] is not None:
        row["skip_reason"] = _truncate_for_column(
            str(iteration["skip_reason"]), max_chars=256
        )
    if "error" in iteration and iteration["error"] is not None:
        row["error"] = _truncate_for_column(str(iteration["error"]), max_chars=4096)
    if "duration_ms" in iteration and iteration["duration_ms"] is not None:
        row["duration_ms"] = int(iteration["duration_ms"])
    if "total_cost_usd" in iteration and iteration["total_cost_usd"] is not None:
        iteration_id = (
            iteration.get("operation_id") or f"{parent_op_id}[{iteration_index}]"
        )
        row["total_cost_usd"] = _finite_float(
            iteration["total_cost_usd"],
            field_label=f"{iteration_id}.total_cost_usd",
        )
    if "input_tokens" in iteration and iteration["input_tokens"] is not None:
        row["input_tokens"] = int(iteration["input_tokens"])
    if (
        "cached_input_tokens" in iteration
        and iteration["cached_input_tokens"] is not None
    ):
        row["cached_input_tokens"] = int(iteration["cached_input_tokens"])
    if "output_tokens" in iteration and iteration["output_tokens"] is not None:
        row["output_tokens"] = int(iteration["output_tokens"])

    # Skill metadata is populated only for `perform_reviews` iterations.
    if skill is not None:
        if isinstance(skill.get("id"), str):
            row["skill_id"] = skill["id"]
        if isinstance(skill.get("path"), str):
            row["skill_path"] = skill["path"]
        review_model = skill.get("review_model")
        if isinstance(review_model, str):
            row["skill_review_model"] = review_model
        triggered_by = skill.get("triggered_by")
        if isinstance(triggered_by, list):
            row["skill_triggered_by"] = json.dumps(triggered_by, separators=(",", ":"))

    data = _serialize_data_blob(
        _attach_diagnostic_fields_to_data(extras, iteration),
        row_label=row["operation_id"],
    )
    if data is not None:
        row["data"] = data
    return row


def build_api_rows(
    *,
    operations: dict[str, dict[str, Any]],
    merged_skills: list[dict[str, Any]],
    repo: str,
    pr_number: int,
    sha: str,
    run_id: str,
    run_mode: RunMode,
    created_at: str,
) -> list[dict[str, Any]]:
    if not repo:
        raise ValueError("`repo` must be non-empty")
    if pr_number <= 0:
        raise ValueError("`pr_number` must be positive")
    if len(sha) < 7 or len(sha) > 64:
        raise ValueError("`sha` must be 7-64 characters")
    if not run_id:
        raise ValueError("`run_id` must be non-empty")
    if run_mode not in RUN_MODES:
        allowed = ", ".join(f"`{mode}`" for mode in sorted(RUN_MODES))
        raise ValueError(f"`run_mode` must be one of {allowed}")

    rows: list[dict[str, Any]] = []
    for op_id, op_result in operations.items():
        rows.append(
            _build_operation_row(
                op_id,
                op_result,
                repo=repo,
                pr_number=pr_number,
                sha=sha,
                run_id=run_id,
                run_mode=run_mode,
                created_at=created_at,
            )
        )

        iterations = op_result.get("iterations")
        if not isinstance(iterations, list) or not iterations:
            continue

        skills_for_op: list[dict[str, Any] | None]
        if op_id == PERFORM_REVIEWS_OP_ID:
            if len(merged_skills) != len(iterations):
                # Strict alignment is the whole point of skill metadata —
                # mismatched lengths means we'd silently mis-attribute cost
                # to the wrong skill. Surface as an error so the operator
                # sees that the orchestrator's two artifacts disagree.
                raise ValueError(
                    f"`{PERFORM_REVIEWS_OP_ID}` produced {len(iterations)} "
                    f"iterations but `merged_skills` has {len(merged_skills)} "
                    f"entries; cannot index-align skill metadata"
                )
            skills_for_op = list(merged_skills)
        else:
            skills_for_op = [None] * len(iterations)

        for idx, iteration in enumerate(iterations):
            if not isinstance(iteration, dict):
                raise ValueError(f"`{op_id}.iterations[{idx}]` must be a JSON object")
            rows.append(
                _build_iteration_row(
                    iteration,
                    parent_op_id=op_id,
                    iteration_index=idx,
                    skill=skills_for_op[idx],
                    repo=repo,
                    pr_number=pr_number,
                    sha=sha,
                    run_id=run_id,
                    run_mode=run_mode,
                    created_at=created_at,
                )
            )
    return rows


def _chunked_rows(rows: list[dict[str, Any]]) -> list[list[dict[str, Any]]]:
    return [
        rows[start : start + MAX_ROWS_PER_REQUEST]
        for start in range(0, len(rows), MAX_ROWS_PER_REQUEST)
    ]


def _endpoint(api_base_url: str) -> str:
    return api_base_url.rstrip("/") + API_PATH


def _response_diagnostic(
    payload: bytes,
    *,
    status: int | None,
    content_type: str | None,
) -> str:
    preview_limit = 200
    head = payload[:preview_limit]
    truncated = " …(truncated)" if len(payload) > preview_limit else ""
    return (
        f"status={status} content_type={content_type!r} "
        f"body_len={len(payload)} body_head={head!r}{truncated}"
    )


def _parse_response(
    payload: bytes,
    *,
    status: int | None = None,
    content_type: str | None = None,
) -> APIResponseSummary:
    try:
        parsed = json.loads(payload.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as err:
        diag = _response_diagnostic(payload, status=status, content_type=content_type)
        raise ValueError(f"API response was not valid JSON ({diag})") from err
    if not isinstance(parsed, dict):
        diag = _response_diagnostic(payload, status=status, content_type=content_type)
        raise ValueError(f"API response root must be a JSON object ({diag})")

    summary: APIResponseSummary = {"received": 0, "emitted": 0, "dropped": 0}
    for key in summary:
        value = parsed.get(key)
        if not isinstance(value, int) or isinstance(value, bool) or value < 0:
            raise ValueError(f"API response `{key}` must be a non-negative integer")
        summary[key] = value
    return summary


def post_rows(
    *,
    rows: list[dict[str, Any]],
    api_base_url: str,
    api_key: str,
    run_id: str,
    run_mode: RunMode,
) -> PostSummary:
    batches = _chunked_rows(rows)
    summary: PostSummary = {
        "run_id": run_id,
        "run_mode": run_mode,
        "sent": len(rows),
        "batches": len(batches),
        "received": 0,
        "emitted": 0,
        "dropped": 0,
    }

    for batch in batches:
        request = urllib.request.Request(
            _endpoint(api_base_url),
            data=_json_dumps_strict({"rows": batch}).encode("utf-8"),
            headers={
                "Content-Type": "application/json",
                "Authorization": f"Bearer {api_key}",
            },
            method="POST",
        )
        with urllib.request.urlopen(
            request, timeout=HTTP_TIMEOUT_SECONDS
        ) as response:  # nosec B310
            body = response.read()
            response_summary = _parse_response(
                body,
                status=response.status,
                content_type=response.headers.get("Content-Type"),
            )
        summary["received"] += response_summary["received"]
        summary["emitted"] += response_summary["emitted"]
        summary["dropped"] += response_summary["dropped"]

    return summary


def _positive_int(value: str) -> int:
    try:
        parsed = int(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if parsed <= 0:
        raise argparse.ArgumentTypeError(f"expected positive integer, got {parsed}")
    return parsed


def _resolve_run_id(cli_run_id: str | None) -> str:
    if cli_run_id:
        return cli_run_id
    buildkite_build_id = os.environ.get("BUILDKITE_BUILD_ID")
    if buildkite_build_id:
        return buildkite_build_id
    return str(uuid.uuid4())


def _resolve_created_at(cli_created_at: str | None) -> str:
    if cli_created_at:
        return cli_created_at
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def _resolve_sha(cli_sha: str | None, pr_summary_path: Path | None) -> str:
    if cli_sha:
        return cli_sha
    if pr_summary_path is None:
        raise ValueError("Missing --sha or --pr-summary")

    payload = _read_json_object(pr_summary_path, "PR summary")
    head_sha = payload.get("head_sha")
    if not isinstance(head_sha, str) or not head_sha:
        raise ValueError(f"PR summary missing non-empty `head_sha`: {pr_summary_path}")
    return head_sha


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--operations",
        required=True,
        type=Path,
        help="Path to the operations.json dump from `faire-agent execute-profile --output`.",
    )
    parser.add_argument(
        "--skills-merged",
        default=None,
        type=Path,
        help=(
            "Path to selected_skills_merged.json (written by "
            "`merge_skill_selections`). Required when the run produced "
            "`perform_reviews` iterations; ignored otherwise."
        ),
    )
    parser.add_argument("--repo", required=True, help="Repository name.")
    parser.add_argument(
        "--pr-number",
        required=True,
        type=_positive_int,
        help="Pull request number.",
    )
    parser.add_argument(
        "--sha",
        default=None,
        help="Head commit SHA. If omitted, --pr-summary must point to pr_summary.json.",
    )
    parser.add_argument(
        "--pr-summary",
        default=None,
        type=Path,
        help="Path to pr_summary.json, used to resolve head_sha when --sha is omitted.",
    )
    parser.add_argument(
        "--run-mode",
        choices=get_args(RunMode),
        required=True,
        help=(
            "Orchestrator mode stamped on each row (shadow, production, or swarm). "
            "Posting is skipped for local runs at the launcher layer."
        ),
    )
    parser.add_argument(
        "--api-base-url",
        default=None,
        help="PR Bot base URL. Defaults to PR_BOT_API_BASE_URL.",
    )
    parser.add_argument(
        "--run-id",
        default=None,
        help="Run identifier. Defaults to BUILDKITE_BUILD_ID, then UUID4.",
    )
    parser.add_argument(
        "--created-at",
        default=None,
        help="ISO 8601 timestamp for all emitted rows. Defaults to now.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    api_base_url = args.api_base_url or os.environ.get("PR_BOT_API_BASE_URL")
    api_key = os.environ.get(PR_BOT_API_KEY_ENV)
    if not api_base_url:
        logger.error("Missing PR_BOT_API_BASE_URL or --api-base-url")
        return 1
    if not api_key:
        logger.error(f"Missing {PR_BOT_API_KEY_ENV}")
        return 1

    run_mode: RunMode = args.run_mode
    run_id = _resolve_run_id(args.run_id)
    created_at = _resolve_created_at(args.created_at)

    try:
        sha = _resolve_sha(args.sha, args.pr_summary)
        operations = _read_operations(args.operations)
        merged_skills = _read_merged_skills(args.skills_merged)
        rows = build_api_rows(
            operations=operations,
            merged_skills=merged_skills,
            repo=args.repo,
            pr_number=args.pr_number,
            sha=sha,
            run_id=run_id,
            run_mode=run_mode,
            created_at=created_at,
        )
        summary = post_rows(
            rows=rows,
            api_base_url=api_base_url,
            api_key=api_key,
            run_id=run_id,
            run_mode=run_mode,
        )
    except (OSError, ValueError, urllib.error.URLError, urllib.error.HTTPError) as err:
        logger.error(str(err))
        return 1

    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
