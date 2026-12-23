#!/usr/bin/env python3
"""
post_swarm_task.py — queue a Samurai (or Cursor) task for swarm-mode runs.

Reads `conflict/surviving_findings.json` and renders the survivors into a
single markdown prompt body, then routes that prompt to one of two
downstreams depending on whether the PR carries the `cursor` label:

  - PR has the `cursor` label → POST
    `{PR_BOT_API_BASE_URL}/external/cursor/spawn` with
    `Authorization: Bearer $PR_BOT_API_KEY`.

  - PR does not have the `cursor` label → POST
    `{PR_BOT_API_BASE_URL}/external/samurai/append` with
    `Authorization: Bearer $PR_BOT_API_KEY` (from
    `faire mcp api-key --faire-review`). Payload matches pr-bot's
    existing-PR append contract (see
    `packages/autobots/autobots-shared/src/routers/samurai/append.ts`
    in frontend). PR Bot proxies to agent-dojo server-side — do not call
    `agent-dojo.faire.team` directly from CI.

The fork is intentional: the existing codex-review.yml routes cursor
PRs to the Cursor cloud agent and everything else to Samurai, and swarm
mode for the orchestrator is meant to land in the same place from the
PR author's point of view — same downstream agent, same PR association.

Authentication contract:

  - Samurai route requires `PR_BOT_API_KEY` and `PR_BOT_API_BASE_URL`.
    The API key is sent as `Authorization: Bearer …` (provision with
    `faire mcp api-key --faire-review`).
  - Cursor route requires `PR_BOT_API_KEY` and `PR_BOT_API_BASE_URL`.
    The API key is sent as `Authorization: Bearer …`.

Empty-findings short-circuit:

If `conflict/surviving_findings.json` has zero findings, the script
prints a `{"skipped": true, "reason": "no_findings"}` summary and exits
0 without making any API call. Matches the existing GitHub Action's
`if: steps.run_codex.outputs.final-message != ''` guard — there's no
useful Samurai task to queue when the pipeline filtered everything.

Failure posture:

A network failure, non-2xx response, or missing auth env var raises and
this script exits 1. The orchestrator op has `on_error: continue`, so
the DAG keeps running and `post_github_comments` activates as a fallback
(it checks `not post_swarm_task.success` in its `when:` condition and
posts findings as inline review comments instead). This ensures findings
always reach the PR author even when the Samurai/Cursor task cannot be
queued.

Correlation:

The `pr_summary` artifact carries `head_sha`, which is forwarded into
`source_context.sha` with `source_context.triggered_by = faire_review`.
Those fields make Buildkite-queued ADDRESS_REVIEW tasks traceable without
using the spawn-only `client_driven_id` / `idempotence_key` fields.

JSON summary printed to stdout for orchestrator `outputs:` wiring:

    {"target": "samurai" | "cursor",
     "request_token": "...",
     "view_url": "...",
     "skipped": false,
     "task_count": N}

Exit codes:
    0 — Task queued successfully, OR empty findings (skipped).
    1 — Missing inputs, malformed JSON, missing env auth, network error,
        or non-2xx HTTP from the downstream service.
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
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Literal, TypedDict

from finding_text import compose_description
from skill_owner import load_shadow_skills, split_shadow_findings

logger = logging.getLogger(__name__)

# PR Bot external paths — proxied to agent-dojo (Samurai) and Cursor spawn.
# Base URL comes from PR_BOT_API_BASE_URL (defaults to the production pr-bot API host).
PR_BOT_DEFAULT_BASE_URL = "https://pr-bot-api.faire.team"
PR_BOT_SAMURAI_PATH = "/external/samurai/append"
PR_BOT_CURSOR_PATH = "/external/cursor/spawn"

PR_BOT_API_BASE_URL_ENV = "PR_BOT_API_BASE_URL"
PR_BOT_API_KEY_ENV = "PR_BOT_API_KEY"  # nosec B105

# Buildkite identifiers we forward into Samurai's `source_context` so
# downstream observability can trace a queued task back to the build.
# Cursor's API doesn't accept a source_context shape, so it only flows
# into the Samurai payload.
BUILDKITE_BUILD_ID_ENV = "BUILDKITE_BUILD_ID"
BUILDKITE_BUILD_NUMBER_ENV = "BUILDKITE_BUILD_NUMBER"

# Marker the orchestrator stamps onto every queued task so analytics can
# distinguish swarm-mode-orchestrator-queued tasks from codex-review-
# GitHub-Action-queued tasks even though both use `source_type: GITHUB_ACTIONS`.
SOURCE_TRIGGERED_BY = "faire_review"

# Label that flips the cursor-vs-samurai fork. Exact string match
# (case-sensitive) against pr_summary.json's `labels` array — same
# label name the existing codex-review.yml workflow checks via
# `.labels[].name | any(. == "cursor")`.
CURSOR_LABEL = "cursor"

SAMURAI_TASK_TYPE = "ADDRESS_REVIEW"
# `pr-bot@faire.com` is the same source assignee the codex action uses
# (matches `queue_samurai_task.sh`); Samurai treats this as the system
# requester for tasks queued from CI infrastructure.
SAMURAI_ASSIGNEE_EMAIL = "pr-bot@faire.com"
# `GITHUB_ACTIONS` is the source_type the existing GitHub Action sends.
# We keep that value here even though we run in Buildkite — adding a
# Buildkite source_type would require a backend proto change. The
# `triggered_by` marker in source_context disambiguates the caller.
SAMURAI_SOURCE_TYPE = "GITHUB_ACTIONS"

PROMPT_PREAMBLE_TEMPLATE = (
    "The following is an automated AI code review for pull request {pr_url}. "
    "Address the review."
)

HTTP_TIMEOUT_SECONDS = 30
HTTP_ERROR_BODY_LOG_LIMIT = 2000

Target = Literal["samurai", "cursor"]


class Summary(TypedDict):
    target: Target | Literal[""]
    request_token: str
    view_url: str
    skipped: bool
    task_count: int


@dataclass(frozen=True)
class HttpResult:
    status: int
    body: bytes
    reason: str = ""


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _emit_summary(summary: Summary) -> None:
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")


def _read_json(path: Path) -> dict[str, Any]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read {path}: {err}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Invalid JSON in {path}: {err}") from err
    if not isinstance(payload, dict):
        raise ValueError(f"{path} must contain a JSON object at the top level")
    return payload


def _read_findings(path: Path) -> list[dict[str, Any]]:
    payload = _read_json(path)
    findings = payload.get("findings")
    if not isinstance(findings, list):
        raise ValueError(f"{path} must contain a `findings` array")
    normalized: list[dict[str, Any]] = []
    for idx, finding in enumerate(findings):
        if not isinstance(finding, dict):
            raise ValueError(f"finding at index {idx} in {path} is not an object")
        normalized.append(finding)
    return normalized


def _required_string(payload: dict[str, Any], key: str, source: str) -> str:
    value = payload.get(key)
    if not isinstance(value, str) or not value:
        raise ValueError(f"`{key}` is required in {source}")
    return value


def _samurai_repo_from_full_name(head_repo_full_name: str) -> str:
    r"""Convert `Faire/<repo>` (or `<owner>/<repo>` for fork PRs) to the
    UPPER_SNAKE form Samurai's enum expects.

    Mirrors the existing
    `Faire/actions/.github/actions/queue-samurai-task/queue_samurai_task.sh`
    transform:

        SAMURAI_REPO=$(echo "$HEAD_REPO" | sed 's|^Faire/||' \\
            | tr '[:lower:]' '[:upper:]' | tr '-' '_')

    The `^Faire/` strip is mandatory because Samurai's repo enum is
    keyed by the canonical Faire-org repo name; PRs from external forks
    still target a Faire-org repo on the base side, but the codex
    action carries `head.repo.full_name` (which is the fork) into the
    Samurai payload via this same lossy strip — we replicate that
    behaviour byte-for-byte to stay compatible.
    """
    stripped = head_repo_full_name
    faire_prefix = "Faire/"
    if stripped.startswith(faire_prefix):
        stripped = stripped[len(faire_prefix) :]
    elif "/" in stripped:
        # Fork PR: drop the external owner prefix the same way the bash
        # composite does (sed only removes `^Faire/`, but every Faire
        # production repo has its base under Faire/, and the script
        # cannot reach a non-Faire-org base by construction). Leaving
        # an external owner prefix in place would produce e.g.
        # `EXTERNAL-USER_BACKEND` and immediately fail the Samurai
        # repo-enum lookup.
        stripped = stripped.split("/", 1)[1]
    return stripped.upper().replace("-", "_")


def _cursor_repo_from_full_name(head_repo_full_name: str) -> str:
    """Cursor's payload takes the bare repo name (no owner prefix).

    Mirrors `queue_cursor_task.sh`:

        REPO_SHORT=$(echo "$HEAD_REPO" | cut -d'/' -f2)
    """
    if "/" in head_repo_full_name:
        return head_repo_full_name.split("/", 1)[1]
    return head_repo_full_name


def _format_finding_bullet(finding: dict[str, Any]) -> str:
    """Render a single finding as a markdown bullet for the prompt body.

    Format is intentionally compact and machine-friendly:

        - `<file_path>:<line_start>-<line_end>` (severity=<S>): <description>

    The downstream Samurai `address-review` skill expects to find file
    paths and line ranges in inline backticks so it can route directly
    to the cited code without re-parsing the diff. Severity is included
    in plain text (not a P0/P1 prefix like Codex emits) because the
    orchestrator's 0.0–1.0 severity scale doesn't bucket cleanly into
    Codex priorities.
    """
    file_path = finding.get("file_path") or "<unknown>"
    line_range = finding.get("line_range") or [0, 0]
    if (
        isinstance(line_range, list)
        and len(line_range) == 2
        and all(isinstance(x, int) for x in line_range)
    ):
        line_anchor = (
            f"{line_range[0]}"
            if line_range[0] == line_range[1]
            else f"{line_range[0]}-{line_range[1]}"
        )
    else:
        line_anchor = "?"
    severity = finding.get("severity")
    severity_text = f"{severity:.2f}" if isinstance(severity, (int, float)) else "?"
    description = compose_description(finding)
    if not description:
        description = "(no description)"
    return f"- `{file_path}:{line_anchor}` (severity={severity_text}): {description}"


def _prompt_preamble(pr_url: str) -> str:
    return PROMPT_PREAMBLE_TEMPLATE.format(pr_url=pr_url)


def _render_prompt(findings: list[dict[str, Any]], *, pr_url: str) -> str:
    """Build the markdown prompt body sent to the downstream agent.

    Findings are emitted in severity-descending order so the most
    important items appear at the top of the bullet list — the
    downstream agent's prompt-token budget cuts off the bottom first
    on long lists, and we'd rather lose nits than P0 bugs.
    """
    sorted_findings = sorted(
        findings,
        key=lambda f: (
            f.get("severity") if isinstance(f.get("severity"), (int, float)) else 0
        ),
        reverse=True,
    )
    bullets = "\n".join(_format_finding_bullet(f) for f in sorted_findings)
    return f"{_prompt_preamble(pr_url)}\n\n---\n\n{bullets}\n"


def _pr_bot_api_base_url() -> str:
    return os.environ.get(PR_BOT_API_BASE_URL_ENV, PR_BOT_DEFAULT_BASE_URL).rstrip("/")


def _pr_bot_endpoint(path: str) -> str:
    return _pr_bot_api_base_url() + path


def _require_pr_bot_api_key(*, target: str) -> str:
    api_key = os.environ.get(PR_BOT_API_KEY_ENV, "")
    logger.info(
        f"pr-bot {target} auth env check: {PR_BOT_API_KEY_ENV}_set={bool(api_key)}"
    )
    if not api_key:
        raise RuntimeError(
            f"Missing {PR_BOT_API_KEY_ENV} env var (pr-bot {target} bearer "
            "token; provision with `faire mcp api-key --faire-review`). The "
            "Buildkite pipeline must plumb it via the seek-oss/aws-sm plugin."
        )
    return api_key


def _post_json(
    *,
    url: str,
    body: dict[str, Any],
    api_key: str,
) -> HttpResult:
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "Authorization": f"Bearer {api_key}",
    }
    request = urllib.request.Request(
        url,
        data=json.dumps(body).encode("utf-8"),
        headers=headers,
        method="POST",
    )
    try:
        with urllib.request.urlopen(  # nosec B310
            request, timeout=HTTP_TIMEOUT_SECONDS
        ) as response:
            return HttpResult(
                status=response.status,
                body=response.read(),
                reason=response.reason,
            )
    except urllib.error.HTTPError as err:
        return HttpResult(status=err.code, body=err.read(), reason=err.reason)


def _truncate_for_log(value: str, *, limit: int = HTTP_ERROR_BODY_LOG_LIMIT) -> str:
    if len(value) <= limit:
        return value
    omitted = len(value) - limit
    return f"{value[:limit]}... [truncated {omitted} chars]"


def _response_body_for_log(body: bytes) -> str:
    text = body.decode("utf-8", errors="replace").strip()
    if not text:
        return "<empty>"
    return _truncate_for_log(text)


def _format_log_context(context: dict[str, object]) -> str:
    return " ".join(f"{key}={value!r}" for key, value in context.items())


def _format_http_failure(
    *,
    target: Target,
    result: HttpResult,
    endpoint: str,
    context: dict[str, object],
) -> str:
    status_text = f"HTTP {result.status}"
    if result.reason:
        status_text = f"{status_text} {result.reason}"
    return (
        f"pr-bot {target} task request failed: {status_text}; "
        f"endpoint={endpoint!r} {_format_log_context(context)}; "
        f"response_body={_response_body_for_log(result.body)!r}"
    )


def _format_url_error(
    *,
    target: Target,
    endpoint: str,
    error: urllib.error.URLError,
    context: dict[str, object],
) -> str:
    return (
        f"pr-bot {target} task request failed before receiving an HTTP response; "
        f"endpoint={endpoint!r} timeout_seconds={HTTP_TIMEOUT_SECONDS} "
        f"{_format_log_context(context)}; error={error.reason!r}"
    )


def _build_samurai_payload(
    *,
    samurai_repo: str,
    pr_number: int,
    prompt: str,
    head_sha: str,
) -> dict[str, Any]:
    """Build pr-bot append payload for an ADDRESS_REVIEW task.

    ADDRESS_REVIEW operates on an existing PR, so it uses the same
    append-by-PR shape as Dev Portal's existing-PR tasks rather than the
    spawn endpoint used for new Samurai environments.
    """
    build_id = os.environ.get(BUILDKITE_BUILD_ID_ENV, "")
    build_number = os.environ.get(BUILDKITE_BUILD_NUMBER_ENV, "")
    return {
        "repo": samurai_repo,
        "pull_number": pr_number,
        "prompt": prompt.rstrip("\n"),
        "task_type": SAMURAI_TASK_TYPE,
        "source": {
            "source_type": SAMURAI_SOURCE_TYPE,
            "source_context": {
                "pull_number": str(pr_number),
                "run_id": build_id,
                "run_number": build_number,
                "sha": head_sha,
                "triggered_by": SOURCE_TRIGGERED_BY,
            },
            "source_assignee_email": SAMURAI_ASSIGNEE_EMAIL,
        },
    }


def _build_cursor_payload(
    *,
    cursor_repo: str,
    pr_number: int,
    prompt: str,
) -> dict[str, Any]:
    """Mirror `queue_cursor_task.sh`'s JSON shape exactly.

    Cursor's spawn endpoint takes `pull_number` as an integer (the
    bash script uses `($pr | tonumber)`) and a bare `repo` short name.
    No source_context, no client_driven_id — pr-bot dedupes on
    (repo, pull_number) on its side.
    """
    return {
        "repo": cursor_repo,
        "prompt": prompt.rstrip("\n"),
        "pull_number": pr_number,
    }


def _parse_request_token(response_body: bytes) -> str:
    """Pull `task.request_token` (or `request.request_token`) out of
    the Samurai response body. Same fallback chain
    `queue_samurai_task.sh` uses via
    `jq -r '.task.request_token // .request.request_token // empty'`.

    Returns empty string when the response shape is unexpected;
    downstream callers treat empty as "no view URL available" rather
    than failing the run, since the API call itself succeeded.
    """
    try:
        parsed = json.loads(response_body.decode("utf-8", errors="replace"))
    except json.JSONDecodeError:
        return ""
    if not isinstance(parsed, dict):
        return ""
    task = parsed.get("task")
    if isinstance(task, dict):
        token = task.get("request_token")
        if isinstance(token, str) and token:
            return token
    request = parsed.get("request")
    if isinstance(request, dict):
        token = request.get("request_token")
        if isinstance(token, str) and token:
            return token
    return ""


def _samurai_view_url(request_token: str) -> str:
    if not request_token:
        return ""
    return f"https://dev.faire.team/ai/samurai/view/{request_token}"


def _post_samurai_task(
    *,
    head_repo_full_name: str,
    pr_number: int,
    prompt: str,
    head_sha: str,
) -> tuple[str, str]:
    api_key = _require_pr_bot_api_key(target="Samurai")
    samurai_repo = _samurai_repo_from_full_name(head_repo_full_name)
    if not samurai_repo:
        raise ValueError(
            f"Could not derive Samurai repo enum from head_repo_full_name={head_repo_full_name!r}"
        )
    payload = _build_samurai_payload(
        samurai_repo=samurai_repo,
        pr_number=pr_number,
        prompt=prompt,
        head_sha=head_sha,
    )
    endpoint = _pr_bot_endpoint(PR_BOT_SAMURAI_PATH)
    context: dict[str, object] = {
        "pr_number": pr_number,
        "repo": samurai_repo,
        "head_repo_full_name": head_repo_full_name,
        "head_sha": head_sha,
        "build_id": os.environ.get(BUILDKITE_BUILD_ID_ENV, ""),
        "build_number": os.environ.get(BUILDKITE_BUILD_NUMBER_ENV, ""),
    }
    try:
        result = _post_json(
            url=endpoint,
            body=payload,
            api_key=api_key,
        )
    except urllib.error.URLError as err:
        raise RuntimeError(
            _format_url_error(
                target="samurai",
                endpoint=endpoint,
                error=err,
                context=context,
            )
        ) from err
    if not (200 <= result.status < 300):
        raise RuntimeError(
            _format_http_failure(
                target="samurai",
                endpoint=endpoint,
                result=result,
                context=context,
            )
        )
    request_token = _parse_request_token(result.body)
    return request_token, _samurai_view_url(request_token)


def _post_cursor_task(
    *,
    head_repo_full_name: str,
    pr_number: int,
    prompt: str,
) -> None:
    api_key = _require_pr_bot_api_key(target="Cursor")
    cursor_repo = _cursor_repo_from_full_name(head_repo_full_name)
    if not cursor_repo:
        raise ValueError(
            f"Could not derive Cursor repo short-name from "
            f"head_repo_full_name={head_repo_full_name!r}"
        )
    payload = _build_cursor_payload(
        cursor_repo=cursor_repo,
        pr_number=pr_number,
        prompt=prompt,
    )
    endpoint = _pr_bot_endpoint(PR_BOT_CURSOR_PATH)
    context: dict[str, object] = {
        "pr_number": pr_number,
        "repo": cursor_repo,
        "head_repo_full_name": head_repo_full_name,
    }
    try:
        result = _post_json(
            url=endpoint,
            body=payload,
            api_key=api_key,
        )
    except urllib.error.URLError as err:
        raise RuntimeError(
            _format_url_error(
                target="cursor",
                endpoint=endpoint,
                error=err,
                context=context,
            )
        ) from err
    if not (200 <= result.status < 300):
        raise RuntimeError(
            _format_http_failure(
                target="cursor",
                endpoint=endpoint,
                result=result,
                context=context,
            )
        )


def _resolve_route(pr_summary: dict[str, Any]) -> Target:
    """Pick `cursor` or `samurai` based on the PR's labels.

    `cursor` label wins — same precedence the existing codex-review.yml
    workflow uses (`if: ... has_cursor_label == 'true'` short-circuits
    the Samurai dispatch step).
    """
    labels = pr_summary.get("labels")
    if isinstance(labels, list) and CURSOR_LABEL in labels:
        return "cursor"
    return "samurai"


def run(
    *,
    surviving_findings_path: Path,
    pr_summary_path: Path,
    pr_number: int,
    skills_path: Path | None = None,
) -> int:
    # `shadow` skills (VALI-832) post nothing visible, so their findings never
    # reach the auto-fix task either.
    findings, shadow_findings = split_shadow_findings(
        _read_findings(surviving_findings_path), load_shadow_skills(skills_path)
    )
    if shadow_findings:
        logger.info(
            "leaving %d finding(s) from shadow skill(s) out of the task",
            len(shadow_findings),
        )
    if not findings:
        logger.info(
            "no surviving gate findings; skipping swarm-mode posting "
            "(empty conflict/surviving_findings.json, or shadow findings only)"
        )
        _emit_summary(
            {
                "target": "",
                "request_token": "",
                "view_url": "",
                "skipped": True,
                "task_count": 0,
            }
        )
        return 0

    pr_summary = _read_json(pr_summary_path)
    head_sha = _required_string(pr_summary, "head_sha", str(pr_summary_path))
    head_repo_full_name = _required_string(
        pr_summary, "head_repo_full_name", str(pr_summary_path)
    )
    pr_url = _required_string(pr_summary, "url", str(pr_summary_path))

    prompt = _render_prompt(findings, pr_url=pr_url)
    target = _resolve_route(pr_summary)

    if target == "cursor":
        _post_cursor_task(
            head_repo_full_name=head_repo_full_name,
            pr_number=pr_number,
            prompt=prompt,
        )
        request_token = ""  # nosec B105
        view_url = ""
    else:
        request_token, view_url = _post_samurai_task(
            head_repo_full_name=head_repo_full_name,
            pr_number=pr_number,
            prompt=prompt,
            head_sha=head_sha,
        )

    logger.info(
        "swarm-mode task queued: target=%s findings=%d request_token=%s",
        target,
        len(findings),
        request_token or "(none)",
    )
    _emit_summary(
        {
            "target": target,
            "request_token": request_token,
            "view_url": view_url,
            "skipped": False,
            "task_count": len(findings),
        }
    )
    return 0


def _positive_int(value: str) -> int:
    try:
        parsed = int(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if parsed <= 0:
        raise argparse.ArgumentTypeError(f"expected positive integer, got {parsed}")
    return parsed


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--surviving-findings",
        required=True,
        type=Path,
        help="Path to conflict/surviving_findings.json.",
    )
    parser.add_argument(
        "--pr-summary",
        required=True,
        type=Path,
        help=(
            "Path to pr_summary.json (used to resolve head_sha, "
            "head_repo_full_name, url, and the cursor-label fork)."
        ),
    )
    parser.add_argument(
        "--pr-number",
        required=True,
        type=_positive_int,
        help="Pull request number.",
    )
    parser.add_argument(
        "--skills-path",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to selected_skills_with_review_sets.json. Findings "
            "from skills it marks `enforcement: shadow` are left out of the task."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        return run(
            surviving_findings_path=args.surviving_findings,
            pr_summary_path=args.pr_summary,
            pr_number=args.pr_number,
            skills_path=args.skills_path,
        )
    except (
        OSError,
        ValueError,
        RuntimeError,
        urllib.error.URLError,
    ) as err:
        logger.error(str(err))
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
