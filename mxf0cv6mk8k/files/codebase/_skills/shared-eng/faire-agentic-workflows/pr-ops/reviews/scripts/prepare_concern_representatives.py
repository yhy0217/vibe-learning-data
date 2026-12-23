#!/usr/bin/env python3
"""
prepare_concern_representatives.py — collapse clustered comments to one
representative per concern, for the comment-acceptance evaluator.

The `cluster_concerns` LLM op groups the staged PR comments into
"concerns" — sets of sibling comments that raise the same underlying issue
(the canonical example: faire-review posting the same "no backfill for
continuously-active rows" point as eight separate comments across the
service, the populator, and the migration). Judging every duplicate
separately both wastes model calls and biases the per-tool acceptance rate:
a reviewer that restates one concern eight times gets counted eight times in
the denominator. Worse, the judge can return *contradictory* verdicts on
near-identical comments.

This script reads the LLM's clustering and the staged comment list and
produces, for every concern, a single representative comment to judge. The
downstream judge fan-outs (`classify_actionability`, `evaluate_acceptance`,
`grade_low_confidence`) iterate the `representatives` array this script
emits — so each concern is judged exactly once. `assemble_acceptance_
verdicts` then emits one verdict per concern, which makes the posted
`pr_review_comments` stream carry one `llm_verdict` row per distinct concern
per tool, and the per-tool acceptance rate becomes a per-*concern* rate.

Robustness: the LLM clustering is treated as advisory, never trusted blindly.
Every comment index in the staged list ends up in exactly one concern:

  - A comment the LLM left unassigned becomes its own singleton concern
    (fail-open — under-dedup is safe; dropping a comment is not).
  - A comment the LLM assigned to multiple clusters is kept in the first and
    removed from the rest.
  - A cluster that mixes authors is split into one concern per author, so
    one reviewer's comment can never be absorbed into another's
    representative (faire-review's and Codex's — or two humans', or a
    reviewer's and the PR author's — versions of the same line each keep
    their own representative and their own verdict row). `author` is the
    real login (canonical `<slug>[bot]` for bots); the anonymized wire
    `source` ("human" for people) lives in a separate field and is NOT the
    grouping key, so a reviewer's concern and the PR author's "fixed" reply
    stay distinct concerns. For the allow-listed AI reviewers author and
    tool are 1:1, so this is the old per-tool split generalized to every
    comment stage_pr_comments now keeps.
  - `representative_idx` that is missing or not a member falls back to the
    lowest member index — deterministic and stable across runs.
  - A `faire-review-local` concern ignores `representative_idx` and uses the
    finding from the newest local run (CREV-540): when several local runs
    report one concern, it is judged once, on the latest wording.

`concern_id` is derived deterministically from the representative index
(`concern-<rep_idx>`) rather than taken from the LLM, so it is guaranteed
unique and reproducible regardless of what the model emitted.

Inputs:
    --staged-comments  staged_comments.json (output of
                         stage_pr_comments.py). Comment `idx` is the
                         0-based positional index in the `comments` array —
                         the same convention the cluster_concerns LLM op and
                         the per-comment judge write paths use.
    --clusters           clusters.json (written by the cluster_concerns LLM
                         op): {"clusters": [{"tool", "summary",
                         "member_idxs", "representative_idx"}]}.
    --concern-map-out    Path to write the normalized concern_map.json that
                         assemble_acceptance_verdicts.py consumes.

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"representatives": [...], "concern_count": C, "comment_count": M,
     "singleton_count": S, "multi_member_count": MM}

Exit codes:
    0 — Success (including the empty-comments case).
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

# Tool tag of local faire-review findings (stage_pr_comments.LOCAL_TOOL).
LOCAL_TOOL = "faire-review-local"


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_json_object(path: Path) -> dict[str, Any]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"File is not valid JSON: {path}") from err
    if not isinstance(payload, dict):
        raise ValueError(f"File root must be a JSON object: {path}")
    return payload


def _read_comments(path: Path) -> list[dict[str, Any]]:
    payload = _read_json_object(path)
    comments = payload.get("comments")
    if not isinstance(comments, list):
        raise ValueError(f"Staged-comments file needs a `comments` array: {path}")
    annotated: list[dict[str, Any]] = []
    for idx, comment in enumerate(comments):
        if not isinstance(comment, dict):
            raise ValueError(f"Comment at index {idx} must be a JSON object: {path}")
        annotated.append({**comment, "idx": idx})
    return annotated


def _read_clusters(path: Path) -> list[dict[str, Any]]:
    # Fail-open on EVERY way the cluster_concerns LLM op can produce a bad
    # file — unparseable JSON, a non-object root, or a missing `clusters`
    # array. All degrade to "no clustering", which build_concerns turns into
    # one singleton concern per comment (under-dedup, never data loss). The
    # LLM occasionally writes prose or fenced JSON instead of a bare object;
    # crashing here would throw away the diff/comment fetch already paid for
    # and post zero verdicts for the PR. Clustering is an optimization, not a
    # correctness requirement, so a bad cluster file must never abort the run.
    try:
        payload = _read_json_object(path)
    except ValueError as err:
        logger.warning("clusters file unusable (%s); treating as empty", err)
        return []
    clusters = payload.get("clusters")
    if not isinstance(clusters, list):
        logger.warning(
            "clusters file %s has no `clusters` array; treating as empty", path
        )
        return []
    return [c for c in clusters if isinstance(c, dict)]


def _coerce_member_idxs(raw: Any, *, valid: set[int]) -> list[int]:
    """Return the de-duplicated, in-range member indices from a cluster.

    Anything not a real comment index is discarded; the orphaned comment is
    recovered as a singleton later.
    """
    if not isinstance(raw, list):
        return []
    seen: set[int] = set()
    members: list[int] = []
    for value in raw:
        if isinstance(value, bool) or not isinstance(value, int):
            continue
        if value in valid and value not in seen:
            seen.add(value)
            members.append(value)
    return members


def build_concerns(
    comments: list[dict[str, Any]],
    clusters: list[dict[str, Any]],
) -> list[dict[str, Any]]:
    """Partition `comments` into concerns, one representative each.

    Honors the LLM clustering where it is internally consistent and falls
    back to safe defaults everywhere else (see module docstring). Concerns
    are returned ordered by representative index for deterministic output.
    """
    by_idx = {c["idx"]: c for c in comments}
    valid = set(by_idx)
    claimed: set[int] = set()
    concerns: list[dict[str, Any]] = []

    for cluster in clusters:
        members = [
            m
            for m in _coerce_member_idxs(cluster.get("member_idxs"), valid=valid)
            if m not in claimed
        ]
        if not members:
            continue
        # Split a mixed-author cluster into one concern per author so the
        # per-source acceptance comparison is never blurred across reviewers.
        # `author` is what ships as the verdict row's `source`; every member
        # of a concern must share it or one reviewer's comment silently loses
        # its row to another's representative.
        by_author: dict[str, list[int]] = {}
        for m in members:
            by_author.setdefault(_author_key(by_idx[m]), []).append(m)

        requested_rep = cluster.get("representative_idx")
        for author_members in by_author.values():
            claimed.update(author_members)
            if by_idx[author_members[0]].get("tool") == LOCAL_TOOL:
                rep = _newest_local_finding(author_members, by_idx)
            else:
                rep = (
                    requested_rep
                    if isinstance(requested_rep, int)
                    and not isinstance(requested_rep, bool)
                    and requested_rep in author_members
                    else min(author_members)
                )
            concerns.append(_make_concern(rep, sorted(author_members), by_idx))

    # Recover every comment the clustering missed as its own concern.
    for idx in sorted(valid - claimed):
        concerns.append(_make_concern(idx, [idx], by_idx))

    concerns.sort(key=lambda c: c["representative_idx"])
    return concerns


def _newest_local_finding(members: list[int], by_idx: dict[int, dict[str, Any]]) -> int:
    """Representative of a local-findings concern: the finding from the newest run.

    Several local runs often report the same concern while the developer
    iterates; the newest run's wording and line numbers are the closest to
    the merged code (CREV-540 step 5). `local_run_created_at` is ISO 8601 UTC
    from PR Bot, so string order is time order. Ties keep the lowest index.
    """

    def created_at(idx: int) -> str:
        value = by_idx[idx].get("local_run_created_at")
        return value if isinstance(value, str) else ""

    return max(members, key=lambda idx: (created_at(idx), -idx))


def _author_key(comment: dict[str, Any]) -> str:
    """Grouping key for the per-author split; falls back to `tool`.

    Fixture/legacy comment dicts may lack `author`; the tool tag is the
    next-best proxy (and identical to author for the allow-listed bots).
    """
    author = comment.get("author")
    if isinstance(author, str) and author:
        return author.lower()
    return str(comment.get("tool"))


def _make_concern(
    rep_idx: int,
    member_idxs: list[int],
    by_idx: dict[int, dict[str, Any]],
) -> dict[str, Any]:
    representative = by_idx[rep_idx]
    return {
        "concern_id": f"concern-{rep_idx}",
        "tool": representative["tool"],
        "author": representative.get("author"),
        "source": representative.get("source"),
        "representative_idx": rep_idx,
        "member_idxs": member_idxs,
        "member_comment_ids": [by_idx[m].get("id") for m in member_idxs],
        "member_count": len(member_idxs),
        "representative": representative,
    }


def _write_concern_map(path: Path, concerns: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"concerns": concerns}, indent=2) + "\n", encoding="utf-8"
    )


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--staged-comments",
        required=True,
        type=Path,
        help="Path to staged_comments.json (output of stage_pr_comments.py).",
    )
    parser.add_argument(
        "--clusters",
        required=True,
        type=Path,
        help="Path to clusters.json (output of the cluster_concerns LLM op).",
    )
    parser.add_argument(
        "--concern-map-out",
        required=True,
        type=Path,
        help="Path to write the normalized concern_map.json artifact.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        comments = _read_comments(args.staged_comments)
        clusters = _read_clusters(args.clusters)
        concerns = build_concerns(comments, clusters)
        _write_concern_map(args.concern_map_out, concerns)
    except (OSError, ValueError) as err:
        logger.error(str(err))
        return 1

    multi_member = sum(1 for c in concerns if c["member_count"] > 1)
    summary = {
        # The fan-out source: judge each concern once via its representative.
        "representatives": [
            {
                **c["representative"],
                "concern_id": c["concern_id"],
                "member_count": c["member_count"],
            }
            for c in concerns
        ],
        "concern_count": len(concerns),
        "comment_count": len(comments),
        "singleton_count": len(concerns) - multi_member,
        "multi_member_count": multi_member,
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
