#!/usr/bin/env python3
"""
post_ai_reviewer_findings.py — post final AI reviewer findings to PR Bot.

Reads the final conflict-stage surviving and filtered finding artifacts, maps
them to the runtime schema enforced by PR Bot's
`POST /external/ai-reviewer/findings` endpoint, and posts them in batches.

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"run_id": "...", "run_mode": "shadow", "sent": N, "batches": B,
     "received": N, "emitted": E, "dropped": D}

Rows from `shadow` skills (`enforcement: shadow` in `metadata.subject-reviewer`,
read from the `--skills-path` manifest) are sent with run_mode `shadow` even in
a production run: those findings are never shown on the PR, so they are
recorded the same way a whole-run `mode: shadow` records its findings ("would
have posted"), and production metrics leave them out.

Exit codes:
    0 — Findings posted successfully, including empty finding sets.
    1 — Missing config, malformed inputs, or API/request failure.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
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

from finding_text import compose_description
from findings_line_range import normalize_comment_line_range
from skill_owner import load_shadow_skills

logger = logging.getLogger(__name__)

API_PATH = "/external/ai-reviewer/findings"
MAX_FINDINGS_PER_REQUEST = 500
MAX_DATA_BYTES = 256 * 1024
HTTP_TIMEOUT_SECONDS = 30
PR_BOT_API_KEY_ENV = "PR_BOT_API_KEY"  # nosec B105

RunMode = Literal["shadow", "production"]
PostDecisionReason = Literal[
    "posted",
    "filtered_threshold",
    "filtered_dedup",
    "filtered_grader",
    "conflict_suppressed",
    "filtered_unknown",
]

POST_DECISION_REASONS: set[str] = {
    "posted",
    "filtered_threshold",
    "filtered_dedup",
    "filtered_grader",
    "conflict_suppressed",
    "filtered_unknown",
}
# Bucket for a filtered finding whose upstream `grading_outcome` is missing or
# unrecognized. Telemetry must never drop the batch (and with it the rest of
# the DAG) over a malformed suppression reason, so the row is still sent and
# the raw value is preserved under `data.grading_outcome` for analysis.
UNKNOWN_FILTERED_REASON: PostDecisionReason = "filtered_unknown"
FILTERED_REASONS = POST_DECISION_REASONS - {"posted"}
RUN_MODES: set[str] = {"shadow", "production"}
TRACE_DATA_KEYS = (
    "problem_summary",
    "problem_details",
    "action",
    "triggered_by",
    "debug_reason",
    "grading_outcome",
    "grader_reason",
    "dedup_reason",
    "dedup_canonical_id",
    "contravened_skill_id",
    "skill_contravention_reason",
    "conflict_winner_id",
    "conflict_winner_skill_id",
    "conflict_reason",
    "conflict_annotations",
    # Set only on findings from shared-eng's review engine, which keeps
    # today's run_mode values and is told apart by this key.
    "engine_trace",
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


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_findings(path: Path) -> list[dict[str, Any]]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read findings file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Findings file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Findings file root must be a JSON object: {path}")

    findings = payload.get("findings")
    if not isinstance(findings, list):
        raise ValueError(f"Findings file must contain a `findings` array: {path}")

    normalized: list[dict[str, Any]] = []
    for idx, finding in enumerate(findings):
        if not isinstance(finding, dict):
            raise ValueError(f"Finding at index {idx} must be a JSON object: {path}")
        normalized.append(finding)
    return normalized


def _required_string(finding: dict[str, Any], key: str, source: str) -> str:
    value = finding.get(key)
    if not isinstance(value, str) or not value:
        raise ValueError(f"{source} finding missing non-empty `{key}`")
    return value


def _comment(finding: dict[str, Any], source: str) -> str:
    comment = compose_description(finding)
    if not comment:
        raise ValueError(
            f"{source} finding missing non-empty `problem_summary` or `description`"
        )
    return comment


def _score(finding: dict[str, Any], key: str, source: str) -> float:
    value = finding.get(key)
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ValueError(f"{source} finding `{key}` must be a number in [0, 1]")
    score = float(value)
    if score != score or score < 0.0 or score > 1.0:
        raise ValueError(f"{source} finding `{key}` must be a number in [0, 1]")
    return score


def _score_lenient(finding: dict[str, Any], key: str, source: str) -> float:
    """Return score clamped to [0, 1]; returns 0.0 for non-numeric or NaN values.

    Used for filtered findings whose scores may be malformed (e.g. out-of-range
    confidence written by apply_threshold_filter before the finding was dropped).
    """
    value = finding.get(key)
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return 0.0
    score = float(value)
    if score != score:  # NaN
        return 0.0
    return max(0.0, min(1.0, score))


def _location_fields(finding: dict[str, Any], source: str) -> dict[str, Any]:
    path = finding.get("file_path")
    line_range = finding.get("line_range")
    location: dict[str, Any] = {}

    if path is not None:
        if not isinstance(path, str) or not path:
            raise ValueError(f"{source} finding `file_path` must be a non-empty string")
        location["path"] = path

    if line_range is None:
        return location
    if (
        not isinstance(line_range, list)
        or len(line_range) != 2
        or not all(
            isinstance(line, int) and not isinstance(line, bool) for line in line_range
        )
    ):
        raise ValueError(
            f"{source} finding `line_range` must be [start_line, end_line]"
        )
    if "path" not in location:
        raise ValueError(f"{source} finding `line_range` requires `file_path`")

    start_line, end_line = line_range
    if start_line <= 0:
        raise ValueError(f"{source} finding `start_line` must be positive")
    if end_line < start_line:
        raise ValueError(f"{source} finding `end_line` must be >= `start_line`")

    norm_start, norm_end = normalize_comment_line_range(start_line, end_line)
    location["start_line"] = norm_start
    location["end_line"] = norm_end
    return location


def _trace_data(finding: dict[str, Any]) -> dict[str, Any] | None:
    data = {key: finding[key] for key in TRACE_DATA_KEYS if key in finding}
    if not data:
        return None
    serialized_size = len(json.dumps(data, separators=(",", ":")).encode("utf-8"))
    if serialized_size > MAX_DATA_BYTES:
        raise ValueError(
            f"finding `data` exceeds maximum serialized size of {MAX_DATA_BYTES} bytes"
        )
    return data


def _build_api_finding(
    finding: dict[str, Any],
    *,
    source: str,
    posted: bool,
    post_decision_reason: PostDecisionReason,
    repo: str,
    pr_number: int,
    sha: str,
    run_id: str,
    run_mode: RunMode,
    created_at: str,
    validate_scores: bool = True,
) -> dict[str, Any]:
    score_fn = _score if validate_scores else _score_lenient
    api_finding: dict[str, Any] = {
        "finding_id": _required_string(finding, "id", source),
        "run_id": run_id,
        "run_mode": run_mode,
        "posted": posted,
        "post_decision_reason": post_decision_reason,
        "repo": repo,
        "pr_number": pr_number,
        "sha": sha,
        "source_skill": _required_string(finding, "skill_id", source),
        "comment": _comment(finding, source),
        "confidence": score_fn(finding, "confidence", source),
        "severity": score_fn(finding, "severity", source),
        "created_at": created_at,
    }
    api_finding.update(_location_fields(finding, source))

    data = _trace_data(finding)
    if data is not None:
        api_finding["data"] = data
    return api_finding


def _filtered_reason(finding: dict[str, Any]) -> PostDecisionReason:
    raw_reason = finding.get("grading_outcome")
    if raw_reason == "filtered_skill_contravention":
        # PR Bot/frontend only understand the existing conflict bucket for now.
        return "conflict_suppressed"
    if not isinstance(raw_reason, str) or raw_reason not in FILTERED_REASONS:
        logger.warning(
            "unrecognized grading_outcome %r on filtered finding; recording as %s",
            raw_reason,
            UNKNOWN_FILTERED_REASON,
        )
        return UNKNOWN_FILTERED_REASON
    return raw_reason  # type: ignore[return-value]


def build_api_findings(
    *,
    surviving_findings_path: Path,
    filtered_findings_path: Path,
    repo: str,
    pr_number: int,
    sha: str,
    run_id: str,
    run_mode: RunMode,
    created_at: str,
    shadow_skill_ids: frozenset[str] = frozenset(),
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
        raise ValueError("`run_mode` must be `shadow` or `production`")

    def _row_run_mode(finding: dict[str, Any]) -> RunMode:
        skill_id = finding.get("skill_id")
        if isinstance(skill_id, str) and skill_id.strip() in shadow_skill_ids:
            return "shadow"
        return run_mode

    rows: list[dict[str, Any]] = []
    for finding in _read_findings(surviving_findings_path):
        rows.append(
            _build_api_finding(
                finding,
                source="surviving",
                posted=True,
                post_decision_reason="posted",
                repo=repo,
                pr_number=pr_number,
                sha=sha,
                run_id=run_id,
                run_mode=_row_run_mode(finding),
                created_at=created_at,
            )
        )

    for finding in _read_findings(filtered_findings_path):
        rows.append(
            _build_api_finding(
                finding,
                source="filtered",
                posted=False,
                post_decision_reason=_filtered_reason(finding),
                repo=repo,
                pr_number=pr_number,
                sha=sha,
                run_id=run_id,
                run_mode=_row_run_mode(finding),
                created_at=created_at,
                validate_scores=False,
            )
        )
    return rows


def _chunked_findings(findings: list[dict[str, Any]]) -> list[list[dict[str, Any]]]:
    return [
        findings[start : start + MAX_FINDINGS_PER_REQUEST]
        for start in range(0, len(findings), MAX_FINDINGS_PER_REQUEST)
    ]


def _endpoint(api_base_url: str) -> str:
    return api_base_url.rstrip("/") + API_PATH


def _response_diagnostic(
    payload: bytes,
    *,
    status: int | None,
    content_type: str | None,
) -> str:
    """Format a short, log-safe diagnostic of a non-JSON response.

    Captures status, content-type, byte length, and a printable head so that
    upstream alerts surface *why* the response wasn't parseable instead of a
    bare "not valid JSON". Body preview is truncated and `repr`d to keep
    binary blobs from corrupting logs.
    """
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


def post_findings(
    *,
    findings: list[dict[str, Any]],
    api_base_url: str,
    api_key: str,
    run_id: str,
    run_mode: RunMode,
) -> PostSummary:
    batches = _chunked_findings(findings)
    summary: PostSummary = {
        "run_id": run_id,
        "run_mode": run_mode,
        "sent": len(findings),
        "batches": len(batches),
        "received": 0,
        "emitted": 0,
        "dropped": 0,
    }

    for batch in batches:
        request = urllib.request.Request(
            _endpoint(api_base_url),
            data=json.dumps({"findings": batch}, separators=(",", ":")).encode("utf-8"),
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


def _bool_arg(value: str) -> bool:
    normalized = value.strip().lower()
    if normalized in {"1", "true", "yes", "y"}:
        return True
    if normalized in {"0", "false", "no", "n"}:
        return False
    raise argparse.ArgumentTypeError(f"expected boolean, got {value!r}")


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
        "--surviving-findings",
        required=True,
        type=Path,
        help="Path to conflict/surviving_findings.json.",
    )
    parser.add_argument(
        "--filtered-findings",
        required=True,
        type=Path,
        help="Path to conflict/filtered_findings.json.",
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
        "--shadow-mode",
        default=None,
        type=_bool_arg,
        help="Deprecated: whether this run is shadow mode; use --run-mode instead.",
    )
    parser.add_argument(
        "--run-mode",
        choices=("shadow", "production"),
        default=None,
        help="API run_mode. Posting is orchestrated only for shadow/production modes.",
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
        "--skills-path",
        default=None,
        type=Path,
        help=(
            "Optional path to selected_skills_with_review_sets.json. Rows from "
            "skills it marks `enforcement: shadow` are sent with run_mode shadow."
        ),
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

    if args.run_mode:
        run_mode: RunMode = args.run_mode
    elif args.shadow_mode is not None:
        run_mode = "shadow" if args.shadow_mode else "production"
    else:
        run_mode = "shadow"
    run_id = _resolve_run_id(args.run_id)
    created_at = _resolve_created_at(args.created_at)

    try:
        sha = _resolve_sha(args.sha, args.pr_summary)
        findings = build_api_findings(
            surviving_findings_path=args.surviving_findings,
            filtered_findings_path=args.filtered_findings,
            repo=args.repo,
            pr_number=args.pr_number,
            sha=sha,
            run_id=run_id,
            run_mode=run_mode,
            created_at=created_at,
            shadow_skill_ids=load_shadow_skills(args.skills_path),
        )
        summary = post_findings(
            findings=findings,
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
