#!/usr/bin/env python3
"""
assemble_acceptance_verdicts.py — collect per-comment verdicts into one artifact.

Reads the tool-tagged comments artifact written by
`stage_pr_comments.py` and the per-comment verdict files written by
the orchestrator's `grade_low_confidence` op (with fallback to the
primary-pass `evaluate_acceptance` file when a regrade was skipped), and
emits a single `verdicts.json` artifact for the downstream
`post_acceptance_verdicts.py` script to consume.

Mirrors `merge_grading_verdicts.py` from the code-review orchestrator —
a fan-in step that turns parallel per-item write artifacts back into a
single ordered array.

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {
      "verdict_count": N,
      "actionable_count": A,
      "non_actionable_count": NA,
      "regraded_count": R,
      "missing_verdicts": M
    }

Exit codes:
    0 — Success (including the empty-input case).
    1 — Missing/malformed inputs or write failure.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

# Verdict fields the wire-format poster (post_acceptance_verdicts.py)
# requires on every actionable verdict row beyond the acceptance signal
# (addressed_level / accepted, resolved separately for back-compat).
_REQUIRED_ACTIONABLE_FIELDS = ("confidence", "reasoning")

# The judge's four-way outcome. `full`/`partial` count as accepted (the
# concern was addressed, fully or in part); `none` is not addressed;
# `obsolete` means the concern no longer applies to the merged code (the
# targeted code was removed/rewritten or dropped from scope) and must be
# excluded from the acceptance denominator downstream — neither win nor loss.
_ADDRESSED_LEVELS = ("full", "partial", "none", "obsolete")
_ACCEPTED_LEVELS = ("full", "partial")


def _resolve_addressed(verdict: dict[str, Any]) -> tuple[str | None, bool]:
    """Return (addressed_level, accepted) for one verdict.

    Prefers the judge's four-way `addressed_level`; `accepted` is derived as
    `level in {full, partial}`. Falls back to the legacy boolean `accepted`
    field (level None) so the assembler keeps working on verdicts produced
    before the four-way reframe.
    """
    level = verdict.get("addressed_level")
    if isinstance(level, str) and level in _ADDRESSED_LEVELS:
        return level, level in _ACCEPTED_LEVELS
    accepted = verdict.get("accepted")
    if isinstance(accepted, bool):
        return None, accepted
    return None, False


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_json(path: Path) -> dict[str, Any]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"File is not valid JSON: {path}") from err
    if not isinstance(payload, dict):
        raise ValueError(f"File root must be a JSON object: {path}")
    return payload


def _load_verdict(
    *,
    idx: int,
    regraded_dir: Path,
    primary_dir: Path,
) -> dict[str, Any] | None:
    """Return the verdict for a comment idx, preferring the regraded file.

    Returns None when neither file exists or both are unreadable. The
    poster step treats missing verdicts as non-actionable + dropped.
    """
    regraded_path = regraded_dir / f"{idx}.json"
    primary_path = primary_dir / f"{idx}.json"

    for path in (regraded_path, primary_path):
        if not path.exists():
            continue
        try:
            return _read_json(path)
        except ValueError as err:
            logger.warning("Skipping malformed verdict file %s: %s", path, err)
    return None


def _judge_model_for(verdict: dict[str, Any]) -> tuple[str, bool]:
    """Return (judge_model, extended_thinking_used) for the winning verdict.

    The agent profile does not enable Anthropic's `extended_thinking` API
    parameter (the YAML schema does not surface it as an operation field),
    so `extended_thinking_used` is `False` for every verdict. The metadata
    field is still emitted on the verdict row for forward-compatibility —
    flipping it on later only requires a runner-level change.
    """
    regraded = bool(verdict.get("regraded", False))
    if regraded:
        return ("claude-opus-4-7", False)
    return ("claude-sonnet-4-6", False)


def assemble(
    *,
    concern_map_path: Path,
    primary_dir: Path,
    regraded_dir: Path,
) -> dict[str, Any]:
    payload = _read_json(concern_map_path)
    concerns = payload.get("concerns")
    if not isinstance(concerns, list):
        raise ValueError(
            f"Concern-map file must contain a `concerns` array: {concern_map_path}"
        )

    verdicts: list[dict[str, Any]] = []
    actionable_count = 0
    non_actionable_count = 0
    regraded_count = 0
    missing_count = 0

    for position, concern in enumerate(concerns):
        if not isinstance(concern, dict):
            raise ValueError(
                f"Concern at index {position} must be a JSON object: {concern_map_path}"
            )

        rep_idx = concern.get("representative_idx")
        if isinstance(rep_idx, bool) or not isinstance(rep_idx, int):
            raise ValueError(
                f"Concern at index {position} has a non-integer "
                f"`representative_idx`: {concern_map_path}"
            )
        representative = concern.get("representative")
        if not isinstance(representative, dict):
            raise ValueError(
                f"Concern at index {position} is missing its `representative` "
                f"object: {concern_map_path}"
            )

        # Each concern is judged exactly once, via its representative comment.
        # The resulting verdict stands for every duplicate comment in the
        # concern, so the posted stream carries one llm_verdict row per
        # distinct concern per tool — not one per raw comment.
        verdict_payload = _load_verdict(
            idx=rep_idx, regraded_dir=regraded_dir, primary_dir=primary_dir
        )
        if verdict_payload is None:
            missing_count += 1
            # Fail-open: treat missing verdicts as non-actionable so they
            # drop out of the acceptance denominator without halting the
            # pipeline. Surface via missing_verdicts so it can be alerted on.
            continue

        judge_model, extended_thinking = _judge_model_for(verdict_payload)

        # Identity + provenance fields shared by every emitted row. `concern_id`
        # now ships on the wire (per-concern dedup key downstream); the rest
        # below it stay local-only traceability.
        base_row = {
            "idx": rep_idx,
            "concern_id": concern.get("concern_id"),
            "member_count": concern.get("member_count", 1),
            "member_comment_ids": concern.get("member_comment_ids", []),
            "comment_id": representative.get("id"),
            # `source` is the wire value (literal "human" for people, the
            # bot login otherwise); `author` keeps the real login for
            # clustering and is never posted. Fall back for legacy artifacts.
            "comment_author": representative.get("source")
            or representative.get("author"),
            "subject_type": representative.get("subject_type"),
            "path": representative.get("path"),
            # Local faire-review findings (CREV-540) carry `finding_id`;
            # posted faire-review[bot] comments carry `original_finding_id`
            # parsed from the comment trailer.
            "finding_id": representative.get("finding_id")
            or representative.get("original_finding_id")
            or None,
            "judge_model": judge_model,
            "judge_extended_thinking": extended_thinking,
        }

        actionable = bool(verdict_payload.get("actionable", True))
        if not actionable:
            # Persist non-actionable comments too (verdict_actionable=false) so
            # the classifier's output is auditable and the actionable/total
            # split is queryable. They carry no acceptance signal.
            non_actionable_count += 1
            verdicts.append(
                {
                    **base_row,
                    "actionable": False,
                    "addressed_level": None,
                    "accepted": False,
                    "confidence": float(verdict_payload.get("confidence", 0.0) or 0.0),
                    "reasoning": str(
                        verdict_payload.get("reasoning") or "Classified non-actionable."
                    ),
                }
            )
            continue

        # Actionable: require reasoning/confidence plus an acceptance signal
        # (addressed_level preferred, legacy `accepted` tolerated).
        level, accepted = _resolve_addressed(verdict_payload)
        missing_field: str | None = next(
            (f for f in _REQUIRED_ACTIONABLE_FIELDS if f not in verdict_payload),
            None,
        )
        if (
            missing_field is None
            and level is None
            and "accepted" not in verdict_payload
        ):
            missing_field = "addressed_level|accepted"
        if missing_field is not None:
            logger.warning(
                "Verdict for concern %s (rep idx=%s) missing required field %r; "
                "dropping",
                concern.get("concern_id"),
                rep_idx,
                missing_field,
            )
            missing_count += 1
            continue

        actionable_count += 1
        if verdict_payload.get("regraded", False):
            regraded_count += 1

        verdicts.append(
            {
                **base_row,
                "actionable": True,
                # Four-way outcome (full|partial|none|obsolete) + derived
                # boolean. `accepted = level in {full, partial}`.
                "addressed_level": level,
                "accepted": accepted,
                "confidence": float(verdict_payload["confidence"]),
                "reasoning": str(verdict_payload["reasoning"]),
            }
        )

    return {
        "verdicts": verdicts,
        "concern_count": len(concerns),
        "actionable_count": actionable_count,
        "non_actionable_count": non_actionable_count,
        "regraded_count": regraded_count,
        "missing_verdicts": missing_count,
    }


def _write_output(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--concern-map",
        required=True,
        type=Path,
        help=(
            "Path to concern_map.json (output of prepare_concern_representatives.py)."
        ),
    )
    parser.add_argument(
        "--primary-dir",
        required=True,
        type=Path,
        help="Directory containing per-comment primary-pass verdicts (acceptance/).",
    )
    parser.add_argument(
        "--regraded-dir",
        required=True,
        type=Path,
        help=(
            "Directory containing per-comment regraded verdicts "
            "(acceptance_regraded/). Files here override primary-pass files."
        ),
    )
    parser.add_argument(
        "--verdicts-out",
        required=True,
        type=Path,
        help="Path to write the assembled verdicts JSON artifact.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        result = assemble(
            concern_map_path=args.concern_map,
            primary_dir=args.primary_dir,
            regraded_dir=args.regraded_dir,
        )
        _write_output(args.verdicts_out, {"verdicts": result["verdicts"]})
    except (OSError, ValueError) as err:
        logger.error(str(err))
        return 1

    summary = {
        "verdict_count": len(result["verdicts"]),
        "concern_count": result["concern_count"],
        "actionable_count": result["actionable_count"],
        "non_actionable_count": result["non_actionable_count"],
        "regraded_count": result["regraded_count"],
        "missing_verdicts": result["missing_verdicts"],
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
