#!/usr/bin/env python3
"""Reject changed skills whose names belong to another catalogued skill."""

from __future__ import annotations

import argparse
import os
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Mapping, Sequence

import snowflake.connector
from snowflake.connector import SnowflakeConnection
from verifiers.utils import parse_skill_md

CATALOG_TABLE = "ANALYTICS.SCRATCH_ENGINEERING.AGENT_SKILL_CATALOG"
_NAME_COLUMNS = ("skill_name", "name")
_ID_COLUMNS = ("skill_id", "id")
_FOLDER_PATH_COLUMNS = ("skill_folder_path", "folder_path", "path")
_REPO_COLUMNS = ("repo", "repository")


@dataclass(frozen=True)
class SkillIdentity:
    """The stable identity fields used to detect name conflicts.

    Catalogued skills predating ``metadata.id`` have no ``skill_id``; they are
    matched by ``folder_path`` instead.
    """

    name: str
    skill_id: str | None = None
    path: Path | None = None
    folder_path: str | None = None
    repo: str | None = None


def parse_args() -> argparse.Namespace:
    """Parse command-line arguments."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "paths",
        nargs="+",
        type=Path,
        help="Changed skill directories containing SKILL.md files",
    )
    return parser.parse_args()


def _normalized(value: str) -> str:
    return value.strip().casefold()


def read_skill_identity(skill_path: Path) -> SkillIdentity:
    """Read a changed skill's name and stable id from its frontmatter.

    Args:
        skill_path: Directory containing the skill's SKILL.md.

    Returns:
        The skill's normalized identity fields and source path.

    Raises:
        ValueError: If the frontmatter cannot be parsed or lacks identity fields.
    """
    frontmatter, _body, error = parse_skill_md(skill_path)
    if error or frontmatter is None:
        raise ValueError(f"{skill_path}/SKILL.md: {error or 'missing frontmatter'}")

    name = frontmatter.get("name")
    metadata = frontmatter.get("metadata")
    skill_id = metadata.get("id") if isinstance(metadata, dict) else None
    if not isinstance(name, str) or not name.strip():
        raise ValueError(f"{skill_path}/SKILL.md: missing frontmatter name")
    if not isinstance(skill_id, str) or not skill_id.strip():
        raise ValueError(f"{skill_path}/SKILL.md: missing metadata.id")

    return SkillIdentity(name=name.strip(), skill_id=skill_id.strip(), path=skill_path)


def _first_string(row: Mapping[str, object], candidates: Sequence[str]) -> str | None:
    for candidate in candidates:
        value = row.get(candidate)
        if value is not None and str(value).strip():
            return str(value).strip()
    return None


def fetch_catalog(connection: SnowflakeConnection) -> list[SkillIdentity]:
    """Fetch skill identities from the Snowflake catalog.

    The query intentionally selects the full row. Supporting both ``name``/``id``
    and ``skill_name``/``skill_id`` keeps this validator compatible with the
    catalogue's historical column aliases.

    Rows are kept even when ``skill_id`` is empty, because the catalogue still
    contains skills registered before ``metadata.id`` existed and those names
    remain taken. Rows without a usable name carry no identity and are skipped.

    Args:
        connection: An authenticated Snowflake connection.

    Returns:
        All catalogued skill identities.

    Raises:
        RuntimeError: If the table does not expose recognizable identity columns.
    """
    with connection.cursor() as cursor:
        cursor.execute(
            "SELECT * FROM ANALYTICS.SCRATCH_ENGINEERING.AGENT_SKILL_CATALOG"
        )
        column_names = [column[0].casefold() for column in cursor.description]
        rows = [
            dict(zip(column_names, values, strict=True)) for values in cursor.fetchall()
        ]

    has_name_column = any(column in column_names for column in _NAME_COLUMNS)
    has_id_column = any(column in column_names for column in _ID_COLUMNS)
    if not (has_name_column and has_id_column):
        columns = ", ".join(sorted(column_names))
        raise RuntimeError(
            f"{CATALOG_TABLE} must contain name and id columns; found: {columns}"
        )

    catalog: list[SkillIdentity] = []
    for row in rows:
        name = _first_string(row, _NAME_COLUMNS)
        if name is None:
            continue
        catalog.append(
            SkillIdentity(
                name=name,
                skill_id=_first_string(row, _ID_COLUMNS),
                folder_path=_first_string(row, _FOLDER_PATH_COLUMNS),
                repo=_first_string(row, _REPO_COLUMNS),
            )
        )
    return catalog


def _format_catalog_location(skill: SkillIdentity) -> str:
    """Describe where a catalogued skill lives for conflict messages."""
    folder = skill.folder_path or skill.name
    if skill.repo:
        return f"{skill.repo}:{folder}"
    return folder


def _is_same_catalogued_skill(changed: SkillIdentity, existing: SkillIdentity) -> bool:
    """Decide whether an id-less catalogue row describes the changed skill itself.

    Rows registered before ``metadata.id`` have no id to compare against, so the
    skill's repository-relative folder path is the only identity available. This
    keeps a skill from conflicting with its own catalogue row when a change adds
    the missing id.
    """
    if changed.path is None or not existing.folder_path:
        return False

    changed_path = changed.path.as_posix().rstrip("/")
    existing_path = existing.folder_path.strip("/")
    return changed_path == existing_path or changed_path.endswith(f"/{existing_path}")


def find_name_conflicts(
    changed_skills: Sequence[SkillIdentity],
    catalog: Sequence[SkillIdentity],
) -> list[tuple[SkillIdentity, SkillIdentity]]:
    """Find names owned by a different stable skill id.

    Matching is case-insensitive. A catalog row with the same name and id is the
    current skill and is therefore not a conflict. A catalog row without an id
    still owns its name, and is only exempt when its folder path identifies it as
    the changed skill.
    """
    conflicts: list[tuple[SkillIdentity, SkillIdentity]] = []
    seen_changed: dict[str, SkillIdentity] = {}

    for changed in changed_skills:
        normalized_name = _normalized(changed.name)
        changed_id = _normalized(changed.skill_id or "")
        previous = seen_changed.get(normalized_name)
        if previous and _normalized(previous.skill_id or "") != changed_id:
            conflicts.append((changed, previous))
        else:
            seen_changed[normalized_name] = changed

        for existing in catalog:
            if _normalized(existing.name) != normalized_name:
                continue
            if existing.skill_id is None:
                if not _is_same_catalogued_skill(changed, existing):
                    conflicts.append((changed, existing))
            elif _normalized(existing.skill_id) != changed_id:
                conflicts.append((changed, existing))

    return conflicts


def _load_private_key(key_content: str) -> bytes:
    """Parse PEM private key content into DER bytes for the Snowflake connector."""
    from cryptography.hazmat.backends import default_backend
    from cryptography.hazmat.primitives import serialization

    pem = key_content.replace("\\n", "\n").encode()
    private_key = serialization.load_pem_private_key(
        pem, password=None, backend=default_backend()
    )
    return private_key.private_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    )


def connect_to_snowflake(
    query_tag: str = "shared-eng:validate-skills:name-uniqueness",
) -> SnowflakeConnection:
    """Create a Snowflake connection from environment credentials.

    Args:
        query_tag: Snowflake ``QUERY_TAG`` session parameter for attribution.
    """
    required = ("SNOWFLAKE_ACCOUNT", "SNOWFLAKE_USER", "SNOWFLAKE_KEY_CONTENT")
    missing = [name for name in required if not os.environ.get(name)]
    if missing:
        raise RuntimeError(
            f"Missing required Snowflake environment variables: {', '.join(missing)}"
        )

    connection_options = {
        "account": os.environ["SNOWFLAKE_ACCOUNT"],
        "user": os.environ["SNOWFLAKE_USER"],
        "private_key": _load_private_key(os.environ["SNOWFLAKE_KEY_CONTENT"]),
        "session_parameters": {"QUERY_TAG": query_tag},
    }
    for environment_name, option_name in (
        ("SNOWFLAKE_WAREHOUSE", "warehouse"),
        ("SNOWFLAKE_ROLE", "role"),
    ):
        if value := os.environ.get(environment_name):
            connection_options[option_name] = value

    return snowflake.connector.connect(**connection_options)


def main() -> int:
    """Run the catalogue uniqueness check."""
    args = parse_args()
    try:
        changed_skills = [read_skill_identity(path) for path in args.paths]
    except (OSError, ValueError) as error:
        print(f"ERROR: Could not read changed skill names: {error}", file=sys.stderr)
        return 1

    names = ", ".join(skill.name for skill in changed_skills)
    print(f"Validating skill name uniqueness for: {names}")
    try:
        with connect_to_snowflake() as connection:
            catalog = fetch_catalog(connection)
    except (OSError, RuntimeError, ValueError, snowflake.connector.Error) as error:
        print(
            f"WARNING: Could not query the skill catalogue; "
            f"skipping name uniqueness check: {error}",
            file=sys.stderr,
        )
        if os.environ.get("GITHUB_ACTIONS") == "true":
            print(
                "::warning title=Skill name uniqueness check skipped::"
                f"Could not query the skill catalogue: {error}",
                file=sys.stderr,
            )
        return 0

    conflicts = find_name_conflicts(changed_skills, catalog)
    if not conflicts:
        print(f"All {len(changed_skills)} changed skill name(s) are unique.")
        return 0

    print(
        "ERROR: Skill names must be unique across Faire's skill catalogue.",
        file=sys.stderr,
    )
    for changed, existing in conflicts:
        source = f"{changed.path}/SKILL.md" if changed.path else "SKILL.md"
        location = _format_catalog_location(existing)
        message = (
            f"'{changed.name}' conflicts with catalogued skill at '{location}'. "
            "Choose a unique name."
        )
        print(f"  {source}: {message}", file=sys.stderr)
        if os.environ.get("GITHUB_ACTIONS") == "true":
            print(
                f"::error file={source},title=Skill name already exists::{message}",
                file=sys.stderr,
            )
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
