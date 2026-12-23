"""summaries_artifact.py — shared helpers for skill summaries and their PR comments.

`collect_summaries.py` writes `summaries/summaries.json` as
`{"summaries": [{"skill_id": "<str>", "summary": "<markdown>"}]}`.
`post_summary_comments.py` (visible summaries, one comment per skill),
`post_github_comments.py`/`approve_pr.py` (hidden-only summaries, folded into
the review body), and `render_local_comments.py` (local mode) all read it, so
the structural parse lives here rather than being duplicated. Per-entry field
validation is left to each caller because they differ in strictness — posting
requires non-empty fields, local rendering is best-effort.

This module is also the only place that knows the format and trust rules of a
per-skill summary comment on the PR. Callers use three functions:

  - `split_summaries` — which summaries go to a summary comment (visible) and
    which stay in the review body (made only of hidden `[//]: # (...)` lines).
  - `prior_summaries` — each skill's current comment text, trusted bodies
    only, for the next round's review agent.
  - `plan_summary_comment` — what to do with one skill's comment: post, patch
    (edit in place), or skip. Pure; the caller does the GitHub call.

Each comment carries the hidden per-skill marker trailer

    [//]: # (faire-review-summary-skill-id: <skill-id>)

the same one the removed `post_github_summaries.py` stamped on the standalone
comments it posted before CREL-423, so `is_summary_comment` matches both, and
`fetch_pr_metadata.py` keeps all of them out of the comments that dedup and
the unresolved-comment gate read.
"""

from __future__ import annotations

import datetime
import json
import re
from dataclasses import dataclass
from pathlib import Path
from typing import (
    Any,
    Collection,
    Iterable,
    Literal,
    Mapping,
    TypedDict,
    TypeVar,
)

from comment_signature import canonical_unsigned, is_trusted_body, maybe_sign
from gate_eligible_comments import is_faire_review_login
from skill_owner import (
    load_hidden_skills,
    load_product_areas,
    lookup_product_area,
)

# Hidden marker trailer identifying a faire-review summary comment. The
# trailing `)` is appended per skill id by `_summary_marker`; this prefix alone
# is enough to detect that a comment body is a summary.
SUMMARY_MARKER_PREFIX = "[//]: # (faire-review-summary-skill-id: "

# Old -> new id for renamed skills, so the old summary comment is edited in
# place. Remove once PRs open at the rename have been re-reviewed or closed.
_RENAMED_SKILL_IDS = {"data-pr-review-peer": "data-pr-review"}

# First line of the attribution footer `_render_summary_comment` puts under the
# summary text. `_extract_summary_text` splits on it to recover the summary.
# Legacy (pre-CREL-423) summary comments used the same lead.
_FOOTER_LEAD = "\n\n---\n🤖 *Faire Review (AI) summary [`"

# Hidden line `_render_summary_comment` puts just above the per-skill marker.
_BOT_LINE = "[//]: # (faire-review-bot)"

# One hidden Markdown line: a link reference definition with a `#` target,
# which GitHub drops from the rendered comment.
_HIDDEN_LINE_RE = re.compile(r"^\[//\]: # \(.*\)$")


_Entry = TypeVar("_Entry", bound=Mapping[str, Any])


class PriorSummary(TypedDict):
    skill_id: str
    summary: str
    comment_id: int
    url: str | None


@dataclass(frozen=True)
class SummaryCommentPlan:
    """What to do with one skill's summary comment.

    `post`: no comment yet, post `body`. `patch`: edit comment `comment_id` to
    `body`. `skip`: the comment already holds this text (or there is none to
    post); `html_url` is that comment's URL when there is one.
    """

    action: Literal["post", "patch", "skip"]
    body: str | None = None
    comment_id: int | None = None
    html_url: str | None = None


def is_summary_comment(body: Any) -> bool:
    """True when `body` is a string carrying a summary marker."""
    return isinstance(body, str) and SUMMARY_MARKER_PREFIX in body


def split_summaries(
    entries: Iterable[_Entry],
    hidden_skill_ids: Collection[str] = (),
) -> tuple[list[_Entry], list[_Entry]]:
    """Split summaries into `(for_comment, for_review_body)`, keeping order.

    A summary made only of hidden `[//]: # (...)` lines (a search marker such
    as `agentic-testing-candidate`) has nothing to show, so it belongs in the
    review body rather than in a comment that would show only its footer.
    A skill in `hidden_skill_ids` (its SKILL.md sets `hidden: true`)
    never gets a summary comment: its entry goes to the review body, where
    `render_summaries_block` writes it as hidden lines. Everything else goes
    to the skill's summary comment.
    """
    for_comment: list[_Entry] = []
    for_review_body: list[_Entry] = []
    for entry in entries:
        summary = entry.get("summary")
        hidden = entry.get("skill_id") in hidden_skill_ids or (
            isinstance(summary, str) and _is_hidden_summary(summary)
        )
        (for_review_body if hidden else for_comment).append(entry)
    return for_comment, for_review_body


def prior_summaries(issue_comments: list[dict[str, Any]]) -> list[PriorSummary]:
    """The current summary text on the PR for each skill, sorted by skill id.

    Reads only trusted faire-review summary comments: by the faire-review App,
    with a valid HMAC once the secret is set (CREV-223), because the text is
    handed to a model. Comments without an integer id or whose recovered text
    is empty are skipped.
    """
    skill_ids = sorted(
        {
            skill_id
            for c in issue_comments
            if isinstance(c.get("body"), str)
            and (skill_id := _trailer_skill_id(c["body"]))
        }
    )
    out: list[PriorSummary] = []
    for skill_id in skill_ids:
        comment = _find_summary_comment(issue_comments, skill_id, require_trusted=True)
        if comment is None or not isinstance(comment.get("id"), int):
            continue
        text = _extract_summary_text(comment["body"])
        if not text:
            continue
        url = comment.get("html_url")
        out.append(
            {
                "skill_id": skill_id,
                "summary": text,
                "comment_id": comment["id"],
                "url": url if isinstance(url, str) and url else None,
            }
        )
    return out


def plan_summary_comment(
    issue_comments: list[dict[str, Any]],
    *,
    skill_id: str,
    summary: str,
    head_sha: str,
    product_area: str | None = None,
) -> SummaryCommentPlan:
    """Decide how to keep one summary comment for `skill_id` on the PR.

    `post` when the skill has no comment yet, `skip` when its comment already
    holds this summary text and is trusted, otherwise `patch` it in place. The
    text, not the whole body, is compared: the footer names the head SHA,
    which moves on every push. An untrusted comment (edited, or unsigned once
    the HMAC secret is set) is rewritten even with the same text, so the next
    round can read it back.
    """
    text = summary.strip()
    if not text:
        return SummaryCommentPlan("skip")
    body = _render_summary_comment(skill_id, text, head_sha, product_area)
    existing = _find_summary_comment(issue_comments, skill_id)
    if existing is None:
        return SummaryCommentPlan("post", body=body)
    existing_body = existing["body"]
    if _extract_summary_text(existing_body) == text and is_trusted_body(existing_body):
        url = existing.get("html_url")
        return SummaryCommentPlan(
            "skip", html_url=url if isinstance(url, str) and url else None
        )
    return SummaryCommentPlan("patch", body=body, comment_id=int(existing["id"]))


_MARKER_TITLE_ESCAPES = str.maketrans({"(": "[", ")": "]", "\\": "/"})


def _hidden_lines(summary: str) -> list[str]:
    """`summary` as hidden `[//]: # (...)` lines, one per non-blank line.

    A line already in that form is kept as is. Any other line is wrapped, so a
    `hidden` skill can emit plain text. The marker is a parenthesis-delimited
    link-reference title, where a literal `(` or `)` would end it early and
    show the rest of the line, and so would a backslash, which escapes the
    closing `)`. Those become `[`, `]` and `/`.
    """
    lines = [line.strip() for line in summary.splitlines() if line.strip()]
    return [
        (
            line
            if _HIDDEN_LINE_RE.match(line)
            else f"[//]: # ({line.translate(_MARKER_TITLE_ESCAPES)})"
        )
        for line in lines
    ]


def _is_hidden_summary(summary: str) -> bool:
    """True when every non-blank line of `summary` is a hidden `[//]: # (...)` line."""
    lines = [line.strip() for line in summary.splitlines() if line.strip()]
    return bool(lines) and all(_HIDDEN_LINE_RE.match(line) for line in lines)


def _summary_marker(skill_id: str) -> str:
    """Hidden trailer that keys a summary comment to `skill_id`."""
    return f"{SUMMARY_MARKER_PREFIX}{skill_id})"


def _render_summary_comment(
    skill_id: str,
    summary: str,
    head_sha: str,
    product_area: str | None = None,
) -> str:
    """Render (and sign, when the HMAC secret is set) a skill's summary comment.

    `head_sha[:12]` names the commit the summary text was last changed on. The
    comment is rewritten only when the summary text changes, so this is "last
    updated at", not "last reviewed at".
    """
    owner = f" owned by the `{product_area}` pod;" if product_area else ""
    return maybe_sign(
        f"{summary.strip()}\n"
        "\n"
        "---\n"
        f"🤖 *Faire Review (AI) summary [`{skill_id}`] —{owner} last updated at "
        f"`{head_sha[:12]}`. Later review rounds edit this comment in place; "
        "earlier versions are in its edit history.*\n"
        "\n"
        f"{_BOT_LINE}\n"
        f"{_summary_marker(skill_id)}\n"
    )


def _marker_line_skill_id(line: str) -> str | None:
    """Skill id when `line` is a per-skill marker line, else None."""
    stripped = line.strip()
    if not (stripped.startswith(SUMMARY_MARKER_PREFIX) and stripped.endswith(")")):
        return None
    return stripped[len(SUMMARY_MARKER_PREFIX) : -1].strip() or None


def _trailer_skill_id(body: str) -> str | None:
    """Skill id named by the marker on the last line of the unsigned body.

    Only the trailer counts. A marker line elsewhere in the body (a summary
    that quotes the format, say) must never tie the comment to that skill.
    """
    lines = canonical_unsigned(body).rstrip().splitlines()
    skill_id = _marker_line_skill_id(lines[-1]) if lines else None
    return _RENAMED_SKILL_IDS.get(skill_id, skill_id) if skill_id else None


def _extract_summary_text(body: str) -> str:
    """Recover the summary text from a summary comment body.

    Strips the HMAC trailer, the marker and bot lines at the end, and the
    attribution footer. Hidden `[//]: # (...)` lines inside the summary are
    kept, also in a hand-edited body without the footer.
    """
    lines = canonical_unsigned(body).rstrip().splitlines()
    if lines and _marker_line_skill_id(lines[-1]):
        lines.pop()
    while lines and not lines[-1].strip():
        lines.pop()
    if lines and lines[-1].strip() == _BOT_LINE:
        lines.pop()
    text = "\n".join(lines)
    cut = text.rfind(_FOOTER_LEAD)
    return (text if cut == -1 else text[:cut]).strip()


def _updated_at(comment: dict[str, Any]) -> datetime.datetime:
    raw = comment.get("updated_at") or comment.get("created_at")
    if isinstance(raw, str) and raw:
        try:
            return datetime.datetime.fromisoformat(raw.replace("Z", "+00:00"))
        except ValueError:
            pass
    return datetime.datetime.min.replace(tzinfo=datetime.UTC)


def _find_summary_comment(
    issue_comments: list[dict[str, Any]],
    skill_id: str,
    *,
    require_trusted: bool = False,
) -> dict[str, Any] | None:
    """Most recently updated faire-review summary comment for `skill_id`.

    Only comments by the faire-review App count: anyone can paste the public
    marker into a comment, and the App cannot edit another author's comment
    anyway. Only the trailer names the skill (`_trailer_skill_id`), so a
    comment that quotes another skill's marker is never matched to it.
    `require_trusted` also requires a valid HMAC trailer.
    """
    matches = [
        c
        for c in issue_comments
        if is_faire_review_login((c.get("user") or {}).get("login"))
        and isinstance(c.get("body"), str)
        and _trailer_skill_id(c["body"]) == _RENAMED_SKILL_IDS.get(skill_id, skill_id)
        and (not require_trusted or is_trusted_body(c["body"]))
    ]
    if not matches:
        return None
    return max(matches, key=_updated_at)


def read_summaries(path: Path) -> list[dict[str, Any]]:
    """Parse the summaries artifact and return its entries verbatim.

    Validates only the artifact's structure (`{"summaries": [ {..}, .. ]}` with
    each entry a JSON object). Callers apply their own per-entry field checks.
    Raises ValueError on a missing/unreadable file or a malformed structure.
    """
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read summaries file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Summaries file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Summaries file root must be a JSON object: {path}")

    summaries = payload.get("summaries")
    if not isinstance(summaries, list):
        raise ValueError(f"Summaries file must contain a `summaries` array: {path}")

    entries: list[dict[str, Any]] = []
    for idx, entry in enumerate(summaries):
        if not isinstance(entry, dict):
            raise ValueError(f"Summary at index {idx} must be a JSON object: {path}")
        entries.append(entry)
    return entries


def read_summaries_strict(path: Path) -> list[dict[str, str]]:
    """Read the summaries artifact, requiring non-empty fields per entry.

    Layers strict field validation on top of `read_summaries`'s structural
    parse — a summary cannot be folded into a review body without a skill id
    and a body. Shared by `post_github_comments.py` and `approve_pr.py`, which
    both need this before rendering `render_summaries_block`.
    """
    normalized: list[dict[str, str]] = []
    for idx, entry in enumerate(read_summaries(path)):
        skill_id = entry.get("skill_id")
        summary = entry.get("summary")
        if not isinstance(skill_id, str) or not skill_id:
            raise ValueError(
                f"Summary at index {idx} missing non-empty `skill_id`: {path}"
            )
        if not isinstance(summary, str) or not summary.strip():
            raise ValueError(
                f"Summary at index {idx} missing non-empty `summary`: {path}"
            )
        normalized.append({"skill_id": skill_id, "summary": summary})
    return normalized


def render_summaries_block(
    summaries: list[dict[str, str]],
    product_areas: Mapping[str, str] | None = None,
    hidden_skill_ids: Collection[str] = (),
) -> str:
    """Render collected skill summaries as an appendable review-body section.

    Returns `""` when `summaries` is empty so a review with no summaries is
    byte-identical to one built before CREL-423 (keeps `is_findings_review_body`
    / `is_approval_review_body` matching old and new reviews alike). Otherwise
    returns a block starting with its own blank line, so callers can simply
    append it after their fixed attribution line.

    Each skill's summary gets its own paragraph, followed by an attribution
    line naming the producing skill and (when known) its owning pod, so
    multiple skills' summaries stay visually distinct within one review body.
    A skill in `hidden_skill_ids` (`hidden: true`) gets neither: its summary is
    written as hidden `[//]: # (...)` lines (plain lines are wrapped), bare at
    the end of the block, so nothing of it shows on the PR but search markers
    remain.
    """
    owners = product_areas or {}
    blocks: list[str] = []
    bare_lines: list[str] = []
    for entry in summaries:
        skill_id = entry.get("skill_id")
        summary = entry.get("summary")
        if not isinstance(skill_id, str) or not skill_id:
            continue
        if not isinstance(summary, str) or not summary.strip():
            continue
        if skill_id in hidden_skill_ids:
            bare_lines.extend(_hidden_lines(summary))
            continue
        area = lookup_product_area(skill_id, owners)
        owner = f" — owned by the `{area}` pod" if area else ""
        blocks.append(f"{summary}\n\n*[`{skill_id}`]{owner}.*")
    if not blocks and not bare_lines:
        return ""
    block = ""
    if blocks:
        block = "\n\n---\n\n" + "\n\n---\n\n".join(blocks)
    if bare_lines:
        block += "\n\n" + "\n".join(bare_lines)
    return block


def resolve_summaries_block(
    summaries_path: Path | None, skills_path: Path | None
) -> str:
    """Read the summaries artifact (if present) and render its hidden-only
    summaries in one call.

    Visible summaries are left out: `post_summary_comments.py` keeps them in
    each skill's summary comment instead (see `split_summaries`), except for
    skills with `hidden: true`, which are written as bare hidden lines. Returns `""`
    when `summaries_path` is `None` or doesn't exist yet — the common case when
    `collect_summaries` didn't run or found nothing. Shared by
    `post_github_comments.py` and `approve_pr.py` so both build their
    review/comment bodies the same way instead of duplicating this
    read-then-render sequence.
    """
    if summaries_path is None or not summaries_path.is_file():
        return ""
    hidden_skill_ids = load_hidden_skills(skills_path)
    _for_comment, for_review_body = split_summaries(
        read_summaries_strict(summaries_path), hidden_skill_ids
    )
    return render_summaries_block(
        for_review_body,
        load_product_areas(skills_path),
        hidden_skill_ids,
    )
