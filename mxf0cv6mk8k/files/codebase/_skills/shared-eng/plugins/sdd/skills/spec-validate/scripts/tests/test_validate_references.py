"""Tests for validate_references.validate()."""

from pathlib import Path

from validate_references import validate


def _md(tmp_path: Path, name: str, content: str) -> Path:
    f = tmp_path / name
    f.write_text(content)
    return f


def test_all_valid_returns_empty_issues(tmp_path: Path) -> None:
    _md(tmp_path, "prd.md", "# PRD\n\nContent.\n")
    _md(
        tmp_path,
        "spec.md",
        "---\nreferences:\n  - prd.md\n---\n\nSee [PRD](prd.md).\n",
    )
    critical, major, minor = validate(tmp_path)
    assert critical == []
    assert major == []
    assert minor == []


def test_missing_frontmatter_ref_is_critical(tmp_path: Path) -> None:
    _md(
        tmp_path,
        "spec.md",
        "---\nreferences:\n  - missing.md\n---\n\n# Body\n",
    )
    critical, major, minor = validate(tmp_path)
    assert any("missing.md" in c for c in critical)
    assert major == []


def test_url_reference_not_critical(tmp_path: Path) -> None:
    _md(
        tmp_path,
        "spec.md",
        "---\nreferences:\n  - https://example.com/doc\n---\n\n# Body\n",
    )
    critical, major, minor = validate(tmp_path)
    assert critical == []


def test_broken_section_link_is_major(tmp_path: Path) -> None:
    _md(
        tmp_path,
        "spec.md",
        "# Overview\n\nSee [missing](#no-such-section).\n",
    )
    critical, major, minor = validate(tmp_path)
    assert any("#no-such-section" in m for m in major)


def test_valid_section_link_no_issue(tmp_path: Path) -> None:
    _md(
        tmp_path,
        "spec.md",
        "# Architecture\n\nSee [arch](#architecture).\n",
    )
    critical, major, minor = validate(tmp_path)
    assert major == []


def test_slugified_section_link_no_issue(tmp_path: Path) -> None:
    _md(
        tmp_path,
        "spec.md",
        "# Happy Path Scenarios\n\nSee [happy path](#happy-path-scenarios).\n",
    )
    critical, major, minor = validate(tmp_path)
    assert critical == []
    assert major == []
    assert minor == []


def test_broken_file_link_is_major(tmp_path: Path) -> None:
    _md(
        tmp_path,
        "spec.md",
        "# Body\n\nSee [missing](ghost.md).\n",
    )
    critical, major, minor = validate(tmp_path)
    assert any("ghost.md" in m for m in major)


def test_valid_file_link_no_issue(tmp_path: Path) -> None:
    _md(tmp_path, "other.md", "# Other\n")
    _md(tmp_path, "spec.md", "# Body\n\nSee [other](other.md).\n")
    critical, major, minor = validate(tmp_path)
    assert major == []


def test_file_link_with_section_anchor_no_issue(tmp_path: Path) -> None:
    _md(tmp_path, "other.md", "# Architecture Decisions\n")
    _md(
        tmp_path,
        "spec.md",
        "# Body\n\nSee [details](other.md#architecture-decisions).\n",
    )
    critical, major, minor = validate(tmp_path)
    assert critical == []
    assert major == []
    assert minor == []


def test_file_link_with_missing_section_anchor_is_major(tmp_path: Path) -> None:
    _md(tmp_path, "other.md", "# Architecture Decisions\n")
    _md(
        tmp_path,
        "spec.md",
        "# Body\n\nSee [details](other.md#missing-section).\n",
    )
    critical, major, minor = validate(tmp_path)
    assert critical == []
    assert any("other.md#missing-section" in m for m in major)
    assert minor == []


def test_duplicate_heading_anchor_with_suffix_no_issue(tmp_path: Path) -> None:
    _md(
        tmp_path,
        "spec.md",
        "# Overview\n\n## Details\n\n## Details\n\nSee [second](#details-1).\n",
    )
    critical, major, minor = validate(tmp_path)
    assert critical == []
    assert major == []
    assert minor == []


def test_validate_reloads_files_between_calls(tmp_path: Path) -> None:
    target = _md(tmp_path, "other.md", "# Architecture\n")
    spec = _md(tmp_path, "spec.md", "# Body\n\nSee [details](other.md#architecture).\n")

    critical, major, minor = validate(tmp_path)
    assert critical == []
    assert major == []
    assert minor == []

    target.write_text("# Renamed Section\n")
    spec.write_text("# Body\n\nSee [details](other.md#renamed-section).\n")

    critical, major, minor = validate(tmp_path)
    assert critical == []
    assert major == []
    assert minor == []


def test_no_md_files_returns_empty(tmp_path: Path) -> None:
    critical, major, minor = validate(tmp_path)
    assert critical == []
    assert major == []
    assert minor == []
