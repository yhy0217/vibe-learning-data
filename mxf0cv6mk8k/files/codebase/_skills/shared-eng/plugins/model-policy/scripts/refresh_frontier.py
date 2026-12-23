#!/usr/bin/env python3
"""Refresh frontierSnapshot in model-recommendations.json from FrontierCode 2.0.

Usage:
  python3 scripts/refresh_frontier.py            # update model-recommendations.json
  python3 scripts/refresh_frontier.py --dry-run  # print drift report without writing

Exit codes:
  0  All configured Cursor role picks are on the cursorPickable Pareto frontier.
  2  At least one configured Cursor role pick fell off the cursorPickable frontier.
"""

from __future__ import annotations

import argparse
import json
import sys
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

PLUGIN_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_FILE = PLUGIN_ROOT / "model-recommendations.json"


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Refresh FrontierCode 2.0 Pareto frontier snapshot and print a drift report."
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Print the drift report without writing model-recommendations.json.",
    )
    parser.add_argument(
        "--file",
        type=Path,
        default=DEFAULT_FILE,
        help="Path to model-recommendations.json.",
    )
    parser.add_argument(
        "--data-file",
        type=Path,
        default=None,
        help="Read FrontierCode data JSON from a local file instead of fetching over HTTP.",
    )
    return parser.parse_args(argv)


def fetch_benchmark_data(url: str) -> tuple[dict[str, Any], str | None]:
    parsed = urllib.parse.urlparse(url)
    if parsed.scheme != "https":
        raise ValueError(f"Refusing non-HTTPS benchmark URL: {url!r}")
    req = urllib.request.Request(
        url, headers={"User-Agent": "faire-model-policy-refresh"}
    )
    with urllib.request.urlopen(req, timeout=30) as resp:  # nosec B310
        last_modified = resp.headers.get("Last-Modified")
        payload = json.loads(resp.read().decode("utf-8"))
    return payload, last_modified


def extract_points(
    raw: dict[str, Any], pickable_models: set[str]
) -> list[dict[str, Any]]:
    points: list[dict[str, Any]] = []
    data = raw.get("data", {})
    efforts_map = raw.get("efforts", {})
    for model in raw.get("models", []):
        model_data = data.get(model, {})
        for effort in efforts_map.get(model, []):
            main = model_data.get(effort, {}).get("main") or {}
            new_score = main.get("new_score")
            cost = main.get("cost")
            if new_score is None or cost is None:
                continue
            points.append(
                {
                    "model": model,
                    "effort": effort,
                    "score": round(float(new_score) * 100, 1),
                    "costPerTask": round(float(cost), 2),
                    "cursorPickable": model in pickable_models,
                }
            )
    return points


def compute_pareto(
    points: list[dict[str, Any]], include_pickable_flag: bool
) -> list[dict[str, Any]]:
    ordered = sorted(
        points,
        key=lambda p: (p["costPerTask"], -p["score"], p["model"], p["effort"]),
    )
    frontier: list[dict[str, Any]] = []
    best_score: float | None = None
    for point in ordered:
        if best_score is None or point["score"] > best_score:
            entry: dict[str, Any] = {
                "model": point["model"],
                "effort": point["effort"],
                "score": point["score"],
                "costPerTask": point["costPerTask"],
            }
            if include_pickable_flag:
                entry["cursorPickable"] = point["cursorPickable"]
            frontier.append(entry)
            best_score = point["score"]
    return frontier


CURSOR_SLUG_PREFIXES = {
    "Claude Haiku 5.5": "claude-haiku-5-5-thinking",
    "GPT-6.2 Sol": "gpt-6.2-sol",
}


def slugify(model: str, effort: str) -> str:
    """Build a Cursor slug, using explicit prefixes for catalog exceptions."""
    prefix = CURSOR_SLUG_PREFIXES.get(model) or "-".join(
        model.lower().replace(".", " ").split()
    )
    return f"{prefix}-{effort}"


def format_delta(
    old_val: float, new_val: float, prefix: str = "", suffix: str = ""
) -> str:
    if old_val == new_val:
        return "unchanged"
    return f"{prefix}{old_val}{suffix} -> {prefix}{new_val}{suffix}"


def build_drift_report(
    recommendations: dict[str, Any],
    all_points: list[dict[str, Any]],
    snapshot: dict[str, Any],
    previous_snapshot: dict[str, Any] | None,
) -> tuple[str, bool]:
    point_index = {(p["model"], p["effort"]): p for p in all_points}
    pickable_frontier_keys = {
        (p["model"], p["effort"]) for p in snapshot["cursorPickable"]
    }

    lines: list[str] = [
        f"# FrontierCode 2.0 Drift Report ({snapshot['fetchedAt']})",
        "",
    ]
    if snapshot.get("dataLastModified"):
        lines.append(f"- Source `Last-Modified`: `{snapshot['dataLastModified']}`")
    lines.append(
        f"- Overall frontier points: {len(snapshot['overall'])} | "
        f"Cursor-pickable frontier points: {len(snapshot['cursorPickable'])}"
    )
    lines.append("")

    # (a) Role status
    lines.append("## Cursor Role Picks")
    lines.append("")
    lines.append("| Role | Pick | On pickable frontier? | Score | Cost/task |")
    lines.append("| --- | --- | --- | --- | --- |")

    any_off_frontier = False
    for role in recommendations.get("roles", []):
        cursor = role["cursor"]
        key = (cursor["model"], cursor["effort"])
        on_frontier = key in pickable_frontier_keys
        if not on_frontier:
            any_off_frontier = True
        live = point_index.get(key)
        if live is None:
            score_cell = f"{cursor['score']} (missing in data)"
            cost_cell = f"${cursor['costPerTask']:.2f} (missing in data)"
        else:
            score_cell = format_delta(cursor["score"], live["score"], suffix="%")
            if score_cell == "unchanged":
                score_cell = f"{live['score']}% (unchanged)"
            cost_cell = format_delta(
                cursor["costPerTask"], live["costPerTask"], prefix="$"
            )
            if cost_cell == "unchanged":
                cost_cell = f"${live['costPerTask']:.2f} (unchanged)"
        status = "yes" if on_frontier else "NO (off frontier)"
        lines.append(
            f"| `{role['id']}` | {cursor['model']} ({cursor['effort']}) | {status} | {score_cell} | {cost_cell} |"
        )
    lines.append("")

    worker_frontier = snapshot.get("cursorWorkerPickable")
    worker_roles = [
        r for r in recommendations.get("roles", []) if r["cursor"].get("workerSlug")
    ]
    if worker_roles:
        worker_frontier_slugs = {
            slugify(p["model"], p["effort"]) for p in (worker_frontier or [])
        }
        worker_slugs = {
            slugify(p["model"], p["effort"])
            for p in all_points
            if p["model"] in set(recommendations.get("cursorWorkerModels", []))
        }
        lines.append("## Project Worker Picks")
        lines.append("")
        lines.append(
            "| Role | Worker `model` | Worker-pickable? | On worker frontier? |"
        )
        lines.append("| --- | --- | --- | --- |")
        for role in worker_roles:
            slug = role["cursor"]["workerSlug"]
            pickable = slug in worker_slugs
            on_frontier = slug in worker_frontier_slugs
            if not on_frontier:
                any_off_frontier = True
            lines.append(
                f"| `{role['id']}` | `{slug}` | {'yes' if pickable else 'NO'} | "
                f"{'yes' if on_frontier else 'NO (off frontier)'} |"
            )
        lines.append("")

    # (b) New models on the overall frontier
    lines.append("## New Models on Overall Frontier")
    lines.append("")
    new_overall_models = list(dict.fromkeys(p["model"] for p in snapshot["overall"]))
    if previous_snapshot is None:
        lines.append(
            "Initial snapshot (no previous `frontierSnapshot` to diff against). Current overall frontier models:"
        )
        lines.append("")
        for model in new_overall_models:
            lines.append(f"- {model}")
    else:
        prev_models = {p["model"] for p in previous_snapshot.get("overall", [])}
        added_models = [m for m in new_overall_models if m not in prev_models]
        if added_models:
            for model in added_models:
                lines.append(f"- {model}")
        else:
            lines.append("None.")
    lines.append("")

    # (c) Current gaps
    lines.append("## Current Gaps (check if now pickable in Cursor)")
    lines.append("")
    gaps = recommendations.get("gaps", [])
    if gaps:
        for gap in gaps:
            lines.append(f"- **{gap['model']}**: {gap['note']}")
    else:
        lines.append("None.")

    return "\n".join(lines), any_off_frontier


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    recommendations = json.loads(args.file.read_text(encoding="utf-8"))
    previous_snapshot = recommendations.get("frontierSnapshot")

    if args.data_file is not None:
        raw_data = json.loads(args.data_file.read_text(encoding="utf-8"))
        last_modified = None
    else:
        data_url = recommendations["benchmark"]["dataUrl"]
        raw_data, last_modified = fetch_benchmark_data(data_url)

    pickable_models = set(recommendations.get("cursorSubagentModels", []))
    all_points = extract_points(raw_data, pickable_models)

    overall_frontier = compute_pareto(all_points, include_pickable_flag=True)
    pickable_frontier = compute_pareto(
        [p for p in all_points if p["cursorPickable"]],
        include_pickable_flag=False,
    )
    worker_models = set(recommendations.get("cursorWorkerModels", []))
    worker_frontier = compute_pareto(
        [p for p in all_points if p["model"] in worker_models],
        include_pickable_flag=False,
    )

    snapshot: dict[str, Any] = {
        "fetchedAt": datetime.now(timezone.utc).date().isoformat(),
    }
    if last_modified is not None:
        snapshot["dataLastModified"] = last_modified
    snapshot["overall"] = overall_frontier
    snapshot["cursorPickable"] = pickable_frontier
    if worker_models:
        snapshot["cursorWorkerPickable"] = worker_frontier

    if (
        previous_snapshot
        and previous_snapshot.get("overall") == overall_frontier
        and previous_snapshot.get("cursorPickable") == pickable_frontier
        and previous_snapshot.get("cursorWorkerPickable")
        == snapshot.get("cursorWorkerPickable")
    ):
        snapshot = previous_snapshot

    report, any_off_frontier = build_drift_report(
        recommendations, all_points, snapshot, previous_snapshot
    )
    print(report)

    if not args.dry_run:
        recommendations["frontierSnapshot"] = snapshot
        args.file.write_text(
            json.dumps(recommendations, indent=2) + "\n",
            encoding="utf-8",
        )

    return 2 if any_off_frontier else 0


if __name__ == "__main__":
    sys.exit(main())
