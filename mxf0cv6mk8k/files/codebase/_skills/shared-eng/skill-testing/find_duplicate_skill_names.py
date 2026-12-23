#!/usr/bin/env python3
"""List skills in the catalogue that share a duplicate name.

Queries ``ANALYTICS.SCRATCH_ENGINEERING.AGENT_SKILL_CATALOG`` and prints a JSON
report of name groups that contain more than one distinct skill. Intended for
automations that open PRs to rename colliding skills.
"""

from __future__ import annotations

import argparse
import json
import sys
from collections import defaultdict
from dataclasses import dataclass
from typing import Sequence

import snowflake.connector
from check_skill_name_uniqueness import (
    SkillIdentity,
    connect_to_snowflake,
    fetch_catalog,
)

QUERY_TAG = "shared-eng:find-duplicate-skill-names"


def _normalized(value: str) -> str:
    return value.strip().casefold()


@dataclass(frozen=True)
class DuplicateNameGroup:
    """A case-insensitive skill name shared by multiple catalogue rows."""

    name: str
    skills: tuple[SkillIdentity, ...]


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    """Parse command-line arguments."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--pretty",
        action="store_true",
        help="Pretty-print the JSON report",
    )
    return parser.parse_args(argv)


def _skill_identity_key(skill: SkillIdentity) -> str:
    """Stable key distinguishing one catalogued skill from another.

    Prefer ``skill_id`` when present. Legacy rows without an id fall back to
    repo + folder path so two registrations of the same name in different
    places still count as distinct skills.
    """
    if skill.skill_id and skill.skill_id.strip():
        return f"id:{_normalized(skill.skill_id)}"
    repo = _normalized(skill.repo or "")
    folder = _normalized(skill.folder_path or skill.name)
    return f"path:{repo}:{folder}"


def find_duplicate_name_groups(
    catalog: Sequence[SkillIdentity],
) -> list[DuplicateNameGroup]:
    """Group catalogued skills that share a case-insensitive name.

    A name is reported when two or more *distinct* skills use it. Distinctness
    matches the uniqueness validator: different ``skill_id`` values, or for
    id-less legacy rows, different repo/folder paths.

    Args:
        catalog: All skill identities from the Snowflake catalogue.

    Returns:
        Duplicate groups sorted by normalized name. Skills within each group
        keep catalogue order.
    """
    by_name: dict[str, list[SkillIdentity]] = defaultdict(list)
    display_name: dict[str, str] = {}
    for skill in catalog:
        key = _normalized(skill.name)
        by_name[key].append(skill)
        display_name.setdefault(key, skill.name)

    groups: list[DuplicateNameGroup] = []
    for key in sorted(by_name):
        skills = by_name[key]
        distinct_keys = {_skill_identity_key(skill) for skill in skills}
        if len(distinct_keys) < 2:
            continue
        groups.append(DuplicateNameGroup(name=display_name[key], skills=tuple(skills)))
    return groups


def _skill_to_json(skill: SkillIdentity) -> dict[str, str | None]:
    """Serialize a catalogue skill for the automation report."""
    return {
        "name": skill.name,
        "skill_id": skill.skill_id,
        "folder_path": skill.folder_path,
        "repo": skill.repo,
    }


def report_to_json(groups: Sequence[DuplicateNameGroup]) -> dict[str, object]:
    """Build the machine-readable report payload."""
    return {
        "duplicate_count": len(groups),
        "duplicates": [
            {
                "name": group.name,
                "skill_count": len(group.skills),
                "skills": [_skill_to_json(skill) for skill in group.skills],
            }
            for group in groups
        ],
    }


def main(argv: Sequence[str] | None = None) -> int:
    """Query the catalogue and print duplicate skill names as JSON."""
    args = parse_args(argv)
    try:
        with connect_to_snowflake(query_tag=QUERY_TAG) as connection:
            catalog = fetch_catalog(connection)
    except (OSError, RuntimeError, ValueError, snowflake.connector.Error) as error:
        print(
            f"ERROR: Could not query the skill catalogue: {error}",
            file=sys.stderr,
        )
        return 1

    groups = find_duplicate_name_groups(catalog)
    payload = report_to_json(groups)
    indent = 2 if args.pretty else None
    print(json.dumps(payload, indent=indent, sort_keys=False))

    if groups:
        print(
            f"Found {len(groups)} duplicate skill name(s) "
            f"across {sum(len(group.skills) for group in groups)} catalogue rows.",
            file=sys.stderr,
        )
    else:
        print("No duplicate skill names found in the catalogue.", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
