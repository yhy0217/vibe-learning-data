#!/usr/bin/env python3
"""
compare.py — markdown report of a ReviewBench run, with an optional baseline.

    compare.py <run-dir> [--baseline <run-dir>] [--title <text>]

A run dir is what run.sh and judge.sh leave behind:
    scoring/results.json          aggregate precision and recall
    scoring/results.details.json  one entry per pull request, with each
                                  finding's status
    work/<index>/out/<key>/run.json
                                  duration and reviewer cost

Prints the report to stdout. A missing baseline gives a report without deltas.
The report is advisory: the offline set is small, so a small delta can be noise.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

# (key, label, meaning). The meanings follow ReviewBench's METHODOLOGY.md.
_METRICS = (
    (
        "grounded_precision",
        "Grounded precision",
        "Of the findings that match an expert finding, the share that match a real issue.",
    ),
    (
        "grounded_recall",
        "Grounded recall",
        "Share of the experts' real issues that the review found.",
    ),
    (
        "augmented_precision",
        "Augmented precision",
        "Share of all findings that are real issues, counting new findings the judge accepts.",
    ),
    (
        "augmented_recall",
        "Augmented recall",
        "Grounded recall, with the new findings the judge accepts added to the real issues.",
    ),
)
_STATUSES = {
    "matched_tp": "Matches an expert finding that is a real issue.",
    "matched_fp": "Matches an expert finding that is not a real issue.",
    "novel_tp": "Matches no expert finding; the judge says it is a real issue.",
    "novel_fp": "Matches no expert finding; the judge says it is not.",
}
_GLOSSARY = [
    "<details><summary>What the numbers mean</summary>",
    "",
    *(f"- **{label}**: {meaning}" for _, label, meaning in _METRICS),
    "- **macro** averages the per-PR scores; **micro** pools the counts of all PRs.",
    *(f"- **{status}**: {meaning}" for status, meaning in _STATUSES.items()),
    "- **Reviewer cost**: model spend of the reviews, without the judge.",
    "- **Review-minutes**: the review times of all PRs added up. PRs run in"
    " parallel, so the run takes less time.",
    "",
    "</details>",
]


def _load(path: Path) -> Any:
    return json.loads(path.read_text())


def _metrics(overall: dict[str, Any]) -> dict[str, float | None]:
    """The four metrics of one average. Raises KeyError when one is missing."""
    return {key: overall[key] for key, _, _ in _METRICS}


def load_run(run_dir: Path) -> dict[str, Any]:
    """Read the numbers of a run folder.

    Raises OSError, ValueError or KeyError when the scores are missing or
    unreadable.
    """
    results = _load(run_dir / "scoring" / "results.json")
    details_path = run_dir / "scoring" / "results.details.json"
    details = _load(details_path) if details_path.exists() else []
    statuses = dict.fromkeys(_STATUSES, 0)
    for pr in details:
        for finding in pr.get("candidate_findings", []):
            if finding.get("status") in statuses:
                statuses[finding["status"]] += 1
    work = run_dir / "work"
    runs = [_load(p) for p in sorted(work.glob("*/out/*/run.json"))]
    failed = [_load(p) for p in sorted(work.glob("*/failed-*/*/run.json"))]
    return {
        "pr_count": results.get("pr_count"),
        "macro": _metrics(results["macro"]["overall"]),
        "micro": _metrics(results["micro"]["overall"]),
        "statuses": statuses,
        "cost_usd": sum(r.get("cost_usd") or 0 for r in runs),
        "duration_s": sum(r.get("duration_s") or 0 for r in runs),
        "failed_attempts": len(list(work.glob("*/failed-*"))),
        # A lower bound: an attempt stopped from outside records no cost.
        "failed_cost_usd": sum(r.get("cost_usd") or 0 for r in failed),
    }


def _pct(value: float | None) -> str:
    return "—" if value is None else f"{value * 100:.1f}%"


def _delta(new: float | None, old: float | None) -> str:
    if new is None or old is None:
        return "—"
    return f"{(new - old) * 100:+.1f} pts"


def _metric_rows(
    candidate: dict[str, Any], baseline: dict[str, Any] | None
) -> list[str]:
    rows = []
    for average in ("macro", "micro"):
        for key, label, _ in _METRICS:
            new = candidate[average][key]
            old = baseline[average][key] if baseline else None
            rows.append(
                f"| {label} ({average}) | {_pct(new)} | "
                + (f"{_pct(old)} | {_delta(new, old)} |" if baseline else "")
            )
    return rows


def render(
    candidate: dict[str, Any], baseline: dict[str, Any] | None, title: str
) -> str:
    head = "| Metric | This run |" + (" Baseline | Change |" if baseline else "")
    rule = "| --- | ---: |" + (" ---: | ---: |" if baseline else "")
    lines = [f"### {title}", "", head, rule, *_metric_rows(candidate, baseline), ""]

    lines += [
        "| Outcome | This run |" + (" Baseline |" if baseline else ""),
        "| --- | ---: |" + (" ---: |" if baseline else ""),
    ]
    for status in _STATUSES:
        base = f" {baseline['statuses'][status]} |" if baseline else ""
        lines.append(f"| {status} | {candidate['statuses'][status]} |{base}")
    lines.append("")

    cost = f"${candidate['cost_usd']:.2f}"
    minutes = candidate["duration_s"] / 60
    lines.append(
        f"{candidate['pr_count']} pull requests scored. Reviewer cost {cost}, "
        f"{minutes:.0f} review-minutes in total, "
        f"{candidate['failed_attempts']} failed attempt(s) costing at least "
        f"${candidate['failed_cost_usd']:.2f} more."
    )
    if baseline:
        lines.append(
            f"Baseline scored {baseline['pr_count']} pull requests, "
            f"cost ${baseline['cost_usd']:.2f}."
        )
    else:
        lines.append("No baseline run to compare with.")
    lines += [
        "",
        *_GLOSSARY,
        "",
        "_Advisory only. The offline set is small, so a change of a few points "
        "can be noise. Not a leaderboard score._",
    ]
    return "\n".join(lines) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("run_dir", type=Path)
    parser.add_argument("--baseline", type=Path)
    parser.add_argument("--title", default="ReviewBench")
    args = parser.parse_args(argv)
    candidate = load_run(args.run_dir)
    baseline = None
    if args.baseline is not None:
        try:
            baseline = load_run(args.baseline)
        except (OSError, ValueError, KeyError) as error:
            print(
                f"compare: cannot read scores in {args.baseline} ({error!r}); "
                "no baseline",
                file=sys.stderr,
            )
    sys.stdout.write(render(candidate, baseline, args.title))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
