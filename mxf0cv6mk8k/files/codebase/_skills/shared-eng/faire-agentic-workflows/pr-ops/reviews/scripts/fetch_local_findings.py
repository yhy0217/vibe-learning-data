#!/usr/bin/env python3
"""
fetch_local_findings.py — fetch the local faire-review runs for a merged PR.

Local faire-review runs (the `faire review` CLI on a developer's machine)
never become GitHub comments. The faire CLI uploads their findings to PR Bot
(CREV-539), and PR Bot stores them and looks them up (Faire/frontend#93048,
`GET /external/faire-review/local-findings`). This script calls that lookup
so `evaluate-comment-acceptance` can judge local findings next to the PR's
comments (CREV-540).

Lookup:
    GET {PR_BOT_API_BASE_URL}/external/faire-review/local-findings
        ?repo=<repo>&branch=<head_ref>&shas=<sha,sha,...>
        &author_github_login=<PR author>

A run matches when its branch equals the PR's head branch, OR its `head_sha`
or `commit_sha` is one of the PR's commit SHAs. Auth is the shared PR Bot
token (`X-PR-BOT-AUTH-TOKEN` = `PR_BOT_AUTH_TOKEN`), the same token the
verdict poster uses.

Only the PR author's runs count. PR Bot maps the GitHub login to the Faire
user (its Workday-backed `getEmail`) and filters the runs. The response must
echo `author_github_login`; when it does not (a PR Bot that predates the
filter), this script keeps NO runs. Judging everyone's runs would count a
reviewer's local findings, which the author never saw, as "not addressed".

Every run that matches is kept: runs made before the PR was opened are the
normal case, and duplicates across runs are removed later by the cluster
step. Each run gets `match`: `sha` when one of its SHAs is a PR commit, else
`branch`. Branch-only matches can come from an older PR that reused the same
branch name; that risk is accepted (see the faire-review-maintenance skill).

Fail-open: any problem (no token, network error, non-2xx, bad JSON, missing
author filter) writes `{"runs": []}` with a `status` and exits 0. A PR with no
local findings must behave exactly as before this step existed.

Output file (`--out`):

    {"status": "ok", "reason": "", "author_github_login": "aodanxin",
     "truncated": false, "runs": [{...run, "match": "sha"}]}

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"status": "ok", "run_count": R, "finding_count": F}

Exit codes:
    0 — Always, including every fail-open case.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import http.client
import json
import logging
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

API_PATH = "/external/faire-review/local-findings"
AUTH_HEADER = "X-PR-BOT-AUTH-TOKEN"
DEFAULT_API_BASE_URL = "https://pr-bot-api.faire.team"
HTTP_TIMEOUT_SECONDS = 30
# SHAs sent in the GET query string. PR Bot accepts up to 250, but 250 SHAs
# make a ~10.7 KB URL, and many proxies reject URLs over 8 KB (HTTP 414, not
# retried), which would lose the branch match too. 100 SHAs is ~4.3 KB. Runs
# on older commits are still found by the branch match.
MAX_URL_SHAS = 100
# A merged PR is evaluated once, so a short PR Bot or GitHub outage would lose
# its local findings for good. Retry the failures that are likely temporary:
# 502/503/504 (PR Bot returns 503 when the author lookup fails) and network
# errors. Other HTTP errors (400, 401, 404) will not change on retry.
RETRY_DELAYS_SECONDS = (2, 5)
RETRYABLE_HTTP_CODES = frozenset({502, 503, 504})

STATUS_OK = "ok"
STATUS_SKIPPED = "skipped"
STATUS_ERROR = "error"
STATUS_NO_AUTHOR_FILTER = "no_author_filter"


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_summary(path: Path) -> dict[str, Any]:
    payload = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(payload, dict):
        raise ValueError(f"PR summary root must be a JSON object: {path}")
    return payload


def lookup_shas(summary: dict[str, Any]) -> list[str]:
    """All the PR's commit SHAs plus its head SHA, deduplicated, oldest first."""
    shas: list[str] = []
    raw = summary.get("commit_shas")
    if isinstance(raw, list):
        shas.extend(sha for sha in raw if isinstance(sha, str) and sha)
    head_sha = summary.get("head_sha")
    if isinstance(head_sha, str) and head_sha:
        shas.append(head_sha)
    return list(dict.fromkeys(shas))


def build_url(
    *,
    api_base_url: str,
    repo: str,
    branch: str | None,
    shas: list[str],
    author_github_login: str,
) -> str:
    params: dict[str, str] = {"repo": repo, "author_github_login": author_github_login}
    if branch:
        params["branch"] = branch
    if shas:
        params["shas"] = ",".join(shas)
    return f"{api_base_url.rstrip('/')}{API_PATH}?{urllib.parse.urlencode(params)}"


def _get_json(url: str, token: str) -> Any:
    request = urllib.request.Request(
        url,
        headers={"Accept": "application/json", AUTH_HEADER: token},
        method="GET",
    )
    with urllib.request.urlopen(  # nosec B310 — fixed https PR Bot URL
        request, timeout=HTTP_TIMEOUT_SECONDS
    ) as response:
        return json.loads(response.read())


def _get_json_with_retry(url: str, token: str) -> Any:
    """`_get_json`, retried after each delay in RETRY_DELAYS_SECONDS."""
    for delay in (*RETRY_DELAYS_SECONDS, None):
        try:
            return _get_json(url, token)
        except urllib.error.HTTPError as err:
            if delay is None or err.code not in RETRYABLE_HTTP_CODES:
                raise
            logger.warning("PR Bot returned HTTP %s; retrying in %ss", err.code, delay)
        except (OSError, http.client.HTTPException) as err:
            if delay is None:
                raise
            logger.warning("PR Bot lookup failed (%s); retrying in %ss", err, delay)
        time.sleep(delay)
    raise AssertionError("unreachable")


def _is_finding(value: Any) -> bool:
    return isinstance(value, dict) and isinstance(value.get("finding_id"), str)


def select_runs(
    response: Any, *, pr_shas: list[str], author_github_login: str
) -> tuple[str, str, list[dict[str, Any]], bool]:
    """Validate the GET response and tag each run with how it matched.

    Returns `(status, reason, runs, truncated)`.
    """
    if not isinstance(response, dict) or not isinstance(response.get("runs"), list):
        return STATUS_ERROR, "response has no `runs` array", [], False
    echoed = response.get("author_github_login")
    if not isinstance(echoed, str) or echoed.lower() != author_github_login.lower():
        return (
            STATUS_NO_AUTHOR_FILTER,
            "PR Bot did not confirm the author filter; keeping no runs",
            [],
            False,
        )

    sha_set = {sha.lower() for sha in pr_shas}
    runs: list[dict[str, Any]] = []
    for run in response["runs"]:
        if not isinstance(run, dict) or not isinstance(run.get("run_id"), str):
            continue
        raw_findings = run.get("findings")
        if not isinstance(raw_findings, list):
            raw_findings = []
        findings = [f for f in raw_findings if _is_finding(f)]
        run_shas = {
            str(run.get(key) or "").lower() for key in ("head_sha", "commit_sha")
        }
        match = "sha" if run_shas & sha_set else "branch"
        runs.append({**run, "findings": findings, "match": match})
    return STATUS_OK, "", runs, bool(response.get("truncated", False))


def fetch_local_findings(
    *,
    repo: str,
    summary: dict[str, Any],
    api_base_url: str,
    token: str | None,
) -> dict[str, Any]:
    author = summary.get("author")
    result: dict[str, Any] = {
        "status": STATUS_SKIPPED,
        "reason": "",
        "author_github_login": author if isinstance(author, str) else None,
        "truncated": False,
        "runs": [],
    }
    if not token:
        result["reason"] = "PR_BOT_AUTH_TOKEN is not set"
        return result
    if not isinstance(author, str) or not author:
        result["reason"] = "PR summary has no author"
        return result
    branch = summary.get("head_ref")
    branch = branch if isinstance(branch, str) and branch else None
    shas = lookup_shas(summary)
    if branch is None and not shas:
        result["reason"] = "PR summary has no head branch and no commit SHAs"
        return result

    url = build_url(
        api_base_url=api_base_url,
        repo=repo,
        branch=branch,
        # Commits are oldest first; send only the newest. Tagging below still
        # uses every PR SHA.
        shas=shas[-MAX_URL_SHAS:],
        author_github_login=author,
    )
    try:
        response = _get_json_with_retry(url, token)
    except urllib.error.HTTPError as err:
        result["status"] = STATUS_ERROR
        result["reason"] = f"PR Bot returned HTTP {err.code}"
        return result
    except (OSError, http.client.HTTPException, ValueError) as err:
        result["status"] = STATUS_ERROR
        result["reason"] = f"lookup failed: {err}"
        return result

    status, reason, runs, truncated = select_runs(
        response, pr_shas=shas, author_github_login=author
    )
    result.update(status=status, reason=reason, runs=runs, truncated=truncated)
    return result


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True, help="Repository name, e.g. backend.")
    parser.add_argument(
        "--pr-summary",
        required=True,
        type=Path,
        help="pr_summary.json from fetch_pr_metadata.py.",
    )
    parser.add_argument(
        "--out", required=True, type=Path, help="Path to write local_findings.json."
    )
    parser.add_argument(
        "--api-base-url",
        default="",
        help=f"PR Bot base URL. Defaults to PR_BOT_API_BASE_URL, then {DEFAULT_API_BASE_URL}.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    api_base_url = (
        args.api_base_url
        or os.environ.get("PR_BOT_API_BASE_URL")
        or DEFAULT_API_BASE_URL
    )
    try:
        summary = _read_summary(args.pr_summary)
    except (OSError, ValueError) as err:
        summary = {}
        logger.warning("PR summary unusable (%s)", err)

    result = fetch_local_findings(
        repo=args.repo,
        summary=summary,
        api_base_url=api_base_url,
        token=os.environ.get("PR_BOT_AUTH_TOKEN"),
    )
    if result["status"] != STATUS_OK:
        logger.warning(
            "No local findings judged (%s): %s", result["status"], result["reason"]
        )
    if result["truncated"]:
        logger.warning("Local findings lookup was truncated; oldest runs left out")

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")

    json.dump(
        {
            "status": result["status"],
            "run_count": len(result["runs"]),
            "finding_count": sum(len(run["findings"]) for run in result["runs"]),
        },
        sys.stdout,
        indent=2,
    )
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
