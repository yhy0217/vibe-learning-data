#!/usr/bin/env python3
"""apply_filter_decisions.py — Write a filter stage's findings from its decisions.

`apply_dedup_filter` and `resolve_conflicts` are LLM ops that decide which
findings to suppress. They used to write both full output files themselves.
Without Bash (VALI-265) the model had to retype every finding with Write,
which cost 3-13% more per review. Now each LLM op writes only a small
decisions file, and this script builds the output files from the stage's
input files plus those decisions. The model still makes every judgment; this
script only applies them. Output paths, shapes and fields are unchanged, so
every downstream reader is unchanged.

  --stage dedup     (runs as `write_dedup_findings` after `apply_dedup_filter`)
                    Inputs: `graded/{surviving,filtered}_findings.json`.
                    Decisions (`dedup/decisions.json`):

                      {
                        "suppressed": [
                          {"id": "<suppressed finding id>",
                           "dedup_reason": "<short explanation>",
                           "dedup_canonical_id": "<id of the current-run
                             finding that beat it; OMIT for a match against an
                             existing PR comment>"}
                        ],
                        "canonical_edits": [
                          {"id": "<canonical finding id>",
                           "problem_summary" | "problem_details" | "action" |
                           "description" | "debug_reason": "<new text>"}
                        ]
                      }

                    - `dedup/surviving_findings.json` = surviving input minus
                      suppressed findings, in input order. A canonical finding
                      gets its edited text fields; every other finding is
                      written unchanged.
                    - `dedup/filtered_findings.json` = every
                      `graded/filtered_findings.json` entry with
                      `grading_outcome: "filtered_threshold"` (as
                      `pass_through_empty_findings.py --stage dedup` does),
                      then the suppressed findings in input order with
                      `grading_outcome: "filtered_dedup"`, `dedup_reason` and,
                      when given, `dedup_canonical_id`.

  --stage conflict  (runs as `write_conflict_findings` after
                    `resolve_conflicts`)
                    Inputs: `grading/{surviving,filtered}_findings.json` and
                    `selected_skills_merged.json`.
                    Decisions (`conflict/decisions.json`):

                      {
                        "skill_contraventions": [
                          {"id": "<suppressed finding id>",
                           "contravened_skill_id": "<selected skill id>",
                           "skill_contravention_reason": "<short explanation>"}
                        ],
                        "conflict_suppressions": [
                          {"id": "<suppressed finding id>",
                           "conflict_winner_id": "<id of the Cluster winner>",
                           "conflict_reason": "<why it lost>",
                           "annotation_summary": "<neutral one-sentence summary
                             of this finding's recommendation, for the
                             winner's conflict_annotations>"}
                        ],
                        "malformed_output": false
                      }

                    - `conflict/surviving_findings.json` = surviving input
                      minus suppressed findings, in input order. Each Cluster
                      winner gets `conflict_annotations`: one
                      `{"id", "skill_id", "summary"}` entry per finding that
                      names it as `conflict_winner_id`, in input order.
                    - `conflict/filtered_findings.json` = every
                      `grading/filtered_findings.json` entry unchanged, then
                      `filtered_skill_contravention` entries, then
                      `conflict_suppressed` entries (each group in input
                      order). `conflict_winner_skill_id` is copied from the
                      winner, so the model does not have to retype it.
                    - With no suppressions, both files are byte-for-byte
                      copies of their inputs (the prompt's "Zero-Cluster
                      case"). `malformed_output: true` (the prompt's fail-open
                      path) also writes copies and requires empty lists.

The decisions are checked before anything is written: every `id` must name a
finding in the surviving input, no finding may be suppressed twice, a winner or
canonical finding must survive, and unknown keys are rejected. The script never
guesses what the model meant:

    - Either stage: a missing or invalid decisions file fails open, because a
      bad decisions file must not stop posting and approval. Nothing is
      suppressed or edited, `*/surviving_findings.json` is a verbatim copy of
      the input, and the reason is logged as an error. Any other error while
      applying the decisions (a bug here, or an input shape this script does
      not expect) fails open the same way, with its traceback logged. Only an
      unreadable findings input file exits 1.
    - conflict also writes `conflict/filtered_findings.json` as a verbatim
      copy and reports `malformed_output: true`, as the `resolve_conflicts`
      prompt promises.

A JSON summary with the replaced op's output names is printed to stdout:

    dedup:    {"surviving_count": N, "dedup_filtered_count": N,
               "total_filtered_count": N}
    conflict: {"surviving_count": N, "skill_contravention_filtered_count": N,
               "conflict_suppressed_count": N, "total_filtered_count": N,
               "malformed_output": bool}

Exit codes:
    0 — Success.
    1 — Missing or malformed input findings file.
    2 — Invalid CLI arguments.
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

from pass_through_empty_findings import (
    carry_forward_threshold_drops,
    read_findings,
    write_findings,
    write_text,
)

logger = logging.getLogger(__name__)

STAGES = ("dedup", "conflict")

FILTERED_DEDUP_OUTCOME = "filtered_dedup"
SKILL_CONTRAVENTION_OUTCOME = "filtered_skill_contravention"
CONFLICT_SUPPRESSED_OUTCOME = "conflict_suppressed"

# Text fields the dedup model may rewrite on a canonical finding. A finding
# with `problem_summary` is built from the three structured fields, so its
# `description` stays as it is; an older finding has only `description`.
STRUCTURED_TEXT_FIELDS = ("problem_summary", "problem_details", "action")
DEDUP_EDIT_FIELDS = (*STRUCTURED_TEXT_FIELDS, "description", "debug_reason")
# Scripts search posted comments for these hidden lines at the end of
# `action` (for example the comment signature).
HIDDEN_LINE_PREFIX = "[//]: #"


class DecisionError(ValueError):
    """The decisions file does not match the stage's input findings."""


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_decisions(path: Path) -> dict[str, Any]:
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as err:
        raise DecisionError(f"Failed to read decisions file: {path}") from err
    try:
        payload = json.loads(text)
    except json.JSONDecodeError as err:
        raise DecisionError(f"Decisions file is not valid JSON: {path}") from err
    if not isinstance(payload, dict):
        raise DecisionError(f"Decisions file root must be a JSON object: {path}")
    return payload


def _check_keys(
    entry: Any, where: str, *, required: tuple[str, ...], optional: tuple[str, ...]
) -> dict[str, Any]:
    if not isinstance(entry, dict):
        raise DecisionError(f"{where} must be a JSON object")
    unknown = sorted(set(entry) - set(required) - set(optional))
    if unknown:
        raise DecisionError(f"{where} has unknown keys: {unknown}")
    for key in (*required, *(k for k in optional if k in entry)):
        if key not in entry:
            raise DecisionError(f"{where} is missing `{key}`")
        value = entry[key]
        if not isinstance(value, str) or not value.strip():
            raise DecisionError(f"{where}.{key} must be a non-empty string")
    return entry


def _decision_list(
    decisions: dict[str, Any],
    key: str,
    *,
    required: tuple[str, ...],
    optional: tuple[str, ...] = (),
) -> list[dict[str, Any]]:
    entries = decisions.get(key, [])
    if not isinstance(entries, list):
        raise DecisionError(f"`{key}` must be a list")
    return [
        _check_keys(entry, f"{key}[{index}]", required=required, optional=optional)
        for index, entry in enumerate(entries)
    ]


def _check_top_level_keys(decisions: dict[str, Any], allowed: tuple[str, ...]) -> None:
    unknown = sorted(set(decisions) - set(allowed))
    if unknown:
        raise DecisionError(f"Decisions file has unknown keys: {unknown}")


def _index_by_id(findings: list[dict[str, Any]], path: Path) -> dict[str, int]:
    index: dict[str, int] = {}
    for position, finding in enumerate(findings):
        finding_id = finding.get("id")
        if not isinstance(finding_id, str) or not finding_id:
            raise ValueError(f"`findings[{position}]` has no `id`: {path}")
        if finding_id in index:
            raise ValueError(f"Duplicate finding id {finding_id!r}: {path}")
        index[finding_id] = position
    return index


def _check_known(finding_id: str, known: dict[str, int], where: str) -> None:
    if finding_id not in known:
        raise DecisionError(
            f"{where} names id {finding_id!r}, which is not in the surviving input"
        )


def _check_suppressed_once(
    entries: list[tuple[str, str]], known: dict[str, int]
) -> set[str]:
    """`entries` is (id, where). Return the suppressed ids."""
    seen: dict[str, str] = {}
    for finding_id, where in entries:
        _check_known(finding_id, known, where)
        if finding_id in seen:
            raise DecisionError(
                f"id {finding_id!r} is suppressed twice ({seen[finding_id]} and {where})"
            )
        seen[finding_id] = where
    return set(seen)


def _check_survivor(
    finding_id: str,
    own_id: str,
    known: dict[str, int],
    suppressed: set[str],
    where: str,
) -> None:
    _check_known(finding_id, known, where)
    if finding_id == own_id:
        raise DecisionError(f"{where} points at its own id {own_id!r}")
    if finding_id in suppressed:
        raise DecisionError(
            f"{where} points at {finding_id!r}, which is suppressed too; "
            "a winner or canonical finding must survive"
        )


def _keep_hidden_lines(original: str, edited: str) -> str:
    """Re-append hidden `[//]: # (...)` lines the edit dropped from `action`."""
    hidden = [
        line
        for line in original.splitlines()
        if line.strip().startswith(HIDDEN_LINE_PREFIX) and line not in edited
    ]
    if not hidden:
        return edited
    logger.warning(
        "edited `action` dropped %d hidden line(s); re-appending", len(hidden)
    )
    return edited.rstrip("\n") + "\n\n" + "\n".join(hidden)


def _apply_dedup(
    *,
    surviving: list[dict[str, Any]],
    filtered: list[dict[str, Any]],
    decisions: dict[str, Any],
    known: dict[str, int],
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    _check_top_level_keys(decisions, ("suppressed", "canonical_edits"))
    suppressed_entries = _decision_list(
        decisions,
        "suppressed",
        required=("id", "dedup_reason"),
        optional=("dedup_canonical_id",),
    )
    edit_entries = _decision_list(
        decisions, "canonical_edits", required=("id",), optional=DEDUP_EDIT_FIELDS
    )

    suppressed = _check_suppressed_once(
        [(e["id"], f"suppressed[{i}]") for i, e in enumerate(suppressed_entries)],
        known,
    )
    canonical_ids: set[str] = set()
    for index, entry in enumerate(suppressed_entries):
        canonical_id = entry.get("dedup_canonical_id")
        if canonical_id is not None:
            _check_survivor(
                canonical_id,
                entry["id"],
                known,
                suppressed,
                f"suppressed[{index}].dedup_canonical_id",
            )
            canonical_ids.add(canonical_id)

    edits: dict[str, dict[str, str]] = {}
    for index, entry in enumerate(edit_entries):
        where = f"canonical_edits[{index}]"
        finding_id = entry["id"]
        _check_known(finding_id, known, where)
        if finding_id in edits:
            raise DecisionError(f"{where} edits id {finding_id!r} twice")
        if finding_id not in canonical_ids:
            raise DecisionError(
                f"{where} edits {finding_id!r}, but no suppressed finding names "
                "it as `dedup_canonical_id`; only a canonical finding may change"
            )
        fields = {k: v for k, v in entry.items() if k != "id"}
        if not fields:
            raise DecisionError(f"{where} changes no field")
        finding = surviving[known[finding_id]]
        if "problem_summary" in finding:
            if "description" in fields:
                raise DecisionError(
                    f"{where} edits `description`, but {finding_id!r} has "
                    "`problem_summary`; edit problem_summary/problem_details/"
                    "action instead"
                )
        else:
            added = sorted(set(fields) & set(STRUCTURED_TEXT_FIELDS))
            if added:
                raise DecisionError(
                    f"{where} adds {added} to {finding_id!r}, which has only "
                    "`description`; edit `description` instead"
                )
        if "action" in fields and isinstance(finding.get("action"), str):
            fields["action"] = _keep_hidden_lines(finding["action"], fields["action"])
        edits[finding_id] = fields

    surviving_out: list[dict[str, Any]] = []
    dropped: list[dict[str, Any]] = []
    entry_by_id = {entry["id"]: entry for entry in suppressed_entries}
    for finding in surviving:
        finding_id = finding["id"]
        entry = entry_by_id.get(finding_id)
        if entry is None:
            surviving_out.append({**finding, **edits.get(finding_id, {})})
            continue
        suppressed_finding = {
            **finding,
            "grading_outcome": FILTERED_DEDUP_OUTCOME,
            "dedup_reason": entry["dedup_reason"],
        }
        if "dedup_canonical_id" in entry:
            suppressed_finding["dedup_canonical_id"] = entry["dedup_canonical_id"]
        else:
            # Existing-comment match: no Finding beat it, so no pointer.
            suppressed_finding.pop("dedup_canonical_id", None)
        dropped.append(suppressed_finding)
    return surviving_out, carry_forward_threshold_drops(filtered) + dropped


def _selected_skill_ids(path: Path | None) -> set[str] | None:
    """Skill ids from `selected_skills_merged.json`, or None if unreadable."""
    if path is None:
        return None
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return None
    skills = payload.get("merged_skills") if isinstance(payload, dict) else None
    if not isinstance(skills, list):
        return None
    return {
        skill["id"]
        for skill in skills
        if isinstance(skill, dict) and isinstance(skill.get("id"), str)
    }


def _apply_conflict(
    *,
    surviving: list[dict[str, Any]],
    filtered: list[dict[str, Any]],
    decisions: dict[str, Any],
    known: dict[str, int],
    selected_skills: Path | None,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]], int, int, bool]:
    _check_top_level_keys(
        decisions, ("skill_contraventions", "conflict_suppressions", "malformed_output")
    )
    malformed = decisions.get("malformed_output", False)
    if not isinstance(malformed, bool):
        raise DecisionError("`malformed_output` must be true or false")
    contraventions = _decision_list(
        decisions,
        "skill_contraventions",
        required=("id", "contravened_skill_id", "skill_contravention_reason"),
    )
    losers = _decision_list(
        decisions,
        "conflict_suppressions",
        required=("id", "conflict_winner_id", "conflict_reason", "annotation_summary"),
    )
    if malformed and (contraventions or losers):
        raise DecisionError(
            "`malformed_output: true` means nothing was suppressed, but the "
            "suppression lists are not empty"
        )

    if contraventions:
        skill_ids = _selected_skill_ids(selected_skills)
        if skill_ids is None:
            # The prompt fails open for skill contravention only when the
            # manifest is unreadable; ordinary conflict resolution still runs.
            logger.warning(
                "ignoring %d skill_contraventions: the selected skills "
                "manifest is missing or malformed",
                len(contraventions),
            )
            contraventions = []
            skill_ids = set()
        for index, entry in enumerate(contraventions):
            if entry["contravened_skill_id"] not in skill_ids:
                raise DecisionError(
                    f"skill_contraventions[{index}].contravened_skill_id "
                    f"{entry['contravened_skill_id']!r} is not a selected skill"
                )
    suppressed = _check_suppressed_once(
        [(e["id"], f"skill_contraventions[{i}]") for i, e in enumerate(contraventions)]
        + [(e["id"], f"conflict_suppressions[{i}]") for i, e in enumerate(losers)],
        known,
    )
    for index, entry in enumerate(losers):
        _check_survivor(
            entry["conflict_winner_id"],
            entry["id"],
            known,
            suppressed,
            f"conflict_suppressions[{index}].conflict_winner_id",
        )

    contravention_by_id = {entry["id"]: entry for entry in contraventions}
    loser_by_id = {entry["id"]: entry for entry in losers}
    annotations: dict[str, list[dict[str, Any]]] = {}
    for finding in surviving:
        entry = loser_by_id.get(finding["id"])
        if entry is not None:
            annotations.setdefault(entry["conflict_winner_id"], []).append(
                {
                    "id": finding["id"],
                    "skill_id": finding.get("skill_id"),
                    "summary": entry["annotation_summary"],
                }
            )

    surviving_out: list[dict[str, Any]] = []
    contravened: list[dict[str, Any]] = []
    conflict_dropped: list[dict[str, Any]] = []
    for finding in surviving:
        finding_id = finding["id"]
        if finding_id in contravention_by_id:
            entry = contravention_by_id[finding_id]
            contravened.append(
                {
                    **finding,
                    "grading_outcome": SKILL_CONTRAVENTION_OUTCOME,
                    "contravened_skill_id": entry["contravened_skill_id"],
                    "skill_contravention_reason": entry["skill_contravention_reason"],
                }
            )
        elif finding_id in loser_by_id:
            entry = loser_by_id[finding_id]
            winner = surviving[known[entry["conflict_winner_id"]]]
            conflict_dropped.append(
                {
                    **finding,
                    "grading_outcome": CONFLICT_SUPPRESSED_OUTCOME,
                    "conflict_winner_skill_id": winner.get("skill_id"),
                    "conflict_winner_id": entry["conflict_winner_id"],
                    "conflict_reason": entry["conflict_reason"],
                }
            )
        elif finding_id in annotations:
            surviving_out.append(
                {**finding, "conflict_annotations": annotations[finding_id]}
            )
        else:
            surviving_out.append(finding)
    return (
        surviving_out,
        filtered + contravened + conflict_dropped,
        len(contravened),
        len(conflict_dropped),
        malformed,
    )


def _log_fail_open(stage: str, decisions: Path, err: Exception) -> None:
    """Log why a stage is failing open (suppressing nothing).

    A `DecisionError` is an expected model slip, so its message is enough.
    Any other exception is a bug in this script or an input shape it did not
    expect, so log the traceback too.
    """
    if isinstance(err, DecisionError):
        logger.error(
            "invalid %s decisions in %s, failing open (nothing suppressed): %s",
            stage,
            decisions,
            err,
        )
    else:
        logger.exception(
            "unexpected error applying %s decisions from %s, failing open "
            "(nothing suppressed)",
            stage,
            decisions,
        )


def run(
    *,
    stage: str,
    surviving_findings: Path,
    filtered_findings: Path,
    decisions: Path,
    surviving_out: Path,
    filtered_out: Path,
    selected_skills: Path | None = None,
) -> dict[str, Any]:
    if stage not in STAGES:
        raise ValueError(f"stage must be one of {STAGES}, got {stage!r}")
    surviving_text, surviving = read_findings(surviving_findings)
    filtered_text, filtered = read_findings(filtered_findings)
    known = _index_by_id(surviving, surviving_findings)

    if stage == "dedup":
        try:
            surviving_list, filtered_list = _apply_dedup(
                surviving=surviving,
                filtered=filtered,
                decisions=_read_decisions(decisions),
                known=known,
            )
        except Exception as err:  # noqa: BLE001 - fail open on any error, see below
            # A bad decisions file, or a bug in applying it, must not stop
            # posting and approval. Suppress nothing and edit nothing: the
            # worst case is a duplicate comment.
            _log_fail_open("dedup", decisions, err)
            surviving_list, filtered_list = (
                surviving,
                carry_forward_threshold_drops(filtered),
            )
        # Everything is validated above, before any file is written.
        if surviving_list == surviving:
            write_text(surviving_out, surviving_text)
        else:
            write_findings(surviving_out, surviving_list)
        write_findings(filtered_out, filtered_list)
        return {
            "surviving_count": len(surviving_list),
            "dedup_filtered_count": len(surviving) - len(surviving_list),
            "total_filtered_count": len(filtered_list),
        }

    try:
        surviving_list, filtered_list, contravened, conflict_dropped, malformed = (
            _apply_conflict(
                surviving=surviving,
                filtered=filtered,
                decisions=_read_decisions(decisions),
                known=known,
                selected_skills=selected_skills,
            )
        )
    except Exception as err:  # noqa: BLE001 - fail open on any error, see below
        # The resolve_conflicts prompt promises fail-open: a bad decisions
        # file, or a bug in applying it, must not stop posting and approval.
        # Suppress nothing and report it through `malformed_output`.
        _log_fail_open("conflict", decisions, err)
        surviving_list, filtered_list, contravened, conflict_dropped, malformed = (
            surviving,
            filtered,
            0,
            0,
            True,
        )
    if contravened or conflict_dropped:
        write_findings(surviving_out, surviving_list)
        write_findings(filtered_out, filtered_list)
    else:
        # Zero-Cluster case and fail-open path: verbatim copies.
        write_text(surviving_out, surviving_text)
        write_text(filtered_out, filtered_text)
    return {
        "surviving_count": len(surviving_list),
        "skill_contravention_filtered_count": contravened,
        "conflict_suppressed_count": conflict_dropped,
        "total_filtered_count": len(filtered_list),
        "malformed_output": malformed,
    }


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stage", required=True, choices=STAGES)
    parser.add_argument("--surviving-findings", required=True, type=Path)
    parser.add_argument("--filtered-findings", required=True, type=Path)
    parser.add_argument("--decisions", required=True, type=Path)
    parser.add_argument("--surviving-out", required=True, type=Path)
    parser.add_argument("--filtered-out", required=True, type=Path)
    parser.add_argument(
        "--selected-skills",
        type=Path,
        default=None,
        help="selected_skills_merged.json (conflict stage only)",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        result = run(
            stage=args.stage,
            surviving_findings=args.surviving_findings,
            filtered_findings=args.filtered_findings,
            decisions=args.decisions,
            surviving_out=args.surviving_out,
            filtered_out=args.filtered_out,
            selected_skills=args.selected_skills,
        )
    except DecisionError as err:
        logger.error("invalid %s decisions in %s: %s", args.stage, args.decisions, err)
        return 1
    except (ValueError, OSError):
        logger.exception("failed to apply %s decisions", args.stage)
        return 1
    json.dump(result, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
