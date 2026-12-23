#!/usr/bin/env python3
"""
post_github_comments.py — post surviving AI reviewer findings as inline PR
comments on GitHub.

Reads `conflict/surviving_findings.json` and `pr_summary.json` (for head_sha),
then submits all findings as a single PR review via
`POST /repos/<owner>/<repo>/pulls/<pr>/reviews` (event=COMMENT) so they
appear as one coherent review rather than N independent reviews. After the
review is created, fetches the resulting inline comment IDs and pre-seeds
👍 / 👎 reactions on each (Claude Code Review pattern; downstream metrics
subtract the bot's own reactions). How to use those reactions is explained
once, in the review body (`FEEDBACK_CALLOUT`), not on every comment.

If GitHub rejects the bulk review with HTTP 422 — most commonly because at
least one finding is out-of-diff and the bulk endpoint is all-or-nothing —
this falls back to posting each finding individually via
`POST /repos/<owner>/<repo>/pulls/<pr>/comments`, which lets us identify
the specific findings that are unanchorable. In the fallback path the
posted comments appear as separate reviews; that is the cost of preserving
per-finding fault isolation.

Hidden-only skill `summary` strings (search markers made only of
`[//]: # (...)` lines) are folded into the bulk review's top-level `body`,
after `BULK_REVIEW_BODY`, via `resolve_summaries_block` (CREL-423). The
individual-comment fallback path has no single review to attach a body to, so
they are posted there as a standalone comment instead, only as a fallback for
that rare path. Visible summaries are not posted here:
`post_summary_comments.py` keeps one comment per skill and edits it in place.

Run modes:
  - `production` — posts to GitHub.
  - `shadow` and `local` — no-op (exit 0). Telemetry to Kinesis is handled by
    `post_ai_reviewer_findings.py` independently.

Shadow skills (`enforcement: shadow` in `metadata.subject-reviewer`, stamped
on the `--skills-path` manifest by `compute_review_sets`): their findings are
dropped before posting and from the sibling-site lists, so they show nothing
on the PR. They stay in `conflict/*.json` and in PR Bot telemetry
(`post_ai_reviewer_findings.py`, with run_mode `shadow`).

Empty findings (after dropping shadow ones): exits 0 without posting anything. A prior faire-review
APPROVE is not replaced by this COMMENT review (GitHub's review decision
is per reviewer identity); `approve_pr.py` dismisses any still-live
self-approval when surviving findings are present.

Out-of-diff or otherwise unanchorable inline comments (GitHub returns HTTP
422 for the POST) are skipped and logged. They are NOT surfaced on the PR;
reviewers can find them via the Kinesis/Snowflake telemetry stream.

Dedup: not handled here. The upstream `apply_dedup_filter` stage already
removed findings that match existing PR comments.

Occurrence lists (CREV-402): with `--filtered-findings`, each comment also
lists, in a collapsed toggle, the sibling sites dedup folded into the finding, read back through the
`dedup_canonical_id` pointer the suppressed side carries. Without them the
author fixes the one site shown and the rest return as "new" findings on the
next commit. The list is derived here, so no model decides what is in it, and
any failure to read the artifact drops the list rather than the comment. Each
site links to its lines at the reviewed `head_sha`, so the link keeps pointing
at the flagged code after later pushes.

Each comment opens with one row of badges: the priority (`P0`..`P3`) when
the severity is usable, joined with the finding's type when it has one
(`P1 | Edge case`), then the producing skill, then a `low-confidence` badge
when the finding's `confidence` is below
`finding_types.LOW_CONFIDENCE_THRESHOLD` (yellow on shields, pr-bot's
`warning` tone on pr-bot). The skill badge shows the skill's recent
acceptance rate (`skill_health.py`, fetched from the published branch or read
from `--skill-health`) when the skill has one, and links to its SKILL.md when the skills manifest says where it is.
Every other badge links to its section of `BADGES.md`. The finding follows inside a
GitHub Alert colored by priority (P0/P1 `CAUTION`, P2 `WARNING`, P3 none;
`NOTE` when the finding has no usable severity). Priority is derived from the
finding's 0..1 severity score using the same anchor points as Codex
(1.0 / 0.75 / 0.5 / 0.25).

When `--finding-types` names an artifact from the `label_finding_types` step,
each comment whose finding got a type shows it as the first badge on that row
(`finding_types.render_finding_type_badge`). The step runs when the
orchestrator's `finding_type_badges` switch is on, which is the default. With
the switch off, or when labeling fails, the artifact is absent or has no pick
and the row has only the priority and skill badges.

The badge images come from Faire's pr-bot service or from img.shields.io, one
host for the whole run (`--badge-source`, default `auto`). `auto` sends one
short unauthenticated request for pr-bot's probe badge before rendering, and
uses pr-bot only when it answers 200 with an SVG; anything else (a timeout, a
redirect to a login page, HTML) logs one line and keeps shields. A label the
pr-bot route rejects is drawn by shields even then.

A finding with `problem_summary` opens each field with a bold label:
**Problem:**, **Description:** and **Suggested action:**. Only
`problem_summary` goes inside the alert. `problem_details` follows as plain
prose, collapsed under a Description toggle when it is longer than
`MAX_INLINE_DESCRIPTION_CHARS`, and `action` comes last as plain prose.
A legacy finding with only `description` goes inside the alert whole. Its lead
paragraph is bolded when detail follows it, so the comment opens with a
one-line TLDR. Codex review findings arrive as `title` + blank line + `body`,
and orchestrator findings from before the three fields put the problem in the
first sentence, so both get the same shape.

Each comment body also carries hidden metadata trailers so we can map a
GitHub comment back to the originating finding for debugging:

    [//]: # (faire-review-finding-id: <uuid>)
    [//]: # (faire-review-skill-id: <skill-id>)
    [//]: # (faire-review-product-area: <product-area>)  # when known
    [//]: # (faire-review-engine-trace: run_id=<id> lens=<lens> ...)  # engine only
    [//]: # (faire-review-bot)

    [//]: # (faire-review-sig:v1:<hmac>)

The HMAC trailer (CREV-223) covers the canonical unsigned body so a
tampered finding cannot suppress a current-run duplicate or otherwise
contribute toward approval. See `comment_signature.py` for the secret
(`FAIRE_REVIEW_COMMENT_HMAC_SECRET`, a Buildkite / platform-configs
pipeline secret — not the PR checkout).

JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"run_mode": "production", "posted_inline": N,
     "skipped_out_of_diff": K, "skipped": false}

Exit codes:
    0 — Comments posted successfully, or run mode is shadow/local (no-op),
        or surviving findings list is empty.
    1 — Missing config, malformed inputs, head_sha resolution failed,
        network error, or non-422 HTTP error from GitHub.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import logging
import math
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Literal, TypedDict

import finding_types
import skill_health
from comment_signature import canonical_unsigned, is_trusted_body, maybe_sign
from diff_changed_lines import finding_side
from finding_priority import severity_github_alert, severity_priority_level
from finding_text import (
    ACTION_LABEL,
    DESCRIPTION_LABEL,
    PROBLEM_LABEL,
    compose_description,
    has_structured_text,
    labeled,
    structured_fields,
)
from findings_line_range import normalize_comment_line_range
from skill_owner import (
    load_product_areas,
    load_shadow_skills,
    load_skill_paths,
    lookup_product_area,
    split_shadow_findings,
)
from summaries_artifact import resolve_summaries_block

logger = logging.getLogger(__name__)

GITHUB_API_BASE = "https://api.github.com"
GITHUB_WEB_BASE = "https://github.com"
SHARED_ENG_BLOB_BASE = f"{GITHUB_WEB_BASE}/Faire/shared-eng/blob/main"
HTTP_TIMEOUT_SECONDS = 30
SEED_REACTIONS = ("+1", "-1")
# Cap on sibling sites per comment (CREV-402). Dozens of occurrences would
# bury the finding itself; the overflow stays in the findings telemetry stream.
MAX_RENDERED_OCCURRENCES = 20
# Longest lead paragraph that is bolded as the comment's TLDR. A longer one is
# a block of prose, and bolding it would make the comment harder to read.
MAX_TLDR_CHARS = 300
# Longest `problem_details` shown inline. A longer one is collapsed under a
# Description toggle so the problem and the suggested action stay close.
MAX_INLINE_DESCRIPTION_CHARS = 400
# Lead paragraphs that start a Markdown block (heading, quote, list, table,
# code fence, HTML) or carry their own emphasis are left as written: wrapping
# them in `**` would break the rendering.
_NON_TLDR_LEAD = re.compile(r"^(?:#|>|[-*+]|\d+[.)]\s|\||```|~~~|<)")
_FENCE_RE = re.compile(r"^(`{3,}|~{3,})")
# GitHub requires a top-level `body` on POST /reviews when `event` is COMMENT
# (https://docs.github.com/en/rest/pulls/reviews#create-a-review-for-a-pull-request).
# We don't have a meaningful summary at this stage — the inline comments speak
# for themselves — so we send a one-line attribution to satisfy the contract.
BULK_REVIEW_BODY = "🤖 *Faire Review (AI) — see inline findings below.*"
# How to give feedback, said once per review rather than on every inline
# comment. Appended after `BULK_REVIEW_BODY` on its own paragraph so the
# prefix match in `is_findings_review_body` still recognizes the review.
FEEDBACK_CALLOUT = (
    "*React with 👍 / 👎 on a finding to rate it, and reply in its thread to "
    "add context. Downvoted findings are used to tune the reviewer.*"
)
FINDINGS_REVIEW_BODY = f"{BULK_REVIEW_BODY}\n\n{FEEDBACK_CALLOUT}"
# Slack channel for Faire Review feedback, linked from every inline comment so
# readers who don't know the channel can reach it from the finding itself.
FEEDBACK_CHANNEL_LINK = (
    "[Feedback? #ai-code-review]"
    "(https://faire.enterprise.slack.com/archives/C08RBQEQQ5U)"
)


def is_findings_review_body(body: object) -> bool:
    """True when ``body`` is a trusted Faire Review findings-review attribution.

    Matches when the unsigned body is exactly `BULK_REVIEW_BODY` (no skill
    summaries this run) or starts with `BULK_REVIEW_BODY` followed by a
    `render_summaries_block` section (CREL-423) — a prefix match rather than
    equality, since the summaries section varies with whatever skills ran.
    When `FAIRE_REVIEW_COMMENT_HMAC_SECRET` is set, also requires a valid HMAC
    trailer (CREV-223); unsigned copies of the public string are not traces
    once the secret is configured.
    """
    if not isinstance(body, str) or not body:
        return False
    canonical = canonical_unsigned(body)
    if canonical != BULK_REVIEW_BODY and not canonical.startswith(
        BULK_REVIEW_BODY + "\n"
    ):
        return False
    return is_trusted_body(body)


RunMode = Literal["local", "shadow", "production"]
RUN_MODES: set[str] = {"local", "shadow", "production"}


class PostSummary(TypedDict):
    run_mode: RunMode
    posted_inline: int
    skipped_out_of_diff: int
    skipped: bool


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_findings(path: Path) -> list[dict[str, Any]]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read findings file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Findings file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Findings file root must be a JSON object: {path}")

    findings = payload.get("findings")
    if not isinstance(findings, list):
        raise ValueError(f"Findings file must contain a `findings` array: {path}")

    normalized: list[dict[str, Any]] = []
    for idx, finding in enumerate(findings):
        if not isinstance(finding, dict):
            raise ValueError(f"Finding at index {idx} must be a JSON object: {path}")
        normalized.append(finding)
    return normalized


def _resolve_head_sha(pr_summary_path: Path) -> str:
    try:
        payload = json.loads(pr_summary_path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read PR summary file: {pr_summary_path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(
            f"PR summary file is not valid JSON: {pr_summary_path}"
        ) from err

    if not isinstance(payload, dict):
        raise ValueError(f"PR summary root must be a JSON object: {pr_summary_path}")
    head_sha = payload.get("head_sha")
    if not isinstance(head_sha, str) or not head_sha:
        raise ValueError(f"PR summary missing non-empty `head_sha`: {pr_summary_path}")
    return head_sha


def _required_string(finding: dict[str, Any], key: str) -> str:
    value = finding.get(key)
    if not isinstance(value, str) or not value:
        raise ValueError(f"finding missing non-empty `{key}`")
    return value


def _line_range(finding: dict[str, Any]) -> tuple[int, int]:
    line_range = finding.get("line_range")
    if (
        not isinstance(line_range, list)
        or len(line_range) != 2
        or not all(
            isinstance(line, int) and not isinstance(line, bool) for line in line_range
        )
    ):
        raise ValueError("finding `line_range` must be [start_line, end_line]")
    start, end = line_range
    if start <= 0:
        raise ValueError("finding `start_line` must be positive")
    if end < start:
        raise ValueError("finding `end_line` must be >= `start_line`")
    return normalize_comment_line_range(start, end)


def _optional_product_area(finding: dict[str, Any]) -> str | None:
    raw = finding.get("product_area")
    if isinstance(raw, str) and raw.strip():
        return raw.strip()
    return None


def _attach_finding_types(
    findings: list[dict[str, Any]], picked_types: dict[str, str]
) -> None:
    """Stamp `finding_type` from the decision model's picks onto each finding.

    A `finding_type` the finding arrives with is dropped first: only the
    labeling step's artifact decides the badge, never reviewer output.
    """
    for finding in findings:
        finding.pop("finding_type", None)
        finding_id = finding.get("id")
        if isinstance(finding_id, str) and finding_id in picked_types:
            finding["finding_type"] = picked_types[finding_id]


def _attach_product_areas(
    findings: list[dict[str, Any]], product_areas: dict[str, str]
) -> None:
    """Stamp `product_area` from the skills manifest onto each finding.

    Existing non-empty `product_area` on the finding is kept when the
    manifest has no mapping for that skill (lets tests set the field
    directly). Manifest values win so SKILL.md ownership is the source
    of truth in production.
    """
    for finding in findings:
        skill_id = finding.get("skill_id")
        if not isinstance(skill_id, str) or not skill_id:
            continue
        area = lookup_product_area(skill_id, product_areas)
        if area:
            finding["product_area"] = area


def _shared_eng_root() -> Path | None:
    """The shared-eng checkout this script runs from, or None when it is not one."""
    try:
        root = Path(__file__).resolve().parents[4]
    except IndexError:
        return None
    return root if (root / "faire-agentic-workflows").is_dir() else None


def _skill_doc_url(
    skill_path: str,
    *,
    owner: str,
    repo: str,
    repo_root: Path,
    shared_eng_root: Path | None,
) -> str | None:
    """Link to a skill's SKILL.md on GitHub, or None when it is in neither repo.

    A path that is not a file on disk gets no link, so a stale manifest never
    posts a broken one.

    Shared-eng skills are symlinked into the reviewed checkout, so the path is
    resolved first: one that lands in shared-eng links to shared-eng's `main`,
    and one in the reviewed repo links to that repo's default branch.
    """
    try:
        real = (repo_root / skill_path).resolve()
        if not real.is_file():
            return None
    except (OSError, RuntimeError):
        return None
    roots = [(repo_root.resolve(), f"{GITHUB_WEB_BASE}/{owner}/{repo}/blob/HEAD")]
    if shared_eng_root is not None:
        roots.insert(0, (shared_eng_root, SHARED_ENG_BLOB_BASE))
    for root, base in roots:
        try:
            relative = real.relative_to(root)
        except ValueError:
            continue
        return f"{base}/{urllib.parse.quote(relative.as_posix())}"
    return None


def _attach_skill_badges(
    findings: list[dict[str, Any]],
    *,
    skill_urls: dict[str, str],
    health: dict[str, dict[str, int]],
) -> None:
    """Stamp `skill_url` and `skill_health` onto each finding for its skill badge.

    This stage owns both fields: any value a finding arrives with is dropped,
    so reviewer output can never pick a badge's link or rate.
    """
    for finding in findings:
        finding.pop("skill_url", None)
        finding.pop("skill_health", None)
        skill_id = finding.get("skill_id")
        if not isinstance(skill_id, str) or not skill_id:
            continue
        stem = skill_id.replace("/", "_")
        url = skill_urls.get(skill_id) or skill_urls.get(stem)
        if url:
            finding["skill_url"] = url
        counts = health.get(skill_id) or health.get(stem)
        if counts:
            finding["skill_health"] = counts


def _skill_urls(skills_path: Path | None, *, owner: str, repo: str) -> dict[str, str]:
    shared_eng_root = _shared_eng_root()
    repo_root = Path.cwd()
    urls: dict[str, str] = {}
    for skill_id, skill_path in load_skill_paths(skills_path).items():
        url = _skill_doc_url(
            skill_path,
            owner=owner,
            repo=repo,
            repo_root=repo_root,
            shared_eng_root=shared_eng_root,
        )
        if url:
            urls[skill_id] = url
    return urls


def _occurrence_site(finding: dict[str, Any]) -> tuple[str, int, int] | None:
    """Extract one finding's location, or None when it is unusable.

    Validates the shape the renderer needs — a non-empty `file_path` and a
    two-`int` `line_range` with `0 < start <= end` — and returns it as
    `(file_path, start, end)`. Shared by `build_occurrence_index` and
    `_attach_occurrences`, so both agree on what counts as a site.

    Lenient where `_required_string` / `_line_range` are strict: this reads the
    *filtered* artifact, which only decorates the comment. A malformed sibling
    is skipped rather than fatal, so it cannot keep a real finding off the PR.

    A `side: "LEFT"` finding cites deleted lines, which the head-commit blob
    link cannot show, so it is never a site.
    """
    if finding_side(finding) != "RIGHT":
        return None
    path = finding.get("file_path")
    if not isinstance(path, str) or not path:
        return None
    line_range = finding.get("line_range")
    if (
        not isinstance(line_range, list)
        or len(line_range) != 2
        or not all(
            isinstance(line, int) and not isinstance(line, bool) for line in line_range
        )
    ):
        return None
    start, end = line_range
    if start <= 0 or end < start:
        return None
    return path, start, end


def build_occurrence_index(
    filtered_findings: list[dict[str, Any]],
) -> dict[str, list[tuple[str, int, int]]]:
    """Map each canonical finding `id` to the sites of its suppressed siblings.

    `_attach_occurrences` stamps the result onto the surviving findings, and
    `_format_occurrence_block` lists those sites under the canonical's comment.

    `apply_dedup_filter` collapses N findings about one concern into a single
    canonical finding and records the link on the suppressed side as
    `dedup_canonical_id`; the canonical gets no forward pointer, to keep one
    source of truth. This is the reverse scan of that pointer (CREV-402).
    Before it, nothing read the pointer back, so N-1 sites stayed broken until
    a later commit re-raised them as "new" findings.

    Suppressions against an *existing PR comment* carry no `dedup_canonical_id`
    (there is no Finding to point at) and drop out here — correctly, since that
    concern is already on the PR.
    """
    index: dict[str, list[tuple[str, int, int]]] = {}
    for finding in filtered_findings:
        canonical_id = finding.get("dedup_canonical_id")
        if not isinstance(canonical_id, str) or not canonical_id:
            continue
        site = _occurrence_site(finding)
        if site is None:
            continue
        index.setdefault(canonical_id, []).append(site)
    return index


def _load_occurrence_index(
    path: Path | None,
    shadow_skill_ids: frozenset[str] = frozenset(),
) -> dict[str, list[tuple[str, int, int]]]:
    """Read the filtered artifact and build the index, failing open.

    The comment posts fine without a list, so every failure — missing artifact
    (the arg is optional), unreadable bytes, invalid JSON, unexpected root
    shape — logs a warning and returns an empty index. `_read_findings` is not
    reused because it raises.

    Siblings from `shadow` skills (`shadow_skill_ids`) are left out, so a gate
    comment never lists a site that only a shadow reviewer flagged.

    Catches `ValueError`, not `json.JSONDecodeError` alone: non-UTF-8 bytes
    raise `UnicodeDecodeError`, a `ValueError` that is neither of the narrower
    types, so naming only those let it reach `main`'s handler and abort every
    comment on the PR — a fail-open contract that failed shut.
    """
    if path is None:
        return {}
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as err:
        logger.warning("skipping occurrence lists; unreadable %s: %s", path, err)
        return {}
    if not isinstance(payload, dict):
        logger.warning("skipping occurrence lists; root is not an object: %s", path)
        return {}
    findings = payload.get("findings")
    if not isinstance(findings, list):
        logger.warning("skipping occurrence lists; no `findings` array: %s", path)
        return {}
    gate, _shadow = split_shadow_findings(
        [f for f in findings if isinstance(f, dict)], shadow_skill_ids
    )
    return build_occurrence_index(gate)


def _sites_overlap(a: tuple[str, int, int], b: tuple[str, int, int]) -> bool:
    """True when two sites are in the same file and share at least one line."""
    return a[0] == b[0] and a[1] <= b[2] and b[1] <= a[2]


def _sites_touch(a: tuple[str, int, int], b: tuple[str, int, int]) -> bool:
    """True when two sites are in the same file and overlap or are adjacent."""
    return a[0] == b[0] and a[1] <= b[2] + 1 and b[1] <= a[2] + 1


def _merge_sites(
    sites: list[tuple[str, int, int]],
    own_site: tuple[str, int, int] | None,
) -> list[tuple[str, int, int]]:
    """Drop sites on the anchor, then collapse overlapping and adjacent ones.

    Skills rarely agree on exact bounds, so one concern can arrive as
    `path:57-60` and `path:57-59`, or `path:57-60` and `path:61-62`. A site
    that overlaps the canonical's own site (the comment's anchor) is dropped
    before merging, so it cannot pull a neighbouring site into the drop.
    Remaining ranges in one file that overlap or are adjacent merge into their
    union. Sorted by path, then start line.
    """
    kept = {
        site for site in sites if own_site is None or not _sites_overlap(site, own_site)
    }
    merged: list[tuple[str, int, int]] = []
    for site in sorted(kept):
        if merged and _sites_touch(merged[-1], site):
            path, start, end = merged[-1]
            merged[-1] = (path, start, max(end, site[2]))
        else:
            merged.append(site)
    return merged


def _attach_occurrences(
    findings: list[dict[str, Any]],
    occurrence_index: dict[str, list[tuple[str, int, int]]],
    *,
    blob_base_url: str,
) -> None:
    """Stamp each canonical finding with the sibling sites it stands for.

    Mirrors `_attach_product_areas`: the posting path reads the stamped field
    instead of threading another argument through every payload builder. Each
    stamped entry is a ready-to-render Markdown link built from
    `blob_base_url` (see `_blob_base_url`).

    `_merge_sites` drops the canonical's own site (already the comment's
    anchor) and merges repeat, overlapping and adjacent sites, so one concern
    lists once.
    """
    for finding in findings:
        # This stage owns the field. Upstream prompts pass extra fields
        # through, so drop any inherited value instead of letting it reach the
        # renderer unvalidated.
        finding.pop("occurrences", None)
        finding_id = finding.get("id")
        if not isinstance(finding_id, str) or not finding_id:
            continue
        sites = occurrence_index.get(finding_id)
        if not sites:
            continue
        merged = _merge_sites(sites, _occurrence_site(finding))
        if merged:
            finding["occurrences"] = [
                _format_location(site, blob_base_url) for site in merged
            ]


def _blob_base_url(*, owner: str, repo: str, head_sha: str) -> str:
    """URL prefix for file permalinks at the reviewed commit.

    Pinned to `head_sha`, not the branch, so a link keeps pointing at the
    flagged lines after the author pushes a fix. Blob links, not Files-tab diff
    anchors: sibling sites can sit outside the PR diff, where those anchors do
    not resolve.
    """
    return (
        f"{GITHUB_WEB_BASE}/{urllib.parse.quote(owner, safe='')}"
        f"/{urllib.parse.quote(repo, safe='')}/blob/{head_sha}/"
    )


def _format_location(site: tuple[str, int, int], blob_base_url: str) -> str:
    """Render one site as a Markdown link to its lines.

    The link text is a code span, `path:start` or `path:start-end`; the target
    is the file at `blob_base_url` with a `#Lstart` or `#Lstart-Lend` anchor.
    """
    path, start, end = site
    span = f"{start}" if start == end else f"{start}-{end}"
    anchor = f"L{start}" if start == end else f"L{start}-L{end}"
    url = f"{blob_base_url}{urllib.parse.quote(path, safe='/')}#{anchor}"
    return f"[`{path}:{span}`]({url})"


def _format_occurrence_block(finding: dict[str, Any]) -> str:
    """Render the sibling-site list, or an empty string when there is none.

    Collapsed under a toggle that gives the site count, so the list does not
    push the finding itself off screen.

    Plain bullets, never task-list items (`- [ ]`). Ticking a box makes GitHub
    rewrite the comment body, which invalidates its `faire-review-sig` HMAC
    (CREV-223). An untrusted body force-withholds approval
    (`gate_eligible_comments.merge_untrusted_faire_review_findings`) and leaves
    the dedup pool, so the finding posts again on the next run — the exact
    resurfacing this block exists to prevent.
    """
    sites = finding.get("occurrences")
    if not isinstance(sites, list) or not sites:
        return ""
    shown = sites[:MAX_RENDERED_OCCURRENCES]
    remaining = len(sites) - len(shown)
    lines = [f"- {link}" for link in shown]
    if remaining > 0:
        lines.append(f"- …and {remaining} more.")
    noun = "site" if len(sites) == 1 else "sites"
    # GitHub only renders Markdown inside <details> after a blank line.
    return (
        "\n<details>\n"
        f"<summary><b>This also applies at {len(sites)} other {noun}</b></summary>\n\n"
        + "\n".join(lines)
        + "\n\nFixing every site in one pass stops this coming back on the next commit."
        + "\n\n</details>\n"
    )


def _format_description(description: str) -> str:
    """Bold the lead paragraph of `description` when detail follows it.

    The result opens the comment with a TLDR a reader can stop at. A
    one-paragraph description is already its own summary and is returned
    unchanged, as is any lead that is multi-line, longer than
    `MAX_TLDR_CHARS`, or Markdown that `**` would break (`_NON_TLDR_LEAD`).
    """
    lead, separator, detail = description.strip().partition("\n\n")
    lead = lead.strip()
    detail = detail.strip()
    if (
        not separator
        or not detail
        or "\n" in lead
        or len(lead) > MAX_TLDR_CHARS
        or "**" in lead
        or _NON_TLDR_LEAD.match(lead)
    ):
        return description
    return f"**{lead}**\n\n{detail}"


def _comment_text(finding: dict[str, Any]) -> str:
    """Labeled Problem / Description / Action paragraphs, or the legacy description."""
    if has_structured_text(finding):
        return compose_description(finding)
    description = _required_string(finding, "description")
    return _format_description(description.replace("\r\n", "\n"))


def _comment_severity(finding: dict[str, Any]) -> Any:
    """The finding's severity, or None when it is NaN or infinite."""
    severity = finding.get("severity")
    if isinstance(severity, float) and not math.isfinite(severity):
        return None
    return severity


def _format_badges(
    finding: dict[str, Any], *, badge_base_url: str | None = None
) -> str:
    """Render the badge row: priority and type, skill, then low confidence.

    Priority shows when the severity is usable, type when one was picked (on
    the priority badge when both are there), and `low-confidence` when the
    finding's confidence is below the threshold. `badge_base_url` is pr-bot's
    base URL when it draws this run's badges, and None for img.shields.io.
    """
    badges = []
    priority = severity_priority_level(_comment_severity(finding))
    if priority is not None:
        badges.append(
            finding_types.render_priority_badge(
                priority, finding.get("finding_type"), pr_bot_base_url=badge_base_url
            )
        )
    else:
        badges.append(
            finding_types.render_finding_type_badge(
                finding.get("finding_type"), pr_bot_base_url=badge_base_url
            )
        )
    badges.append(
        skill_health.render_skill_badge(
            _required_string(finding, "skill_id"),
            href=finding.get("skill_url"),
            health=finding.get("skill_health"),
            pr_bot_base_url=badge_base_url,
        )
    )
    badges.append(
        finding_types.render_low_confidence_badge(
            finding.get("confidence"), pr_bot_base_url=badge_base_url
        )
    )
    return " ".join(badge for badge in badges if badge)


def _quote(text: str) -> str:
    """Prefix every line of `text` with a blockquote marker."""
    lines = text.replace("\r\n", "\n").strip().split("\n")
    return "\n".join(f"> {line}" if line.strip() else ">" for line in lines)


def _format_alert(text: str, severity: Any) -> str:
    """Quote the comment text inside a GitHub Alert for `severity`.

    A P3 finding gets no alert: no GitHub Alert title fits a low-priority note.
    """
    if severity_priority_level(severity) == 3:
        return text
    alert_type = severity_github_alert(severity) or "NOTE"
    return f"> [!{alert_type}]\n{_quote(text)}"


def _fence_after(marker: str, line: str) -> str:
    """Return the open code fence marker after `line`; `marker` is the one before."""
    match = _FENCE_RE.match(line)
    if not match:
        return marker
    if not marker:
        return match.group(1)
    closes = (
        match.group(1)[0] == marker[0]
        and len(match.group(1)) >= len(marker)
        and not line[match.end() :].strip()
    )
    return "" if closes else marker


def _close_fence(text: str) -> str:
    """Close a code fence that `text` leaves open.

    Text outside a blockquote runs to the end of the comment, so an unclosed
    fence would otherwise turn everything below it into code.
    """
    marker = ""
    for line in text.split("\n"):
        marker = _fence_after(marker, line)
    return f"{text}\n{marker}" if marker else text


def _format_details(details: str) -> str:
    """Render `problem_details` behind its label, collapsed when it is long."""
    details = _close_fence(details.replace("\r\n", "\n"))
    if len(details) <= MAX_INLINE_DESCRIPTION_CHARS:
        return labeled(DESCRIPTION_LABEL, details)
    # GitHub only renders Markdown inside <details> after a blank line.
    return (
        f"<details>\n<summary><b>{DESCRIPTION_LABEL}</b></summary>\n\n"
        f"{details}\n\n</details>"
    )


def _format_finding(finding: dict[str, Any]) -> str:
    """Render the finding: the problem in an alert, then details, then the action.

    A legacy finding with only `description` goes inside the alert whole.
    """
    severity = _comment_severity(finding)
    if not has_structured_text(finding):
        return _format_alert(_comment_text(finding), severity)
    summary, details, action = structured_fields(finding)
    if severity_priority_level(severity) == 3 and "\n" not in summary:
        summary = f"**{summary}**"
    parts = [
        _format_alert(labeled(PROBLEM_LABEL, summary), severity),
        _format_details(details) if details else "",
        (
            _close_fence(labeled(ACTION_LABEL, action.replace("\r\n", "\n")))
            if action
            else ""
        ),
    ]
    return "\n\n".join(part for part in parts if part)


_ENGINE_TRACE_FIELDS = ("run_id", "lens", "model", "prompt_hash")
_TRAILER_UNSAFE = re.compile(r"[^A-Za-z0-9._:/@+=-]")


def _engine_trace_trailer(finding: dict[str, Any]) -> str | None:
    """Trailer naming the review-engine step that produced the finding.

    Only findings from shared-eng's review engine carry `engine_trace`.
    Values are reduced to a safe character set so no value can close the
    hidden link reference early.
    """
    trace = finding.get("engine_trace")
    if not isinstance(trace, dict):
        return None
    fields = " ".join(
        f"{key}={_TRAILER_UNSAFE.sub('_', str(trace.get(key, '')))}"
        for key in _ENGINE_TRACE_FIELDS
    )
    return f"[//]: # (faire-review-engine-trace: {fields})"


def _format_comment_body(
    finding: dict[str, Any], *, badge_base_url: str | None = None
) -> str:
    """Render an inline comment body with the feedback link + metadata trailers.

    The skill id and owning pod go only in hidden trailers: the badge row
    already shows the skill, and the owner is kept for tooling, not readers.
    """
    text = _format_finding(finding)
    finding_id = _required_string(finding, "id")
    skill_id = _required_string(finding, "skill_id")
    product_area = _optional_product_area(finding)
    trailers = [
        f"[//]: # (faire-review-finding-id: {finding_id})",
        f"[//]: # (faire-review-skill-id: {skill_id})",
    ]
    if product_area:
        trailers.append(f"[//]: # (faire-review-product-area: {product_area})")
    engine_trace = _engine_trace_trailer(finding)
    if engine_trace:
        trailers.append(engine_trace)
    trailers.append("[//]: # (faire-review-bot)")
    return maybe_sign(
        f"{_format_badges(finding, badge_base_url=badge_base_url)}\n\n"
        f"{text}\n"
        f"{_format_occurrence_block(finding)}"
        "\n"
        f"<sub>{FEEDBACK_CHANNEL_LINK}</sub>\n"
        "\n" + "\n".join(trailers) + "\n"
    )


def _inline_comment_payload(
    finding: dict[str, Any], *, head_sha: str, badge_base_url: str | None = None
) -> dict[str, Any]:
    payload = _review_comment_payload(finding, badge_base_url=badge_base_url)
    payload["commit_id"] = head_sha
    return payload


def _review_comment_payload(
    finding: dict[str, Any], *, badge_base_url: str | None = None
) -> dict[str, Any]:
    """Comment payload for inclusion in a bulk review submission.

    Same shape as `_inline_comment_payload` minus `commit_id`, which is
    carried at the review level rather than per-comment.
    """
    path = _required_string(finding, "file_path")
    start, end = _line_range(finding)
    # `LEFT` anchors a finding on lines the PR deletes (pre-image numbers);
    # every other finding sits on the post-image (`RIGHT`) side.
    side = finding_side(finding)
    payload: dict[str, Any] = {
        "path": path,
        "line": end,
        "side": side,
        "body": _format_comment_body(finding, badge_base_url=badge_base_url),
    }
    if start != end:
        payload["start_line"] = start
        payload["start_side"] = side
    return payload


def _gh_request(
    *,
    method: str,
    endpoint: str,
    token: str,
    body: dict[str, Any] | None,
) -> tuple[int, bytes]:
    """Issue a GitHub API request and return (status_code, response_body).

    Captures HTTPError responses without raising so callers can distinguish
    expected 422s (out-of-diff inline comment) from other failures.
    """
    request = urllib.request.Request(
        GITHUB_API_BASE + endpoint,
        data=json.dumps(body).encode("utf-8") if body is not None else None,
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "X-GitHub-Api-Version": "2022-11-28",
            "Content-Type": "application/json",
        },
        method=method,
    )
    try:
        with urllib.request.urlopen(  # nosec B310
            request, timeout=HTTP_TIMEOUT_SECONDS
        ) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as err:
        return err.code, err.read()


def post_findings(
    *,
    findings: list[dict[str, Any]],
    owner: str,
    repo: str,
    pr_number: int,
    head_sha: str,
    token: str,
    summaries_block: str = "",
    badge_base_url: str | None = None,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """Post all findings as a single PR review, with per-comment fallback on 422.

    Tries the bulk reviews endpoint first so findings group into one
    coherent review in the GitHub UI. The bulk endpoint is all-or-nothing:
    if any comment is out-of-diff GitHub rejects the whole submission with
    HTTP 422. On 422 we fall back to posting comments individually so we
    can identify the specific findings that are unanchorable.

    `summaries_block` (from `render_summaries_block`, `""` when there are no
    skill summaries this run) is appended to the bulk review's body. The
    individual-comment fallback has no single review left to attach it to, so
    a non-empty block is posted there as its own standalone comment instead
    (CREL-423) so a 422 on the bulk path never silently drops a summary.

    `badge_base_url` is pr-bot's base URL when it draws the badges, and None
    for img.shields.io (`finding_types.resolve_badge_base_url`).
    """
    posted, skipped, bulk_rejected = _post_review_bulk(
        findings=findings,
        owner=owner,
        repo=repo,
        pr_number=pr_number,
        head_sha=head_sha,
        token=token,
        summaries_block=summaries_block,
        badge_base_url=badge_base_url,
    )
    if not bulk_rejected:
        return posted, skipped

    logger.warning(
        "bulk review submission rejected by GitHub (HTTP 422); falling back "
        "to per-comment posting to identify out-of-diff findings"
    )
    posted, skipped = _post_inline_comments_individually(
        findings=findings,
        owner=owner,
        repo=repo,
        pr_number=pr_number,
        head_sha=head_sha,
        token=token,
        badge_base_url=badge_base_url,
    )
    if summaries_block:
        _post_summaries_fallback_comment(
            owner=owner,
            repo=repo,
            pr_number=pr_number,
            summaries_block=summaries_block,
            token=token,
        )
    return posted, skipped


def _post_summaries_fallback_comment(
    *, owner: str, repo: str, pr_number: int, summaries_block: str, token: str
) -> None:
    """Post skill summaries as a standalone comment when no bulk review exists.

    Only used when the bulk review submission was rejected and findings fell
    back to individual comments (no single review body left to fold summaries
    into). Failures are logged and swallowed — the findings themselves are
    already posted, so a missing summary comment must not fail the build.
    """
    body = maybe_sign(
        f"🤖 *Faire Review (AI) summary — see findings above.*{summaries_block}\n"
    )
    endpoint = f"/repos/{owner}/{repo}/issues/{pr_number}/comments"
    try:
        status, response_body = _gh_request(
            method="POST", endpoint=endpoint, token=token, body={"body": body}
        )
    except urllib.error.URLError as err:
        logger.warning("failed to post summaries fallback comment: %s", err)
        return
    if not (200 <= status < 300):
        logger.warning(
            "summaries fallback comment POST returned HTTP %d: %s",
            status,
            response_body.decode("utf-8", errors="replace")[:500],
        )


def _post_review_bulk(
    *,
    findings: list[dict[str, Any]],
    owner: str,
    repo: str,
    pr_number: int,
    head_sha: str,
    token: str,
    summaries_block: str = "",
    badge_base_url: str | None = None,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]], bool]:
    """POST a single review carrying every finding as an inline comment.

    Returns (posted, skipped, bulk_rejected). `bulk_rejected=True` signals
    that GitHub returned 422 on the review submission and the caller
    should fall back to per-comment posting. Findings with locally
    invalid payloads (bad line_range, missing fields) go straight into
    `skipped` regardless of the bulk outcome.

    Reaction-seeding failures are logged but non-fatal: the review is
    already posted.
    """
    posted: list[dict[str, Any]] = []
    skipped: list[dict[str, Any]] = []
    review_comments: list[dict[str, Any]] = []
    candidates: list[dict[str, Any]] = []
    for finding in findings:
        try:
            review_comments.append(
                _review_comment_payload(finding, badge_base_url=badge_base_url)
            )
            candidates.append(finding)
        except ValueError as err:
            logger.warning(
                "skipping finding %s (invalid payload): %s",
                finding.get("id", "<no-id>"),
                err,
            )
            skipped.append(finding)

    if not review_comments:
        return posted, skipped, False

    endpoint = f"/repos/{owner}/{repo}/pulls/{pr_number}/reviews"
    body = {
        "commit_id": head_sha,
        "event": "COMMENT",
        "body": maybe_sign(FINDINGS_REVIEW_BODY + summaries_block),
        "comments": review_comments,
    }
    status, response_body = _gh_request(
        method="POST", endpoint=endpoint, token=token, body=body
    )
    if 200 <= status < 300:
        posted.extend(candidates)
        review_id = _parse_comment_id(response_body)
        if review_id is not None:
            _seed_reactions_for_review(
                owner=owner,
                repo=repo,
                pr_number=pr_number,
                review_id=review_id,
                token=token,
            )
        return posted, skipped, False
    if status == 422:
        logger.warning(
            "bulk review POST returned HTTP 422; GitHub said: %s",
            response_body.decode("utf-8", errors="replace")[:1000],
        )
        return [], [], True
    raise RuntimeError(
        f"GitHub returned HTTP {status} for {endpoint}: "
        f"{response_body.decode('utf-8', errors='replace')[:500]}"
    )


def _post_inline_comments_individually(
    *,
    findings: list[dict[str, Any]],
    owner: str,
    repo: str,
    pr_number: int,
    head_sha: str,
    token: str,
    badge_base_url: str | None = None,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """Per-comment fallback used when the bulk review submission fails.

    Returns (posted, skipped) — `skipped` collects findings GitHub
    rejected with 422 (typically out-of-diff). Any non-422 inline
    failure raises so main() can exit non-zero. Reaction-seeding
    failures are logged but non-fatal.
    """
    endpoint = f"/repos/{owner}/{repo}/pulls/{pr_number}/comments"
    posted: list[dict[str, Any]] = []
    skipped: list[dict[str, Any]] = []
    for finding in findings:
        try:
            payload = _inline_comment_payload(
                finding, head_sha=head_sha, badge_base_url=badge_base_url
            )
        except ValueError as err:
            logger.warning(
                "skipping finding %s (invalid payload): %s",
                finding.get("id", "<no-id>"),
                err,
            )
            skipped.append(finding)
            continue
        status, body = _gh_request(
            method="POST", endpoint=endpoint, token=token, body=payload
        )
        if 200 <= status < 300:
            posted.append(finding)
            comment_id = _parse_comment_id(body)
            if comment_id is not None:
                _seed_reactions(
                    owner=owner, repo=repo, comment_id=comment_id, token=token
                )
        elif status == 422:
            logger.warning(
                "GitHub rejected inline comment for finding %s (HTTP 422; "
                "likely out-of-diff): %s",
                finding.get("id", "<no-id>"),
                body.decode("utf-8", errors="replace")[:500],
            )
            skipped.append(finding)
        else:
            raise RuntimeError(
                f"GitHub returned HTTP {status} for {endpoint}: "
                f"{body.decode('utf-8', errors='replace')[:500]}"
            )
    return posted, skipped


def _seed_reactions_for_review(
    *,
    owner: str,
    repo: str,
    pr_number: int,
    review_id: int,
    token: str,
) -> None:
    """Seed 👍/👎 reactions on every inline comment in a freshly-posted review.

    Fetches the comments attached to the review and pre-seeds reactions on
    each, paging through results in case the review carries many findings.
    Failures (fetch or seed) are logged and swallowed — the review is
    already posted on the PR.
    """
    page = 1
    per_page = 100
    while True:
        endpoint = (
            f"/repos/{owner}/{repo}/pulls/{pr_number}/reviews/{review_id}"
            f"/comments?per_page={per_page}&page={page}"
        )
        try:
            status, body = _gh_request(
                method="GET", endpoint=endpoint, token=token, body=None
            )
        except urllib.error.URLError as err:
            logger.warning("failed to fetch comments for review %d: %s", review_id, err)
            return
        if not (200 <= status < 300):
            logger.warning(
                "failed to fetch comments for review %d: HTTP %d %s",
                review_id,
                status,
                body.decode("utf-8", errors="replace")[:200],
            )
            return
        try:
            parsed = json.loads(body.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            return
        if not isinstance(parsed, list) or not parsed:
            return
        for entry in parsed:
            if not isinstance(entry, dict):
                continue
            comment_id = entry.get("id")
            if not isinstance(comment_id, int) or isinstance(comment_id, bool):
                continue
            _seed_reactions(owner=owner, repo=repo, comment_id=comment_id, token=token)
        if len(parsed) < per_page:
            return
        page += 1


def _parse_comment_id(response_body: bytes) -> int | None:
    """Return the `id` field from a POST /comments response, or None."""
    try:
        parsed = json.loads(response_body.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        return None
    if not isinstance(parsed, dict):
        return None
    value = parsed.get("id")
    if isinstance(value, int) and not isinstance(value, bool):
        return value
    return None


def _seed_reactions(*, owner: str, repo: str, comment_id: int, token: str) -> None:
    """Pre-seed 👍 and 👎 reactions on a freshly-posted review comment.

    Failures are logged and swallowed — the comment is already on the PR,
    so seeding is best-effort.
    """
    endpoint = f"/repos/{owner}/{repo}/pulls/comments/{comment_id}/reactions"
    for content in SEED_REACTIONS:
        try:
            status, body = _gh_request(
                method="POST",
                endpoint=endpoint,
                token=token,
                body={"content": content},
            )
        except urllib.error.URLError as err:
            logger.warning(
                "failed to seed `%s` reaction on comment %d: %s",
                content,
                comment_id,
                err,
            )
            continue
        if not (200 <= status < 300):
            logger.warning(
                "failed to seed `%s` reaction on comment %d: HTTP %d %s",
                content,
                comment_id,
                status,
                body.decode("utf-8", errors="replace")[:200],
            )


def _positive_int(value: str) -> int:
    try:
        parsed = int(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if parsed <= 0:
        raise argparse.ArgumentTypeError(f"expected positive integer, got {parsed}")
    return parsed


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--surviving-findings",
        required=True,
        type=Path,
        help="Path to conflict/surviving_findings.json.",
    )
    parser.add_argument(
        "--pr-summary",
        required=True,
        type=Path,
        help="Path to pr_summary.json (used to resolve head_sha).",
    )
    parser.add_argument("--repo", required=True, help="Repository name.")
    parser.add_argument(
        "--pr-number",
        required=True,
        type=_positive_int,
        help="Pull request number.",
    )
    parser.add_argument(
        "--run-mode",
        choices=("local", "shadow", "production"),
        required=True,
        help="Only `production` posts to GitHub. `shadow` and `local` are no-ops.",
    )
    parser.add_argument(
        "--owner",
        default=None,
        help="Repository owner (org). Defaults to GITHUB_REPOSITORY_OWNER env "
        "var, then `Faire`.",
    )
    parser.add_argument(
        "--filtered-findings",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to conflict/filtered_findings.json. Dedup-suppressed "
            "entries there point at the canonical finding that absorbed them "
            "(`dedup_canonical_id`); the reverse scan lists those sites under "
            "the canonical's comment so the author can fix the whole class in "
            "one pass (CREV-402). Unreadable or malformed input degrades to no "
            "occurrence lists — it never blocks posting."
        ),
    )
    parser.add_argument(
        "--skills-path",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to selected_skills_with_review_sets.json (or "
            "selected_skills_merged.json). Used to resolve each skill's "
            "metadata.product_area onto the comment's product-area trailer and "
            "onto any folded-in skill summaries, and to find `shadow` skills, "
            "whose findings are not posted."
        ),
    )
    parser.add_argument(
        "--summaries",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to summaries/summaries.json (from "
            "collect_summaries.py). Its hidden-only summaries are folded into "
            "the bulk review's body via resolve_summaries_block (CREL-423)."
        ),
    )
    parser.add_argument(
        "--finding-types",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to the finding-type artifact written by "
            "`score_findings_shadow.py --question-set finding_type`. Findings "
            "with a picked type post with a badge naming it. A missing or "
            "unreadable file posts every comment without a badge."
        ),
    )
    parser.add_argument(
        "--skill-health",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional local skill health file from `build_skill_health.py`. "
            "Without it, the published file is fetched from shared-eng's "
            f"`{skill_health.PUBLISHED_REF}` branch. Any failure posts plain "
            "skill badges."
        ),
    )
    parser.add_argument(
        "--badge-source",
        choices=finding_types.BADGE_SOURCES,
        default="auto",
        help=(
            "Where the comment badge images come from. `auto` (default) probes "
            "pr-bot once and uses it when it serves badges publicly, else "
            "img.shields.io. `shields` and `pr-bot` force that host."
        ),
    )
    parser.add_argument(
        "--pr-bot-base-url",
        default="",
        help=(
            "PR Bot base URL for badge images. Defaults to PR_BOT_API_BASE_URL, "
            f"then {finding_types.DEFAULT_PR_BOT_BASE_URL}."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    run_mode: RunMode = args.run_mode
    if run_mode != "production":
        logger.info(
            "skipping GitHub posting; run-mode=%s (only `production` posts)",
            run_mode,
        )
        summary: PostSummary = {
            "run_mode": run_mode,
            "posted_inline": 0,
            "skipped_out_of_diff": 0,
            "skipped": True,
        }
        json.dump(summary, sys.stdout, indent=2)
        sys.stdout.write("\n")
        return 0

    token = os.environ.get("GH_TOKEN")
    if not token:
        logger.error("Missing GH_TOKEN env var (faire-review App installation token)")
        return 1
    owner = args.owner or os.environ.get("GITHUB_REPOSITORY_OWNER") or "Faire"

    try:
        # `shadow` skills (VALI-832) post nothing visible: their findings stay
        # in the stored artifacts and PR Bot telemetry only.
        shadow_skill_ids = load_shadow_skills(args.skills_path)
        findings, shadow_findings = split_shadow_findings(
            _read_findings(args.surviving_findings), shadow_skill_ids
        )
        if shadow_findings:
            logger.info(
                "withholding %d finding(s) from shadow skill(s); not posted",
                len(shadow_findings),
            )
        if not findings:
            logger.info("no surviving gate findings; skipping GitHub posting")
            summary = {
                "run_mode": run_mode,
                "posted_inline": 0,
                "skipped_out_of_diff": 0,
                "skipped": False,
            }
            json.dump(summary, sys.stdout, indent=2)
            sys.stdout.write("\n")
            return 0

        _attach_product_areas(findings, load_product_areas(args.skills_path))
        _attach_finding_types(
            findings, finding_types.load_finding_types(args.finding_types)
        )
        _attach_skill_badges(
            findings,
            skill_urls=_skill_urls(args.skills_path, owner=owner, repo=args.repo),
            health=(
                skill_health.load_skill_health(args.skill_health)
                if args.skill_health is not None
                else skill_health.fetch_skill_health(token)
            ),
        )
        head_sha = _resolve_head_sha(args.pr_summary)
        _attach_occurrences(
            findings,
            _load_occurrence_index(args.filtered_findings, shadow_skill_ids),
            blob_base_url=_blob_base_url(
                owner=owner, repo=args.repo, head_sha=head_sha
            ),
        )
        summaries_block = resolve_summaries_block(args.summaries, args.skills_path)
        badge_base_url = finding_types.resolve_badge_base_url(
            args.badge_source,
            args.pr_bot_base_url
            or os.environ.get("PR_BOT_API_BASE_URL")
            or finding_types.DEFAULT_PR_BOT_BASE_URL,
        )
        posted, skipped = post_findings(
            findings=findings,
            owner=owner,
            repo=args.repo,
            pr_number=args.pr_number,
            head_sha=head_sha,
            token=token,
            summaries_block=summaries_block,
            badge_base_url=badge_base_url,
        )
    except (
        OSError,
        ValueError,
        RuntimeError,
        urllib.error.URLError,
    ) as err:
        logger.error(str(err))
        return 1

    summary = {
        "run_mode": run_mode,
        "posted_inline": len(posted),
        "skipped_out_of_diff": len(skipped),
        "skipped": False,
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
