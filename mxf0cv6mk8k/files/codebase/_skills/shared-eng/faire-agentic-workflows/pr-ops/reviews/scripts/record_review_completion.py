#!/usr/bin/env python3
"""record_review_completion.py — tell PR Bot a Faire Review run finished.

PR Bot caps automated Faire Review dispatches per PR (three swarm passes,
then one production run). It used to count a pass when it triggered the
Buildkite build, so a build that Buildkite canceled or skipped for a newer
push still used up a pass, and the swarm cycle could end without any review
reaching the PR (CREV-477). This script is the orchestrator's last step in
`swarm` and `production` modes: it POSTs
`{GITHUB_BOT_API_BASE_URL}/external/faire-review/run-completed` so PR Bot counts
only runs that actually reached their posting stage.

The endpoint lives on github-bot, not pr-bot: the dispatcher that enforces the
cap runs in github-bot and reads github-bot's Redis.

Auth matches `post_swarm_task.py`: `Authorization: Bearer $PR_BOT_API_KEY`
(the autobots share one bearer secret).

Run modes:
  - `production` and `swarm` — POST the completion.
  - `shadow` and `local` — no-op (exit 0).

Exit codes:
    0 — Completion recorded, or skipped for a non-posting run mode.
    1 — Missing inputs, missing auth env, network error, or non-2xx HTTP.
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
from pathlib import Path
from typing import Literal, TypedDict

logger = logging.getLogger(__name__)

GITHUB_BOT_DEFAULT_BASE_URL = "https://github-bot.faire.team"
RUN_COMPLETED_PATH = "/external/faire-review/run-completed"
GITHUB_BOT_API_BASE_URL_ENV = "GITHUB_BOT_API_BASE_URL"
PR_BOT_API_KEY_ENV = "PR_BOT_API_KEY"  # nosec B105

HTTP_TIMEOUT_SECONDS = 30

RunMode = Literal["local", "shadow", "production", "swarm"]
RECORDED_MODES: tuple[RunMode, ...] = ("production", "swarm")


class Summary(TypedDict):
    run_mode: str
    recorded: bool


def _configure_logging() -> None:
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
        stream=sys.stderr,
    )


def _emit(summary: Summary) -> None:
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")


def _positive_int(value: str) -> int:
    try:
        parsed = int(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if parsed <= 0:
        raise argparse.ArgumentTypeError(f"expected positive integer, got {parsed}")
    return parsed


def _resolve_head_sha(pr_summary_path: Path) -> str:
    try:
        payload = json.loads(pr_summary_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as err:
        raise ValueError(f"Could not read {pr_summary_path}: {err}") from err
    head_sha = payload.get("head_sha") if isinstance(payload, dict) else None
    if not isinstance(head_sha, str) or not head_sha:
        raise ValueError(f"{pr_summary_path} has no `head_sha`")
    return head_sha


def _post_completion(
    *, repo: str, pr_number: int, head_sha: str, run_mode: RunMode
) -> None:
    api_key = os.environ.get(PR_BOT_API_KEY_ENV, "")
    if not api_key:
        raise RuntimeError(
            f"Missing {PR_BOT_API_KEY_ENV} env var (pr-bot bearer token; "
            "provision with `faire mcp api-key --faire-review`)."
        )
    base_url = os.environ.get(GITHUB_BOT_API_BASE_URL_ENV, GITHUB_BOT_DEFAULT_BASE_URL)
    url = base_url.rstrip("/") + RUN_COMPLETED_PATH
    body = {
        "repo": repo,
        "pull_number": pr_number,
        "head_sha": head_sha,
        "mode": run_mode,
    }
    request = urllib.request.Request(
        url,
        data=json.dumps(body).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Accept": "application/json",
            "Authorization": f"Bearer {api_key}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(  # nosec B310
            request, timeout=HTTP_TIMEOUT_SECONDS
        ) as response:
            status = response.status
            final_url = response.url
    except urllib.error.HTTPError as err:
        status = err.code
        final_url = err.url or url
    # urlopen follows the SSO proxy's 302 to Okta, so a 2xx from the login page
    # must not read as a recorded run.
    if final_url != url:
        raise RuntimeError(
            f"github-bot {RUN_COMPLETED_PATH} redirected to {final_url}; "
            "is the route exempt from SSO?"
        )
    if not 200 <= status < 300:
        raise RuntimeError(f"github-bot {RUN_COMPLETED_PATH} returned HTTP {status}")


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True, help="Repository short name.")
    parser.add_argument(
        "--pr-number", required=True, type=_positive_int, help="Pull request number."
    )
    parser.add_argument(
        "--pr-summary",
        required=True,
        type=Path,
        help="Path to pr_summary.json (used to resolve head_sha).",
    )
    parser.add_argument(
        "--run-mode",
        required=True,
        choices=("local", "shadow", "production", "swarm"),
        help="Only `production` and `swarm` are recorded.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    run_mode: RunMode = args.run_mode

    if run_mode not in RECORDED_MODES:
        logger.info("skipping run-completed report; run-mode=%s", run_mode)
        _emit({"run_mode": run_mode, "recorded": False})
        return 0

    try:
        head_sha = _resolve_head_sha(args.pr_summary)
        _post_completion(
            repo=args.repo,
            pr_number=args.pr_number,
            head_sha=head_sha,
            run_mode=run_mode,
        )
    except (OSError, ValueError, RuntimeError, urllib.error.URLError) as err:
        logger.error(str(err))
        return 1

    logger.info(
        "recorded %s run completion for %s#%d at %s",
        run_mode,
        args.repo,
        args.pr_number,
        head_sha[:12],
    )
    _emit({"run_mode": run_mode, "recorded": True})
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
