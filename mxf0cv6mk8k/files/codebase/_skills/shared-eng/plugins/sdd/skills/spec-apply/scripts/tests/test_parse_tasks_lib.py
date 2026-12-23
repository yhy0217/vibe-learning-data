"""
Tests for _parse_tasks_lib.py

Run: python3 -m pytest spec-driven-development/skills/spec-apply/scripts/tests/
"""

from _parse_tasks_lib import _parse_task_block, extract_front_matter, parse_tasks_md

# ---------------------------------------------------------------------------
# extract_front_matter
# ---------------------------------------------------------------------------


def test_extract_front_matter_parses_int_fields():
    """Integer values must be coerced to int."""
    content = '---\nlast_modified_at: "2026-01-01T00:00:00Z"\nsome_count: 2\n---\nbody'
    fm, rest = extract_front_matter(content)
    assert fm["some_count"] == 2
    assert isinstance(fm["some_count"], int)


def test_extract_front_matter_strips_quotes():
    """Quoted string values must have quotes removed."""
    content = '---\nlast_modified_at: "2026-01-01T00:00:00Z"\n---\n'
    fm, _ = extract_front_matter(content)
    assert fm["last_modified_at"] == "2026-01-01T00:00:00Z"


def test_extract_front_matter_no_front_matter():
    """Content with no --- block returns empty dict and full content unchanged."""
    content = "# Tasks: Feature\n\n## Phase 1: Core"
    fm, rest = extract_front_matter(content)
    assert fm == {}
    assert rest == content


def test_extract_front_matter_returns_remaining_body():
    """Rest must be the content after the closing --- only."""
    content = '---\nlast_modified_at: "2026-01-01T00:00:00Z"\n---\n# Body content'
    _, rest = extract_front_matter(content)
    assert rest.strip() == "# Body content"


# ---------------------------------------------------------------------------
# _parse_task_block — depends_on parsing (parser contract critical)
# ---------------------------------------------------------------------------


def test_parse_task_block_depends_on_none_sentinel():
    """_(none)_ must parse to an empty list, not the string '_(none)_'."""
    body = "| Depends on | _(none)_ |\n"
    task = _parse_task_block("P1.DB.1", "Create table", body, 1, "DB")
    assert task["depends_on"] == []


def test_parse_task_block_depends_on_multiple():
    """Comma-separated depends_on must produce a list of stripped IDs."""
    body = "| Depends on | P1.DB.1, P1.BE.1 |\n"
    task = _parse_task_block("P1.BE.2", "Service", body, 1, "BE")
    assert task["depends_on"] == ["P1.DB.1", "P1.BE.1"]


def test_parse_task_block_priority_default():
    """Priority defaults to P1 when the table row is absent."""
    task = _parse_task_block("P1.BE.1", "Service", "", 1, "BE")
    assert task["priority"] == "P1"


def test_parse_task_block_priority_explicit():
    body = "| Priority | P0 |\n"
    task = _parse_task_block("P1.DB.1", "Create table", body, 1, "DB")
    assert task["priority"] == "P0"


# ---------------------------------------------------------------------------
# _parse_task_block — code pointer parsing
# ---------------------------------------------------------------------------


def test_parse_task_block_code_pointer_with_note():
    """Em-dash separated note must be captured; target backticks stripped."""
    body = (
        "**Code pointers:**\n"
        "- `CREATE` — `catalogs/src/FooService.kt` — follow for service structure\n"
    )
    task = _parse_task_block("P1.BE.1", "Service", body, 1, "BE")
    assert len(task["code_pointers"]) == 1
    cp = task["code_pointers"][0]
    assert cp["action"] == "CREATE"
    assert cp["target"] == "catalogs/src/FooService.kt"
    assert cp["note"] == "follow for service structure"


def test_parse_task_block_code_pointer_without_note():
    """Code pointer with no note must have note=None."""
    body = "**Code pointers:**\n- `QUERY` — `false_oos_table`\n"
    task = _parse_task_block("P1.BE.1", "Query", body, 1, "BE")
    cp = task["code_pointers"][0]
    assert cp["action"] == "QUERY"
    assert cp["target"] == "false_oos_table"
    assert cp["note"] is None


def test_parse_task_block_multiple_code_pointers():
    body = (
        "**Code pointers:**\n"
        "- `CREATE` — `path/to/Foo.kt`\n"
        "- `TEST` — `path/to/FooTest.kt`\n"
        "- `PATTERN` — `path/to/Bar.kt` — follow structure\n"
    )
    task = _parse_task_block("P1.BE.1", "Service", body, 1, "BE")
    actions = [cp["action"] for cp in task["code_pointers"]]
    assert actions == ["CREATE", "TEST", "PATTERN"]


# ---------------------------------------------------------------------------
# parse_tasks_md — full file parsing via tmp file
# ---------------------------------------------------------------------------

MINIMAL_TASKS_MD = """\
---
last_modified_at: "2026-01-01T00:00:00Z"
references:
  - prd.md
---

## Phase 1: Core Implementation

### Group: DB — Database Migrations

**Implements:** FR-001

#### Task P1.DB.1: Create brand_false_oos table

| Field      | Value                              |
| ---------- | ---------------------------------- |
| Priority   | P0                                 |
| Repo       | git@github.com:Faire/backend.git   |
| Depends on | _(none)_                           |

**Code pointers:**

- `CREATE` — `catalogs/src/main/resources/db/migration/v1__foo.sqm`

**Description:**

Create the table.

Acceptance criteria:

- AC1: GIVEN migration runs WHEN service starts THEN table exists
"""


def test_parse_tasks_md_structure(tmp_path):
    """Full file produces correct phases → groups → tasks nesting."""
    f = tmp_path / "tasks.md"
    f.write_text(MINIMAL_TASKS_MD)
    result = parse_tasks_md(str(f))

    assert len(result["phases"]) == 1

    phase = result["phases"][0]
    assert phase["id"] == 1
    assert phase["name"] == "Core Implementation"
    assert len(phase["groups"]) == 1

    group = phase["groups"][0]
    assert group["id"] == "DB"
    assert len(group["tasks"]) == 1

    task = group["tasks"][0]
    assert task["id"] == "P1.DB.1"
    assert task["priority"] == "P0"
    assert task["depends_on"] == []
    assert task["_phase_id"] == 1
    assert task["_group_id"] == "DB"


def test_parse_tasks_md_html_comments_stripped(tmp_path):
    """HTML comments must be stripped before parsing — not left as task content."""
    content = """\
---
last_modified_at: "2026-01-01T00:00:00Z"
---

<!-- Only include WEB_API group when BE creates endpoints -->

## Phase 1: Core Implementation

### Group: DB — Database Migrations

**Implements:** FR-001

#### Task P1.DB.1: Create table

| Field      | Value                            |
| ---------- | -------------------------------- |
| Priority   | P0                               |
| Repo       | git@github.com:Faire/backend.git |
| Depends on | _(none)_                         |

**Description:**

Create the table.
"""
    f = tmp_path / "tasks.md"
    f.write_text(content)
    result = parse_tasks_md(str(f))
    # Comment must not appear in description
    task = result["phases"][0]["groups"][0]["tasks"][0]
    assert "Only include WEB_API" not in task["description"]
    assert len(result["phases"]) == 1


def test_parse_tasks_md_multi_phase(tmp_path):
    """Multiple phases must each be parsed independently."""
    content = """\
---
last_modified_at: "2026-01-01T00:00:00Z"
---

## Phase 1: Core Implementation

### Group: DB — Database Migrations

**Implements:** FR-001

#### Task P1.DB.1: Create table

| Field      | Value                            |
| ---------- | -------------------------------- |
| Priority   | P0                               |
| Repo       | git@github.com:Faire/backend.git |
| Depends on | _(none)_                         |

**Description:**

Create the table.

## Phase 2: Cleanup

### Group: BG — Background Jobs

**Implements:** FR-002

#### Task P2.BG.1: Run backfill

| Field      | Value                            |
| ---------- | -------------------------------- |
| Priority   | P2                               |
| Repo       | git@github.com:Faire/backend.git |
| Depends on | P1.DB.1                          |

**Description:**

Run the backfill.
"""
    f = tmp_path / "tasks.md"
    f.write_text(content)
    result = parse_tasks_md(str(f))

    assert len(result["phases"]) == 2
    assert result["phases"][0]["id"] == 1
    assert result["phases"][1]["id"] == 2
    p2_task = result["phases"][1]["groups"][0]["tasks"][0]
    assert p2_task["id"] == "P2.BG.1"
    assert p2_task["depends_on"] == ["P1.DB.1"]


def test_parse_tasks_md_no_phases(tmp_path):
    """File with no ## Phase headings returns empty phases list."""
    content = '---\nlast_modified_at: "2026-01-01T00:00:00Z"\n---\n\n# Tasks: Test\n'
    f = tmp_path / "tasks.md"
    f.write_text(content)
    result = parse_tasks_md(str(f))
    assert result["phases"] == []
