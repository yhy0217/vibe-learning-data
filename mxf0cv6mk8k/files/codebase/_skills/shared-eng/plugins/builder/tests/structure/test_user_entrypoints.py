"""Builder exposes only idea submission and backlog grooming, and they stay separate."""

from __future__ import annotations

import re
from pathlib import Path

PLUGIN_ROOT = Path(__file__).resolve().parents[2]
SKILLS_DIR = PLUGIN_ROOT / "skills"

USER_ENTRYPOINTS = frozenset({"idea", "groom-ideas"})

# References the entrypoints read; they are not commands the user invokes.
INTERNAL_REFERENCES = frozenset(
    {"amplified-os", "ask-user-question", "linear-mcp", "snowflake-mcp"}
)


def _skill_names() -> set[str]:
    return {
        p.name
        for p in SKILLS_DIR.iterdir()
        if p.is_dir()
        and not p.name.startswith(("_", "."))
        and (p / "SKILL.md").is_file()
    }


def test_plugin_ships_exactly_the_documented_skills() -> None:
    """A skill the docs never mention still loads, so the set is the contract."""
    assert _skill_names() == USER_ENTRYPOINTS | INTERNAL_REFERENCES


def test_idea_submission_and_project_creation_are_separate() -> None:
    idea = (SKILLS_DIR / "idea" / "SKILL.md").read_text()
    groom = (SKILLS_DIR / "groom-ideas" / "SKILL.md").read_text()

    assert "This skill only submits ideas. It never creates" in idea
    assert "Walks through every active Idea" in groom
    assert "Accept immediately creates a `Backlog` project" in groom
    assert "Summarize the backlog" in groom
    assert "no end-of-queue batch" in groom


# `/idea` can no longer create a project, so any skill still offering it as the way out of a
# missing project or spec-meta sends the reader to a dead end. These phrases wrap across lines
# in the prose, so match against whitespace-collapsed text rather than line by line.
_IDEA_AS_BOOTSTRAP_RECOVERY = re.compile(
    r"Create one first:\s*/idea"
    r"|Create a new (?:one|spec)[^.]{0,40}?/idea"
    r"|run\s+`?/idea`?\s+(?:first|to\s+(?:create|bootstrap))",
    re.IGNORECASE,
)


def test_no_skill_offers_idea_as_the_project_bootstrap_recovery() -> None:
    offenders = []
    for path in sorted(SKILLS_DIR.rglob("*.md")):
        collapsed = re.sub(r"\s+", " ", path.read_text())
        for match in _IDEA_AS_BOOTSTRAP_RECOVERY.finditer(collapsed):
            offenders.append(f"{path.relative_to(SKILLS_DIR)}: {match.group(0)!r}")

    assert (
        not offenders
    ), "point project-bootstrap recovery at /groom-ideas:\n" + "\n".join(offenders)
