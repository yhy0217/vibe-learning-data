#!/usr/bin/env python3
r"""
merge_findings.py — Merge per-skill findings into a single canonical-identity
                    list for the downstream dedup stage.

Reads every per-skill findings JSON written by `perform_reviews` under a
`--findings-dir`, flattens `skill_id` and `triggered_by` onto each finding,
stamps a fresh UUID4 `id` on every finding, and writes the merged list to
`--surviving-out`. Findings are removed (written to `--filtered-out`) when:

  - their `file_path` is a generated file listed in `--generated-files` — checked
    first so generated code is never assessed even if a reviewer anchored on a
    changed line (`filter_reason: out_of_diff_range`); or
  - their `skill_id` is a scoped skill (present in `--review-sets`) and their
    `file_path` is outside that skill's review set
    (`filter_reason: out_of_review_set`); or
  - their `line_range` does not intersect any eligible added (`+`) line in the
    deterministic changed-line set (`filter_reason: out_of_diff_range`). A
    finding with `side: "LEFT"` is about code the PR deletes: its `line_range`
    is in pre-image coordinates and must instead intersect an eligible deleted
    (`-`) line (the artifact's `deleted` map).
    Prefer `--changed-lines-path` (`changed_lines.json` from metadata fetch)
    when provided; that path is authoritative and the step fails if it is
    missing or malformed (no silent fallback to `pr.diff`). When the option is
    omitted, fall back to parsing `--diff-path` for legacy/manual callers.
    On incremental reviews, `pr.diff` may retain hunk context with historical
    `+` lines — the changed-lines artifact is the true incremental set.

(Generated-file drops reuse the existing `out_of_diff_range` reason rather than a
new one because the upstream telemetry endpoint only accepts the current reason
set; these pre-dedup drops are a debug artifact that does not reach telemetry —
the dedup stage re-buckets every carried-forward drop as `filtered_threshold`.
`out_of_review_set` is likewise a debug-only label for the same reason.)

This replaces the earlier `apply_threshold_filter.py`. Threshold filtering at
this stage was empirically dropping real findings at honest mid-confidence
that downstream dedup + grading + conflict resolution could otherwise
surface. Precision tuning now belongs entirely at the operator/UI layer.

Canonical Finding identity (`id`): every finding is stamped with a freshly
minted UUID4 here. This is the only stage in the pipeline that mints `id`;
every downstream stage propagates it verbatim. Any stray `id` from an
upstream per-skill sub-agent is overwritten so identity is pipeline-owned,
not LLM-generated.

A JSON summary is printed to stdout so the orchestrator can surface counts:

    {"surviving_count": N, "filtered_count": K, "skipped_skill_files": S}

Usage:
    python3 merge_findings.py --findings-dir <dir> \\
                              --diff-path <pr.diff> \\
                              [--changed-lines-path <changed_lines.json>] \\
                              --surviving-out <path> \\
                              --filtered-out <path>

Exit codes:
    0 — Success (including the "no per-skill findings produced" case where
        `--findings-dir` does not exist).
    1 — `--findings-dir` exists but is not a directory, or an I/O error.
    2 — Invalid CLI arguments (argparse default).

Per-skill input schema (produced by `perform_reviews`):

    {
      "skill_id": "<str>",
      "triggered_by": ["file:...", "content:..."],
      "findings": [
        {"file_path": "<str>", "line_range": [<int>, <int>], "description": "<str>",
         "confidence": <float>, "severity": <float>}
      ]
    }

Output schema (`surviving_findings.json`):

    {
      "findings": [
        {"id": "<uuid4>", "skill_id": "<str>", "triggered_by": [...],
         "file_path": "<str>", "line_range": [<int>, <int>], "description": "<str>",
         "confidence": <float>, "severity": <float>}
      ]
    }

`filtered_findings.json` holds findings removed for `generated_file` or
`out_of_diff_range` so downstream stages can reference both paths unconditionally.
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
import uuid
from pathlib import Path
from typing import Any, Callable

from diff_changed_lines import (
    LEFT_SIDE,
    finding_side,
    line_range_intersects_changed_lines,
    load_changed_lines,
    load_deleted_lines,
    parse_changed_new_lines,
    parse_deleted_old_lines,
)
from finding_text import compose_description, has_structured_text
from findings_line_range import normalize_finding_line_range
from repo_paths import normalize_diff_path, normalize_path

logger = logging.getLogger(__name__)

OUT_OF_DIFF_RANGE = "out_of_diff_range"
OUT_OF_REVIEW_SET = "out_of_review_set"


def _load_generated_files(path: Path | None) -> set[str]:
    """Load the set of generated repo-relative paths (one per line). Empty if unset."""
    if path is None:
        return set()
    return {
        normalized
        for line in path.read_text(encoding="utf-8").splitlines()
        if (normalized := normalize_path(line))
    }


def _load_review_sets(path: Path | None) -> dict[str, set[str]]:
    """Map each scoped skill's findings-file stem to its allowed repo-relative files.

    Reads the `compute_review_sets` artifact (`{"skills": {stem: {"files": [...]}}}`),
    where `stem` is the sanitized skill id used for the `findings/<stem>.json`
    filename. Keying off the stem lets `merge_findings` enforce scope from the
    orchestrator-controlled filename rather than the model-authored `skill_id`.
    Only scoped skills appear, so an absent stem means "unrestricted". Empty when
    unset or the file is missing/malformed — scoping then enforces nothing.
    """
    if path is None or not path.is_file():
        return {}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        logger.warning("Could not read review sets from %s", path, exc_info=True)
        return {}
    skills = data.get("skills") if isinstance(data, dict) else None
    if not isinstance(skills, dict):
        return {}
    review_sets: dict[str, set[str]] = {}
    for skill_id, spec in skills.items():
        files = spec.get("files") if isinstance(spec, dict) else None
        if not isinstance(files, list):
            continue
        review_sets[skill_id] = {
            normalize_path(f) for f in files if isinstance(f, str) and normalize_path(f)
        }
    return review_sets


def _default_id_factory() -> str:
    return str(uuid.uuid4())


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _write_json(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def _load_skill_payload(path: Path) -> dict[str, Any] | None:
    try:
        raw = path.read_text(encoding="utf-8")
    except OSError:
        logger.warning("Failed to read skill findings file: %s", path, exc_info=True)
        return None

    try:
        payload = json.loads(raw)
    except json.JSONDecodeError:
        logger.warning("Skill findings file is not valid JSON: %s", path, exc_info=True)
        return None

    if not isinstance(payload, dict):
        logger.warning(
            "Skill findings file root is not an object: %s (type=%s)",
            path,
            type(payload).__name__,
        )
        return None

    findings = payload.get("findings")
    if not isinstance(findings, list):
        logger.warning(
            "Skill findings file has no `findings` list: %s (got type=%s)",
            path,
            type(findings).__name__,
        )
        return None

    return payload


def _parse_line_range(finding: dict[str, Any]) -> tuple[int, int] | None:
    raw = finding.get("line_range")
    if (
        not isinstance(raw, list)
        or len(raw) != 2
        or not all(isinstance(line, int) and not isinstance(line, bool) for line in raw)
    ):
        return None
    start, end = raw
    if start > end:
        return None
    return start, end


def _flatten_finding(
    finding: dict[str, Any],
    skill_id: str,
    triggered_by: list[Any],
    id_factory: Callable[[], str],
) -> dict[str, Any]:
    flattened = {
        "skill_id": skill_id,
        "triggered_by": list(triggered_by),
        **finding,
    }
    normalize_finding_line_range(flattened)
    # Later stages and the evaluator read `description`, so a three-field
    # finding also carries its composed text there.
    if has_structured_text(flattened):
        flattened["description"] = compose_description(flattened)
    flattened["id"] = id_factory()
    return flattened


def _anchors_on_changed_line(
    finding: dict[str, Any],
    changed_by_file: dict[str, set[int]],
    deleted_by_file: dict[str, set[int]] | None = None,
) -> bool:
    """True when the finding cites an eligible line on its own diff side.

    `side: "LEFT"` findings must hit a deleted line; every other finding must
    hit an added line.
    """
    if finding_side(finding) == LEFT_SIDE:
        changed_by_file = deleted_by_file or {}
    file_path = finding.get("file_path")
    if not isinstance(file_path, str) or not file_path.strip():
        return False

    line_range = _parse_line_range(finding)
    if line_range is None:
        return False

    return line_range_intersects_changed_lines(
        file_path,
        line_range[0],
        line_range[1],
        changed_by_file,
    )


def merge_findings(
    findings_dir: Path,
    id_factory: Callable[[], str] | None = None,
    *,
    changed_by_file: dict[str, set[int]] | None = None,
    deleted_by_file: dict[str, set[int]] | None = None,
    generated_files: set[str] | None = None,
    review_sets: dict[str, set[str]] | None = None,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]], int]:
    """Merge every finding under `findings_dir`.

    Returns (surviving_findings, filtered_findings, skipped_skill_files).
    Findings are filtered (in this order) when: their `file_path` is in
    `generated_files` (`out_of_diff_range`, so generated code is never assessed);
    their `skill_id` is a scoped skill in `review_sets` and the file is outside
    that skill's review set (`out_of_review_set`); or, when `changed_by_file` is
    provided, they do not intersect a changed (`+`) diff line (`out_of_diff_range`).
    A `side: "LEFT"` finding must intersect a line in `deleted_by_file` instead;
    with no deleted-line map it is always out of range.
    """
    if id_factory is None:
        id_factory = _default_id_factory
    if generated_files is None:
        generated_files = set()
    if review_sets is None:
        review_sets = {}

    surviving: list[dict[str, Any]] = []
    filtered: list[dict[str, Any]] = []
    skipped_skill_files = 0

    if not findings_dir.exists():
        logger.info(
            "Findings directory does not exist; treating as no findings produced: %s",
            findings_dir,
        )
        return surviving, filtered, skipped_skill_files

    for skill_file in sorted(findings_dir.glob("*.json")):
        if not skill_file.is_file():
            continue

        payload = _load_skill_payload(skill_file)
        if payload is None:
            skipped_skill_files += 1
            continue

        skill_id = payload.get("skill_id")
        if not isinstance(skill_id, str) or not skill_id:
            logger.warning(
                "Skill findings file missing `skill_id`: %s — using filename stem",
                skill_file,
            )
            skill_id = skill_file.stem

        # Scope enforcement keys off the findings filename stem, not the
        # model-authored `skill_id` in the payload. `perform_reviews` writes each
        # skill's findings to `<sanitized skill id>.json`, and `compute_review_sets`
        # keys the review-sets manifest by that same stem — so the stem is the
        # orchestrator-controlled join key. A scoped sub-agent that misbehaves (the
        # exact case the backstop exists for) cannot dodge its review set by
        # omitting, misspelling, or copying another skill's `skill_id`.
        enforcement_id = skill_file.stem

        triggered_by_raw = payload.get("triggered_by", [])
        if not isinstance(triggered_by_raw, list):
            triggered_by_raw = []

        for finding in payload["findings"]:
            if not isinstance(finding, dict):
                continue

            flattened = _flatten_finding(
                finding, skill_id, triggered_by_raw, id_factory
            )
            # Canonicalize `side`: keep `LEFT` for deleted-line anchors and drop
            # any other value, so downstream stages see one spelling.
            if finding_side(flattened) == LEFT_SIDE:
                flattened["side"] = LEFT_SIDE
            else:
                flattened.pop("side", None)
            file_path = flattened.get("file_path")
            # The finding path may carry diff decorations (a leading `b/`/`./`);
            # canonicalize it the same way the diff-range anchor does before
            # testing membership in the (repo-relative) generated set.
            if (
                isinstance(file_path, str)
                and normalize_diff_path(file_path) in generated_files
            ):
                # Generated files are never assessed. Tagged with the existing
                # OUT_OF_DIFF_RANGE reason (not a new one) because the upstream
                # telemetry endpoint only accepts the current reason set; these
                # pre-dedup drops do not reach telemetry regardless.
                flattened["filter_reason"] = OUT_OF_DIFF_RANGE
                filtered.append(flattened)
                logger.info(
                    "Filtered generated-file finding: skill=%s file=%s",
                    skill_id,
                    file_path,
                )
                continue
            allowed = review_sets.get(enforcement_id)
            if (
                allowed is not None
                and isinstance(file_path, str)
                and normalize_diff_path(file_path) not in allowed
            ):
                # The skill opted into a scope_filter, so it may only comment on
                # files in its review set. A finding elsewhere is out of scope.
                flattened["filter_reason"] = OUT_OF_REVIEW_SET
                filtered.append(flattened)
                logger.info(
                    "Filtered out-of-review-set finding: skill=%s file=%s",
                    skill_id,
                    file_path,
                )
                continue
            if changed_by_file is not None and not _anchors_on_changed_line(
                flattened, changed_by_file, deleted_by_file
            ):
                flattened["filter_reason"] = OUT_OF_DIFF_RANGE
                filtered.append(flattened)
                logger.info(
                    "Filtered out-of-diff-range finding: skill=%s file=%s "
                    "line_range=%s side=%s",
                    skill_id,
                    flattened.get("file_path"),
                    flattened.get("line_range"),
                    finding_side(flattened),
                )
                continue

            surviving.append(flattened)

    return surviving, filtered, skipped_skill_files


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--findings-dir", required=True, type=Path)
    parser.add_argument(
        "--diff-path",
        required=True,
        type=Path,
        help=(
            "Unified PR diff. Used as the changed-line source only when "
            "--changed-lines-path is omitted (legacy/manual callers)."
        ),
    )
    parser.add_argument(
        "--changed-lines-path",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional changed_lines.json from fetch_pr_metadata / fetch_sha_metadata. "
            "When provided, this is the authoritative set of post-image lines "
            "findings may anchor on. Missing or malformed files fail the step "
            "(no fallback to --diff-path)."
        ),
    )
    parser.add_argument("--surviving-out", required=True, type=Path)
    parser.add_argument("--filtered-out", required=True, type=Path)
    parser.add_argument(
        "--generated-files",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to a newline-delimited list of generated repo-relative "
            "paths (from filter_generated_files.py). Findings on these files are "
            "dropped with filter_reason: generated_file."
        ),
    )
    parser.add_argument(
        "--review-sets",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to the compute_review_sets.py artifact "
            '({"skills": {id: {"files": [...]}}}). A scoped skill\'s findings on '
            "files outside its review set are dropped with "
            "filter_reason: out_of_review_set. Skills absent from the file are "
            "unrestricted."
        ),
    )
    args = parser.parse_args(argv)

    if args.findings_dir.exists() and not args.findings_dir.is_dir():
        logger.error("--findings-dir is not a directory: %s", args.findings_dir)
        return 1

    if args.changed_lines_path is not None:
        changed_by_file = load_changed_lines(args.changed_lines_path)
        deleted_by_file = load_deleted_lines(args.changed_lines_path)
        if changed_by_file is None:
            logger.error(
                "--changed-lines-path missing or malformed (refusing to fall "
                "back to --diff-path): %s",
                args.changed_lines_path,
            )
            return 1
    else:
        try:
            diff_text = args.diff_path.read_text(encoding="utf-8")
        except OSError:
            logger.exception("Failed to read --diff-path: %s", args.diff_path)
            return 1
        changed_by_file = parse_changed_new_lines(diff_text)
        deleted_by_file = parse_deleted_old_lines(diff_text)

    generated_path: Path | None = args.generated_files
    if generated_path is not None and not generated_path.is_file():
        # Tolerate a missing list (e.g. a run where no files were classified):
        # treat as "no generated files" rather than failing the merge.
        logger.warning(
            "--generated-files not found; treating as empty: %s", generated_path
        )
        generated_path = None

    try:
        generated_files = _load_generated_files(generated_path)
        review_sets = _load_review_sets(args.review_sets)
        surviving, filtered, skipped = merge_findings(
            args.findings_dir,
            changed_by_file=changed_by_file,
            deleted_by_file=deleted_by_file,
            generated_files=generated_files,
            review_sets=review_sets,
        )
    except OSError:
        logger.exception("Unrecoverable I/O error during merge")
        return 1

    try:
        _write_json(args.surviving_out, {"findings": surviving})
        _write_json(args.filtered_out, {"findings": filtered})
    except OSError:
        logger.exception("Failed to write output file")
        return 1

    print(
        json.dumps(
            {
                "surviving_count": len(surviving),
                "filtered_count": len(filtered),
                "skipped_skill_files": skipped,
            }
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
