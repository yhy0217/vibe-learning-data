"""Smoke checks that Idea and project creation share semantic dedupe."""

from pathlib import Path

GROOM_DIR = Path(__file__).resolve().parents[2]
IDEA_DIR = GROOM_DIR.parent / "idea"
SKILL = (IDEA_DIR / "SKILL.md").read_text()
BOOTSTRAP = (GROOM_DIR / "references" / "bootstrap.md").read_text()
DEDUPE = IDEA_DIR / "references" / "dedupe.md"


def test_dedupe_reference_exists() -> None:
    assert DEDUPE.is_file()
    body = DEDUPE.read_text()
    assert "list_issues" in body
    assert "list_projects" in body
    assert "save_comment" in body


def test_idea_points_at_dedupe_before_issue_create() -> None:
    assert "references/dedupe.md" in SKILL
    # No standalone Step 5.5 — callers point at the reference instead of restating it.
    assert "### Step 5.5" not in SKILL
    assert "[`references/dedupe.md`](references/dedupe.md) before `save_issue`" in SKILL


def test_bootstrap_has_thin_dedupe_step() -> None:
    assert "### Step 7: Dedupe" in BOOTSTRAP
    assert (
        "**Read** and execute [`dedupe.md`](../../idea/references/dedupe.md)"
        in BOOTSTRAP
    )
    # Protocol lives in dedupe.md, not restated here.
    assert "Strong / Possible" not in BOOTSTRAP
