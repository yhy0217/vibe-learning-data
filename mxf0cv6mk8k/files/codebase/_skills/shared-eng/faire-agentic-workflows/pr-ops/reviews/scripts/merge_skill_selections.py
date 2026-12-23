#!/usr/bin/env python3
"""
merge_skill_selections.py — Stage 2b: union deterministic + dynamic skill picks.

Reads two streams of skill selections — one from the deterministic
`discover_skills` step (read from a file written by that script), one
from the `select_context_skills` step (read from a file written by the
LLM op) — and emits the union as the iteration source consumed by
`perform_reviews`.

Both streams are loaded from disk (not passed inline through `args`)
because the runner renders string args via Jinja's NativeEnvironment,
which round-trips a `tojson`-rendered list back into Python objects —
defeating serialization and tripping `build_script_flags`' "no dict
values" guard. File handoff sidesteps that round-trip entirely.

Merge policy:

  - Deterministic entries are preserved in their input order at the
    front of the merged list.
  - Dynamic entries that introduce a new `id` are appended at the end in
    their input order.
  - When an `id` appears in BOTH streams, the deterministic entry wins
    (it carries explicit author intent via review-trigger frontmatter).
    Any `triggered_by` entries from the dynamic entry that the
    deterministic entry does not already carry are appended to the
    deterministic entry's `triggered_by`. This preserves observability
    that dynamic selection also picked the skill without double-spending
    it as two separate reviewer sub-agents downstream.

The merged manifest is written to `--out-path` AND emitted to stdout
so the orchestrator can surface it via its `outputs:` block. Stdout
JSON shape:

    {
      "merged_skills": [ ... ],
      "deterministic_count": N,
      "dynamic_count": N,
      "overlap_count": N,
      "merged_count": N
    }

Per-entry schema (matches `discover_skills.selected_skills`):

    {
      "id": "<str>",
      "path": "<str>",
      "review_model": "<str>" | null,
      "review_model_params": {"<name>": "<value>", ...} | null,
      "product_area": "<str>" | null,
      "triggered_by": ["<str>", ...]
    }

Usage:
    python3 merge_skill_selections.py \
        --deterministic-path <path> \
        --dynamic-path <path> \
        --out-path <path>

Exit codes:
    0 — Success (including the "both streams empty" case).
    1 — Unrecoverable IO error writing the merged manifest.
    2 — Invalid CLI arguments (argparse default).

Robustness:

  - `--deterministic-path` and `--dynamic-path` may each be missing on
    disk, malformed JSON, or have an unexpected root shape. Each case
    is treated as "no picks from that stream" with a WARNING — the
    merge stage is fail-open by design so that a bad upstream output
    does not halt the review pipeline. Both loaders accept either a
    bare JSON array as root or an object containing a `selected_skills`
    or `skills` array.
  - Individual entries missing `id` or `path` are skipped with a
    WARNING. Malformed `triggered_by` is coerced to an empty list.
  - `review_model` and `review_model_params` from dynamic-sourced
    entries are ALWAYS forced to `null`, even when the LLM emits
    values. Model selection must not be LLM-authored — a hallucinated
    model name or parameter would otherwise reach the per-skill review
    sub-agent if `perform_reviews` ever reads these fields again.
    Deterministic-sourced values are preserved (they come from
    author-controlled SKILL.md frontmatter via
    `discover_skills.py`).
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

DYNAMIC_TRIGGER_PREFIX = "dynamic_selected:"


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _load_skills_file(path: Path, *, source: str) -> list[Any]:
    """Read a skill-selections JSON file at `path`.

    Returns the list of skill entries. Missing file, unreadable file,
    malformed JSON, and unexpected root shape are all logged at
    WARNING and treated as no picks — merge is fail-open by design so
    that a bad upstream output does not halt the review pipeline.

    Accepted root shapes:
      - bare JSON array of entries
      - JSON object with a `selected_skills` array (discover_skills shape)
      - JSON object with a `skills` array (select_context_skills shape)

    `source` is purely for log context ("deterministic" / "dynamic") so a
    noisy stream surfaces at the right blame target.
    """
    if not path.exists():
        logger.info(
            "%s selection file does not exist; treating as no picks: %s",
            source,
            path,
        )
        return []

    try:
        raw = path.read_text(encoding="utf-8")
    except OSError:
        logger.warning(
            "Failed to read %s selection file: %s; treating as no picks",
            source,
            path,
            exc_info=True,
        )
        return []

    try:
        parsed = json.loads(raw)
    except json.JSONDecodeError:
        logger.warning(
            "%s selection file is not valid JSON: %s; treating as no picks",
            source,
            path,
            exc_info=True,
        )
        return []

    if isinstance(parsed, list):
        return parsed
    if isinstance(parsed, dict):
        for key in ("selected_skills", "skills"):
            inner = parsed.get(key)
            if isinstance(inner, list):
                return inner
        logger.warning(
            "%s selection file has no `selected_skills` or `skills` array: "
            "%s; treating as no picks (got keys=%s)",
            source,
            path,
            sorted(parsed.keys()),
        )
        return []

    logger.warning(
        "%s selection file root is not an array or object: %s; treating as "
        "no picks (got type=%s)",
        source,
        path,
        type(parsed).__name__,
    )
    return []


def _coerce_entry(entry: Any, source: str) -> dict[str, Any] | None:
    """Validate and normalize a single skill entry.

    Returns a fresh dict with `id`, `path`, `review_model`,
    `triggered_by`, plus any extra fields preserved from the input.
    Returns `None` when the entry is missing `id` or `path`.

    `source` is purely for log context ("deterministic" or "dynamic") so
    a noisy stream surfaces at the right blame target.
    """
    if not isinstance(entry, dict):
        logger.warning(
            "%s skill entry is not an object; skipping (got type=%s)",
            source,
            type(entry).__name__,
        )
        return None

    skill_id = entry.get("id")
    if not isinstance(skill_id, str) or not skill_id.strip():
        logger.warning(
            "%s skill entry missing valid `id`; skipping (raw=%r)",
            source,
            entry,
        )
        return None

    skill_path = entry.get("path")
    if not isinstance(skill_path, str) or not skill_path.strip():
        logger.warning(
            "%s skill entry missing valid `path`; skipping id=%s",
            source,
            skill_id,
        )
        return None

    triggered_by_raw = entry.get("triggered_by", [])
    if isinstance(triggered_by_raw, list):
        triggered_by = [t for t in triggered_by_raw if isinstance(t, str)]
    else:
        logger.warning(
            "%s skill entry has non-list `triggered_by`; coercing to empty "
            "(id=%s, raw type=%s)",
            source,
            skill_id,
            type(triggered_by_raw).__name__,
        )
        triggered_by = []

    review_model = entry.get("review_model")
    review_model_params = entry.get("review_model_params")
    if source == "dynamic":
        if review_model is not None or review_model_params is not None:
            logger.warning(
                "dynamic skill entry violated null model-selection contract; "
                "forcing to null (id=%s, review_model=%r, review_model_params=%r). "
                "Model selection must not be LLM-authored.",
                skill_id,
                review_model,
                review_model_params,
            )
        review_model = None
        review_model_params = None
    else:
        if review_model is not None and not isinstance(review_model, str):
            logger.warning(
                "deterministic skill entry has non-string `review_model`; "
                "coercing to null (id=%s, raw type=%s)",
                skill_id,
                type(review_model).__name__,
            )
            review_model = None
        if review_model_params is not None and not (
            isinstance(review_model_params, dict)
            and all(
                isinstance(k, str) and isinstance(v, str)
                for k, v in review_model_params.items()
            )
        ):
            logger.warning(
                "deterministic skill entry has malformed `review_model_params` "
                "(expected a string-to-string mapping); coercing to null "
                "(id=%s, raw type=%s)",
                skill_id,
                type(review_model_params).__name__,
            )
            review_model_params = None

    normalized: dict[str, Any] = {
        "id": skill_id,
        "path": skill_path,
        "review_model": review_model,
        "review_model_params": review_model_params,
        "triggered_by": triggered_by,
    }

    for key, value in entry.items():
        if key not in normalized:
            normalized[key] = value

    return normalized


def merge_selections(
    deterministic: list[Any],
    dynamic: list[Any],
) -> tuple[list[dict[str, Any]], dict[str, int]]:
    """Merge the two streams. Deterministic wins on id overlap.

    Returns `(merged, counts)` where `counts` carries the four telemetry
    integers consumed by the orchestrator's `outputs:` block.
    """
    merged: list[dict[str, Any]] = []
    by_id: dict[str, dict[str, Any]] = {}

    deterministic_count = 0
    for entry in deterministic:
        normalized = _coerce_entry(entry, source="deterministic")
        if normalized is None:
            continue
        deterministic_count += 1
        if normalized["id"] in by_id:
            logger.warning(
                "Duplicate deterministic skill id; keeping first occurrence: %s",
                normalized["id"],
            )
            continue
        merged.append(normalized)
        by_id[normalized["id"]] = normalized

    dynamic_count = 0
    overlap_count = 0
    for entry in dynamic:
        normalized = _coerce_entry(entry, source="dynamic")
        if normalized is None:
            continue
        dynamic_count += 1
        existing = by_id.get(normalized["id"])
        if existing is not None:
            overlap_count += 1
            for reason in normalized["triggered_by"]:
                if reason not in existing["triggered_by"]:
                    existing["triggered_by"].append(reason)
            continue
        merged.append(normalized)
        by_id[normalized["id"]] = normalized

    counts = {
        "deterministic_count": deterministic_count,
        "dynamic_count": dynamic_count,
        "overlap_count": overlap_count,
        "merged_count": len(merged),
    }
    return merged, counts


def _write_json(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def run_merge(
    deterministic_path: Path,
    dynamic_path: Path,
    out_path: Path,
) -> dict[str, Any]:
    """Pure entry point used by tests and the CLI.

    Returns the dict that the CLI prints to stdout, which is also the
    payload exposed to the orchestrator via its `outputs:` block.
    """
    deterministic = _load_skills_file(deterministic_path, source="deterministic")
    dynamic = _load_skills_file(dynamic_path, source="dynamic")
    merged, counts = merge_selections(deterministic, dynamic)

    payload = {"merged_skills": merged, **counts}
    _write_json(out_path, payload)
    return payload


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--deterministic-path",
        required=True,
        type=Path,
        help=(
            "Path to the JSON file written by `discover_skills`. "
            "Missing or malformed files are treated as no deterministic "
            "picks. Accepts a bare JSON array or an object with a "
            "`selected_skills`/`skills` array."
        ),
    )
    parser.add_argument(
        "--dynamic-path",
        required=True,
        type=Path,
        help=(
            "Path to the JSON file written by `select_context_skills`. "
            "Missing or malformed files are treated as no dynamic picks."
        ),
    )
    parser.add_argument(
        "--out-path",
        required=True,
        type=Path,
        help="Path to write the merged manifest as JSON.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    try:
        payload = run_merge(
            deterministic_path=args.deterministic_path,
            dynamic_path=args.dynamic_path,
            out_path=args.out_path,
        )
    except OSError:
        logger.exception("Fatal I/O error writing merged manifest")
        return 1
    except Exception:
        logger.exception("Unexpected fatal error during merge")
        return 1

    json.dump(payload, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
