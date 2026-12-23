#!/usr/bin/env python3
"""render_buildkite_annotation.py — compact end-of-pipeline decision summary.

Renders a small Markdown body (plus a Buildkite annotation *style* token) that
summarizes what Faire Review decided on a run, so the outcome is visible directly
on the Buildkite build rather than only in the raw job log or in
PR-Bot/Snowflake telemetry.

In Buildkite the orchestrator runs in `shadow`/`production`/`swarm` mode, none of
which produce `local_review.txt` (that is a `mode=local`-only artifact). This
renderer is the Buildkite-facing counterpart: the platform-configs runner script
invokes it after `faire-agent execute-profile` returns and pipes the rendered
body into `buildkite-agent annotate --context faire-review --style <style>`.

The summary is intentionally *compact* — headline counts, skills that ran, a
suppression breakdown by reason, and the approve/withhold verdict — with no
per-finding list. It is derived from the same final artifacts the terminal DAG
stages read:

  - `conflict/surviving_findings.json` — the FINAL "posted / would-be-posted" set.
  - `conflict/filtered_findings.json`  — everything suppressed; each carries a
    `grading_outcome` reason.
  - `comments/unresolved_comments.json` — existing unresolved comments that
    withhold approval (produced only in production/swarm; optional here).
  - `summaries/summaries.json` — top-level summary comments (optional).
  - `selected_skills_with_review_sets.json` (preferred) or
    `selected_skills_merged.json` — skills that ran / were selected (optional;
    auto-discovered next to the conflict/ dir when `--selected-skills` is omitted).

  - `operations.json` — faire-agent's `--output` dump; `perform_reviews.failed`
    is the count of review skills that did not finish (optional; auto-discovered
    next to the conflict/ dir when `--operations` is omitted).

The approve/withhold verdict is derived deterministically the same way
`approve_pr.py` decides it (no LLM): would-approve iff there are no surviving
findings AND no unresolved existing comments AND no failed review skills.

Every read is missing-file tolerant: on an `execute-profile` failure the
`conflict/*.json` artifacts may not exist at all, which is exactly the case where
an `error`-styled annotation matters most.

Missing `conflict/*.json` is not always a failure, though. A same-head re-run —
this head already reviewed, nothing changed in the comment threads since — skips
the whole review chain by design and writes no conflict artifacts. `pr_summary
.json` (auto-discovered next to the conflict/ dir, or passed with `--pr-summary`)
is what distinguishes the two, so a deliberate skip renders as a `success`
"already reviewed" annotation rather than "did not complete". A head that is a
proven pure rebase of the last reviewed commit (`rebase_of_reviewed`) skips the
chain the same way and also renders as `success`.

A JSON summary is printed to stdout (so the runner can wire counts if desired):

    {"annotation_path": "<path>", "style": "success|warning|error",
     "surviving_count": N, "filtered_count": M,
     "skill_ids": [...], "skill_count": K,
     "would_approve": bool, "withheld": bool, "same_head_skip": bool,
     "rebase_skip": bool}
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from collections import defaultdict
from pathlib import Path
from typing import Any

from finding_priority import severity_priority_level
from summaries_artifact import read_summaries

logger = logging.getLogger(__name__)

# Buildkite annotation styles. `success` (green) when the run is clean, `warning`
# (yellow) when there is something to look at, `error` (red) when the pipeline
# did not complete.
STYLE_SUCCESS = "success"
STYLE_WARNING = "warning"
STYLE_ERROR = "error"

# Mirrors render_local_comments.OUTCOME_LABELS. Duplicated rather than imported so
# this script stays free of cross-stage Python dependencies (same convention the
# sibling renderer follows).
OUTCOME_LABELS: list[tuple[str, str]] = [
    ("filtered_threshold", "threshold"),
    ("filtered_dedup", "dedup"),
    ("filtered_grader", "grader"),
    ("filtered_skill_contravention", "skill"),
    ("conflict_suppressed", "conflict"),
]

# Priority-tier emoji, ordered P0..P3, for the annotation's findings tally.
PRIORITY_EMOJI: list[tuple[int, str]] = [(0, "❗"), (1, "🔴"), (2, "🟠"), (3, "🟡")]

# Modes in which faire-review takes real action on the PR: production approves or
# posts inline comments; swarm approves or routes findings to a Samurai/Cursor fix
# task. Drives the "did" vs "would" tense on the approve/withhold verdict. The
# with-findings verb is chosen per-mode in _verdict_line, since production posts
# inline comments while swarm routes findings to a fix task.
ACTING_MODES = ("production", "swarm")

# Preferred → fallback skill manifests under the run artifact directory. The
# with-review-sets file is the post-scoping list (skills that actually ran);
# merged is the pre-scoping union when scoping never wrote an output.
SKILL_MANIFEST_CANDIDATES = (
    "selected_skills_with_review_sets.json",
    "selected_skills_merged.json",
)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _load_findings(path: Path) -> list[dict[str, Any]] | None:
    """Load a `{"findings": [...]}` artifact.

    Returns the (possibly empty) findings list on success, or None when the file
    is missing, unreadable, or malformed. A None return for the *surviving*
    artifact is what drives the `error` style — we could not determine what the
    run decided.
    """
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as err:
        logger.warning("Could not read findings file %s: %s", path, err)
        return None

    if not isinstance(payload, dict):
        logger.warning("Findings file root is not a JSON object: %s", path)
        return None
    findings = payload.get("findings")
    if not isinstance(findings, list):
        logger.warning("Findings file has no `findings` array: %s", path)
        return None
    return [f for f in findings if isinstance(f, dict)]


def _load_comments(path: Path | None) -> list[dict[str, Any]]:
    """Load `{"comments": [...]}`; best-effort empty list on any problem.

    The unresolved-comments artifact only exists in production/swarm, so a
    missing file is normal and must never raise.
    """
    if path is None:
        return []
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as err:
        logger.info("No usable unresolved-comments file at %s: %s", path, err)
        return []
    if not isinstance(payload, dict):
        return []
    comments = payload.get("comments")
    if not isinstance(comments, list):
        return []
    return [c for c in comments if isinstance(c, dict)]


def _load_summaries(path: Path | None) -> list[dict[str, Any]]:
    """Load top-level summaries; best-effort empty list on any problem."""
    if path is None:
        return []
    try:
        return read_summaries(path)
    except ValueError as err:
        logger.info("No usable summaries file at %s: %s", path, err)
        return []


def _discover_pr_summary_path(surviving_findings: Path) -> Path | None:
    """Locate `pr_summary.json` sibling to `conflict/` when none was passed."""
    candidate = surviving_findings.parent.parent / "pr_summary.json"
    return candidate if candidate.is_file() else None


def _load_pr_summary(path: Path | None) -> dict[str, Any] | None:
    """Read `pr_summary.json` as an object, or None on any read problem."""
    if path is None:
        return None
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as err:
        logger.info("No usable PR summary at %s: %s", path, err)
        return None
    return payload if isinstance(payload, dict) else None


def load_same_head_skip(path: Path | None) -> dict[str, Any] | None:
    """Read the same-head no-op state from `pr_summary.json`, or None.

    Returns `{"head_sha": ..., "reemitted": bool}` when `fetch_pr_metadata`
    decided this run needed no review because the current head was already
    reviewed and nothing had changed in the comment threads since. That is a
    legitimate, successful outcome with no `conflict/` artifacts, and it must not
    be reported as a pipeline that did not complete.

    Best-effort: any read problem returns None, which falls back to the failure
    body — an unreadable summary is not evidence of a clean skip.
    """
    payload = _load_pr_summary(path)
    if payload is None or payload.get("already_reviewed") is not True:
        return None
    head_sha = payload.get("head_sha")
    return {
        "head_sha": head_sha if isinstance(head_sha, str) else "",
        "reemitted": payload.get("needs_reemission") is True,
    }


def load_rebase_skip(path: Path | None) -> dict[str, Any] | None:
    """Read the pure-rebase skip state from `pr_summary.json`, or None.

    Returns `{"head_sha": ..., "reviewed_sha": ...}` when `fetch_pr_metadata`
    proved that the head carries the last reviewed commit's changes unchanged
    (`rebase_of_reviewed`), so the orchestrator ran no review and wrote no
    `conflict/` artifacts. A same-head skip takes precedence, and any read
    problem returns None, as in `load_same_head_skip`.
    """
    payload = _load_pr_summary(path)
    if (
        payload is None
        or payload.get("rebase_of_reviewed") is not True
        or payload.get("already_reviewed") is True
    ):
        return None
    head_sha = payload.get("head_sha")
    reviewed_sha = payload.get("rebase_of_reviewed_sha")
    return {
        "head_sha": head_sha if isinstance(head_sha, str) else "",
        "reviewed_sha": reviewed_sha if isinstance(reviewed_sha, str) else "",
    }


def _discover_operations_path(surviving_findings: Path) -> Path | None:
    """Locate `operations.json` sibling to `conflict/` when none was passed."""
    candidate = surviving_findings.parent.parent / "operations.json"
    return candidate if candidate.is_file() else None


def load_failed_skill_count(path: Path | None) -> int:
    """Read `operations.perform_reviews.failed`, the value `approve_pr` gets as
    `--failed-skills`.

    Best-effort: any read problem returns 0, so a missing dump never claims a
    failure.
    """
    if path is None:
        return 0
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as err:
        logger.info("No usable operations file at %s: %s", path, err)
        return 0
    operations = payload.get("operations") if isinstance(payload, dict) else None
    step = operations.get("perform_reviews") if isinstance(operations, dict) else None
    failed = step.get("failed") if isinstance(step, dict) else None
    if isinstance(failed, int) and not isinstance(failed, bool) and failed > 0:
        return failed
    return 0


def _discover_selected_skills_path(surviving_findings: Path) -> Path | None:
    """Locate a skills manifest sibling to `conflict/` when none was passed.

    `surviving_findings` lives at `<run_dir>/conflict/surviving_findings.json`.
    Skill selection artifacts sit directly under `<run_dir>/`. Returns the first
    candidate that exists, or None when the layout is unexpected / missing.
    """
    run_dir = surviving_findings.parent.parent
    for name in SKILL_MANIFEST_CANDIDATES:
        candidate = run_dir / name
        if candidate.is_file():
            return candidate
    return None


def _load_skill_ids(path: Path | None) -> list[str]:
    """Load ordered unique skill ids from a selection manifest.

    Accepts a bare array root or an object carrying `merged_skills`,
    `selected_skills`, or `skills` (same shapes the selection / scoping scripts
    emit). Best-effort empty list on any problem — missing skills must never
    fail the annotation.
    """
    if path is None:
        return []
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as err:
        logger.info("No usable selected-skills file at %s: %s", path, err)
        return []

    if isinstance(payload, list):
        entries = payload
    elif isinstance(payload, dict):
        entries = next(
            (
                payload[key]
                for key in ("merged_skills", "selected_skills", "skills")
                if isinstance(payload.get(key), list)
            ),
            [],
        )
    else:
        logger.info("Selected-skills root is not an array or object: %s", path)
        return []

    skill_ids: list[str] = []
    seen: set[str] = set()
    for entry in entries:
        if not isinstance(entry, dict):
            continue
        skill_id = entry.get("id")
        if not isinstance(skill_id, str):
            continue
        normalized = skill_id.strip()
        if not normalized or normalized in seen:
            continue
        seen.add(normalized)
        skill_ids.append(normalized)
    skill_ids.sort(key=str.casefold)
    return skill_ids


def _sanitize_skill_id_for_markdown(skill_id: str) -> str:
    """Make a skill id safe to embed in a Markdown code span.

    Skill ids come from SKILL.md frontmatter (`name`) and can contain backticks
    or control characters (including newlines). Interpolating those raw into
    `` `...` `` would let a reviewed PR inject extra Markdown into the Buildkite
    annotation. Collapse controls to spaces and neutralize code-span delimiters.
    """
    cleaned = "".join(" " if ord(ch) < 32 else ch for ch in skill_id)
    cleaned = " ".join(cleaned.split())
    return cleaned.replace("`", "'")


def _skills_lines(skill_ids: list[str]) -> list[str]:
    """Skills block: header plus one alphabetically ordered sub-bullet per id.

    Empty list renders as a single ``- **Skills:** none`` line. Skill ids are
    sanitized for Markdown before rendering.
    """
    if not skill_ids:
        return ["- **Skills:** none"]
    ordered = sorted(skill_ids, key=str.casefold)
    lines = [f"- **Skills:** ({len(ordered)})"]
    lines.extend(
        f"  - `{_sanitize_skill_id_for_markdown(skill_id)}`" for skill_id in ordered
    )
    return lines


def _pick_style(
    *,
    execute_status: int,
    surviving: list[dict[str, Any]] | None,
    unresolved: list[dict[str, Any]],
    same_head_skip: dict[str, Any] | None = None,
    failed_skills: int = 0,
    rebase_skip: dict[str, Any] | None = None,
) -> str:
    """Resolve the Buildkite annotation style.

    - `error`   — the pipeline did not complete (nonzero exit) or the final
      surviving-findings artifact could not be read.
    - `warning` — there are surviving findings, or approval is withheld for
      unresolved existing comments or failed review skills.
    - `success` — clean: no surviving findings and nothing withholding approval,
      or the run was a deliberate same-head or pure-rebase skip (no `conflict/`
      artifacts by design, not a failure).
    """
    skipped = same_head_skip is not None or rebase_skip is not None
    if execute_status == 0 and surviving is None and skipped:
        return STYLE_SUCCESS
    if execute_status != 0 or surviving is None:
        return STYLE_ERROR
    if surviving:
        return STYLE_WARNING
    if unresolved or failed_skills:
        return STYLE_WARNING
    return STYLE_SUCCESS


def _severity_tally(surviving: list[dict[str, Any]]) -> str:
    """Render a compact `❗1 🔴2` tally of surviving findings by priority tier.

    Only non-zero tiers are shown to keep the line tight. Returns "" when no
    finding has a usable severity.
    """
    counts: dict[int, int] = defaultdict(int)
    for finding in surviving:
        priority = severity_priority_level(finding.get("severity"))
        if priority is not None:
            counts[priority] += 1
    parts = [f"{emoji}{counts[p]}" for p, emoji in PRIORITY_EMOJI if counts.get(p)]
    return " ".join(parts)


def _filter_breakdown(filtered: list[dict[str, Any]]) -> str:
    """Return a parenthetical like " (1 threshold, 2 grader)", or "" when no
    filtered finding carries a recognized `grading_outcome`."""
    counts: dict[str, int] = defaultdict(int)
    for finding in filtered:
        outcome = finding.get("grading_outcome")
        if isinstance(outcome, str):
            counts[outcome] += 1
    parts = [
        f"{counts[outcome]} {label}"
        for outcome, label in OUTCOME_LABELS
        if counts.get(outcome, 0) > 0
    ]
    if not parts:
        return ""
    return " (" + ", ".join(parts) + ")"


def _pr_link(owner: str, repo: str, pr_number: int, pr_url: str | None) -> str:
    url = pr_url or f"https://github.com/{owner}/{repo}/pull/{pr_number}"
    return f"[{repo} PR #{pr_number}]({url})"


def _verdict_line(
    *,
    surviving: list[dict[str, Any]],
    unresolved: list[dict[str, Any]],
    mode: str,
    failed_skills: int = 0,
) -> str:
    """The approve/withhold/route verdict, mirroring the orchestrator's terminal
    stages: production posts inline comments (post_github_comments), swarm routes
    findings to a Samurai/Cursor fix task (post_swarm_task), and both approve or
    withhold on an empty diff (approve_pr runs in production and swarm)."""
    acted = mode in ACTING_MODES
    if surviving:
        n = len(surviving)
        if mode == "production":
            return f"💬 Posted {n} inline comment(s); not approving."
        if mode == "swarm":
            return (
                f"🛠️ Routed {n} finding(s) to a Samurai/Cursor fix task; not approving."
            )
        return (
            f"💬 Would post {n} inline comment(s) "
            "(dry run — not sent to GitHub); not approving."
        )
    # No surviving findings. The unresolved-existing-comments gate
    # (check_unresolved_comments) only runs in production/swarm, so in shadow/local
    # the unresolved artifact is always absent — we cannot assert the approval
    # decision there and report only the diff outcome.
    if not acted:
        return (
            "✅ No findings on the reviewed diff "
            "(approval decided in production/swarm)."
        )
    if unresolved:
        k = len(unresolved)
        return f"🚫 Withholding approval — {k} unresolved existing comment(s)."
    if failed_skills:
        return (
            f"🚫 Withholding approval — {failed_skills} review skill(s) did not finish."
        )
    return "✅ Approved — no findings and no unresolved existing comments."


def _render_failure(*, header: str, mode: str) -> str:
    return "\n".join(
        [
            f"{header} — did not complete",
            "",
            f"The code review pipeline exited before producing final results "
            f"(mode: `{mode}`). See the job log above for details.",
        ]
    )


def _render_same_head_skip(*, header: str, mode: str, skip: dict[str, Any]) -> str:
    short_sha = (skip.get("head_sha") or "")[:12]
    at_sha = f" `{short_sha}`" if short_sha else ""
    # `reemit_same_head_review` only runs in production/swarm (ACTING_MODES); a
    # shadow/local run can still see `reemitted=True` from fetch_pr_metadata's
    # request flag even though no re-emission op actually ran there.
    what = (
        "Re-posted that review for the current head."
        if skip.get("reemitted") and mode in ACTING_MODES
        else "Nothing has changed since, so no review ran and no models were called."
    )
    return "\n".join(
        [
            f"{header} — already reviewed",
            "",
            f"`mode: {mode}`",
            "",
            f"This head{at_sha} was already reviewed. {what}",
            "",
            "Push a commit, reply to a review comment, or resolve the open "
            "comments to get a fresh decision.",
        ]
    )


def _render_rebase_skip(*, header: str, mode: str, skip: dict[str, Any]) -> str:
    head_sha = (skip.get("head_sha") or "")[:12]
    reviewed_sha = (skip.get("reviewed_sha") or "")[:12]
    this_head = f"This head `{head_sha}`" if head_sha else "This head"
    reviewed = (
        f"commit `{reviewed_sha}`" if reviewed_sha else "the last reviewed commit"
    )
    return "\n".join(
        [
            f"{header} — pure rebase of a reviewed commit",
            "",
            f"`mode: {mode}`",
            "",
            f"{this_head} has exactly the changes reviewed at {reviewed}, on the "
            "current base, so no review ran and no models were called. The "
            "earlier Faire Review decision still applies.",
            "",
            "This compares content only. Comment `/review` to review the head "
            "against the new base.",
        ]
    )


def render_buildkite_annotation(
    *,
    surviving: list[dict[str, Any]] | None,
    filtered: list[dict[str, Any]],
    unresolved: list[dict[str, Any]],
    summaries: list[dict[str, Any]],
    mode: str,
    owner: str,
    repo: str,
    pr_number: int,
    pr_url: str | None = None,
    execute_status: int = 0,
    skill_ids: list[str] | None = None,
    same_head_skip: dict[str, Any] | None = None,
    failed_skills: int = 0,
    rebase_skip: dict[str, Any] | None = None,
) -> str:
    """Render the compact Markdown annotation body."""
    header = f"#### 🔍 Faire Review — {_pr_link(owner, repo, pr_number, pr_url)}"

    if execute_status == 0 and surviving is None and same_head_skip is not None:
        return _render_same_head_skip(header=header, mode=mode, skip=same_head_skip)

    if execute_status == 0 and surviving is None and rebase_skip is not None:
        return _render_rebase_skip(header=header, mode=mode, skip=rebase_skip)

    if execute_status != 0 or surviving is None:
        return _render_failure(header=header, mode=mode)

    lines = [header, "", f"`mode: {mode}`", ""]

    lines.extend(_skills_lines(skill_ids or []))

    findings_line = f"- **Findings:** {len(surviving)}"
    tally = _severity_tally(surviving)
    if tally:
        findings_line += f" — {tally}"
    lines.append(findings_line)

    lines.append(
        f"- **Suppressed:** {len(filtered)} finding(s){_filter_breakdown(filtered)}"
    )
    verdict = _verdict_line(
        surviving=surviving,
        unresolved=unresolved,
        mode=mode,
        failed_skills=failed_skills,
    )
    lines.append(f"- **Verdict:** {verdict}")
    if summaries:
        lines.append(f"- **Summaries:** {len(summaries)} top-level comment(s)")

    return "\n".join(lines)


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--surviving-findings",
        required=True,
        type=Path,
        help="Path to conflict/surviving_findings.json (FINAL posted set).",
    )
    parser.add_argument(
        "--filtered-findings",
        required=True,
        type=Path,
        help="Path to conflict/filtered_findings.json (suppressed set).",
    )
    parser.add_argument(
        "--unresolved-comments",
        required=False,
        type=Path,
        default=None,
        help="Optional path to comments/unresolved_comments.json (production/"
        "swarm only). Non-empty withholds approval.",
    )
    parser.add_argument(
        "--summaries",
        required=False,
        type=Path,
        default=None,
        help="Optional path to summaries/summaries.json.",
    )
    parser.add_argument(
        "--selected-skills",
        required=False,
        type=Path,
        default=None,
        help="Optional path to selected_skills_with_review_sets.json (or "
        "selected_skills_merged.json). When omitted, auto-discovers a sibling "
        "of the conflict/ directory next to --surviving-findings.",
    )
    parser.add_argument(
        "--pr-summary",
        required=False,
        type=Path,
        default=None,
        help="Optional path to pr_summary.json. When omitted, auto-discovers a "
        "sibling of the conflict/ directory next to --surviving-findings. Used to "
        "tell a deliberate same-head or pure-rebase skip apart from a pipeline "
        "that did not complete.",
    )
    parser.add_argument(
        "--operations",
        required=False,
        type=Path,
        default=None,
        help="Optional path to faire-agent's operations.json. When omitted, "
        "auto-discovers a sibling of the conflict/ directory next to "
        "--surviving-findings. A nonzero `perform_reviews.failed` withholds "
        "approval in production/swarm.",
    )
    parser.add_argument(
        "--out",
        required=True,
        type=Path,
        help="Path to write the rendered Markdown annotation body to.",
    )
    parser.add_argument(
        "--style-out",
        required=False,
        type=Path,
        default=None,
        help="Optional path to write the resolved style token (success/warning/"
        "error) so the runner can read it with $(<file) — no JSON parsing in bash.",
    )
    parser.add_argument(
        "--mode",
        required=True,
        help="Run mode (shadow/production/swarm/local). Drives did-vs-would wording.",
    )
    parser.add_argument("--repo", required=True, help="Short repository name.")
    parser.add_argument(
        "--pr-number", required=True, type=int, help="Pull request number."
    )
    parser.add_argument(
        "--pr-url",
        required=False,
        default=None,
        help="Explicit PR URL; otherwise constructed from owner/repo/pr-number.",
    )
    parser.add_argument(
        "--owner",
        required=False,
        default="Faire",
        help="Repository owner (org) for the PR link. Defaults to `Faire`.",
    )
    parser.add_argument(
        "--execute-status",
        required=False,
        type=int,
        default=0,
        help="Exit status of `faire-agent execute-profile`. Nonzero forces an "
        "`error` annotation even when artifacts are missing.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    surviving = _load_findings(args.surviving_findings)
    filtered = _load_findings(args.filtered_findings) or []
    unresolved = _load_comments(args.unresolved_comments)
    summaries = _load_summaries(args.summaries)

    skills_path = args.selected_skills
    if skills_path is None:
        skills_path = _discover_selected_skills_path(args.surviving_findings)
    skill_ids = _load_skill_ids(skills_path)

    summary_path = args.pr_summary
    if summary_path is None:
        summary_path = _discover_pr_summary_path(args.surviving_findings)
    same_head_skip = load_same_head_skip(summary_path)
    rebase_skip = load_rebase_skip(summary_path)

    # The approval decision is only assertable when the approval gates
    # (check_unresolved_comments, approve_pr) actually ran — production/swarm. In
    # shadow/local they do not, so we don't claim would_approve/withheld there.
    gate_ran = args.mode in ACTING_MODES
    failed_skills = 0
    if gate_ran:
        operations_path = args.operations
        if operations_path is None:
            operations_path = _discover_operations_path(args.surviving_findings)
        failed_skills = load_failed_skill_count(operations_path)

    style = _pick_style(
        execute_status=args.execute_status,
        surviving=surviving,
        unresolved=unresolved,
        same_head_skip=same_head_skip,
        failed_skills=failed_skills,
        rebase_skip=rebase_skip,
    )
    body = render_buildkite_annotation(
        surviving=surviving,
        filtered=filtered,
        unresolved=unresolved,
        summaries=summaries,
        mode=args.mode,
        owner=args.owner,
        repo=args.repo,
        pr_number=args.pr_number,
        pr_url=args.pr_url,
        execute_status=args.execute_status,
        skill_ids=skill_ids,
        same_head_skip=same_head_skip,
        failed_skills=failed_skills,
        rebase_skip=rebase_skip,
    )

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(body + "\n", encoding="utf-8")
    if args.style_out is not None:
        args.style_out.parent.mkdir(parents=True, exist_ok=True)
        args.style_out.write_text(style, encoding="utf-8")

    clean = args.execute_status == 0 and surviving is not None
    withholding = bool(unresolved) or failed_skills > 0
    summary = {
        "annotation_path": str(args.out),
        "style": style,
        "surviving_count": len(surviving) if surviving else 0,
        "filtered_count": len(filtered),
        "skill_ids": skill_ids,
        "skill_count": len(skill_ids),
        "would_approve": clean and gate_ran and not surviving and not withholding,
        "withheld": clean and gate_ran and not surviving and withholding,
        "same_head_skip": same_head_skip is not None,
        "rebase_skip": rebase_skip is not None,
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
