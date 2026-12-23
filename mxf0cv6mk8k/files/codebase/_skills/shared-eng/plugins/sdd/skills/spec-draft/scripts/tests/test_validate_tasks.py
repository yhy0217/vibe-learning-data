"""
Tests for validate_tasks.py

Run: python3 -m pytest spec-driven-development/skills/spec-draft/scripts/tests/
"""

import sys
from pathlib import Path

import pytest

# Add parent directory to path so we can import the script
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from validate_tasks import (
    TASK_ID_RE,
    check_ac_format,
    check_buildability_placeholders,
    check_cross_repo_bridge,
    check_cycles,
    check_front_matter,
    check_gantt_ids,
    check_phase_structure,
    check_referential_integrity,
    check_summary_counts,
    check_task_code_pointers,
    check_task_id_format,
    check_task_priority,
    check_task_repo,
    check_tdd_shape,
    collect_tasks,
    extract_front_matter,
    parse_tasks_md,
)

# ---------------------------------------------------------------------------
# Fixtures / helpers
# ---------------------------------------------------------------------------

MINIMAL_TASKS_MD = """\
---
last_modified_at: "2026-01-01T00:00:00Z"
references:
  - prd.md
---

## Summary

- **Total groups:** 1
- **Total tasks:** 1
- **Phases:** 1 — single phase

---

## Phase 1: Core Implementation

### Group: BE — Backend Services

**Implements:** FR-001

#### Task sdd.p1.be.1: Create test endpoint

| Field          | Value                              |
| -------------- | ---------------------------------- |
| Priority       | P0                                 |
| Repo           | `git@github.com:Faire/backend.git` |
| Depends on     | _(none)_                           |
| Implements FRD | FR-001                             |
| Implements EDD | API Spec                           |

**Code pointers:**

- `CREATE` — `service/src/main/kotlin/com/faire/TestApi.kt`
- `PATTERN` — `service/src/main/kotlin/com/faire/ExistingApi.kt`
- `TEST` — `service/src/test/kotlin/com/faire/TestApiTest.kt`

**Description:**

Create a test endpoint.

Acceptance criteria:

- AC1: GIVEN a valid request WHEN GET /test is called THEN 200 is returned
"""


def _make_task(
    task_id="sdd.p1.be.1",
    title="Test task",
    priority="P0",
    repo="git@github.com:Faire/backend.git",
    depends_on=None,
    code_pointers=None,
    description="AC1: GIVEN x WHEN y THEN z",
    phase_id=1,
    group_id="BE",
):
    default_pointers = [
        {"action": "CREATE", "target": "src/Foo.kt", "note": None},
        {"action": "PATTERN", "target": "src/Bar.kt", "note": None},
        {"action": "TEST", "target": "src/FooTest.kt", "note": None},
    ]
    return {
        "id": task_id,
        "title": title,
        "priority": priority,
        "repo": repo,
        "depends_on": depends_on or [],
        "implements_frd": ["FR-001"],
        "implements_edd": ["API Spec"],
        "code_pointers": default_pointers if code_pointers is None else code_pointers,
        "description": description,
        "_phase_id": phase_id,
        "_group_id": group_id,
    }


# ---------------------------------------------------------------------------
# extract_front_matter
# ---------------------------------------------------------------------------


def test_extract_front_matter_parses_fields():
    content = '---\nlast_modified_at: "2026-01-01T00:00:00Z"\n---\nbody'
    fm, rest = extract_front_matter(content)
    assert fm["last_modified_at"] == "2026-01-01T00:00:00Z"
    assert rest == "body"


def test_extract_front_matter_missing():
    content = "no front matter here"
    fm, rest = extract_front_matter(content)
    assert fm == {}
    assert rest == content


# ---------------------------------------------------------------------------
# parse_tasks_md
# ---------------------------------------------------------------------------


def test_parse_tasks_md_valid(tmp_path):
    f = tmp_path / "tasks.md"
    f.write_text(MINIMAL_TASKS_MD)
    parsed = parse_tasks_md(str(f))

    assert len(parsed["phases"]) == 1
    phase = parsed["phases"][0]
    assert phase["id"] == 1
    assert len(phase["groups"]) == 1
    group = phase["groups"][0]
    assert group["id"] == "BE"
    assert len(group["tasks"]) == 1
    task = group["tasks"][0]
    assert task["id"] == "sdd.p1.be.1"
    assert task["priority"] == "P0"
    assert task["depends_on"] == []


def test_parse_tasks_md_no_phases(tmp_path):
    f = tmp_path / "tasks.md"
    f.write_text(
        '---\nlast_modified_at: "2026-01-01T00:00:00Z"\n---\n\nno phases here\n'
    )
    parsed = parse_tasks_md(str(f))
    assert parsed["phases"] == []


def test_parse_tasks_md_strips_html_comments(tmp_path):
    content = MINIMAL_TASKS_MD + "\n<!-- This should be ignored -->\n"
    f = tmp_path / "tasks.md"
    f.write_text(content)
    parsed = parse_tasks_md(str(f))
    tasks = collect_tasks(parsed)
    assert len(tasks) == 1


# ---------------------------------------------------------------------------
# check_front_matter
# ---------------------------------------------------------------------------


def test_check_front_matter_all_present():
    fm = {"last_modified_at": "2026-01-01T00:00:00Z", "references": ["prd.md"]}
    assert check_front_matter(fm) == []


def test_check_front_matter_missing_fields():
    issues = check_front_matter({"last_modified_at": "2026-01-01T00:00:00Z"})
    missing = [i["message"] for i in issues]
    assert any("references" in m for m in missing)
    assert all(i["severity"] == "critical" for i in issues)


# ---------------------------------------------------------------------------
# check_phase_structure
# ---------------------------------------------------------------------------


def test_check_phase_structure_valid():
    parsed = {"phases": [{"id": 1, "name": "Core", "groups": [{"id": "BE"}]}]}
    assert check_phase_structure(parsed) == []


def test_check_phase_structure_no_phases():
    issues = check_phase_structure({"phases": []})
    assert len(issues) == 1
    assert issues[0]["severity"] == "critical"


def test_check_phase_structure_empty_groups():
    parsed = {"phases": [{"id": 1, "name": "Core", "groups": []}]}
    issues = check_phase_structure(parsed)
    assert len(issues) == 1
    assert issues[0]["severity"] == "critical"


# ---------------------------------------------------------------------------
# check_referential_integrity
# ---------------------------------------------------------------------------


def test_check_referential_integrity_valid():
    t1 = _make_task("sdd.p1.be.1", depends_on=[])
    t2 = _make_task("sdd.p1.be.2", depends_on=["sdd.p1.be.1"])
    assert check_referential_integrity([t1, t2]) == []


def test_check_referential_integrity_unknown_dep():
    t = _make_task("sdd.p1.be.1", depends_on=["sdd.p1.db.99"])
    issues = check_referential_integrity([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "critical"
    assert "sdd.p1.db.99" in issues[0]["message"]


# ---------------------------------------------------------------------------
# check_cycles
# ---------------------------------------------------------------------------


def test_check_cycles_no_cycle():
    t1 = _make_task("sdd.p1.a.1", depends_on=[])
    t2 = _make_task("sdd.p1.b.1", depends_on=["sdd.p1.a.1"])
    assert check_cycles([t1, t2]) == []


def test_check_cycles_detects_cycle():
    t1 = _make_task("sdd.p1.a.1", depends_on=["sdd.p1.b.1"])
    t2 = _make_task("sdd.p1.b.1", depends_on=["sdd.p1.a.1"])
    issues = check_cycles([t1, t2])
    assert len(issues) == 1
    assert issues[0]["severity"] == "critical"


# ---------------------------------------------------------------------------
# check_task_priority
# ---------------------------------------------------------------------------


def test_check_task_priority_valid():
    tasks = [_make_task(priority="P0"), _make_task("sdd.p1.be.2", priority="P1")]
    assert check_task_priority(tasks) == []


def test_check_task_priority_missing():
    t = _make_task(priority=None)
    issues = check_task_priority([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"


def test_check_task_priority_invalid():
    t = _make_task(priority="HIGH")
    issues = check_task_priority([t])
    assert len(issues) == 1
    assert "HIGH" in issues[0]["message"]


# ---------------------------------------------------------------------------
# check_task_repo
# ---------------------------------------------------------------------------


def test_check_task_repo_missing():
    t = _make_task(repo="")
    issues = check_task_repo([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"


def test_check_task_repo_present():
    t = _make_task(repo="git@github.com:Faire/backend.git")
    assert check_task_repo([t]) == []


# ---------------------------------------------------------------------------
# check_task_code_pointers
# ---------------------------------------------------------------------------


def test_check_task_code_pointers_valid():
    t = _make_task()
    assert check_task_code_pointers([t]) == []


def test_check_task_code_pointers_missing_all():
    t = _make_task(code_pointers=[])
    issues = check_task_code_pointers([t])
    assert any(i["severity"] == "major" for i in issues)


def test_check_task_code_pointers_missing_pattern():
    t = _make_task(
        code_pointers=[
            {"action": "CREATE", "target": "src/Foo.kt", "note": None},
            {"action": "TEST", "target": "src/FooTest.kt", "note": None},
        ]
    )
    issues = check_task_code_pointers([t])
    assert any("PATTERN" in i["message"] for i in issues)


def test_check_task_code_pointers_web_api_exempt():
    t = _make_task(
        group_id="WEB_API",
        code_pointers=[
            {"action": "CALL", "target": "generateWebApiAll", "note": None},
            {"action": "PATTERN", "target": "web-api/endpoints/", "note": None},
        ],
    )
    # WEB_API tasks don't need CREATE/MODIFY or TEST
    issues = check_task_code_pointers([t])
    assert issues == []


# ---------------------------------------------------------------------------
# check_ac_format
# ---------------------------------------------------------------------------


def test_check_ac_format_valid():
    t = _make_task(description="AC1: GIVEN x WHEN y THEN z")
    assert check_ac_format([t]) == []


def test_check_ac_format_missing_ac():
    t = _make_task(description="No acceptance criteria here")
    issues = check_ac_format([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"


def test_check_ac_format_no_gwt():
    t = _make_task(description="AC1: The system works correctly")
    issues = check_ac_format([t])
    assert len(issues) == 1
    assert "GIVEN/WHEN/THEN" in issues[0]["message"]


# ---------------------------------------------------------------------------
# check_tdd_shape
# ---------------------------------------------------------------------------


def test_check_tdd_shape_valid_vertical_slice():
    t = _make_task(
        code_pointers=[
            {"action": "MODIFY", "target": "src/Foo.ts", "note": None},
            {"action": "PATTERN", "target": "src/Bar.ts", "note": None},
            {"action": "TEST", "target": "src/Foo.test.ts", "note": None},
        ],
        description="""Implement the behavior using a test-first vertical slice.

Acceptance criteria:

- AC1: GIVEN x WHEN y THEN z

Definition of done:

- Add the failing behavior test first, make it pass with minimal code, then refactor safely

Scope boundaries:

- Does NOT handle unrelated cleanup
- Does NOT expand the feature beyond this behavior

Verification commands:

- `yarn test src/Foo.test.ts` → exit 0
""",
    )
    assert check_tdd_shape([t]) == []


def test_check_tdd_shape_rejects_write_tests_bucket():
    t = _make_task(
        title="Write tests for feature",
        description="""Add tests after implementation is complete.

Acceptance criteria:

- AC1: GIVEN x WHEN y THEN z

Definition of done:

- Unit tests added after feature code is finished

Scope boundaries:

- Does NOT modify production code
- Does NOT refactor implementation

Verification commands:

- `yarn test src/Foo.test.ts` → exit 0
""",
    )
    issues = check_tdd_shape([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"
    assert "standalone" in issues[0]["message"]


def test_check_tdd_shape_requires_test_first_signal_when_test_pointer_present():
    t = _make_task(
        code_pointers=[
            {"action": "MODIFY", "target": "src/Foo.ts", "note": None},
            {"action": "PATTERN", "target": "src/Bar.ts", "note": None},
            {"action": "TEST", "target": "src/Foo.test.ts", "note": None},
        ],
        description="""Implement the feature.

Acceptance criteria:

- AC1: GIVEN x WHEN y THEN z

Definition of done:

- Feature works

Scope boundaries:

- Does NOT handle unrelated cleanup
- Does NOT expand the feature beyond this behavior

Verification commands:

- `yarn test src/Foo.test.ts` → exit 0
""",
    )
    issues = check_tdd_shape([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"
    assert "test-first" in issues[0]["message"]


def test_check_tdd_shape_rejects_test_only_task_with_test_pointer():
    """Anti-pattern: TEST pointer + only test-file CREATE/MODIFY (no prod code)."""
    t = _make_task(
        task_id="sdd.p1.be.1",
        title="Add failing test for detection service",
        code_pointers=[
            {"action": "CREATE", "target": "src/FooTest.kt", "note": None},
            {"action": "PATTERN", "target": "src/BarTest.kt", "note": None},
            {"action": "TEST", "target": "src/FooTest.kt", "note": None},
        ],
        description="""Write the failing test first for the detection service behavior.

Acceptance criteria:

- AC1: GIVEN no eligible products WHEN detect is called THEN returns empty list

Definition of done:

- Failing test committed and verified red

Scope boundaries:

- Does NOT implement detection service (sdd.p1.be.2)
- Does NOT add API endpoint

Verification commands:

- `./gradlew :module:test --tests FooTest` → test fails as expected
""",
    )
    issues = check_tdd_shape([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"
    assert issues[0]["check"] == "tdd-shape"
    assert (
        "production" in issues[0]["message"].lower()
        or "vertical slice" in issues[0]["message"].lower()
    )


def test_check_tdd_shape_allows_test_harness_setup_carve_out():
    """Standalone test-harness task is ok when description clearly says so."""
    t = _make_task(
        task_id="sdd.p1.be.1",
        title="Set up integration test harness",
        code_pointers=[
            {
                "action": "CREATE",
                "target": "src/test/IntegrationHarness.kt",
                "note": None,
            },
            {
                "action": "PATTERN",
                "target": "src/test/ExistingHarness.kt",
                "note": None,
            },
            {
                "action": "TEST",
                "target": "src/test/IntegrationHarnessTest.kt",
                "note": None,
            },
        ],
        description="""Set up test harness infrastructure that blocks all implementation.

This task creates shared test fixtures and wiring required before any feature
tasks can run. No production code changes in this task.

Acceptance criteria:

- AC1: GIVEN the harness WHEN a feature test runs THEN shared fixtures are available

Definition of done:

- Harness compiles and test scaffold runs

Scope boundaries:

- Does NOT implement feature behavior
- Does NOT modify production services

Verification commands:

- `./gradlew :module:test --tests IntegrationHarnessTest` → exit 0
""",
    )
    assert check_tdd_shape([t]) == []


def test_check_tdd_shape_rejects_impl_depending_on_test_only_predecessor():
    """Anti-pattern: impl task depends_on a test-only predecessor for same behavior."""
    test_only = _make_task(
        task_id="sdd.p1.be.1",
        title="Add failing test for detection service",
        code_pointers=[
            {"action": "CREATE", "target": "src/FooTest.kt", "note": None},
            {"action": "TEST", "target": "src/FooTest.kt", "note": None},
        ],
        description="""Write the failing test first.

Acceptance criteria:

- AC1: GIVEN x WHEN y THEN z

Definition of done:

- Failing test verified red

Scope boundaries:

- Does NOT implement detection service (sdd.p1.be.2)

Verification commands:

- `./gradlew :module:test --tests FooTest` → test fails
""",
    )
    impl = _make_task(
        task_id="sdd.p1.be.2",
        title="Implement detection service",
        depends_on=["sdd.p1.be.1"],
        code_pointers=[
            {"action": "CREATE", "target": "src/DetectionService.kt", "note": None},
            {"action": "PATTERN", "target": "src/OtherService.kt", "note": None},
        ],
        description="""Implement detection service to make the failing test pass.

Acceptance criteria:

- AC1: GIVEN eligible products WHEN detect is called THEN returns matches

Definition of done:

- Service implemented and tests green

Scope boundaries:

- Does NOT add API endpoint

Verification commands:

- `./gradlew :module:test --tests FooTest` → exit 0
""",
    )
    issues = check_tdd_shape([test_only, impl])
    test_only_issues = [i for i in issues if i.get("task_id") == "sdd.p1.be.1"]
    impl_issues = [i for i in issues if i.get("task_id") == "sdd.p1.be.2"]
    assert len(test_only_issues) >= 1
    assert len(impl_issues) >= 1
    assert any("depends" in i["message"].lower() for i in impl_issues)


# ---------------------------------------------------------------------------
# check_buildability_placeholders
# ---------------------------------------------------------------------------


def test_check_buildability_placeholders_valid_specific_task():
    t = _make_task(
        description="""Implement the feature by updating src/Foo.ts and src/Foo.test.ts.

Acceptance criteria:

- AC1: GIVEN x WHEN y THEN z

Definition of done:

- Command succeeds

Scope boundaries:

- Does NOT handle unrelated cleanup
- Does NOT expand scope

Verification commands:

- `yarn test src/Foo.test.ts` → exit 0
""",
    )
    assert check_buildability_placeholders([t]) == []


def test_check_buildability_placeholders_rejects_placeholder_text():
    t = _make_task(
        description="""TODO: implement later.

Acceptance criteria:

- AC1: GIVEN x WHEN y THEN z

Definition of done:

- Add appropriate error handling

Scope boundaries:

- Does NOT handle unrelated cleanup
- Does NOT expand scope

Verification commands:

- `yarn test src/Foo.test.ts` → exit 0
""",
    )
    issues = check_buildability_placeholders([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"
    assert "placeholder" in issues[0]["message"].lower()


def test_check_buildability_placeholders_rejects_vague_action_text():
    t = _make_task(
        description="""Add appropriate validation and handle edge cases.

Acceptance criteria:

- AC1: GIVEN x WHEN y THEN z

Definition of done:

- Write tests for the above

Scope boundaries:

- Does NOT handle unrelated cleanup
- Does NOT expand scope

Verification commands:

- `yarn test src/Foo.test.ts` → exit 0
""",
    )
    issues = check_buildability_placeholders([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"
    assert "vague" in issues[0]["message"].lower()


# ---------------------------------------------------------------------------
# check_summary_counts
# ---------------------------------------------------------------------------


def test_check_summary_counts_match(tmp_path):
    f = tmp_path / "tasks.md"
    f.write_text(MINIMAL_TASKS_MD)
    parsed = parse_tasks_md(str(f))
    tasks = collect_tasks(parsed)
    issues = check_summary_counts(parsed, tasks)
    assert issues == []


def test_check_summary_counts_mismatch(tmp_path):
    bad_content = MINIMAL_TASKS_MD.replace(
        "- **Total tasks:** 1", "- **Total tasks:** 99"
    )
    f = tmp_path / "tasks.md"
    f.write_text(bad_content)
    parsed = parse_tasks_md(str(f))
    tasks = collect_tasks(parsed)
    issues = check_summary_counts(parsed, tasks)
    assert any("total_tasks" in i["message"] for i in issues)


# ---------------------------------------------------------------------------
# check_cross_repo_bridge
# ---------------------------------------------------------------------------


def test_check_cross_repo_bridge_no_issue():
    be = _make_task(
        "sdd.p1.be.1",
        group_id="BE",
        code_pointers=[
            {"action": "CREATE", "target": "service/Foo.proto", "note": None},
            {"action": "PATTERN", "target": "service/Bar.proto", "note": None},
            {"action": "TEST", "target": "service/FooTest.kt", "note": None},
        ],
    )
    web_api = _make_task(
        "sdd.p1.web_api.1",
        group_id="WEB_API",
        depends_on=["sdd.p1.be.1"],
        code_pointers=[
            {"action": "CALL", "target": "generateWebApiAll", "note": None},
            {"action": "PATTERN", "target": "web-api/", "note": None},
        ],
    )
    fe = _make_task(
        "sdd.p1.fe.1",
        group_id="FE",
        depends_on=["sdd.p1.web_api.1"],
        code_pointers=[
            {"action": "CREATE", "target": "components/Foo.tsx", "note": None},
            {"action": "PATTERN", "target": "components/Bar.tsx", "note": None},
            {"action": "TEST", "target": "components/FooTest.tsx", "note": None},
        ],
    )
    assert check_cross_repo_bridge([be, web_api, fe]) == []


def test_check_cross_repo_bridge_missing_bridge():
    be = _make_task(
        "sdd.p1.be.1",
        group_id="BE",
        code_pointers=[
            {"action": "CREATE", "target": "service/FooApi.kt", "note": None},
            {"action": "PATTERN", "target": "service/BarApi.kt", "note": None},
            {"action": "TEST", "target": "service/FooApiTest.kt", "note": None},
        ],
    )
    fe = _make_task(
        "sdd.p1.fe.1",
        group_id="FE",
        depends_on=["sdd.p1.be.1"],  # directly depends on BE without WEB_API bridge
        code_pointers=[
            {"action": "CREATE", "target": "components/Foo.tsx", "note": None},
            {"action": "PATTERN", "target": "components/Bar.tsx", "note": None},
            {"action": "TEST", "target": "components/FooTest.tsx", "note": None},
        ],
    )
    issues = check_cross_repo_bridge([be, fe])
    assert len(issues) == 1
    assert issues[0]["severity"] == "major"
    assert "WEB_API" in issues[0]["message"]


# ---------------------------------------------------------------------------
# check_task_id_format
# ---------------------------------------------------------------------------


def test_check_task_id_format_valid():
    t = _make_task("sdd.p1.be.1")
    assert check_task_id_format([t]) == []


@pytest.mark.parametrize(
    "task_id",
    [
        "SEC-1",
        "P1.BE.1",
        "BE.1",
        "sdd-p1-be-1",
        "sdd.p1.BE.1",
        "sdd.p1.be",
    ],
)
def test_check_task_id_format_invalid(task_id):
    t = _make_task(task_id)
    issues = check_task_id_format([t])
    assert len(issues) == 1
    assert issues[0]["severity"] == "critical"
    assert issues[0]["check"] == "task-id-format"


def test_task_id_regex_matches_canonical_examples():
    assert TASK_ID_RE.match("sdd.p1.be.1")
    assert TASK_ID_RE.match("sdd.p1.web_api.1")
    assert not TASK_ID_RE.match("P1.DB.1")
    assert not TASK_ID_RE.match("sdd-p1-be-1")


# ---------------------------------------------------------------------------
# check_gantt_ids
# ---------------------------------------------------------------------------


def test_check_gantt_ids_rejects_hyphens_in_node_ids():
    content = """\
```mermaid
gantt
    title Task Dependencies
    dateFormat X
    axisFormat %s

    section Backend
    sdd.p1.be.1 Create endpoint :sdd.p1.be.1, 0, 1
```
"""
    issues = check_gantt_ids(content, [])
    assert any(i["check"] == "gantt-sanitized-id" for i in issues)
    assert all(
        i["severity"] == "critical"
        for i in issues
        if i["check"] == "gantt-sanitized-id"
    )


def test_check_gantt_ids_accepts_sanitized_ids():
    content = """\
```mermaid
gantt
    title Task Dependencies
    dateFormat X
    axisFormat %s

    section Database
    sdd.p1.db.1 Create table :sdd_p1_db_1, 0, 1

    section Backend
    sdd.p1.be.1 Create endpoint :sdd_p1_be_1, after sdd_p1_db_1, 1
```
"""
    issues = check_gantt_ids(content, [])
    assert issues == []
