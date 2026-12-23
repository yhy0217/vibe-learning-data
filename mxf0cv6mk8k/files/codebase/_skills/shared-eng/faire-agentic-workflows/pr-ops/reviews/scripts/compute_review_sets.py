#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.13"
# dependencies = ["pyyaml>=6.0", "wcmatch>=10.1"]
# ///
r"""
compute_review_sets.py — Scope review skills to a filtered subset of changed files.

Runs between `merge_skill_selections` and `perform_reviews`. For each selected
skill it reads the `scope_filter` from that skill's SKILL.md frontmatter and, when
the filter is active, computes the skill's **review set**: the reviewable files
that match the filter (see `review_filters`). The result drives two downstream
behaviors:

  1. `perform_reviews` fans out over the augmented `merged_skills` this script
     prints. Each surviving entry carries `scope_filter` (the active filter map,
     or null) and `review_set` (the matching files, or null when unrestricted) so
     the per-skill sub-agent can be told exactly which files are in scope.
  2. A skill whose active filter matches **zero** changed files is dropped from the
     manifest entirely — it does not run. This is what lets a test-conventions
     skill run solely on PRs that touch a test file.
  3. When there are **no** reviewable files at all, every skill is dropped,
     unrestricted ones included, so `perform_reviews` fans out over nothing.
     This is the empty window of a restack or downstack merge, or a change to
     generated files only. No finding can survive `merge_findings` then: it
     drops findings on generated files and findings off `changed_lines.json`.

A second artifact (`--review-sets-out`) maps each *scoped* skill id to its allowed
files. `merge_findings` reads it to deterministically drop any finding a scoped
skill emits on a file outside its review set, so the scope holds even if a
sub-agent ignores the prompt restriction.

Unrestricted skills (no active `scope_filter`) and out-of-process reviewers such
as `codex_review` are never scoped: they are absent from the review-sets artifact
and pass through `merge_findings` unchanged.

Usage:
    python3 compute_review_sets.py --merged-skills <path> \\
                                   --reviewable-files <path> \\
                                   --repo-dir <path> \\
                                   --out-path <path> \\
                                   --review-sets-out <path>

Stdout JSON (surfaced via the orchestrator `outputs:` block):

    {
      "merged_skills": [ <augmented skill entries> ],
      "scoped_count": N,    # skills with an active filter that kept >=1 file
      "skipped_count": K,   # skills dropped because their filter matched no files
      "merged_count": M     # skills in the augmented manifest (after drops)
    }

Augmented per-skill entry (superset of the `merge_skill_selections` schema):

    {
      "id": "<str>", "path": "<str>", "review_model": "<str>|null",
      "review_model_params": {"<name>": "<value>", ...} | null,
      "triggered_by": [...],
      "product_area": "<str>" | null,
      "scope_filter": {"paths": ["**/src/test/**"]} | {"localization": true} | null,
      "review_set": ["<repo-relative path>", ...] | null,
      "include_summary": true | false,
      "hidden": true | false,
      "subject": "<str>" | null,
      "review_owner_group": "<str>" | null,
      "enforcement": "gate" | "shadow"
    }

Review-sets artifact (`--review-sets-out`):

    {
      "skills": {
        "<findings_stem>": {"filters": ["paths"], "files": ["<path>", ...]}
      }
    }

The key is the sanitized skill id (`/` → `_`) — the `findings/<stem>.json` filename
stem — so `merge_findings` enforces scope from the orchestrator-controlled filename
rather than the model-authored `skill_id`.

Exit codes:
    0 — Success (including the "no skills selected" case).
    1 — Fatal error: invalid arguments, unreadable inputs, or I/O error.
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

import review_filters
from repo_paths import normalize_path
from skill_frontmatter import (
    ENFORCEMENT_SHADOW,
    load_frontmatter,
    review_enforcement,
    review_field,
    review_str_field,
    use_in_faire_review,
)
from skill_owner import extract_hidden, extract_product_area

logger = logging.getLogger(__name__)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_reviewable_files(path: Path) -> list[str]:
    return [
        normalized
        for line in path.read_text(encoding="utf-8").splitlines()
        if (normalized := normalize_path(line))
    ]


def _load_merged_skills(path: Path) -> list[dict[str, Any]]:
    """Load skill entries from the merged-selections manifest.

    Accepts a bare array root or an object carrying a `merged_skills`,
    `selected_skills`, or `skills` array, mirroring the shapes the upstream
    selection scripts emit. Returns only well-formed entries (dicts with a
    non-empty string `id` and `path`); anything else is skipped with a warning so
    one malformed entry never aborts scoping for the rest.
    """
    raw = path.read_text(encoding="utf-8")
    parsed = json.loads(raw)

    if isinstance(parsed, list):
        entries = parsed
    elif isinstance(parsed, dict):
        entries = next(
            (
                parsed[key]
                for key in ("merged_skills", "selected_skills", "skills")
                if isinstance(parsed.get(key), list)
            ),
            [],
        )
    else:
        logger.warning(
            "Merged-skills root is not an array or object (type=%s); no skills",
            type(parsed).__name__,
        )
        return []

    skills: list[dict[str, Any]] = []
    for entry in entries:
        if not isinstance(entry, dict):
            logger.warning("Skipping non-object skill entry: %r", entry)
            continue
        skill_id = entry.get("id")
        skill_path = entry.get("path")
        if not isinstance(skill_id, str) or not skill_id.strip():
            logger.warning("Skipping skill entry missing valid `id`: %r", entry)
            continue
        if not isinstance(skill_path, str) or not skill_path.strip():
            logger.warning("Skipping skill entry missing valid `path`: id=%s", skill_id)
            continue
        skills.append(entry)
    return skills


def compute(
    skills: list[dict[str, Any]],
    reviewable_files: list[str],
    repo_dir: Path,
) -> tuple[list[dict[str, Any]], dict[str, dict[str, Any]], list[str]]:
    """Augment skills with scope metadata and compute scoped review sets.

    Returns `(augmented_skills, review_sets, skipped_ids)`:
      - `augmented_skills` — input skills (drops excluded) each gaining
        `scope_filter`, `review_set`, `include_summary`, `hidden`,
        `product_area` (from SKILL.md `metadata.product_area`; null when
        unset), `subject` / `review_owner_group` (from
        `metadata.subject-reviewer`; null when unset or malformed), and
        `enforcement` (`gate` unless the block sets `shadow`), preserving
        input order.
      - `review_sets` — `{findings_stem: {"filters": [...], "files": [...]}}` for
        every scoped (filtered) skill that survived. The key is the sanitized
        skill id (`/` → `_`) — i.e. the `findings/<stem>.json` filename stem
        `perform_reviews` writes — so `merge_findings` can enforce scope from the
        orchestrator-controlled filename rather than the model-authored payload.
      - `skipped_ids` — ids dropped because their active filter matched no files, their
        frontmatter was unreadable, they set `use_in_faire_review: false`, or
        there are no reviewable files at all.
    """
    augmented: list[dict[str, Any]] = []
    review_sets: dict[str, dict[str, Any]] = {}
    skipped_ids: list[str] = []

    if not reviewable_files:
        # Nothing hand-authored changed in this window, so every lens would
        # review an empty diff and any finding it wrote would be dropped by
        # `merge_findings`. Skip the whole fan-out.
        skipped_ids = [skill["id"] for skill in skills]
        if skipped_ids:
            logger.info(
                "Dropping all %d skills: no reviewable files changed", len(skipped_ids)
            )
        return augmented, review_sets, skipped_ids

    for skill in skills:
        skill_id = skill["id"]
        # Read the skill's frontmatter once. This is the authoritative
        # `use_in_faire_review` gate after both selection streams are merged, so
        # a skill whose frontmatter cannot be read or parsed is dropped: we
        # cannot tell whether it opted out.
        meta = load_frontmatter(Path(skill["path"]))
        if meta is None:
            logger.warning(
                "Dropping skill %s: frontmatter could not be read or parsed", skill_id
            )
            skipped_ids.append(skill_id)
            continue
        if not use_in_faire_review(meta, skill["path"]):
            logger.info("Dropping skill %s: use_in_faire_review is false", skill_id)
            skipped_ids.append(skill_id)
            continue
        scope_filter = review_field(meta, "scope_filter")
        review_set = review_filters.compute_review_set(
            scope_filter, reviewable_files, repo_dir
        )

        entry = dict(skill)
        entry["include_summary"] = review_field(meta, "include_summary") is True
        # How much the skill's result affects the PR (VALI-832). Read from the
        # trusted SKILL.md like the fields around it, so the picker's input
        # can't turn a gate reviewer into a shadow one. Later steps keep a
        # `shadow` skill's findings off the PR and out of approval.
        enforcement = review_enforcement(meta)
        entry["enforcement"] = enforcement
        # `hidden` is not part of metadata.subject-reviewer; top level only. A
        # `shadow` skill shows nothing on the PR, so its summary is hidden too
        # and takes the same path as a `hidden` one.
        entry["hidden"] = extract_hidden(meta) or enforcement == ENFORCEMENT_SHADOW
        # Always re-read ownership from SKILL.md so a dynamic/LLM-authored
        # `product_area` cannot leak onto comments. Missing metadata becomes
        # null rather than preserving a stale value.
        entry["product_area"] = extract_product_area(meta)
        # Subject label and owning team for subject reviewers (VALI-831), also
        # re-read from SKILL.md so the picker's input can't set them.
        entry["subject"] = review_str_field(meta, "subject")
        entry["review_owner_group"] = review_str_field(meta, "review_owner_group")
        if review_set is None:
            # No active filter: unrestricted, reviews every reviewable file.
            entry["scope_filter"] = None
            entry["review_set"] = None
            augmented.append(entry)
            continue

        enabled = review_filters.enabled_filter_keys(scope_filter)
        if not review_set:
            logger.info(
                "Dropping skill %s: scope_filter %s matched no changed files",
                skill_id,
                enabled,
            )
            skipped_ids.append(skill_id)
            continue

        files = sorted(review_set)
        # Echo each enabled key with the value the skill declared, not a bare
        # `true`: `perform_reviews` renders this into the sub-agent prompt, where
        # the actual globs explain the restriction better than the key name.
        entry["scope_filter"] = {key: scope_filter[key] for key in enabled}
        entry["review_set"] = files
        # Key by the findings-file stem (sanitized id) so merge_findings enforces
        # scope off the trusted filename, matching `perform_reviews`'s
        # `findings/{{ skill.id | replace('/', '_') }}.json`.
        review_sets[skill_id.replace("/", "_")] = {"filters": enabled, "files": files}
        augmented.append(entry)

    return augmented, review_sets, skipped_ids


def _write_json(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--merged-skills", required=True, type=Path)
    parser.add_argument("--reviewable-files", required=True, type=Path)
    parser.add_argument("--repo-dir", required=True, type=Path)
    parser.add_argument(
        "--out-path",
        required=True,
        type=Path,
        help="Augmented merged-skills manifest (also emitted to stdout for `for`).",
    )
    parser.add_argument(
        "--review-sets-out",
        required=True,
        type=Path,
        help="Per-skill allowed-file manifest consumed by merge_findings.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    merged_path: Path = args.merged_skills
    reviewable_path: Path = args.reviewable_files
    repo_dir: Path = args.repo_dir

    if not merged_path.is_file():
        logger.error("Merged-skills path is not a file: %s", merged_path)
        return 1
    if not reviewable_path.is_file():
        logger.error("Reviewable-files path is not a file: %s", reviewable_path)
        return 1
    if not repo_dir.is_dir():
        logger.error("Repo dir is not a directory: %s", repo_dir)
        return 1

    try:
        skills = _load_merged_skills(merged_path)
        reviewable_files = _read_reviewable_files(reviewable_path)
        augmented, review_sets, skipped_ids = compute(
            skills, reviewable_files, repo_dir
        )

        payload = {
            "merged_skills": augmented,
            "scoped_count": len(review_sets),
            "skipped_count": len(skipped_ids),
            "merged_count": len(augmented),
        }
        _write_json(args.out_path, payload)
        _write_json(args.review_sets_out, {"skills": review_sets})
    except json.JSONDecodeError:
        logger.exception("Merged-skills file is not valid JSON: %s", merged_path)
        return 1
    except OSError:
        logger.exception("Fatal I/O error computing review sets")
        return 1
    except Exception:
        logger.exception("Unexpected fatal error computing review sets")
        return 1

    json.dump(payload, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
