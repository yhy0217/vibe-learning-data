"""The review-skill-frontmatter skill's field table must match the lint's.

The Faire Review skill restates the `metadata.subject-reviewer` fields for the
LLM reviewer; `verifier_common.frontmatter_allowlist` is the source the lint
rules use. This fails when one changes without the other.
"""

import re
import sys
from pathlib import Path

_REPO_ROOT = Path(__file__).resolve().parents[2]
if str(_REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(_REPO_ROOT))

from verifier_common.frontmatter_allowlist import (  # noqa: E402
    BLOCK_ONLY_REVIEW_FIELDS,
    FAIRE_REVIEW_FIELDS,
    SUBJECT_REVIEWER_ENUM_VALUES,
    SUBJECT_REVIEWER_FIELD_SHAPES,
    TOP_LEVEL_ONLY_REVIEW_FIELDS,
)

SKILL_MD = _REPO_ROOT / "skills" / "review-skill-frontmatter" / "SKILL.md"

# How the skill's table words each shape in SUBJECT_REVIEWER_FIELD_SHAPES.
SHAPE_WORDING = {
    "`true` or `false`": "bool",
    "non-empty string": "str",
    "list of strings": "str_list",
    "mapping": "mapping",
    "one of": "enum",
}

_ROW = re.compile(r"^\|\s*`(?P<field>[a-z_]+)`\s*\|\s*(?P<value>[^|]+?)\s*\|$")


def _table_shapes() -> dict[str, str]:
    shapes = {}
    for line in SKILL_MD.read_text(encoding="utf-8").splitlines():
        m = _ROW.match(line.strip())
        if not m:
            continue
        wording = next(
            (w for w in SHAPE_WORDING if m.group("value").startswith(w)), None
        )
        assert wording, f"unknown shape wording for {m.group('field')}: {line}"
        shapes[m.group("field")] = SHAPE_WORDING[wording]
    return shapes


def test_table_matches_block_field_shapes():
    assert _table_shapes() == SUBJECT_REVIEWER_FIELD_SHAPES


def test_top_level_only_fields_are_named():
    text = SKILL_MD.read_text(encoding="utf-8")
    for field in TOP_LEVEL_ONLY_REVIEW_FIELDS:
        assert f"`{field}`" in text


def test_first_seven_table_fields_are_the_legacy_fields():
    """The skill calls the table's first seven fields the legacy ones and the
    rest block-only."""
    legacy = FAIRE_REVIEW_FIELDS - TOP_LEVEL_ONLY_REVIEW_FIELDS
    fields = list(_table_shapes())
    assert len(legacy) == 7
    assert set(fields[:7]) == legacy
    assert set(fields[7:]) == BLOCK_ONLY_REVIEW_FIELDS


def test_enum_rows_list_the_allowed_values():
    rows = {
        m.group("field"): m.group("value")
        for line in SKILL_MD.read_text(encoding="utf-8").splitlines()
        if (m := _ROW.match(line.strip()))
    }
    for field, values in SUBJECT_REVIEWER_ENUM_VALUES.items():
        assert re.findall(r"`([^`]+)`", rows[field]) == list(values), field
