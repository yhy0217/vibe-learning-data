#!/usr/bin/env python3
"""
post_acceptance_verdicts.py — post AI-reviewer acceptance verdicts to PR Bot.

Reads the verdict artifacts emitted by the `evaluate-comment-acceptance`
orchestrator (one verdict per actionable AI-reviewer comment), maps each
into the `pr_review_comments` LLM-verdict wire shape, and POSTs them in
batches to PR Bot's `/external/pr-review-comments/verdicts` endpoint.

The endpoint writes one `event_type: "llm_verdict"` row per verdict into
the cross-reviewer `pr_review_comments` Firehose/Snowflake stream — the
same stream that already carries `event_type: "posted"` and
`event_type: "accepted"` rows for these comments. The verdict joins to
the matching `posted` row via `comment_url`, which is GitHub's stable
deep-link to the comment (the canonical join key downstream).

Wire shape per verdict row:

    {
      "repo": "backend",
      "pr_number": 264723,
      "source": "faire-review[bot]",        # comment author login
      "comment_url": "https://github.com/Faire/backend/pull/264723#discussion_r1234567890",
      "path": "src/foo/Bar.kt",             # "" allowed for general PR comments
      "merge_sha": "abcdef1234567890",
      "verdict_accepted": true,
      "verdict_confidence": 0.92,
      "verdict_judge_model": "claude-sonnet-4-6",
      "verdict_judge_extended_thinking": true,
      "verdict_actionable": true,
      "verdict_reasoning": "...",            # short LLM reasoning, <= ~8KB
      "created_at": "2026-05-26T12:00:00Z"   # optional, server stamps if omitted
    }

Posted `faire-review[bot]` comments with a finding-id trailer send both
`comment_url` and `finding_id`. Local faire-review findings (CREV-540,
`source: "faire-review-local"`) have no comment, so their rows carry
`"finding_id": "<uuid>"` without `comment_url`.

`event_type` is NOT sent — the server hard-codes it to `"llm_verdict"`.
`is_ai` is NOT sent — the server computes it via `isReviewAgentUser(source)`.

Same `X-PR-BOT-AUTH-TOKEN` auth, same 500-row / 256 KB batching, same
fail-soft posture on a non-2xx response (the Firehose write is best
effort; orchestration must keep working even if telemetry blips).

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"run_id": "...", "run_mode": "production", "sent": N, "batches": B,
     "received": N, "emitted": E, "dropped": D}

Exit codes:
    0 — Verdicts posted successfully, including empty verdict sets.
    1 — Missing config, malformed inputs, or unrecoverable API/request failure.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import http.client
import json
import logging
import os
import sys
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Literal, TypedDict

logger = logging.getLogger(__name__)

API_PATH = "/external/pr-review-comments/verdicts"
AUTH_HEADER = "X-PR-BOT-AUTH-TOKEN"
MAX_VERDICTS_PER_REQUEST = 500
MAX_DATA_BYTES = 256 * 1024
HTTP_TIMEOUT_SECONDS = 30

RunMode = Literal["shadow", "production"]
RUN_MODES: set[str] = {"shadow", "production"}

# GitHub PR comment URL templates. Inline review-comment threads anchor on
# `#discussion_r<id>`; general (issue-level) PR comments anchor on
# `#issuecomment-<id>`. The `subject_type` field on the filtered comment
# (`"line"` / `"file"` for review comments, `None` for issue comments)
# disambiguates the two. The resulting URL is the canonical join key
# downstream against `pr_review_comments.comment_url`.
_REVIEW_COMMENT_URL_FMT = (
    "https://github.com/Faire/{repo}/pull/{pr_number}#discussion_r{comment_id}"
)
_ISSUE_COMMENT_URL_FMT = (
    "https://github.com/Faire/{repo}/pull/{pr_number}#issuecomment-{comment_id}"
)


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
    # Local-finding rows whose batch PR Bot rejected (CREV-540).
    local_failed: int


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_verdicts(path: Path) -> list[dict[str, Any]]:
    """Read the verdict artifact and return its `verdicts` array."""
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read verdicts file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Verdicts file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Verdicts file root must be a JSON object: {path}")
    verdicts = payload.get("verdicts")
    if not isinstance(verdicts, list):
        raise ValueError(f"Verdicts file must contain a `verdicts` array: {path}")

    normalized: list[dict[str, Any]] = []
    for idx, verdict in enumerate(verdicts):
        if not isinstance(verdict, dict):
            raise ValueError(f"Verdict at index {idx} must be a JSON object: {path}")
        normalized.append(verdict)
    return normalized


def _required_str(verdict: dict[str, Any], key: str) -> str:
    value = verdict.get(key)
    if not isinstance(value, str) or not value:
        raise ValueError(f"verdict missing non-empty `{key}`")
    return value


def _required_bool(verdict: dict[str, Any], key: str) -> bool:
    value = verdict.get(key)
    if not isinstance(value, bool):
        raise ValueError(f"verdict `{key}` must be a boolean")
    return value


def _confidence(verdict: dict[str, Any]) -> float:
    value = verdict.get("confidence")
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ValueError("verdict `confidence` must be a number in [0, 1]")
    score = float(value)
    if score != score or score < 0.0 or score > 1.0:
        raise ValueError("verdict `confidence` must be a number in [0, 1]")
    return score


def _path_field(verdict: dict[str, Any]) -> str:
    """Return the verdict's anchor path, falling back to "" for issue comments.

    Inline review comments carry a path + line; issue-level (general PR)
    comments do not. The wire schema requires `path` as a string, so we
    emit "" for general comments — the server treats empty `path` as a
    PR-level anchor.
    """
    path = verdict.get("path")
    if path is None:
        return ""
    if not isinstance(path, str):
        raise ValueError("verdict `path` must be a string or null")
    return path


def _comment_url(
    verdict: dict[str, Any],
    *,
    repo: str,
    pr_number: int,
) -> str:
    """Build the canonical GitHub comment URL for the verdict's anchor.

    Inline review comments (subject_type "line"/"file") deep-link via
    `#discussion_r<id>`; general PR comments (subject_type is None) deep-link
    via `#issuecomment-<id>`. The resulting URL is the join key into the
    `pr_review_comments` stream that already carries the `posted` row for
    this comment.
    """
    comment_id = verdict.get("comment_id")
    if isinstance(comment_id, bool) or not isinstance(comment_id, int):
        raise ValueError("verdict `comment_id` must be an integer")

    subject_type = verdict.get("subject_type")
    if subject_type is None:
        template = _ISSUE_COMMENT_URL_FMT
    elif subject_type in ("line", "file"):
        template = _REVIEW_COMMENT_URL_FMT
    else:
        raise ValueError(
            "verdict `subject_type` must be `line`, `file`, or null; "
            f"got {subject_type!r}"
        )
    return template.format(repo=repo, pr_number=pr_number, comment_id=comment_id)


def _join_key(
    verdict: dict[str, Any],
    *,
    repo: str,
    pr_number: int,
) -> dict[str, str]:
    """Return the key(s) that join the verdict row to its comment and finding.

    PR comments always emit `comment_url`, and also emit `finding_id` when
    the comment carried a faire-review finding-id trailer. Local faire-review
    findings (CREV-540) have no GitHub comment (`comment_id` is None), so
    they emit `finding_id` alone.
    """
    keys: dict[str, str] = {}
    comment_id = verdict.get("comment_id")
    finding_id = verdict.get("finding_id")

    if comment_id is not None or finding_id is None:
        keys["comment_url"] = _comment_url(verdict, repo=repo, pr_number=pr_number)

    if finding_id is not None:
        if not isinstance(finding_id, str) or not finding_id:
            raise ValueError("verdict `finding_id` must be a non-empty string")
        keys["finding_id"] = finding_id

    return keys


def _build_verdict_row(
    verdict: dict[str, Any],
    *,
    repo: str,
    pr_number: int,
    merge_sha: str,
    created_at: str,
) -> dict[str, Any]:
    """Map one orchestrator verdict into the `pr_review_comments` wire shape."""
    row: dict[str, Any] = {
        "repo": repo,
        "pr_number": pr_number,
        "source": _required_str(verdict, "comment_author"),
        **_join_key(verdict, repo=repo, pr_number=pr_number),
        "path": _path_field(verdict),
        "merge_sha": merge_sha,
        "verdict_accepted": _required_bool(verdict, "accepted"),
        "verdict_confidence": _confidence(verdict),
        "verdict_judge_model": _required_str(verdict, "judge_model"),
        "verdict_judge_extended_thinking": _required_bool(
            verdict, "judge_extended_thinking"
        ),
        # Both actionable and non-actionable comments are now posted so the
        # classifier's output is auditable and the actionable/total split is
        # queryable. Non-actionable rows carry verdict_actionable=false and no
        # acceptance signal (accepted=false, addressed_level absent).
        "verdict_actionable": bool(verdict.get("actionable", True)),
        "verdict_reasoning": _required_str(verdict, "reasoning"),
        "created_at": created_at,
    }

    # Four-way acceptance granularity (full|partial|none|obsolete). Null for
    # non-actionable rows (no acceptance judgment) and for legacy binary
    # verdicts. Lets the dashboard split full vs partial and exclude `obsolete`
    # from the denominator. `concern_id` is the per-concern dedup key.
    addressed_level = verdict.get("addressed_level")
    if isinstance(addressed_level, str) and addressed_level:
        row["verdict_addressed_level"] = addressed_level
    concern_id = verdict.get("concern_id")
    if concern_id is not None:
        row["concern_id"] = str(concern_id)

    serialized_size = len(json.dumps(row, separators=(",", ":")).encode("utf-8"))
    if serialized_size > MAX_DATA_BYTES:
        raise ValueError(
            f"verdict row exceeds maximum serialized size of {MAX_DATA_BYTES} bytes"
        )

    return row


def build_verdict_rows(
    *,
    verdicts_path: Path,
    repo: str,
    pr_number: int,
    merge_sha: str,
    created_at: str,
) -> list[dict[str, Any]]:
    if not repo:
        raise ValueError("`repo` must be non-empty")
    if pr_number <= 0:
        raise ValueError("`pr_number` must be positive")
    if len(merge_sha) < 7 or len(merge_sha) > 64:
        raise ValueError("`merge_sha` must be 7-64 characters")

    rows: list[dict[str, Any]] = []
    for verdict in _read_verdicts(verdicts_path):
        rows.append(
            _build_verdict_row(
                verdict,
                repo=repo,
                pr_number=pr_number,
                merge_sha=merge_sha,
                created_at=created_at,
            )
        )
    return rows


def _chunked(rows: list[dict[str, Any]]) -> list[list[dict[str, Any]]]:
    """Split rows into request-sized batches.

    Honors both the row-count cap (`MAX_VERDICTS_PER_REQUEST`) and the
    byte-size cap (`MAX_DATA_BYTES`) so a few large reasoning strings
    can't blow past the endpoint's request-size limit.
    """
    if not rows:
        return []
    batches: list[list[dict[str, Any]]] = []
    current: list[dict[str, Any]] = []
    current_size = len('{"verdicts":[]}'.encode("utf-8"))
    for row in rows:
        row_size = len(json.dumps(row, separators=(",", ":")).encode("utf-8"))
        # Account for the comma separator between rows in the JSON array.
        separator_size = 1 if current else 0
        projected = current_size + row_size + separator_size
        if current and (
            len(current) >= MAX_VERDICTS_PER_REQUEST or projected > MAX_DATA_BYTES
        ):
            batches.append(current)
            current = []
            current_size = len('{"verdicts":[]}'.encode("utf-8"))
            separator_size = 0
            projected = current_size + row_size
        current.append(row)
        current_size = projected
    if current:
        batches.append(current)
    return batches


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


def post_verdicts(
    *,
    rows: list[dict[str, Any]],
    api_base_url: str,
    token: str,
    run_id: str,
    run_mode: RunMode,
) -> PostSummary:
    # Local-finding rows (no `comment_url`) go in their own batches, after the
    # comment rows. PR-comment verdicts carrying both `comment_url` and
    # `finding_id` stay in the comment batches; a failed local batch is logged
    # and counted in `local_failed` instead of failing the step.
    comment_rows = [row for row in rows if row.get("comment_url")]
    local_rows = [row for row in rows if not row.get("comment_url")]
    comment_batches = _chunked(comment_rows)
    local_batches = _chunked(local_rows)
    summary: PostSummary = {
        "run_id": run_id,
        "run_mode": run_mode,
        "sent": len(rows),
        "batches": len(comment_batches) + len(local_batches),
        "received": 0,
        "emitted": 0,
        "dropped": 0,
        "local_failed": 0,
    }

    for batch in comment_batches:
        _post_batch(batch, api_base_url=api_base_url, token=token, summary=summary)
    for batch in local_batches:
        try:
            _post_batch(batch, api_base_url=api_base_url, token=token, summary=summary)
        # URLError is an OSError; OSError also covers read timeouts and reset
        # connections, and HTTPException covers IncompleteRead.
        except (OSError, http.client.HTTPException, ValueError) as err:
            logger.warning(
                "Local-finding verdict batch of %d rows failed: %s", len(batch), err
            )
            summary["local_failed"] += len(batch)

    return summary


def _post_batch(
    batch: list[dict[str, Any]],
    *,
    api_base_url: str,
    token: str,
    summary: PostSummary,
) -> None:
    request = urllib.request.Request(
        _endpoint(api_base_url),
        data=json.dumps({"verdicts": batch}, separators=(",", ":")).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            AUTH_HEADER: token,
        },
        method="POST",
    )
    with urllib.request.urlopen(  # nosec B310
        request, timeout=HTTP_TIMEOUT_SECONDS
    ) as response:
        body = response.read()
        response_summary = _parse_response(
            body,
            status=response.status,
            content_type=response.headers.get("Content-Type"),
        )
    summary["received"] += response_summary["received"]
    summary["emitted"] += response_summary["emitted"]
    summary["dropped"] += response_summary["dropped"]


def _positive_int(value: str) -> int:
    """Parse a positive integer, tolerating a whole-number float string.

    The agent runtime declares the profile's `pr_number` input as
    `type: number`, so the live merge-webhook path renders it into this arg
    as `"264804.0"`. A PR number is conceptually a positive integer; accept
    the whole-number float form (matching `_pr_number_arg` in
    resolve_target_id / fetch_pr_metadata / checkout_pr) and reject genuine
    non-integers and non-positive values. Without this, every executor run
    judged the PR successfully and then died at the post step with
    `--pr-number: expected integer, got '<n>.0'`.
    """
    try:
        as_float = float(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if not as_float.is_integer():
        raise argparse.ArgumentTypeError(f"expected a whole number, got {value!r}")
    parsed = int(as_float)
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


def _resolve_merge_sha(cli_sha: str | None, pr_summary_path: Path | None) -> str:
    """Return the merge SHA, preferring the explicit CLI flag.

    Merge-eval invocations pass `--sha <merge_sha>` directly. The
    `--pr-summary` fallback exists so the script stays drop-in compatible
    with the orchestrator's shared `pr_summary.json` artifact when the
    caller hasn't computed the merge SHA upstream.
    """
    if cli_sha:
        return cli_sha
    if pr_summary_path is None:
        raise ValueError("Missing --sha or --pr-summary")

    try:
        payload = json.loads(pr_summary_path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read PR summary file: {pr_summary_path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(
            f"PR summary file is not valid JSON: {pr_summary_path}"
        ) from err

    if not isinstance(payload, dict):
        raise ValueError(f"PR summary root must be a JSON object: {pr_summary_path}")
    head_sha = payload.get("head_sha")
    if not isinstance(head_sha, str) or not head_sha:
        raise ValueError(f"PR summary missing non-empty `head_sha`: {pr_summary_path}")
    return head_sha


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--verdicts",
        required=True,
        type=Path,
        help="Path to the verdicts JSON artifact written by the orchestrator.",
    )
    parser.add_argument("--repo", required=True, help="Repository name.")
    parser.add_argument(
        "--pr-number",
        required=True,
        type=_positive_int,
        help="Pull request number the verdicts belong to.",
    )
    parser.add_argument(
        "--sha",
        default=None,
        help="Merge commit SHA. If omitted, --pr-summary must point to pr_summary.json.",
    )
    parser.add_argument(
        "--pr-summary",
        default=None,
        type=Path,
        help="Path to pr_summary.json, used to resolve head_sha when --sha is omitted.",
    )
    parser.add_argument(
        "--run-mode",
        choices=("shadow", "production"),
        default="production",
        help=(
            "Run mode reported in the stdout summary. Merge-eval verdicts "
            "default to `production` (the live signal that powers acceptance-"
            "rate metrics); use `shadow` for backfills or calibration. The "
            "value is NOT sent on the wire — the server stream is single-mode."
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

    api_base_url = (
        args.api_base_url
        or os.environ.get("PR_BOT_API_BASE_URL")
        or "https://pr-bot-api.faire.team"
    )
    token = os.environ.get("PR_BOT_AUTH_TOKEN")
    if not token:
        logger.error("Missing PR_BOT_AUTH_TOKEN")
        return 1

    run_mode: RunMode = args.run_mode
    run_id = _resolve_run_id(args.run_id)
    created_at = _resolve_created_at(args.created_at)

    try:
        merge_sha = _resolve_merge_sha(args.sha, args.pr_summary)
        rows = build_verdict_rows(
            verdicts_path=args.verdicts,
            repo=args.repo,
            pr_number=args.pr_number,
            merge_sha=merge_sha,
            created_at=created_at,
        )
        summary = post_verdicts(
            rows=rows,
            api_base_url=api_base_url,
            token=token,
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
