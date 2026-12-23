"""People lookups must go through the Snowflake worker query, not a Notion guess.

A skill that names the wrong reviewer is indistinguishable from a correct run until a
human notices, so the wiring is asserted here: the shared `snowflake-mcp` reference must
carry the probe, the recovery message and the real query, and every skill that resolves
a person must point at it and be allowed to call the tool.
"""

from __future__ import annotations

from pathlib import Path

import pytest

PLUGIN_ROOT = Path(__file__).resolve().parents[2]
SKILLS = PLUGIN_ROOT / "skills"
SNOWFLAKE_SKILL = SKILLS / "snowflake-mcp" / "SKILL.md"
SQL_TOOL = "mcp__snowflake-oauth__sql_exec_tool"

# User-facing skills that name a person (submitter, Project DRI) during a run.
PEOPLE_RESOLVING_SKILLS = ("idea", "groom-ideas")


def _read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def test_snowflake_reference_carries_probe_and_query() -> None:
    body = _read(SNOWFLAKE_SKILL)
    assert "ANALYTICS.WORKDAY_SNAPSHOTS.HEADCOUNT_PLANNING_WORKER_DATA" in body
    assert (
        "QUALIFY ROW_NUMBER() OVER (PARTITION BY EMPLOYEE_ID ORDER BY DS DESC) = 1"
        in body
    )
    assert SQL_TOOL in body
    # Missing MCP is a hard stop with a way out, not a silent fallback.
    assert "STOP" in body
    assert "/mcp" in body
    assert "faire mcp install" not in body


def test_worker_lookup_matches_on_name_not_masked_email() -> None:
    """`EMAIL_WORK` / `LAST_NAME` are masked in Workday data — every row reads `**MASKED**`,
    so an email match returns zero rows and reads as "person does not exist". The readable
    `WORKER` display name is the only usable match key."""
    body = _read(SNOWFLAKE_SKILL)
    assert "LOWER(WORKER) LIKE LOWER('%{{first_name}}%')" in body
    assert "LOWER(WORKER) LIKE LOWER('%{{last_name}}%')" in body
    assert "EMAIL_WORK = '{{email}}'" not in body
    assert "**MASKED**" in body, "the masking must be explained, not just worked around"


def test_people_and_ownership_sequences_snowflake_first() -> None:
    body = _read(SKILLS / "amplified-os" / "references" / "people-and-ownership.md")
    assert "snowflake-mcp/SKILL.md" in body
    assert body.index("Snowflake") < body.index("Notion")


@pytest.mark.parametrize("skill", PEOPLE_RESOLVING_SKILLS)
def test_people_resolving_skills_wire_the_snowflake_mcp(skill: str) -> None:
    body = _read(SKILLS / skill / "SKILL.md")
    assert SQL_TOOL in body, f"{skill} must declare {SQL_TOOL} in allowed-tools"
    assert (
        "snowflake-mcp/SKILL.md" in body
    ), f"{skill} must read the snowflake-mcp reference"


def test_groom_ideas_suggests_only_the_workday_pods_then_asks() -> None:
    """Workday pods are the only suggestion source; anything else hands the choice to the user.

    `TEAM` is an org-chart grouping (`Engineering`) that matches no single backlog, so the
    suggestion comes from `POD_ASSIGNMENT_1..3`. Linear cannot list the teams a person belongs
    to, so any fallback built on `list_teams` would offer pod leads backlogs they have nothing
    to do with.
    """
    body = " ".join(_read(SKILLS / "groom-ideas" / "SKILL.md").split())
    workday = body.index("Match each Workday pod against `list_teams`")
    empty = body.index("leaves the discovered choice list empty")
    confirmation = body.index("wait for the user to select one or type a different")

    assert workday < empty < confirmation
    assert "Linear cannot list the teams a person belongs to" in body
    assert (
        "Ignore `TEAM`" in body
    ), "the org-grouping column must be explicitly excluded"
