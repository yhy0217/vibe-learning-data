#!/usr/bin/env python3
"""Render one markdown summary over the eval replay's per-case reports.

The replay writes one JSON report per curated case. This reads them and emits a
rollup: counts of passed, diverged and broken cases, a table naming the reason
for anything that is not a pass, and each case's full report.

Verdicts:

- ``passed``   the replay reproduced the baseline's decision.
- ``diverged`` the replay recorded a different decision.
- ``broken``   the eval produced no verdict — a bad key, a rejected dispatch, or
  no outcome recorded.

Exits 1 unless every case passed, so the check reports the eval's real result.
Whether that blocks a merge is a branch-protection decision, not this script's.

Usage: summarize_eval_reports.py [--title TITLE] report.json [report.json ...]
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

PASSED = "passed"
DIVERGED = "diverged"
BROKEN = "broken"

_METRIC_PREFIX = "samurai.regression_eval.cases"
_DATADOG_TIMEOUT_SECONDS = 15

_VERDICT_LABEL = {
    PASSED: "✅ passed",
    DIVERGED: "⚠️ diverged",
    BROKEN: "❌ broken",
}

# Corpus keys are samurai-evals/<flow>/<repo>/<sha>/<project>/<mode>/<stamp>/<file>.
_KEY_REPO = 2
_KEY_SHA = 3
_KEY_PROJECT = 4
_KEY_MIN_PARTS = 5

_SHA_DISPLAY_LEN = 9


def load_report(path: Path) -> dict:
    """Read one report.

    An absent, empty or malformed file yields a broken-shaped record carrying the
    read error, so it counts as a broken case.
    """
    try:
        record = json.loads(path.read_text())
    except (OSError, ValueError) as exc:
        return {"status": "eval_error", "error": f"no readable report: {exc}"}
    if not isinstance(record, dict):
        return {"status": "eval_error", "error": "report is not an object"}
    return record


def case_label(report: dict) -> str:
    """Short human label for a case, from its baseline key."""
    key = str(report.get("baseline_key") or "")
    parts = key.split("/")
    if len(parts) < _KEY_MIN_PARTS:
        return key or "unknown case"
    sha = parts[_KEY_SHA][:_SHA_DISPLAY_LEN]
    return f"{parts[_KEY_REPO]}/{parts[_KEY_PROJECT]} @ {sha}"


def _describe_diff(group: str, diff: dict) -> str:
    """One human sentence for a single field-level difference."""
    field = diff.get("field", "?")
    if "expected" in diff or "actual" in diff:
        return (
            f"`{group}.{field}`: expected {diff.get('expected')!r}, "
            f"got {diff.get('actual')!r}"
        )
    missing = diff.get("missing") or []
    unexpected = diff.get("unexpected") or []
    parts = []
    if missing:
        parts.append(f"missing {', '.join(str(m) for m in missing)}")
    if unexpected:
        parts.append(f"unexpected {', '.join(str(u) for u in unexpected)}")
    return f"`{group}.{field}`: {'; '.join(parts) or 'differs'}"


def classify(report: dict) -> tuple[str, str]:
    """Verdict and the reason it is not a pass."""
    status = report.get("status")
    if status == "eval_error":
        return BROKEN, str(report.get("error") or "eval error with no message")
    if status != "graded":
        return BROKEN, f"no verdict produced (status {status!r})"

    result = report.get("result") or {}
    if result.get("passed"):
        return PASSED, ""

    reasons = [
        _describe_diff(group, diff)
        for group, block in (result.get("groups") or {}).items()
        for diff in (block.get("diffs") or [])
    ]
    return DIVERGED, "; ".join(reasons) or "decision differs"


def render(reports: list[tuple[Path, dict]], title: str) -> tuple[str, dict]:
    """Markdown summary plus the count of cases per verdict."""
    rows = []
    counts = {PASSED: 0, DIVERGED: 0, BROKEN: 0}
    for path, report in reports:
        verdict, reason = classify(report)
        counts[verdict] += 1
        rows.append((case_label(report), verdict, reason, path, report))

    total = len(rows)
    lines = [
        f"### {title}",
        "",
        f"**{total} case{'' if total == 1 else 's'} · "
        f"{counts[PASSED]} passed · {counts[DIVERGED]} diverged · "
        f"{counts[BROKEN]} broken**",
        "",
    ]

    if counts[BROKEN]:
        lines += [
            "A broken case produced no verdict, so it says nothing about the "
            "workflow either way. Read those first.",
            "",
        ]
    if counts[BROKEN] or counts[DIVERGED]:
        lines += [
            "This check is red because not every case passed. It is not a "
            "required check and does not block merging.",
            "",
        ]

    lines += ["| case | verdict | why |", "| --- | --- | --- |"]
    for label, verdict, reason, _path, _report in rows:
        lines.append(f"| `{label}` | {_VERDICT_LABEL[verdict]} | {reason or '—'} |")
    lines.append("")

    for label, _verdict, _reason, _path, report in rows:
        lines += [
            f"<details><summary><code>{label}</code> — full report</summary>",
            "",
            "```json",
            json.dumps(report, indent=2),
            "```",
            "",
            "</details>",
            "",
        ]

    return "\n".join(lines), counts


def _log(message: str) -> None:
    """Progress line on stderr, so stdout stays the markdown summary."""
    print(message, file=sys.stderr, flush=True)


def build_datadog_series(counts: dict, tags: list[str], timestamp: int) -> dict:
    """Datadog v1 ``series`` payload: one gauge per verdict, plus the total."""
    values = {
        "total": counts[PASSED] + counts[DIVERGED] + counts[BROKEN],
        PASSED: counts[PASSED],
        DIVERGED: counts[DIVERGED],
        BROKEN: counts[BROKEN],
    }
    return {
        "series": [
            {
                "metric": f"{_METRIC_PREFIX}.{name}",
                "type": "gauge",
                "points": [[timestamp, value]],
                "tags": tags,
            }
            for name, value in values.items()
        ]
    }


def _datadog_tags_from_env() -> list[str]:
    """Tags for the eval metrics, so a monitor can select the nightly on main."""
    tags = ["repo:shared-eng", "workflow:samurai-eval-replay"]
    for env_key, tag_key in (
        ("GITHUB_EVENT_NAME", "event"),
        ("GITHUB_REF_NAME", "ref"),
    ):
        value = os.environ.get(env_key)
        if value:
            tags.append(f"{tag_key}:{value}")
    return tags


def emit_datadog_metrics(counts: dict, log=_log) -> None:
    """Submit the per-verdict counts to Datadog when ``DD_API_KEY`` is set.

    Emission never fails the summary: a missing key is skipped and a failed POST
    is logged. The nightly regression alert is a monitor over these metrics.
    """
    api_key = os.environ.get("DD_API_KEY")
    if not api_key:
        log("DD_API_KEY not set; skipping Datadog metric emission")
        return
    site = os.environ.get("DD_SITE", "datadoghq.com")
    payload = build_datadog_series(counts, _datadog_tags_from_env(), int(time.time()))
    request = urllib.request.Request(  # nosec B310 - fixed https URL
        f"https://api.{site}/api/v1/series",
        data=json.dumps(payload).encode(),
        headers={"Content-Type": "application/json", "DD-API-KEY": api_key},
        method="POST",
    )
    try:
        with urllib.request.urlopen(  # nosec B310 - fixed https URL
            request, timeout=_DATADOG_TIMEOUT_SECONDS
        ) as response:
            log(f"emitted eval metrics to Datadog (HTTP {response.status})")
    except (urllib.error.URLError, TimeoutError) as exc:
        log(f"failed to emit eval metrics to Datadog: {exc}")


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Summarize eval replay reports as markdown."
    )
    parser.add_argument("reports", nargs="*", type=Path, help="Report JSON files.")
    parser.add_argument(
        "--title",
        default="Samurai eval replay",
        help="Heading for the summary block.",
    )
    parser.add_argument(
        "--emit-datadog",
        action="store_true",
        help="Also submit per-verdict case counts to Datadog (needs DD_API_KEY).",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = _parse_args(argv)
    if not args.reports:
        print(f"### {args.title}\n\nNo cases ran.")
        if args.emit_datadog:
            emit_datadog_metrics({PASSED: 0, DIVERGED: 0, BROKEN: 0})
        return 1

    reports = [(path, load_report(path)) for path in args.reports]
    summary, counts = render(reports, args.title)
    print(summary)
    if args.emit_datadog:
        emit_datadog_metrics(counts)
    return 0 if counts[PASSED] == len(reports) else 1


if __name__ == "__main__":
    raise SystemExit(main())
