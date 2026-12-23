"""Deterministic, offline regression suite for the SDD spec workflows.

This suite proves the structural contract of the `product`, `technical`, and fast
`quick_change` workflows without any network, credential, provider, or model call. It
reuses the production artifact ordering from ``_spec_state_lib`` and drives the real
validators (``validate_all.py``, ``validate_references.py``, and ``validate_tasks.py``)
against copied temp fixtures.

Optional live Promptfoo enactment tests live in the sibling ``spec-*`` directories and
are intentionally separate — nothing here loads or replaces them.
"""

from __future__ import annotations

import os
import shutil
import subprocess
import sys
from dataclasses import dataclass, field
from pathlib import Path

import pytest

# Production libraries under test. Both script directories are placed on sys.path by
# conftest.py so the validators are exercised exactly as they ship.
from _frontmatter_lib import extract_references
from _spec_state_lib import (
    _ARTIFACT_ORDER_BY_TYPE,
    ArtifactState,
    load_spec_metadata,
)
from validate_tasks import collect_tasks, parse_tasks_md

SDD_ROOT = Path(__file__).resolve().parents[2]
SPEC_VALIDATE_SCRIPTS = SDD_ROOT / "skills" / "spec-validate" / "scripts"
VALIDATE_ALL = SPEC_VALIDATE_SCRIPTS / "validate_all.py"
VALIDATE_REFERENCES = SPEC_VALIDATE_SCRIPTS / "validate_references.py"
VALIDATE_TASKS = SDD_ROOT / "skills" / "spec-draft" / "scripts" / "validate_tasks.py"
FIXTURES = Path(__file__).resolve().parent / "fixtures"

# Filenames written in artifact-progression order. Copies get strictly increasing
# mtimes in this order so the git-agnostic staleness check never fires on a valid
# fixture (prerequisites are always older than the artifacts that reference them).
_ARTIFACT_FILES = ("prd.md", "frd.md", "edd.md", "tasks.md")
_MTIME_BASE = 1_700_000_000
_MTIME_STEP = 100


@dataclass(frozen=True)
class Workflow:
    """A workflow fixture and the artifact contract it must satisfy."""

    name: str
    spec_type: str
    required: tuple[str, ...]
    forbidden: tuple[str, ...] = ()
    extra_files: tuple[str, ...] = field(default_factory=tuple)

    @property
    def dir(self) -> Path:
        return FIXTURES / self.name


WORKFLOWS: dict[str, Workflow] = {
    "product": Workflow(
        name="product",
        spec_type="product_feature",
        required=("prd", "frd", "edd", "tasks"),
        forbidden=(),
    ),
    "technical": Workflow(
        name="technical",
        spec_type="technical_initiative",
        required=("frd", "edd", "tasks"),
        forbidden=("prd",),
    ),
    "fast": Workflow(
        name="fast",
        spec_type="quick_change",
        required=("frd", "tasks"),
        forbidden=("prd", "edd"),
        extra_files=("context/notes.md",),
    ),
}

WORKFLOW_IDS = sorted(WORKFLOWS)


def _artifact_path(workflow: Workflow, artifact: str) -> Path:
    return workflow.dir / f"{artifact}.md"


def _stage_spec(src: Path, dst: Path) -> Path:
    """Copy a fixture into a temp dir and patch mtimes for deterministic staleness."""
    shutil.copytree(src, dst)
    for offset, name in enumerate(_ARTIFACT_FILES):
        artifact = dst / name
        if artifact.is_file():
            ts = _MTIME_BASE + offset * _MTIME_STEP
            os.utime(artifact, (ts, ts))
    # Any non-artifact markdown (e.g. context notes) predates every artifact so it can
    # never be reported as a newer, stale-making reference.
    older = _MTIME_BASE - _MTIME_STEP
    for extra in dst.rglob("*.md"):
        if extra.name not in _ARTIFACT_FILES:
            os.utime(extra, (older, older))
    return dst


def _run(script: Path, *args: str) -> subprocess.CompletedProcess[str]:
    """Run a validator as a subprocess, exactly as it is invoked in production."""
    return subprocess.run(
        [sys.executable, str(script), *args],
        capture_output=True,
        text=True,
        check=False,
    )


# ---------------------------------------------------------------------------
# Required / forbidden artifacts
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_required_artifacts_present(wf_id: str) -> None:
    workflow = WORKFLOWS[wf_id]
    for artifact in workflow.required:
        assert _artifact_path(
            workflow, artifact
        ).is_file(), f"{wf_id} workflow must ship {artifact}.md"
    assert (workflow.dir / "spec.json").is_file()


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_forbidden_artifacts_absent(wf_id: str) -> None:
    workflow = WORKFLOWS[wf_id]
    for artifact in workflow.forbidden:
        assert not _artifact_path(
            workflow, artifact
        ).exists(), f"{wf_id} workflow must not ship {artifact}.md"


def test_technical_has_no_prd() -> None:
    assert not _artifact_path(WORKFLOWS["technical"], "prd").exists()


def test_fast_has_no_prd_or_edd() -> None:
    fast = WORKFLOWS["fast"]
    assert not _artifact_path(fast, "prd").exists()
    assert not _artifact_path(fast, "edd").exists()


def test_fast_has_source_context() -> None:
    for extra in WORKFLOWS["fast"].extra_files:
        assert (WORKFLOWS["fast"].dir / extra).is_file()


# ---------------------------------------------------------------------------
# Metadata + stable headings
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_spec_metadata(wf_id: str) -> None:
    workflow = WORKFLOWS[wf_id]
    metadata = load_spec_metadata(workflow.dir / "spec.json")
    assert metadata.spec_type == workflow.spec_type
    assert metadata.name
    assert metadata.execution_engine == "samurai"


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_frd_stable_headings_and_ids(wf_id: str) -> None:
    frd = _artifact_path(WORKFLOWS[wf_id], "frd").read_text(encoding="utf-8")
    if wf_id == "fast":
        assert "## Requirements" in frd
    else:
        assert "## Functional Requirements" in frd
    assert "FR-001" in frd
    assert "FR-002" in frd


# ---------------------------------------------------------------------------
# Reference chains follow the production ordering
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_reference_chain_follows_ordering(wf_id: str) -> None:
    workflow = WORKFLOWS[wf_id]
    order = _ARTIFACT_ORDER_BY_TYPE[workflow.spec_type]
    position = {artifact: idx for idx, artifact in enumerate(order)}

    for artifact in workflow.required:
        path = _artifact_path(workflow, artifact)
        for ref in extract_references(path):
            ref_path = workflow.dir / ref
            assert ref_path.is_file(), f"{artifact}.md references missing {ref}"
            ref_key = ref[:-3] if ref.endswith(".md") else ref
            assert ref_key in position, f"{artifact}.md references off-chain {ref}"
            assert (
                position[ref_key] < position[artifact]
            ), f"{artifact}.md references {ref} out of progression order"


# ---------------------------------------------------------------------------
# Artifact progression (valid + invalid / out-of-order)
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_production_ordering_matches_expected(wf_id: str) -> None:
    expected = {
        "product": ("prd", "frd", "edd", "tasks"),
        "technical": ("frd", "edd", "tasks"),
        "fast": ("frd", "tasks"),
    }[wf_id]
    assert _ARTIFACT_ORDER_BY_TYPE[WORKFLOWS[wf_id].spec_type] == expected


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_complete_fixture_progression_is_satisfied(wf_id: str) -> None:
    workflow = WORKFLOWS[wf_id]
    state = ArtifactState.from_spec_dir(workflow.dir)
    assert state.missing_artifact_count(workflow.spec_type) == 0
    assert state.next_artifact(workflow.spec_type) == "none"


# (spec_type, prd, frd, edd, tasks, expected_next, expect_missing)
_PROGRESSION_CASES = [
    # Valid partial progression.
    ("product_feature", True, False, False, False, "frd", True),
    ("product_feature", True, True, False, False, "edd", True),
    ("technical_initiative", True, False, False, False, "frd", True),
    ("technical_initiative", False, True, False, False, "edd", True),
    # Invalid / out-of-order: a later artifact exists but a prerequisite is missing.
    ("product_feature", True, False, True, False, "frd", True),
    ("product_feature", False, False, False, True, "prd", True),
    ("technical_initiative", False, False, True, False, "frd", True),
]


@pytest.mark.parametrize(
    "spec_type,prd,frd,edd,tasks,expected_next,expect_missing", _PROGRESSION_CASES
)
def test_progression_next_artifact(
    spec_type: str,
    prd: bool,
    frd: bool,
    edd: bool,
    tasks: bool,
    expected_next: str,
    expect_missing: bool,
) -> None:
    state = ArtifactState(prd=prd, frd=frd, edd=edd, tasks=tasks)
    assert state.next_artifact(spec_type) == expected_next
    assert (state.missing_artifact_count(spec_type) > 0) is expect_missing


def test_fast_is_self_contained() -> None:
    """A fast quick_change is a single self-contained output: frd + tasks only."""
    assert _ARTIFACT_ORDER_BY_TYPE["quick_change"] == ("frd", "tasks")
    state = ArtifactState(prd=False, frd=True, edd=False, tasks=True)
    assert state.missing_artifact_count("quick_change") == 0
    assert state.next_artifact("quick_change") == "none"


# ---------------------------------------------------------------------------
# Task graph: unique IDs + resolvable acyclic DAG
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_task_ids_unique_and_graph_acyclic(wf_id: str) -> None:
    from graphlib import TopologicalSorter

    parsed = parse_tasks_md(str(_artifact_path(WORKFLOWS[wf_id], "tasks")))
    tasks = collect_tasks(parsed)
    assert tasks, "fixture must declare tasks"

    ids = [task["id"] for task in tasks]
    assert len(ids) == len(set(ids)), f"duplicate task IDs in {wf_id}: {ids}"

    known = set(ids)
    graph: dict[str, set[str]] = {}
    for task in tasks:
        deps = set(task.get("depends_on", []))
        assert deps <= known, f"{task['id']} depends on unknown IDs {deps - known}"
        graph[task["id"]] = deps

    # Raises graphlib.CycleError if the DAG is not resolvable.
    TopologicalSorter(graph).prepare()


def test_fast_task_shape() -> None:
    """Fast workflow: <= 5 tasks, single phase, minimal TDD vertical-slice shape."""
    import re

    tasks_path = _artifact_path(WORKFLOWS["fast"], "tasks")
    parsed = parse_tasks_md(str(tasks_path))
    tasks = collect_tasks(parsed)

    assert len(parsed["phases"]) == 1, "fast plan should be a single phase"
    assert 0 < len(tasks) <= 5, "fast plan should be <= 5 tasks"

    raw = tasks_path.read_text(encoding="utf-8")
    assert re.search(
        r"failing test|test-first|red[- ]green[- ]refactor", raw, re.IGNORECASE
    ), "fast tasks should encode a test-first vertical slice"
    assert not re.search(
        r"#### Task [^:\n]+:\s*Write tests\b", raw, re.IGNORECASE
    ), "fast tasks should not contain a standalone write-tests task"


# ---------------------------------------------------------------------------
# Real validators pass on copied temp fixtures
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_validate_all_passes(wf_id: str, tmp_path: Path) -> None:
    spec_dir = _stage_spec(WORKFLOWS[wf_id].dir, tmp_path / "spec")
    result = _run(VALIDATE_ALL, str(spec_dir), "--quick")
    assert result.returncode == 0, result.stdout + result.stderr
    assert "BLOCKING_ISSUE: NONE" in result.stdout


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_validate_references_passes(wf_id: str, tmp_path: Path) -> None:
    spec_dir = _stage_spec(WORKFLOWS[wf_id].dir, tmp_path / "spec")
    result = _run(VALIDATE_REFERENCES, str(spec_dir))
    assert result.returncode == 0, result.stdout + result.stderr


@pytest.mark.parametrize("wf_id", WORKFLOW_IDS)
def test_validate_tasks_passes_for_each_completion(wf_id: str, tmp_path: Path) -> None:
    spec_dir = _stage_spec(WORKFLOWS[wf_id].dir, tmp_path / "spec")
    result = _run(
        VALIDATE_TASKS, str(spec_dir / "tasks.md"), "--frd", str(spec_dir / "frd.md")
    )
    assert result.returncode == 0, result.stdout + result.stderr


# ---------------------------------------------------------------------------
# Negative DAG checks (unknown dependency + cycle)
# ---------------------------------------------------------------------------


_BROKEN_HEADER = """\
---
last_modified_at: "2026-01-01T00:00:00Z"
references:
  - frd.md
---

# Tasks: Broken Fixture

## Summary

- **Total groups:** 1
- **Total tasks:** 2
- **Phases:** 1 — single phase

---

## Phase 1: Core Implementation

### Group: BE — Backend Services

**Implements:** FR-001
"""


def _broken_task(task_id: str, depends_on: str) -> str:
    return f"""
#### Task {task_id}: Broken task

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P0                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Depends on      | {depends_on}                       |
| Deployment unit | fixtures                           |
| Implements FRD  | FR-001                             |
| Implements EDD  | Data Model                         |

**Code pointers:**

- `CREATE` — `fixtures/src/main/kotlin/com/faire/fixtures/{task_id}.kt`
- `PATTERN` — `fixtures/src/main/kotlin/com/faire/fixtures/`
- `TEST` — `fixtures/src/test/kotlin/com/faire/fixtures/{task_id}Test.kt`

**Description:**

Broken task. Follow test-first: write the failing test, then the minimal implementation.

Acceptance criteria:

- AC1: GIVEN a request WHEN it runs THEN it succeeds
"""


def test_unknown_dependency_detected(tmp_path: Path) -> None:
    tasks = (
        _BROKEN_HEADER
        + _broken_task("sdd.p1.be.1", "_(none)_")
        + _broken_task("sdd.p1.be.2", "sdd.p1.be.9")
    )
    tasks_file = tmp_path / "tasks.md"
    tasks_file.write_text(tasks, encoding="utf-8")
    result = _run(VALIDATE_TASKS, str(tasks_file))
    assert result.returncode == 2, result.stdout + result.stderr
    assert "unknown task ID" in result.stdout


def test_cycle_detected(tmp_path: Path) -> None:
    tasks = (
        _BROKEN_HEADER
        + _broken_task("sdd.p1.be.1", "sdd.p1.be.2")
        + _broken_task("sdd.p1.be.2", "sdd.p1.be.1")
    )
    tasks_file = tmp_path / "tasks.md"
    tasks_file.write_text(tasks, encoding="utf-8")
    result = _run(VALIDATE_TASKS, str(tasks_file))
    assert result.returncode == 2, result.stdout + result.stderr
    assert "Circular dependency" in result.stdout
