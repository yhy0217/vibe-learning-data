"""Tests for _frontmatter_lib.extract_references()."""

from pathlib import Path

from _frontmatter_lib import extract_references


def test_file_with_frontmatter_references(tmp_path: Path) -> None:
    f = tmp_path / "spec.md"
    f.write_text(
        "---\ntitle: My Spec\nreferences:\n  - prd.md\n  - frd.md\n---\n\n# Body\n"
    )
    assert extract_references(f) == ["prd.md", "frd.md"]


def test_url_references_returned_as_is(tmp_path: Path) -> None:
    """Caller is responsible for filtering URLs; lib returns them unchanged."""
    f = tmp_path / "spec.md"
    f.write_text("---\nreferences:\n  - https://example.com/doc\n  - prd.md\n---\n")
    assert extract_references(f) == ["https://example.com/doc", "prd.md"]


def test_no_frontmatter_returns_empty(tmp_path: Path) -> None:
    f = tmp_path / "spec.md"
    f.write_text("# Just a heading\n\nNo frontmatter here.\n")
    assert extract_references(f) == []


def test_frontmatter_without_references_key(tmp_path: Path) -> None:
    f = tmp_path / "spec.md"
    f.write_text("---\ntitle: My Spec\nauthor: Alice\n---\n\n# Body\n")
    assert extract_references(f) == []


def test_mixed_frontmatter_returns_only_references(tmp_path: Path) -> None:
    f = tmp_path / "spec.md"
    f.write_text(
        "---\ntitle: My Spec\nreferences:\n  - prd.md\nstatus: draft\n---\n\n# Body\n"
    )
    assert extract_references(f) == ["prd.md"]
