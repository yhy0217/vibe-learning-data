"""Tests for artifact amendment validation and application."""

from __future__ import annotations

from pathlib import Path

from _amendment_lib import (
    _find_section_range_hierarchical,
    _find_section_range_within,
    apply_amendments,
    extract_fr_ids,
    extract_headings,
    validate_amendments,
)

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

SAMPLE_FRD = """\
---
references: prd.md
last_modified_at: 2026-04-01T00:00:00Z
---

# FRD: Test Feature

## Functional Requirements

### Order Processing

#### FR-001: Create order

The system shall create orders.

#### FR-002: Update order

The system shall update orders.

### Reporting

#### FR-003: Generate reports

The system shall generate reports.
"""

SAMPLE_EDD = """\
---
references: prd.md, frd.md
last_modified_at: 2026-04-01T00:00:00Z
---

# EDD: Test Feature

## APIs

REST endpoints for order management.

## Data Model

Schema for orders table.
"""

SAMPLE_TEST_SPEC = """\
---
references: prd.md, frd.md, edd.md, tasks.md
last_modified_at: 2026-04-01T00:00:00Z
---

# Test Plan

## Test Plan

### TP-Order-001: Create order

Test creating an order.

FRs covered: FR-001

### TP-Report-001: Export CSV

Test exporting CSV.

FRs covered: FR-003

## FR Coverage

| FR | Scenario | Status |
|----|----------|--------|
| FR-001 | TP-Order-001 | Covered |
| FR-003 | TP-Report-001 | Covered |
"""

SAMPLE_PRD = """\
---
last_modified_at: 2026-04-01T00:00:00Z
---

# PRD: Test Feature

## Scope

In scope: order management.

## Key Risks

Risk 1: Timeline.

## Success Metrics

Metric 1: Order volume.
"""


def _make_spec_dir(tmp_path: Path) -> Path:
    spec_dir = tmp_path / ".specs" / "20260401-test"
    spec_dir.mkdir(parents=True)
    (spec_dir / "frd.md").write_text(SAMPLE_FRD)
    (spec_dir / "edd.md").write_text(SAMPLE_EDD)
    (spec_dir / "test-spec.md").write_text(SAMPLE_TEST_SPEC)
    (spec_dir / "prd.md").write_text(SAMPLE_PRD)
    return spec_dir


def _base_proposal(**overrides: dict) -> dict:
    base = {
        "summary": "Test",
        "frozen_task_ids": [],
        "replaceable_task_ids": [],
        "changes": {
            "keep": ["P1.BE.1"],
            "add": [{"task_id": "P1.BE.2", "title": "New task"}],
            "modify": [],
            "remove": [],
            "replace": [],
        },
        "artifact_amendments": {
            "prd": {"needed": False, "reason": "No scope change"},
            "frd": {"needed": False, "reason": "No change"},
            "edd": {"needed": False, "reason": "No change"},
            "test_spec": {"needed": False, "reason": "No change"},
        },
    }
    base.update(overrides)
    return base


# ---------------------------------------------------------------------------
# extract_fr_ids
# ---------------------------------------------------------------------------


def test_extract_fr_ids():
    text = "Implements FR-001, FR-002. See also FR-001 again."
    assert extract_fr_ids(text) == {"FR-001", "FR-002"}


def test_extract_fr_ids_empty():
    assert extract_fr_ids("No functional requirements here.") == set()


# ---------------------------------------------------------------------------
# extract_headings
# ---------------------------------------------------------------------------


def test_extract_headings():
    text = "# H1\n## H2\n### H3\ntext\n## H2b"
    headings = extract_headings(text)
    assert [(level, title) for level, title, _ in headings] == [
        (1, "H1"),
        (2, "H2"),
        (3, "H3"),
        (2, "H2b"),
    ]


# ---------------------------------------------------------------------------
# validate_amendments
# ---------------------------------------------------------------------------


class TestValidateAmendments:
    def test_no_amendments_field(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        del proposal["artifact_amendments"]
        result = validate_amendments(proposal, spec_dir)
        assert result.ok
        assert any("No artifact_amendments" in w for w in result.warnings)

    def test_all_not_needed(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        result = validate_amendments(proposal, spec_dir)
        assert result.ok

    def test_frd_add_requirement_valid(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "New task needs new FR",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements > Order Processing",
                    "content": "#### FR-010: Batch validate\n\nThe system shall batch validate orders.",
                    "linked_task_ids": ["P1.BE.2"],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert result.ok

    def test_frd_add_requirement_collides(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Collision test",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements",
                    "content": "#### FR-001: Duplicate\n\nThis collides.",
                    "linked_task_ids": ["P1.BE.2"],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert not result.ok
        assert any("FR-001 already exists" in str(e) for e in result.errors)

    def test_frd_descope_valid(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Descope FR-003",
            "amendments": [
                {
                    "action": "descope_requirement",
                    "fr_id": "FR-003",
                    "reason": "Out of scope",
                    "linked_task_ids": ["P1.BE.1"],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert result.ok

    def test_frd_descope_not_found(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Bad descope",
            "amendments": [
                {
                    "action": "descope_requirement",
                    "fr_id": "FR-999",
                    "reason": "Does not exist",
                    "linked_task_ids": [],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert not result.ok
        assert any("FR-999 not found" in str(e) for e in result.errors)

    def test_edd_add_section_valid(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["edd"] = {
            "needed": True,
            "reason": "New section",
            "amendments": [
                {
                    "action": "add_section",
                    "after_section": "APIs",
                    "heading": "### Batch Queue",
                    "content": "Queue design details.",
                    "linked_task_ids": ["P1.BE.2"],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert result.ok

    def test_edd_add_section_bad_after(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["edd"] = {
            "needed": True,
            "reason": "Bad after",
            "amendments": [
                {
                    "action": "add_section",
                    "after_section": "Nonexistent Section",
                    "heading": "### New",
                    "content": "Content.",
                    "linked_task_ids": [],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert not result.ok
        assert any("not found in edd.md" in str(e) for e in result.errors)

    def test_edd_remove_section_not_found(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["edd"] = {
            "needed": True,
            "reason": "Remove ghost",
            "amendments": [
                {
                    "action": "remove_section",
                    "section": "Ghost Section",
                    "linked_task_ids": [],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert not result.ok

    def test_linked_task_id_not_in_final_set(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Bad link",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements",
                    "content": "#### FR-050: Phantom\n\nPhantom.",
                    "linked_task_ids": ["P99.ZZ.99"],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert not result.ok
        assert any("P99.ZZ.99" in str(e) for e in result.errors)

    def test_invalid_action(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Invalid",
            "amendments": [{"action": "destroy_everything", "linked_task_ids": []}],
        }
        result = validate_amendments(proposal, spec_dir)
        assert not result.ok
        assert any("invalid action" in str(e) for e in result.errors)

    def test_test_spec_covers_frs_post_amendment(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Add FR-010",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements",
                    "content": "#### FR-010: New\n\nNew.",
                    "linked_task_ids": ["P1.BE.2"],
                }
            ],
        }
        proposal["artifact_amendments"]["test_spec"] = {
            "needed": True,
            "reason": "Cover new FR",
            "amendments": [
                {
                    "action": "add_scenario",
                    "section": "Test Plan",
                    "content": "### TP-New-001: Test new\n\nFRs covered: FR-010",
                    "covers_frs": ["FR-010"],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert result.ok

    def test_test_spec_covers_nonexistent_fr(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["test_spec"] = {
            "needed": True,
            "reason": "Bad FR ref",
            "amendments": [
                {
                    "action": "add_scenario",
                    "section": "Test Plan",
                    "content": "### TP-Bad: Bad\n\nFRs covered: FR-999",
                    "covers_frs": ["FR-999"],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert not result.ok
        assert any("FR-999 will not exist" in str(e) for e in result.errors)

    def test_missing_frd_file(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        (spec_dir / "frd.md").unlink()
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Missing file",
            "amendments": [
                {
                    "action": "add_requirement",
                    "content": "#### FR-010: X",
                    "linked_task_ids": [],
                }
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert not result.ok
        assert any("does not exist" in str(e) for e in result.errors)

    def test_test_spec_missing_is_warning(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        (spec_dir / "test-spec.md").unlink()
        proposal = _base_proposal()
        proposal["artifact_amendments"]["test_spec"] = {
            "needed": True,
            "reason": "Missing test spec",
            "amendments": [
                {"action": "add_scenario", "content": "Test", "linked_task_ids": []}
            ],
        }
        result = validate_amendments(proposal, spec_dir)
        assert result.ok
        assert any("does not exist" in w for w in result.warnings)


# ---------------------------------------------------------------------------
# apply_amendments
# ---------------------------------------------------------------------------


class TestApplyAmendments:
    def test_skip_all_not_needed(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        result = apply_amendments(proposal, spec_dir)
        assert result.amended == []
        assert set(result.skipped) == {"prd", "frd", "edd", "test_spec"}

    def test_frd_add_requirement(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Add FR-010",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements > Order Processing",
                    "content": "#### FR-010: Batch validate\n\nThe system shall batch validate.",
                    "linked_task_ids": ["P1.BE.2"],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" in result.amended
        assert "frd.md.bak" in result.backups

        frd_text = (spec_dir / "frd.md").read_text()
        assert "FR-010: Batch validate" in frd_text
        assert "last_modified_at:" in frd_text

        bak_text = (spec_dir / "frd.md.bak").read_text()
        assert "FR-010" not in bak_text

    def test_frd_descope_requirement(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Descope FR-003",
            "amendments": [
                {
                    "action": "descope_requirement",
                    "fr_id": "FR-003",
                    "reason": "Dropped from scope",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" in result.amended
        frd_text = (spec_dir / "frd.md").read_text()
        assert "DESCOPED" in frd_text
        assert "Dropped from scope" in frd_text

    def test_edd_add_section(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["edd"] = {
            "needed": True,
            "reason": "New section",
            "amendments": [
                {
                    "action": "add_section",
                    "after_section": "APIs",
                    "heading": "### Batch Queue",
                    "content": "Queue architecture details.",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "edd" in result.amended
        edd_text = (spec_dir / "edd.md").read_text()
        assert "### Batch Queue" in edd_text
        assert "Queue architecture details." in edd_text
        apis_pos = edd_text.index("## APIs")
        queue_pos = edd_text.index("### Batch Queue")
        data_pos = edd_text.index("## Data Model")
        assert apis_pos < queue_pos < data_pos

    def test_edd_remove_section(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["edd"] = {
            "needed": True,
            "reason": "Remove Data Model",
            "amendments": [
                {
                    "action": "remove_section",
                    "section": "Data Model",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "edd" in result.amended
        edd_text = (spec_dir / "edd.md").read_text()
        assert "Data Model" not in edd_text

    def test_prd_update_scope(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["prd"] = {
            "needed": True,
            "reason": "Scope expanded",
            "amendments": [
                {
                    "action": "update_scope",
                    "content": "In scope: order management AND batch processing.",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "prd" in result.amended
        prd_text = (spec_dir / "prd.md").read_text()
        assert "batch processing" in prd_text

    def test_test_spec_add_scenario(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["test_spec"] = {
            "needed": True,
            "reason": "Add scenario",
            "amendments": [
                {
                    "action": "add_scenario",
                    "section": "Test Plan",
                    "content": "### TP-Batch-001: Batch validate\n\nTest batch validation.\n\nFRs covered: FR-001",
                    "covers_frs": ["FR-001"],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "test_spec" in result.amended
        ts_text = (spec_dir / "test-spec.md").read_text()
        assert "TP-Batch-001" in ts_text

    def test_test_spec_remove_scenario(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["test_spec"] = {
            "needed": True,
            "reason": "Remove scenario",
            "amendments": [
                {
                    "action": "remove_scenario",
                    "scenario_id": "TP-Report-001: Export CSV",
                    "reason": "FR-003 descoped",
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "test_spec" in result.amended
        ts_text = (spec_dir / "test-spec.md").read_text()
        assert "### TP-Report-001: Export CSV" not in ts_text
        assert "Test exporting CSV." not in ts_text

    def test_missing_file_skipped(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        (spec_dir / "test-spec.md").unlink()
        proposal = _base_proposal()
        proposal["artifact_amendments"]["test_spec"] = {
            "needed": True,
            "reason": "Missing",
            "amendments": [{"action": "add_scenario", "content": "X"}],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "test_spec" in result.skipped

    def test_multi_artifact_apply(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Add FR",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements",
                    "content": "#### FR-020: Multi test\n\nMulti.",
                    "linked_task_ids": [],
                }
            ],
        }
        proposal["artifact_amendments"]["edd"] = {
            "needed": True,
            "reason": "Add section",
            "amendments": [
                {
                    "action": "add_section",
                    "after_section": "Data Model",
                    "heading": "### Caching",
                    "content": "Cache layer.",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" in result.amended
        assert "edd" in result.amended
        assert "prd" in result.skipped
        assert "test_spec" in result.skipped

    def test_artifact_filter_applies_single_artifact(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Add FR",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements",
                    "content": "#### FR-030: Filtered\n\nOnly FRD.",
                    "linked_task_ids": [],
                }
            ],
        }
        proposal["artifact_amendments"]["edd"] = {
            "needed": True,
            "reason": "Add section",
            "amendments": [
                {
                    "action": "add_section",
                    "after_section": "Data Model",
                    "heading": "### Queue",
                    "content": "Queue layer.",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir, artifact_filter="frd")
        assert result.amended == ["frd"]
        assert "edd" not in result.amended
        assert "edd" not in result.skipped
        frd_text = (spec_dir / "frd.md").read_text()
        assert "FR-030" in frd_text
        edd_text = (spec_dir / "edd.md").read_text()
        assert "### Queue" not in edd_text

    def test_artifact_filter_skips_when_not_needed(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["prd"] = {
            "needed": False,
            "reason": "No change",
        }
        result = apply_amendments(proposal, spec_dir, artifact_filter="prd")
        assert result.amended == []
        assert result.skipped == ["prd"]


# ---------------------------------------------------------------------------
# Hierarchical section path disambiguation
# ---------------------------------------------------------------------------


SAMPLE_AMBIGUOUS_DOC = """\
---
last_modified_at: 2026-04-01T00:00:00Z
---

# Doc

## APIs

Intro to APIs.

### Overview

APIs overview content.

### Endpoints

Endpoint list.

## Data Model

Intro to data model.

### Overview

Data model overview content.

### Schema

Schema details.
"""


class TestHierarchicalSectionPath:
    """Tests for hierarchical heading path resolution in `_find_section_range_*`."""

    def test_within_restricts_search_range(self):
        lines = SAMPLE_AMBIGUOUS_DOC.splitlines()
        full_range = _find_section_range_within(lines, "Overview")
        assert full_range is not None
        first_overview_line = full_range[0]

        apis_range = _find_section_range_within(lines, "APIs")
        assert apis_range is not None
        apis_start, apis_end = apis_range
        restricted = _find_section_range_within(
            lines, "Overview", apis_start + 1, apis_end
        )
        assert restricted is not None
        assert restricted[0] == first_overview_line

        data_model_range = _find_section_range_within(lines, "Data Model")
        assert data_model_range is not None
        dm_start, dm_end = data_model_range
        second_overview = _find_section_range_within(
            lines, "Overview", dm_start + 1, dm_end
        )
        assert second_overview is not None
        assert second_overview[0] != first_overview_line

    def test_hierarchical_path_disambiguates_siblings(self):
        lines = SAMPLE_AMBIGUOUS_DOC.splitlines()

        apis_overview = _find_section_range_hierarchical(lines, "APIs > Overview")
        data_overview = _find_section_range_hierarchical(lines, "Data Model > Overview")

        assert apis_overview is not None
        assert data_overview is not None
        assert apis_overview[0] != data_overview[0]

        apis_overview_heading = lines[apis_overview[0]]
        data_overview_heading = lines[data_overview[0]]
        assert apis_overview_heading.strip() == "### Overview"
        assert data_overview_heading.strip() == "### Overview"

        body_after_apis = "\n".join(lines[apis_overview[0] + 1 : apis_overview[1]])
        body_after_data = "\n".join(lines[data_overview[0] + 1 : data_overview[1]])
        assert "APIs overview content" in body_after_apis
        assert "Data model overview content" not in body_after_apis
        assert "Data model overview content" in body_after_data
        assert "APIs overview content" not in body_after_data

    def test_hierarchical_path_returns_none_when_child_missing(self):
        lines = SAMPLE_AMBIGUOUS_DOC.splitlines()
        result = _find_section_range_hierarchical(lines, "APIs > NonExistent")
        assert result is None

    def test_hierarchical_path_returns_none_when_parent_missing(self):
        lines = SAMPLE_AMBIGUOUS_DOC.splitlines()
        result = _find_section_range_hierarchical(lines, "GhostParent > Overview")
        assert result is None

    def test_hierarchical_single_segment_falls_back_to_first_match(self):
        lines = SAMPLE_AMBIGUOUS_DOC.splitlines()
        single = _find_section_range_hierarchical(lines, "Overview")
        flat = _find_section_range_within(lines, "Overview")
        assert single == flat

    def test_apply_add_requirement_uses_hierarchical_path(self, tmp_path: Path):
        """End-to-end: an add_requirement with a hierarchical section path
        inserts content under the correct sibling, not the first match."""
        spec_dir = tmp_path / ".specs" / "20260401-hier"
        spec_dir.mkdir(parents=True)
        ambiguous_frd = """\
---
last_modified_at: 2026-04-01T00:00:00Z
---

# FRD

## Functional Requirements

### Order Processing

#### FR-100: Existing order FR

Order processing requirement.

### Reporting

#### FR-200: Existing report FR

Reporting requirement.
"""
        (spec_dir / "frd.md").write_text(ambiguous_frd)
        (spec_dir / "edd.md").write_text(SAMPLE_EDD)
        (spec_dir / "test-spec.md").write_text(SAMPLE_TEST_SPEC)
        (spec_dir / "prd.md").write_text(SAMPLE_PRD)

        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Add FR under Reporting (not Order Processing)",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements > Reporting",
                    "content": "#### FR-300: New reporting FR\n\nNew requirement under Reporting.",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" in result.amended

        frd_text = (spec_dir / "frd.md").read_text()
        order_pos = frd_text.index("### Order Processing")
        reporting_pos = frd_text.index("### Reporting")
        new_fr_pos = frd_text.index("FR-300")
        assert reporting_pos < new_fr_pos
        assert new_fr_pos > order_pos


# ---------------------------------------------------------------------------
# Per-amendment outcome tracking
# ---------------------------------------------------------------------------


class TestApplyAmendmentOutcomes:
    """Tests for per-amendment success/skip outcome tracking in `apply_amendments`."""

    def test_outcome_applied_for_valid_amendment(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Valid add",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements",
                    "content": "#### FR-040: Valid\n\nValid FR.",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" in result.amended
        assert len(result.outcomes) == 1
        outcome = result.outcomes[0]
        assert outcome.artifact == "frd"
        assert outcome.index == 0
        assert outcome.action == "add_requirement"
        assert outcome.status == "applied"
        assert outcome.detail == ""

    def test_outcome_skipped_when_target_section_missing(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Section does not exist",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Phantom Section That Does Not Exist",
                    "content": "#### FR-050: Lost\n\nWill not land.",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" not in result.amended
        assert "frd" in result.skipped
        assert len(result.outcomes) == 1
        outcome = result.outcomes[0]
        assert outcome.artifact == "frd"
        assert outcome.status == "skipped"
        assert outcome.detail
        frd_text = (spec_dir / "frd.md").read_text()
        assert "FR-050" not in frd_text
        assert not (spec_dir / "frd.md.bak").exists()

    def test_outcome_skipped_for_missing_fr_descope(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Descope missing FR",
            "amendments": [
                {
                    "action": "descope_requirement",
                    "fr_id": "FR-999",
                    "reason": "Does not exist",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" not in result.amended
        assert "frd" in result.skipped
        assert len(result.outcomes) == 1
        assert result.outcomes[0].status == "skipped"
        assert result.outcomes[0].action == "descope_requirement"

    def test_outcome_mixed_within_artifact(self, tmp_path: Path):
        """When some amendments apply and others don't, the artifact still
        appears in `amended` and outcomes show the per-amendment split."""
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Mixed",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements",
                    "content": "#### FR-060: Added\n\nGood add.",
                    "linked_task_ids": [],
                },
                {
                    "action": "descope_requirement",
                    "fr_id": "FR-999",
                    "reason": "Bad descope target",
                    "linked_task_ids": [],
                },
                {
                    "action": "modify_requirement",
                    "fr_id": "FR-001",
                    "content": "Updated body for FR-001.",
                    "linked_task_ids": [],
                },
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" in result.amended

        statuses = [(o.index, o.status, o.action) for o in result.outcomes]
        assert (0, "applied", "add_requirement") in statuses
        assert (1, "skipped", "descope_requirement") in statuses
        assert (2, "applied", "modify_requirement") in statuses

        frd_text = (spec_dir / "frd.md").read_text()
        assert "FR-060: Added" in frd_text
        assert "Updated body for FR-001." in frd_text

    def test_outcome_artifact_filter_only_records_filtered(self, tmp_path: Path):
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Add FRD",
            "amendments": [
                {
                    "action": "add_requirement",
                    "section": "Functional Requirements",
                    "content": "#### FR-070: Filter test\n\nfilter.",
                    "linked_task_ids": [],
                }
            ],
        }
        proposal["artifact_amendments"]["edd"] = {
            "needed": True,
            "reason": "Should be ignored under filter=frd",
            "amendments": [
                {
                    "action": "add_section",
                    "after_section": "APIs",
                    "heading": "### Should not appear",
                    "content": "x",
                    "linked_task_ids": [],
                }
            ],
        }
        result = apply_amendments(proposal, spec_dir, artifact_filter="frd")
        assert all(o.artifact == "frd" for o in result.outcomes)
        assert len(result.outcomes) == 1

    def test_outcome_unsupported_action_is_skipped(self, tmp_path: Path):
        """An action that the apply layer doesn't handle is reported as skipped.

        Validation would normally reject this; this guards the apply layer.
        """
        spec_dir = _make_spec_dir(tmp_path)
        proposal = _base_proposal()
        proposal["artifact_amendments"]["frd"] = {
            "needed": True,
            "reason": "Unknown action",
            "amendments": [
                {"action": "unknown_action", "linked_task_ids": []},
            ],
        }
        result = apply_amendments(proposal, spec_dir)
        assert "frd" in result.skipped
        assert len(result.outcomes) == 1
        assert result.outcomes[0].status == "skipped"
        assert result.outcomes[0].action == "unknown_action"
