#!/usr/bin/env python3
"""
send_metrics.py — sends the scores of a ReviewBench run to Datadog.

    send_metrics.py <run-dir> --tag <key:value> ...

Reads the run dir with compare.load_run and submits one gauge per number, all
named faire_review.reviewbench.*:
    <metric>        tagged average:macro|micro, for example grounded_recall
    findings        tagged outcome:matched_tp|matched_fp|novel_tp|novel_fp
    cost_usd, failed_cost_usd, review_minutes, pr_count, failed_attempts

Needs DD_API_KEY; DD_SITE defaults to datadoghq.com. Fails on a missing key,
unreadable scores or a refused request.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.request
from pathlib import Path
from typing import Any

import compare

_PREFIX = "faire_review.reviewbench"
_TIMEOUT_SECONDS = 15


def build_series(
    run: dict[str, Any], tags: list[str], timestamp: int
) -> list[dict[str, Any]]:
    """Datadog v1 series for a run from compare.load_run. Leaves out missing values."""
    points: list[tuple[str, float | None, list[str]]] = []
    for average in ("macro", "micro"):
        for key, value in run[average].items():
            points.append((key, value, [f"average:{average}"]))
    for status, count in run["statuses"].items():
        points.append(("findings", count, [f"outcome:{status}"]))
    points += [
        ("cost_usd", run["cost_usd"], []),
        ("failed_cost_usd", run["failed_cost_usd"], []),
        ("review_minutes", run["duration_s"] / 60, []),
        ("pr_count", run["pr_count"], []),
        ("failed_attempts", run["failed_attempts"], []),
    ]
    return [
        {
            "metric": f"{_PREFIX}.{name}",
            "type": "gauge",
            "points": [[timestamp, value]],
            "tags": tags + extra,
        }
        for name, value, extra in points
        if value is not None
    ]


def send(series: list[dict[str, Any]], api_key: str, site: str) -> None:
    """POSTs the series. Raises urllib.error.URLError when Datadog refuses."""
    request = urllib.request.Request(  # nosec B310 - fixed https URL
        f"https://api.{site}/api/v1/series",
        data=json.dumps({"series": series}).encode(),
        headers={"Content-Type": "application/json", "DD-API-KEY": api_key},
        method="POST",
    )
    with urllib.request.urlopen(  # nosec B310 - fixed https URL
        request, timeout=_TIMEOUT_SECONDS
    ) as response:
        print(f"send_metrics: sent {len(series)} metrics (HTTP {response.status})")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("run_dir", type=Path)
    parser.add_argument("--tag", action="append", default=[])
    args = parser.parse_args(argv)
    api_key = os.environ.get("DD_API_KEY")
    if not api_key:
        sys.exit("send_metrics: DD_API_KEY is not set")
    run = compare.load_run(args.run_dir)
    series = build_series(run, args.tag, int(time.time()))
    send(series, api_key, os.environ.get("DD_SITE", "datadoghq.com"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
