"""Shared library for validating and applying artifact amendments.

Handles markdown section parsing, FR-xxx extraction, and section-level
edits to PRD/FRD/EDD/test-spec files.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path

FR_PATTERN = re.compile(r"\bFR-(\d+)\b")
FRONTMATTER_FENCE = re.compile(r"^---\s*$", re.MULTILINE)

ARTIFACT_FILE_MAP = {
    "prd": "prd.md",
    "frd": "frd.md",
    "edd": "edd.md",
    "test_spec": "test-spec.md",
}

VALID_FRD_ACTIONS = frozenset(
    {"add_requirement", "modify_requirement", "descope_requirement"}
)
VALID_EDD_ACTIONS = frozenset({"add_section", "modify_section", "remove_section"})
VALID_PRD_ACTIONS = frozenset({"update_scope", "update_risks", "update_metrics"})
VALID_TEST_SPEC_ACTIONS = frozenset(
    {"add_scenario", "modify_scenario", "remove_scenario", "update_coverage_table"}
)

ACTION_SETS: dict[str, frozenset[str]] = {
    "prd": VALID_PRD_ACTIONS,
    "frd": VALID_FRD_ACTIONS,
    "edd": VALID_EDD_ACTIONS,
    "test_spec": VALID_TEST_SPEC_ACTIONS,
}


@dataclass
class AmendmentError:
    artifact: str
    index: int
    message: str

    def __str__(self) -> str:
        return f"[{self.artifact}][{self.index}] {self.message}"


@dataclass
class AmendmentValidationResult:
    errors: list[AmendmentError] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)

    @property
    def ok(self) -> bool:
        return len(self.errors) == 0


def extract_fr_ids(text: str) -> set[str]:
    """Extract all FR-NNN identifiers from markdown text."""
    return {f"FR-{m.group(1)}" for m in FR_PATTERN.finditer(text)}


def extract_headings(text: str) -> list[tuple[int, str, int]]:
    """Return (level, title, line_offset) for every markdown heading."""
    headings: list[tuple[int, str, int]] = []
    for i, line in enumerate(text.splitlines()):
        m = re.match(r"^(#{1,6})\s+(.+)$", line)
        if m:
            headings.append((len(m.group(1)), m.group(2).strip(), i))
    return headings


def _heading_titles(text: str) -> set[str]:
    return {title for _, title, _ in extract_headings(text)}


def _find_section_range_within(
    lines: list[str],
    target_heading: str,
    search_start: int = 0,
    search_end: int | None = None,
) -> tuple[int, int] | None:
    """Find a section by heading text, restricted to a [search_start, search_end) range.

    Returns (start, end) where start is the heading line and end is the line
    before the next heading of equal or higher level (or `search_end`).
    """
    if search_end is None:
        search_end = len(lines)
    target_level = None
    start = None
    for i in range(search_start, search_end):
        line = lines[i]
        m = re.match(r"^(#{1,6})\s+(.+)$", line)
        if m:
            level = len(m.group(1))
            title = m.group(2).strip()
            if start is not None and level <= target_level:  # type: ignore[operator]
                return (start, i)
            if title == target_heading and start is None:
                target_level = level
                start = i
    if start is not None:
        return (start, search_end)
    return None


def _find_section_range(
    lines: list[str], target_heading: str
) -> tuple[int, int] | None:
    """Find start and end line indices for a section identified by its heading text.

    Returns (start, end) where start is the heading line and end is the line
    before the next heading of equal or higher level (or EOF).
    """
    return _find_section_range_within(lines, target_heading, 0, len(lines))


def _find_section_range_hierarchical(
    lines: list[str], section_path: str
) -> tuple[int, int] | None:
    """Find a section using a hierarchical path like 'Parent > Child > Grandchild'.

    Each successive part is searched only within the range of the previous part's
    section. Use this when sibling sections share a heading text (e.g. 'Overview'
    appears under multiple parents).
    """
    parts = [p.strip() for p in section_path.split(">") if p.strip()]
    if not parts:
        return None

    search_start = 0
    search_end = len(lines)
    found: tuple[int, int] | None = None
    for part in parts:
        found = _find_section_range_within(lines, part, search_start, search_end)
        if found is None:
            return None
        search_start, search_end = found
        search_start += 1
    return found


def _update_frontmatter_timestamp(text: str) -> str:
    """Update last_modified_at in YAML frontmatter to now (UTC)."""
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    fences = list(FRONTMATTER_FENCE.finditer(text))
    if len(fences) < 2:
        return text
    fm_start = fences[0].end()
    fm_end = fences[1].start()
    frontmatter = text[fm_start:fm_end]
    if "last_modified_at:" in frontmatter:
        updated = re.sub(
            r"last_modified_at:\s*.+",
            f"last_modified_at: {now}",
            frontmatter,
        )
    else:
        updated = frontmatter.rstrip() + f"\nlast_modified_at: {now}\n"
    return text[:fm_start] + updated + text[fm_end:]


# ---------------------------------------------------------------------------
# Validation
# ---------------------------------------------------------------------------


def _compute_final_task_ids(proposal: dict) -> set[str]:
    """Derive the set of task IDs that will exist after the proposal is applied."""
    changes = proposal.get("changes") or {}
    ids: set[str] = set()
    for tid in changes.get("keep") or []:
        ids.add(tid)
    for m in changes.get("modify") or []:
        if isinstance(m, dict) and "task_id" in m:
            ids.add(m["task_id"])
    for a in changes.get("add") or []:
        if isinstance(a, dict) and "task_id" in a:
            ids.add(a["task_id"])
    for r in changes.get("replace") or []:
        if isinstance(r, dict):
            if "new_task_id" in r:
                ids.add(r["new_task_id"])
    return ids


def _compute_final_fr_ids(existing_frs: set[str], amendments: list[dict]) -> set[str]:
    """Derive the FR-xxx set after FRD amendments are applied."""
    frs = set(existing_frs)
    for a in amendments:
        action = a.get("action")
        if action == "add_requirement":
            content = a.get("content") or ""
            frs |= extract_fr_ids(content)
        elif action == "descope_requirement":
            fr_id = a.get("fr_id")
            if fr_id:
                frs.discard(fr_id)
    return frs


def validate_amendments(
    proposal: dict,
    spec_dir: Path,
) -> AmendmentValidationResult:
    """Validate artifact_amendments in a proposal against current spec artifacts."""
    result = AmendmentValidationResult()
    amendments = proposal.get("artifact_amendments")

    if amendments is None:
        result.warnings.append(
            "No artifact_amendments field in proposal (task-only update)"
        )
        return result

    if not isinstance(amendments, dict):
        result.errors.append(
            AmendmentError("_root", 0, "artifact_amendments must be an object")
        )
        return result

    final_task_ids = _compute_final_task_ids(proposal)

    existing_frd_frs: set[str] = set()
    frd_path = spec_dir / ARTIFACT_FILE_MAP["frd"]
    if frd_path.exists():
        existing_frd_frs = extract_fr_ids(frd_path.read_text())

    for artifact_key, entry in amendments.items():
        if not isinstance(entry, dict):
            result.errors.append(
                AmendmentError(
                    artifact_key,
                    0,
                    f"amendment entry for '{artifact_key}' must be an object",
                )
            )
            continue

        needed = entry.get("needed", False)
        if not needed:
            continue

        valid_actions = ACTION_SETS.get(artifact_key)
        if valid_actions is None:
            result.errors.append(
                AmendmentError(
                    artifact_key, 0, f"unknown artifact key '{artifact_key}'"
                )
            )
            continue

        file_name = ARTIFACT_FILE_MAP.get(artifact_key)
        artifact_path = spec_dir / file_name if file_name else None
        artifact_text = ""
        if artifact_path and artifact_path.exists():
            artifact_text = artifact_path.read_text()
        elif artifact_key != "test_spec":
            result.errors.append(
                AmendmentError(artifact_key, 0, f"{file_name} does not exist")
            )
            continue
        elif not artifact_path or not artifact_path.exists():
            result.warnings.append(
                f"{file_name} does not exist; skipping test_spec amendments"
            )
            continue

        amendment_list = entry.get("amendments") or []
        if not isinstance(amendment_list, list):
            result.errors.append(
                AmendmentError(artifact_key, 0, "amendments must be an array")
            )
            continue

        headings = _heading_titles(artifact_text)
        artifact_frs = extract_fr_ids(artifact_text) if artifact_key == "frd" else set()

        for idx, amendment in enumerate(amendment_list):
            if not isinstance(amendment, dict):
                result.errors.append(
                    AmendmentError(
                        artifact_key, idx, "amendment entry must be an object"
                    )
                )
                continue

            action = amendment.get("action")
            if action not in valid_actions:
                result.errors.append(
                    AmendmentError(
                        artifact_key,
                        idx,
                        f"invalid action '{action}'; expected one of {sorted(valid_actions)}",
                    )
                )
                continue

            linked = amendment.get("linked_task_ids") or []
            for tid in linked:
                if tid not in final_task_ids:
                    result.errors.append(
                        AmendmentError(
                            artifact_key,
                            idx,
                            f"linked_task_id '{tid}' not in final task set",
                        )
                    )

            if artifact_key == "frd":
                _validate_frd_amendment(amendment, action, idx, artifact_frs, result)
            elif artifact_key == "edd":
                _validate_edd_amendment(amendment, action, idx, headings, result)
            elif artifact_key == "test_spec":
                frd_amendments = (amendments.get("frd") or {}).get("amendments") or []
                final_frs = _compute_final_fr_ids(existing_frd_frs, frd_amendments)
                _validate_test_spec_amendment(
                    amendment, action, idx, artifact_text, final_frs, result
                )

    return result


def _validate_frd_amendment(
    amendment: dict,
    action: str,
    idx: int,
    existing_frs: set[str],
    result: AmendmentValidationResult,
) -> None:
    if action == "add_requirement":
        content = amendment.get("content") or ""
        new_frs = extract_fr_ids(content)
        for fr in new_frs:
            if fr in existing_frs:
                result.errors.append(
                    AmendmentError(
                        "frd", idx, f"add_requirement: {fr} already exists in frd.md"
                    )
                )
        if not new_frs:
            result.warnings.append(
                f"[frd][{idx}] add_requirement content has no FR-xxx identifier"
            )
    elif action in ("descope_requirement", "modify_requirement"):
        fr_id = amendment.get("fr_id")
        if not fr_id:
            result.errors.append(AmendmentError("frd", idx, f"{action} missing fr_id"))
        elif fr_id not in existing_frs:
            result.errors.append(
                AmendmentError("frd", idx, f"{action}: {fr_id} not found in frd.md")
            )


def _validate_edd_amendment(
    amendment: dict,
    action: str,
    idx: int,
    headings: set[str],
    result: AmendmentValidationResult,
) -> None:
    if action == "add_section":
        after = amendment.get("after_section")
        if after and after not in headings:
            result.errors.append(
                AmendmentError(
                    "edd", idx, f"after_section '{after}' not found in edd.md"
                )
            )
        heading = amendment.get("heading") or ""
        heading_text = re.sub(r"^#+\s*", "", heading).strip()
        if heading_text in headings:
            result.warnings.append(
                f"[edd][{idx}] heading '{heading_text}' already exists in edd.md"
            )
    elif action in ("modify_section", "remove_section"):
        section = amendment.get("section") or amendment.get("heading") or ""
        section_text = re.sub(r"^#+\s*", "", section).strip()
        if section_text not in headings:
            result.errors.append(
                AmendmentError(
                    "edd",
                    idx,
                    f"{action}: section '{section_text}' not found in edd.md",
                )
            )


def _validate_test_spec_amendment(
    amendment: dict,
    action: str,
    idx: int,
    artifact_text: str,
    final_frs: set[str],
    result: AmendmentValidationResult,
) -> None:
    if action == "add_scenario":
        covers = amendment.get("covers_frs") or []
        for fr in covers:
            if fr not in final_frs:
                result.errors.append(
                    AmendmentError(
                        "test_spec",
                        idx,
                        f"covers_frs: {fr} will not exist after FRD amendments",
                    )
                )
    elif action == "update_coverage_table":
        remove_frs = amendment.get("remove_frs") or []
        for fr in remove_frs:
            if fr not in extract_fr_ids(artifact_text):
                result.warnings.append(
                    f"[test_spec][{idx}] remove_frs: {fr} not found in current test-spec.md"
                )


# ---------------------------------------------------------------------------
# Application
# ---------------------------------------------------------------------------


@dataclass
class AmendmentOutcome:
    """Per-amendment outcome captured during apply.

    `status` is one of:
      - "applied": the amendment changed the artifact text
      - "skipped": the amendment did not change the artifact text (e.g. target
        section/FR not found, or unsupported action)
    `detail` carries an optional short reason for skipped outcomes.
    """

    artifact: str
    index: int
    action: str
    status: str
    detail: str = ""


@dataclass
class ApplyAmendmentsResult:
    amended: list[str] = field(default_factory=list)
    skipped: list[str] = field(default_factory=list)
    backups: list[str] = field(default_factory=list)
    outcomes: list[AmendmentOutcome] = field(default_factory=list)


def apply_amendments(
    proposal: dict,
    spec_dir: Path,
    artifact_filter: str | None = None,
) -> ApplyAmendmentsResult:
    """Apply artifact_amendments from a validated proposal to spec files.

    When artifact_filter is set, only the specified artifact type is processed.
    This enables parallel dispatch of one sub-agent per artifact.

    Per-amendment outcomes are recorded in `result.outcomes` so callers can
    surface which individual amendments applied vs. silently skipped (e.g.
    when a target section or FR was not found in the artifact). An artifact
    is added to `result.amended` when at least one of its amendments applied.
    """
    result = ApplyAmendmentsResult()
    amendments = proposal.get("artifact_amendments")

    if not amendments or not isinstance(amendments, dict):
        return result

    artifact_keys = (
        (artifact_filter,) if artifact_filter else ("prd", "frd", "edd", "test_spec")
    )
    for artifact_key in artifact_keys:
        entry = amendments.get(artifact_key)
        if not entry or not isinstance(entry, dict):
            result.skipped.append(artifact_key)
            continue

        if not entry.get("needed", False):
            result.skipped.append(artifact_key)
            continue

        file_name = ARTIFACT_FILE_MAP[artifact_key]
        artifact_path = spec_dir / file_name
        if not artifact_path.exists():
            result.skipped.append(artifact_key)
            continue

        amendment_list = entry.get("amendments") or []
        if not amendment_list:
            result.skipped.append(artifact_key)
            continue

        original_text = artifact_path.read_text()
        text = original_text

        any_applied = False
        for idx, amendment in enumerate(amendment_list):
            action = amendment.get("action", "")
            text_before = text
            if artifact_key == "frd":
                text = _apply_frd_amendment(text, amendment, action)
            elif artifact_key == "edd":
                text = _apply_edd_amendment(text, amendment, action)
            elif artifact_key == "prd":
                text = _apply_prd_amendment(text, amendment, action)
            elif artifact_key == "test_spec":
                text = _apply_test_spec_amendment(text, amendment, action)

            if text == text_before:
                result.outcomes.append(
                    AmendmentOutcome(
                        artifact=artifact_key,
                        index=idx,
                        action=action,
                        status="skipped",
                        detail="no change applied (target section/FR not found or unsupported action)",
                    )
                )
            else:
                any_applied = True
                result.outcomes.append(
                    AmendmentOutcome(
                        artifact=artifact_key,
                        index=idx,
                        action=action,
                        status="applied",
                    )
                )

        if any_applied:
            backup_path = artifact_path.with_suffix(artifact_path.suffix + ".bak")
            backup_path.write_text(original_text)
            result.backups.append(backup_path.name)

            text = _update_frontmatter_timestamp(text)
            artifact_path.write_text(text)
            result.amended.append(artifact_key)
        else:
            result.skipped.append(artifact_key)

    return result


def _apply_frd_amendment(text: str, amendment: dict, action: str) -> str:
    if action == "add_requirement":
        section = amendment.get("section", "")
        content = amendment.get("content", "")
        return _insert_content_in_section(text, section, content)
    elif action == "modify_requirement":
        fr_id = amendment.get("fr_id", "")
        content = amendment.get("content", "")
        return _replace_fr_section(text, fr_id, content)
    elif action == "descope_requirement":
        fr_id = amendment.get("fr_id", "")
        reason = amendment.get("reason", "Descoped")
        return _mark_fr_descoped(text, fr_id, reason)
    return text


def _apply_edd_amendment(text: str, amendment: dict, action: str) -> str:
    if action == "add_section":
        after_section = amendment.get("after_section", "")
        heading = amendment.get("heading", "")
        content = amendment.get("content", "")
        return _insert_section_after(text, after_section, heading, content)
    elif action == "modify_section":
        section = amendment.get("section") or amendment.get("heading", "")
        section_text = re.sub(r"^#+\s*", "", section).strip()
        content = amendment.get("content", "")
        return _replace_section_content(text, section_text, content)
    elif action == "remove_section":
        section = amendment.get("section") or amendment.get("heading", "")
        section_text = re.sub(r"^#+\s*", "", section).strip()
        return _remove_section(text, section_text)
    return text


def _apply_prd_amendment(text: str, amendment: dict, action: str) -> str:
    section_map = {
        "update_scope": "Scope",
        "update_risks": "Key Risks",
        "update_metrics": "Success Metrics",
    }
    target = section_map.get(action)
    if not target:
        return text
    content = amendment.get("content", "")
    if content:
        return _replace_section_content(text, target, content)
    return text


def _apply_test_spec_amendment(text: str, amendment: dict, action: str) -> str:
    if action == "add_scenario":
        section = amendment.get("section", "Test Plan")
        content = amendment.get("content", "")
        return _insert_content_in_section(text, section, content)
    elif action == "modify_scenario":
        scenario_id = amendment.get("scenario_id", "")
        content = amendment.get("content", "")
        if scenario_id and content:
            return _replace_section_content(text, scenario_id, content)
    elif action == "remove_scenario":
        scenario_id = amendment.get("scenario_id", "")
        if scenario_id:
            return _remove_section(text, scenario_id)
    elif action == "update_coverage_table":
        add_frs = amendment.get("add_frs") or []
        remove_frs = amendment.get("remove_frs") or []
        return _update_coverage_table(text, add_frs, remove_frs)
    return text


# ---------------------------------------------------------------------------
# Markdown manipulation helpers
# ---------------------------------------------------------------------------


def _insert_content_in_section(text: str, section_path: str, content: str) -> str:
    """Insert content at the end of a section identified by heading path.

    Supports hierarchical paths like 'Functional Requirements > Order Processing'
    where each successive part is resolved within the previous part's section.
    Falls back to a flat single-heading lookup when the path has no `>`.

    Returns text unchanged if the section path is non-empty and cannot be
    resolved — callers detect this by comparing before/after text and report
    a skipped outcome. An empty section_path is treated as an explicit
    "append to end of document" request.
    """
    parts = [p.strip() for p in section_path.split(">") if p.strip()]
    if not parts:
        return text.rstrip() + "\n\n" + content + "\n"

    lines = text.splitlines(keepends=True)
    plain = [ln.rstrip("\n") for ln in lines]

    if len(parts) > 1:
        section_range = _find_section_range_hierarchical(plain, section_path)
    else:
        section_range = _find_section_range(plain, parts[0])

    if section_range is None:
        return text

    _, end = section_range
    insert_pos = end
    insertion = "\n" + content + "\n"
    lines.insert(insert_pos, insertion)
    return "".join(lines)


def _insert_section_after(
    text: str, after_heading: str, new_heading: str, content: str
) -> str:
    """Insert a new section after a given heading's section.

    Returns text unchanged if `after_heading` is non-empty and cannot be
    resolved — callers detect this by comparing before/after text and report
    a skipped outcome. An empty `after_heading` is treated as an explicit
    "append to end of document" request.
    """
    if not after_heading:
        return text.rstrip() + "\n\n" + new_heading + "\n\n" + content + "\n"

    lines = text.splitlines(keepends=True)
    plain = [ln.rstrip("\n") for ln in lines]
    section_range = _find_section_range(plain, after_heading)
    if section_range is None:
        return text

    _, end = section_range
    insertion = "\n" + new_heading + "\n\n" + content + "\n"
    lines.insert(end, insertion)
    return "".join(lines)


def _replace_section_content(text: str, heading_text: str, new_content: str) -> str:
    """Replace the body of a section (keeping the heading)."""
    lines = text.splitlines(keepends=True)
    plain = [ln.rstrip("\n") for ln in lines]
    section_range = _find_section_range(plain, heading_text)
    if section_range is None:
        return text

    start, end = section_range
    heading_line = lines[start]
    replacement = heading_line + "\n" + new_content + "\n\n"
    lines[start:end] = [replacement]
    return "".join(lines)


def _remove_section(text: str, heading_text: str) -> str:
    """Remove a section entirely (heading + body)."""
    lines = text.splitlines(keepends=True)
    plain = [ln.rstrip("\n") for ln in lines]
    section_range = _find_section_range(plain, heading_text)
    if section_range is None:
        return text

    start, end = section_range
    del lines[start:end]
    return "".join(lines)


def _replace_fr_section(text: str, fr_id: str, new_content: str) -> str:
    """Replace the section for a specific FR-xxx."""
    pattern = re.compile(rf"^(#+)\s+{re.escape(fr_id)}:", re.MULTILINE)
    m = pattern.search(text)
    if not m:
        return text

    lines = text.splitlines(keepends=True)
    plain = [ln.rstrip("\n") for ln in lines]
    for _i, line in enumerate(plain):
        if re.match(rf"^#+\s+{re.escape(fr_id)}:", line):
            heading_text = re.sub(r"^#+\s+", "", line).strip()
            section_range = _find_section_range(plain, heading_text)
            if section_range:
                start, end = section_range
                heading_line = lines[start]
                lines[start:end] = [heading_line + "\n" + new_content + "\n\n"]
                return "".join(lines)
    return text


def _mark_fr_descoped(text: str, fr_id: str, reason: str) -> str:
    """Add a descoped notice to an FR section without removing it."""
    pattern = re.compile(rf"^(#+\s+{re.escape(fr_id)}:.*)$", re.MULTILINE)
    m = pattern.search(text)
    if not m:
        return text
    notice = f"\n\n> **DESCOPED:** {reason}\n"
    insert_pos = m.end()
    return text[:insert_pos] + notice + text[insert_pos:]


def _update_coverage_table(text: str, add_frs: list[str], remove_frs: list[str]) -> str:
    """Append/remove FR entries in the FR Coverage section."""
    for fr in remove_frs:
        text = re.sub(
            rf"^\|[^|]*{re.escape(fr)}[^|]*\|.*$\n?", "", text, flags=re.MULTILINE
        )

    if add_frs:
        coverage_match = re.search(r"^##\s+FR Coverage", text, re.MULTILINE)
        if coverage_match:
            lines = text.splitlines(keepends=True)
            plain = [ln.rstrip("\n") for ln in lines]
            section_range = _find_section_range(plain, "FR Coverage")
            if section_range:
                _, end = section_range
                new_rows = ""
                for fr in add_frs:
                    new_rows += f"| {fr} | Added via plan update | - |\n"
                lines.insert(end, new_rows)
                return "".join(lines)

    return text
