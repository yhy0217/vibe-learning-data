#!/usr/bin/env python3
"""Normalize build_videos batch output into terminal statuses and reconciled counts.

Reads the JSON batch written by build_videos, coerces illegal statuses
(including pending) to error, reconciles rendered rows against on-disk MP4s,
and emits the canonical counters used by analyze/verify/synthesize.

Stdout JSON shape:

    {
      "rendered_videos": [...],
      "videos_to_analyze": [...],
      "ready_count": N,
      "total_requested": N,
      "total_rendered": N,
      "total_skipped": N,
      "total_errored": N,
      "processing_complete": bool,
      "errors": [...],
      "warnings": [...]
    }
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

TERMINAL_STATUSES = frozenset({"rendered", "skipped", "error"})


def _load_batch(path: Path) -> dict[str, Any]:
    if not path.is_file():
        return {
            "rendered_videos": [],
            "total_requested": 0,
            "errors": [
                {
                    "type": "missing_batch_json",
                    "message": f"Missing batch file: {path}",
                }
            ],
            "warnings": [],
        }
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        return {
            "rendered_videos": [],
            "total_requested": 0,
            "errors": [
                {
                    "type": "invalid_batch_json",
                    "message": f"Unreadable batch file {path}: {exc}",
                }
            ],
            "warnings": [],
        }
    if not isinstance(payload, dict):
        return {
            "rendered_videos": [],
            "total_requested": 0,
            "errors": [
                {
                    "type": "invalid_batch_json",
                    "message": f"Batch root must be an object: {path}",
                }
            ],
            "warnings": [],
        }
    return payload


def _mp4_path(output_dir: Path, row: dict[str, Any]) -> Path | None:
    video_path = row.get("video_path")
    if isinstance(video_path, str) and video_path.strip():
        path = Path(video_path)
        if not path.is_absolute():
            path = output_dir / path
        return path
    session_id = row.get("session_id")
    if isinstance(session_id, str) and session_id.strip():
        return output_dir / f"{session_id}.mp4"
    return None


def _has_usable_mp4(path: Path | None) -> bool:
    return bool(path and path.is_file() and path.stat().st_size > 0)


def normalize_row(row: dict[str, Any], output_dir: Path) -> dict[str, Any]:
    out = dict(row)
    status = out.get("status")
    mp4 = _mp4_path(output_dir, out)

    if _has_usable_mp4(mp4):
        out["status"] = "rendered"
        out["video_path"] = str(mp4)
        out.pop("error", None)
        return out

    if status == "rendered":
        out["status"] = "error"
        out["error"] = {
            "type": "missing_video",
            "message": "status=rendered but no usable MP4 on disk",
            "expected_path": str(mp4) if mp4 else None,
        }
        return out

    if status in {"skipped", "error"}:
        out["status"] = status
        return out

    out["status"] = "error"
    out["error"] = {
        "type": "illegal_status",
        "message": f"Illegal status {status!r}; coerced to error",
        "original_status": status,
    }
    return out


def normalize_batch(payload: dict[str, Any], output_dir: Path) -> dict[str, Any]:
    raw_rows = payload.get("rendered_videos")
    if not isinstance(raw_rows, list):
        raw_rows = []

    rows: list[dict[str, Any]] = []
    for item in raw_rows:
        if isinstance(item, dict):
            rows.append(normalize_row(item, output_dir))

    total_rendered = sum(1 for r in rows if r.get("status") == "rendered")
    total_skipped = sum(1 for r in rows if r.get("status") == "skipped")
    total_errored = sum(1 for r in rows if r.get("status") == "error")
    total_requested = payload.get("total_requested")
    if not isinstance(total_requested, int) or total_requested < 0:
        total_requested = len(rows)

    videos_to_analyze = [
        r
        for r in rows
        if r.get("status") == "rendered"
        and isinstance(r.get("video_path"), str)
        and r["video_path"].strip()
    ]

    errors: list[Any] = []
    incoming_errors = payload.get("errors")
    if isinstance(incoming_errors, list):
        errors.extend(incoming_errors)
    for row in rows:
        if row.get("status") == "error" and isinstance(row.get("error"), dict):
            err = dict(row["error"])
            err.setdefault("session_id", row.get("session_id"))
            errors.append(err)

    warnings: list[Any] = []
    incoming_warnings = payload.get("warnings")
    if isinstance(incoming_warnings, list):
        warnings.extend(incoming_warnings)

    counts_reconcile = total_rendered + total_skipped + total_errored == total_requested
    all_terminal = all(r.get("status") in TERMINAL_STATUSES for r in rows)
    processing_complete = bool(rows) and counts_reconcile and all_terminal
    if not rows and total_requested == 0:
        processing_complete = True

    if not counts_reconcile:
        warnings.append(
            {
                "type": "count_mismatch",
                "message": (
                    "total_rendered + total_skipped + total_errored "
                    f"({total_rendered + total_skipped + total_errored}) "
                    f"!= total_requested ({total_requested})"
                ),
            }
        )

    return {
        "rendered_videos": rows,
        "videos_to_analyze": videos_to_analyze,
        "ready_count": len(videos_to_analyze),
        "total_requested": total_requested,
        "total_rendered": total_rendered,
        "total_skipped": total_skipped,
        "total_errored": total_errored,
        "processing_complete": processing_complete,
        "errors": errors,
        "warnings": warnings,
    }


def resolve_output_dir(batch_json: Path, output_dir: str | None) -> Path:
    """Resolve MP4 directory; default to the parent of batch-json when omitted."""
    if output_dir is not None and str(output_dir).strip():
        return Path(output_dir)
    return batch_json.parent


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--batch-json",
        required=True,
        help="Path to build_videos_batch.json written by build_videos",
    )
    parser.add_argument(
        "--output-dir",
        required=False,
        default=None,
        help=(
            "Directory containing rendered MP4 files. "
            "Optional; defaults to the parent directory of --batch-json."
        ),
    )
    args = parser.parse_args(argv)

    batch_path = Path(args.batch_json)
    output_dir = resolve_output_dir(batch_path, args.output_dir)
    payload = _load_batch(batch_path)
    result = normalize_batch(payload, output_dir)
    print(json.dumps(result, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
