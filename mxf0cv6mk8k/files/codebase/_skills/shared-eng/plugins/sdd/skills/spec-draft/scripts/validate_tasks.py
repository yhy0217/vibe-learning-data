#!/usr/bin/env python3
"""
validate_tasks.py — Validate tasks.md against structural and semantic rules

Usage:
    python3 validate_tasks.py <tasks.md> [--frd <frd.md>] [--json]

Exit codes:
    0 — passed (no issues or minor only)
    1 — warnings (major issues found)
    2 — errors (critical issues found)

Dependencies: stdlib only (re, pathlib, json, argparse, graphlib)
"""

import argparse
import json
import re
import sys
from collections import defaultdict
from graphlib import CycleError, TopologicalSorter
from pathlib import Path

# ---------------------------------------------------------------------------
# Severity constants
# ---------------------------------------------------------------------------

CRITICAL = "critical"
MAJOR = "major"
MINOR = "minor"


def issue(severity: str, check: str, message: str, task_id: str = None) -> dict:
    return {
        "severity": severity,
        "check": check,
        "task_id": task_id,
        "message": message,
    }


# ---------------------------------------------------------------------------
# Argument parsing
# ---------------------------------------------------------------------------


def parse_args():
    parser = argparse.ArgumentParser(
        description="Validate tasks.md",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog="Usage: python3 validate_tasks.py tasks.md [--frd frd.md] [--json]",
    )
    parser.add_argument("input", help="Path to tasks.md")
    parser.add_argument(
        "--frd", help="Path to frd.md (for FR coverage check, optional)"
    )
    parser.add_argument("--json", action="store_true", help="JSON output")
    return parser.parse_args()


# ---------------------------------------------------------------------------
# Markdown parser
# ---------------------------------------------------------------------------


def extract_front_matter(content: str) -> tuple[dict, str]:
    """Extract YAML front-matter between --- delimiters.

    Returns (front_matter_dict, rest_of_content).
    Falls back to empty dict on parse error.
    """
    fm = {}
    rest = content

    match = re.match(r"^---\s*\n(.*?)\n---\s*\n", content, re.DOTALL)
    if match:
        fm_text = match.group(1)
        rest = content[match.end() :]
        # Minimal YAML key:value parser (no third-party deps)
        for line in fm_text.splitlines():
            kv = re.match(r"^(\w+):\s*(.*)$", line.strip())
            if kv:
                key, val = kv.group(1), kv.group(2).strip()
                # Strip surrounding quotes
                val = val.strip('"').strip("'")
                # Try int
                try:
                    fm[key] = int(val)
                    continue
                except ValueError:
                    pass
                fm[key] = val
        # Parse references list
        refs_match = re.search(
            r"^references:\s*\n((?:\s+-\s+.+\n?)+)", fm_text, re.MULTILINE
        )
        if refs_match:
            refs = re.findall(r"^\s+-\s+(.+)$", refs_match.group(1), re.MULTILINE)
            fm["references"] = [r.strip() for r in refs]

    return fm, rest


def parse_tasks_md(path: str) -> dict:
    """Parse tasks.md into a structured dict.

    Returns:
        {
            "front_matter": {...},
            "summary": {"total_groups": int|None, "total_tasks": int|None},
            "phases": [
                {
                    "id": 1,
                    "name": "...",
                    "groups": [
                        {
                            "id": "DB",
                            "name": "...",
                            "implements_frd": ["FR-001"],
                            "tasks": [
                                {
                                    "id": "sdd.p1.db.1",
                                    "title": "...",
                                    "priority": "P0",
                                    "repo": "...",
                                    "depends_on": [],
                                    "implements_frd": ["FR-001"],
                                    "implements_edd": ["Data Model"],
                                    "code_pointers": [{"action": "CREATE", "target": "...", "note": None}],
                                    "description": "...",
                                    "_phase_id": 1,
                                    "_group_id": "DB",
                                }
                            ]
                        }
                    ]
                }
            ]
        }
    """
    with open(path, "r") as f:
        content = f.read()

    front_matter, body = extract_front_matter(content)

    # Strip HTML comments (<!-- ... -->) before parsing
    body = re.sub(r"<!--.*?-->", "", body, flags=re.DOTALL)

    result = {
        "front_matter": front_matter,
        "summary": {"total_groups": None, "total_tasks": None},
        "phases": [],
    }

    # --- Parse summary ---
    summary_match = re.search(
        r"^## Summary\s*\n(.*?)(?=^##|\Z)", body, re.MULTILINE | re.DOTALL
    )
    if summary_match:
        summary_text = summary_match.group(1)
        tg = re.search(r"\*\*Total groups:\*\*\s*(\d+)", summary_text)
        tt = re.search(r"\*\*Total tasks:\*\*\s*(\d+)", summary_text)
        if tg:
            result["summary"]["total_groups"] = int(tg.group(1))
        if tt:
            result["summary"]["total_tasks"] = int(tt.group(1))

    # --- Split into phase blocks ---
    # Match "## Phase N: ..." headings
    phase_splits = list(re.finditer(r"^## Phase (\d+):\s*(.+)$", body, re.MULTILINE))

    if not phase_splits:
        return result

    for pi, phase_match in enumerate(phase_splits):
        phase_id = int(phase_match.group(1))
        phase_name = phase_match.group(2).strip()
        phase_start = phase_match.end()
        phase_end = (
            phase_splits[pi + 1].start() if pi + 1 < len(phase_splits) else len(body)
        )
        phase_body = body[phase_start:phase_end]

        phase = {"id": phase_id, "name": phase_name, "groups": []}

        # --- Split into group blocks within this phase ---
        # Match "### Group: {ID} — {Name}" or "### Group: {ID} — {Name}" with dash variants
        group_splits = list(
            re.finditer(
                r"^### Group:\s*(\w+)\s+[-—–]\s*(.+)$", phase_body, re.MULTILINE
            )
        )

        for gi, group_match in enumerate(group_splits):
            group_id = group_match.group(1).strip()
            group_name = group_match.group(2).strip()
            group_start = group_match.end()
            group_end = (
                group_splits[gi + 1].start()
                if gi + 1 < len(group_splits)
                else len(phase_body)
            )
            group_body = phase_body[group_start:group_end]

            # Parse group implements FRD
            group_impl_match = re.search(
                r"^\*\*Implements:\*\*\s*(.+)$", group_body, re.MULTILINE
            )
            group_frd_ids = []
            if group_impl_match:
                group_frd_ids = re.findall(r"FR-\d+", group_impl_match.group(1))

            group = {
                "id": group_id,
                "name": group_name,
                "implements_frd": group_frd_ids,
                "tasks": [],
            }

            # --- Split into task blocks within this group ---
            # Match "#### Task {ID}: {title}"
            task_splits = list(
                re.finditer(r"^#### Task ([\w.-]+):\s*(.+)$", group_body, re.MULTILINE)
            )

            for ti, task_match in enumerate(task_splits):
                task_id = task_match.group(1).strip()
                task_title = task_match.group(2).strip()
                task_start = task_match.end()
                task_end = (
                    task_splits[ti + 1].start()
                    if ti + 1 < len(task_splits)
                    else len(group_body)
                )
                task_body = group_body[task_start:task_end]

                task = _parse_task_block(
                    task_id, task_title, task_body, phase_id, group_id
                )
                group["tasks"].append(task)

            phase["groups"].append(group)

        result["phases"].append(phase)

    return result


def _parse_task_block(
    task_id: str, task_title: str, body: str, phase_id: int, group_id: str
) -> dict:
    """Parse a single task block into a structured dict."""
    task = {
        "id": task_id,
        "title": task_title,
        "priority": None,
        "repo": None,
        "depends_on": [],
        "deployment_unit": None,
        "implements_frd": [],
        "implements_edd": [],
        "code_pointers": [],
        "description": "",
        "_phase_id": phase_id,
        "_group_id": group_id,
    }

    # --- Parse table rows ---
    # Format: | Field | Value |
    table_rows = re.findall(r"^\|\s*(.+?)\s*\|\s*(.+?)\s*\|$", body, re.MULTILINE)
    for field, value in table_rows:
        field_lower = field.strip().lower()
        value = value.strip()
        if field_lower == "priority":
            task["priority"] = value
        elif field_lower == "repo":
            task["repo"] = value
        elif field_lower == "depends on":
            if value and value not in ("_(none)_", "(none)", "none", ""):
                deps = [d.strip() for d in value.split(",") if d.strip()]
                task["depends_on"] = deps
        elif field_lower == "deployment unit":
            task["deployment_unit"] = value.strip()
        elif field_lower == "implements frd":
            task["implements_frd"] = re.findall(r"FR-\d+", value)
        elif field_lower == "implements edd":
            # Remove markdown formatting, split by comma
            clean = re.sub(r"[_*`]", "", value)
            task["implements_edd"] = [s.strip() for s in clean.split(",") if s.strip()]

    # --- Parse code pointers ---
    # Format: - `ACTION` — `target` — note  (or just `ACTION` — `target`)
    # Lines under **Code pointers:**
    cp_section_match = re.search(
        r"\*\*Code pointers:\*\*\s*\n((?:\s*-\s*.+\n?)+)", body
    )
    if cp_section_match:
        cp_text = cp_section_match.group(1)
        for line in cp_text.splitlines():
            line = line.strip()
            if not line.startswith("-"):
                continue
            line = line.lstrip("- ").strip()
            # Extract action from backtick-wrapped token
            action_match = re.match(r"`([A-Z_]+)`", line)
            if not action_match:
                continue
            action = action_match.group(1)
            rest = line[action_match.end() :].strip().lstrip("—–-").strip()
            # Split target and note by " — "
            parts = re.split(r"\s*[—–]\s*", rest, maxsplit=1)
            target = parts[0].strip().strip("`")
            note = parts[1].strip() if len(parts) > 1 else None
            task["code_pointers"].append(
                {"action": action, "target": target, "note": note}
            )

    # --- Parse description ---
    # Everything under **Description:** heading
    desc_match = re.search(
        r"\*\*Description:\*\*\s*\n(.*?)(?=^---|\Z)", body, re.MULTILINE | re.DOTALL
    )
    if desc_match:
        task["description"] = desc_match.group(1).strip()

    return task


def collect_tasks(parsed: dict) -> list[dict]:
    """Flat list of all tasks."""
    tasks = []
    for phase in parsed.get("phases", []):
        for group in phase.get("groups", []):
            tasks.extend(group.get("tasks", []))
    return tasks


# ---------------------------------------------------------------------------
# Checks
# ---------------------------------------------------------------------------


def check_front_matter(fm: dict) -> list[dict]:
    """Required front-matter fields."""
    issues = []
    for field in ("last_modified_at", "references"):
        if field not in fm:
            issues.append(
                issue(
                    CRITICAL,
                    "front-matter",
                    f"Missing required front-matter field: '{field}'",
                )
            )
    return issues


def check_task_id_format(tasks: list[dict]) -> list[dict]:
    """CRITICAL if any task ID does not match sdd.p{phase}.{group}.{n}."""
    issues = []
    for task in tasks:
        task_id = task["id"]
        if not TASK_ID_RE.match(task_id):
            issues.append(
                issue(
                    CRITICAL,
                    "task-id-format",
                    f"Task ID '{task_id}' is invalid — expected "
                    f"sdd.p{{phase}}.{{group}}.{{n}} (e.g. sdd.p1.be.1). "
                    f"Linear-style TEAM-N IDs (e.g. SEC-1), legacy P1.BE.1 / BE.1 formats, "
                    f"and hyphenated sdd-p1-be-1 IDs are rejected.",
                    task_id=task_id,
                )
            )
    return issues


def check_phase_structure(parsed: dict) -> list[dict]:
    """At least one phase, and at least one group per phase."""
    issues = []
    phases = parsed.get("phases", [])
    if not phases:
        issues.append(
            issue(CRITICAL, "phase-structure", "No Phase sections found in tasks.md")
        )
        return issues
    for phase in phases:
        if not phase.get("groups"):
            issues.append(
                issue(
                    CRITICAL,
                    "phase-structure",
                    f"Phase {phase['id']} ({phase['name']}) has no groups",
                )
            )
    return issues


def check_referential_integrity(tasks: list[dict]) -> list[dict]:
    """All depends_on IDs must exist."""
    issues = []
    known = {t["id"] for t in tasks}
    for task in tasks:
        for dep in task.get("depends_on", []):
            if dep not in known:
                issues.append(
                    issue(
                        CRITICAL,
                        "referential-integrity",
                        f"depends_on references unknown task ID '{dep}'",
                        task_id=task["id"],
                    )
                )
    return issues


def check_cross_unit_dependency(tasks: list[dict]) -> list[dict]:
    """MINOR if task B depends_on task A and they have different deployment units
    but B's description doesn't mention a feature flag — deploy safety may be missing.

    shared-lib and infra units are exempt (no independent deploy / no flag needed).
    """
    issues = []
    EXEMPT_UNITS = {"shared-lib", "infra", None}
    task_map = {t["id"]: t for t in tasks}

    for task in tasks:
        b_unit = task.get("deployment_unit")
        if b_unit in EXEMPT_UNITS:
            continue
        for dep_id in task.get("depends_on", []):
            dep = task_map.get(dep_id)
            if not dep:
                continue
            a_unit = dep.get("deployment_unit")
            if a_unit in EXEMPT_UNITS or a_unit == b_unit:
                continue
            # Cross-unit dependency — check description mentions a feature flag
            desc = task.get("description", "")
            if not re.search(
                r"FeatureToggleSetting|featureToggle|feature.flag|feature_flag",
                desc,
                re.IGNORECASE,
            ):
                issues.append(
                    issue(
                        MINOR,
                        "cross-unit-dependency",
                        f"Task '{task['id']}' ({b_unit}) depends on '{dep_id}' ({a_unit}) across deployment units "
                        f"— ensure new code is gated behind the feature's FeatureToggleSetting (default=false)",
                        task_id=task["id"],
                    )
                )
    return issues


def check_cycles(tasks: list[dict]) -> list[dict]:
    """Detect circular dependencies using graphlib.TopologicalSorter."""
    issues = []
    known = {t["id"] for t in tasks}
    graph = {
        t["id"]: {dep for dep in t.get("depends_on", []) if dep in known} for t in tasks
    }
    try:
        TopologicalSorter(graph).prepare()
    except CycleError as e:
        cycle_nodes = e.args[1] if len(e.args) > 1 else []
        tid = cycle_nodes[0] if cycle_nodes else None
        issues.append(
            issue(
                CRITICAL,
                "cycles",
                f"Circular dependency detected involving task '{tid}'",
                task_id=tid,
            )
        )
    return issues


def check_frd_traceability(parsed: dict) -> list[dict]:
    """Each group must declare at least one FRD FR-XXX in Implements."""
    issues = []
    for phase in parsed.get("phases", []):
        for group in phase.get("groups", []):
            if not group.get("implements_frd"):
                issues.append(
                    issue(
                        MAJOR,
                        "frd-traceability",
                        f"Group '{group['id']}' has no **Implements:** FR-XXX — can't trace to functional requirements",
                    )
                )
    return issues


def check_summary_counts(parsed: dict, tasks: list[dict]) -> list[dict]:
    """Validate summary total_tasks and total_groups if present."""
    issues = []
    summary = parsed.get("summary", {})

    actual_task_count = len(tasks)
    declared_task_count = summary.get("total_tasks")
    if declared_task_count is not None and declared_task_count != actual_task_count:
        issues.append(
            issue(
                MINOR,
                "summary-counts",
                f"Summary total_tasks is {declared_task_count} but {actual_task_count} tasks found",
            )
        )

    actual_group_count = sum(
        len(phase.get("groups", [])) for phase in parsed.get("phases", [])
    )
    declared_group_count = summary.get("total_groups")
    if declared_group_count is not None and declared_group_count != actual_group_count:
        issues.append(
            issue(
                MINOR,
                "summary-counts",
                f"Summary total_groups is {declared_group_count} but {actual_group_count} groups found",
            )
        )

    return issues


def check_task_priority(tasks: list[dict]) -> list[dict]:
    """MAJOR if task missing priority field."""
    issues = []
    valid_priorities = {"P0", "P1", "P2"}
    for task in tasks:
        if not task.get("priority"):
            issues.append(
                issue(
                    MAJOR,
                    "task-priority",
                    f"Task '{task['id']}' has no Priority field (expected P0/P1/P2)",
                    task_id=task["id"],
                )
            )
        elif task["priority"] not in valid_priorities:
            issues.append(
                issue(
                    MAJOR,
                    "task-priority",
                    f"Task '{task['id']}' has invalid Priority '{task['priority']}' (expected P0/P1/P2)",
                    task_id=task["id"],
                )
            )
    return issues


def check_task_implements(tasks: list[dict], parsed: dict) -> list[dict]:
    """MAJOR if task missing Implements FRD or it is empty. Cross-check task frd against group frd."""
    issues = []
    for task in tasks:
        if not task.get("implements_frd"):
            issues.append(
                issue(
                    MAJOR,
                    "task-implements",
                    f"Task '{task['id']}' Implements FRD is empty — must reference at least one FR-XXX",
                    task_id=task["id"],
                )
            )

    # Cross-check: task-level frd should be subset of group-level frd
    for phase in parsed.get("phases", []):
        for group in phase.get("groups", []):
            group_frds = set(group.get("implements_frd", []))
            task_frds = set()
            for task in group.get("tasks", []):
                task_frds.update(task.get("implements_frd", []))
            orphans = task_frds - group_frds
            if orphans:
                issues.append(
                    issue(
                        MINOR,
                        "task-implements",
                        f"Group '{group['id']}' tasks reference {sorted(orphans)} not listed in group **Implements:**",
                    )
                )
    return issues


def check_task_repo(tasks: list[dict]) -> list[dict]:
    """MAJOR if task missing Repo field."""
    issues = []
    for task in tasks:
        if not task.get("repo"):
            issues.append(
                issue(
                    MAJOR,
                    "task-repo",
                    f"Task '{task['id']}' has no Repo field",
                    task_id=task["id"],
                )
            )
    return issues


# Task ID format: sdd.p{phase}.{group_lower}.{seq}
TASK_ID_RE = re.compile(r"^sdd\.p\d+\.[a-z][a-z0-9_]*\.\d+$")

# Proto/endpoint pattern for cross-repo bridge detection
_PROTO_ENDPOINT_RE = re.compile(r"\.proto$|Api\.kt$|Action\.kt$")


def check_task_code_pointers(tasks: list[dict]) -> list[dict]:
    """MAJOR if task missing code_pointers or required action types.

    WEB_API group tasks are exempt from CREATE/MODIFY and TEST requirements —
    they use CALL pointers to invoke tooling, so only PATTERN is required.
    """
    issues = []
    for task in tasks:
        is_web_api = task.get("_group_id") == "WEB_API"

        if not task.get("code_pointers"):
            issues.append(
                issue(
                    MAJOR,
                    "task-code-pointers",
                    f"Task '{task['id']}' has no code pointers",
                    task_id=task["id"],
                )
            )
            continue
        actions = {cp["action"] for cp in task["code_pointers"]}

        if not is_web_api:
            if not (actions & {"CREATE", "MODIFY"}):
                issues.append(
                    issue(
                        MAJOR,
                        "task-code-pointers",
                        f"Task '{task['id']}' has no CREATE or MODIFY code pointer",
                        task_id=task["id"],
                    )
                )
            if "TEST" not in actions:
                issues.append(
                    issue(
                        MAJOR,
                        "task-code-pointers",
                        f"Task '{task['id']}' has no TEST code pointer",
                        task_id=task["id"],
                    )
                )

        if "PATTERN" not in actions:
            issues.append(
                issue(
                    MAJOR,
                    "task-code-pointers",
                    f"Task '{task['id']}' has no PATTERN code pointer (prevents agents from inventing architecture)",
                    task_id=task["id"],
                )
            )
    return issues


def check_cross_repo_bridge(tasks: list[dict]) -> list[dict]:
    """MAJOR when a FE task depends directly on a BE task that CREATEs/MODIFYs protos/endpoints.

    The web-api code-gen pipeline (generateWebApiAll → S3 → yarn nx g web-api) must run
    between BE and FE. This should be represented as a WEB_API bridge task in depends_on.
    """
    issues = []

    # Build map: task_id → bool (does it create/modify proto/endpoint?)
    be_proto_tasks: dict[str, bool] = {}
    for task in tasks:
        if task.get("_group_id") == "WEB_API":
            continue
        for cp in task.get("code_pointers", []):
            if cp.get("action") in {"CREATE", "MODIFY"} and _PROTO_ENDPOINT_RE.search(
                cp.get("target", "")
            ):
                be_proto_tasks[task["id"]] = True
                break

    if not be_proto_tasks:
        return issues

    web_api_ids = {t["id"] for t in tasks if t.get("_group_id") == "WEB_API"}

    for task in tasks:
        if task.get("_group_id") != "FE":
            continue
        for dep in task.get("depends_on", []):
            if dep in be_proto_tasks:
                fe_deps = set(task.get("depends_on", []))
                if not (fe_deps & web_api_ids):
                    issues.append(
                        issue(
                            MAJOR,
                            "cross-repo-bridge",
                            f"Task '{task['id']}' depends directly on '{dep}' which creates/modifies a proto or endpoint. "
                            f"Insert a WEB_API bridge task (generateWebApiAll → yarn nx g web-api) between them.",
                            task_id=task["id"],
                        )
                    )
                    break

    return issues


def check_ac_format(tasks: list[dict]) -> list[dict]:
    """MAJOR if description does not contain AC1: with GIVEN/WHEN/THEN format."""
    issues = []
    for task in tasks:
        desc = task.get("description", "")
        if not re.search(r"AC1:", desc):
            issues.append(
                issue(
                    MAJOR,
                    "ac-format",
                    f"Task '{task['id']}' description missing AC1: acceptance criteria",
                    task_id=task["id"],
                )
            )
            continue
        # Check that at least one AC has GIVEN/WHEN/THEN
        acs = re.findall(r"AC\d+:\s*(.+)", desc)
        has_gwt = any(
            re.search(r"GIVEN\s.+WHEN\s.+THEN\s", ac, re.IGNORECASE) for ac in acs
        )
        if not has_gwt:
            issues.append(
                issue(
                    MAJOR,
                    "ac-format",
                    f"Task '{task['id']}' acceptance criteria do not follow GIVEN/WHEN/THEN format",
                    task_id=task["id"],
                )
            )
    return issues


_TEST_PATH_PATTERNS = [
    r"(?:^|/)tests?/",
    r"__tests__/",
    r"[^/]*_test\.py$",
    r"\.test\.[^/]+$",
    r"\.spec\.[^/]+$",
    r"[^/]*Test\.kt$",
    r"[^/]*Test\.java$",
    r"[^/]*Tests\.swift$",
]


def _is_test_path(target: str) -> bool:
    return any(
        re.search(pattern, target, re.IGNORECASE) for pattern in _TEST_PATH_PATTERNS
    )


def _prod_create_modify_pointers(task: dict) -> list[dict]:
    return [
        cp
        for cp in task.get("code_pointers", [])
        if cp.get("action") in {"CREATE", "MODIFY"}
        and not _is_test_path(cp.get("target", ""))
    ]


def _is_test_harness_setup_task(text: str) -> bool:
    """Carve-out for standalone test harness/infrastructure setup tasks."""
    harness_patterns = [
        r"test harness setup",
        r"test harness infrastructure",
        r"test infrastructure setup",
        r"test harness.*blocks all implementation",
    ]
    return any(re.search(pattern, text, re.IGNORECASE) for pattern in harness_patterns)


def _is_test_only_slice_task(task: dict) -> bool:
    """True when a task has a TEST pointer but no production CREATE/MODIFY."""
    has_test_pointer = any(
        cp.get("action") == "TEST" for cp in task.get("code_pointers", [])
    )
    if not has_test_pointer:
        return False
    create_modify = [
        cp
        for cp in task.get("code_pointers", [])
        if cp.get("action") in {"CREATE", "MODIFY"}
    ]
    if not create_modify:
        return True
    return len(_prod_create_modify_pointers(task)) == 0


def check_tdd_shape(tasks: list[dict]) -> list[dict]:
    """MAJOR if a task violates the spec-fast TDD shape expectations.

    This validator intentionally focuses on common anti-patterns rather than
    requiring one exact phrasing:
    - reject standalone "write tests" style tasks
    - require test-first / verification-first language in the description
      when a task contains a TEST code pointer
    """
    issues = []
    standalone_test_patterns = [
        r"\bwrite tests\b",
        r"\badd tests\b",
        r"\btesting task\b",
        r"\btest implementation\b",
        r"\bunit tests only\b",
    ]

    test_first_patterns = [
        r"failing test",
        r"test-first",
        r"red[- ]green[- ]refactor",
        r"verification first",
        r"write the failing",
    ]

    task_by_id = {task["id"]: task for task in tasks}

    for task in tasks:
        title = task.get("title", "")
        desc = task.get("description", "")
        text = f"{title}\n{desc}"
        has_test_pointer = any(
            cp.get("action") == "TEST" for cp in task.get("code_pointers", [])
        )
        is_standalone_test_bucket = any(
            re.search(pattern, title, re.IGNORECASE)
            for pattern in standalone_test_patterns
        )
        is_harness_setup = _is_test_harness_setup_task(text)

        if is_standalone_test_bucket:
            issues.append(
                issue(
                    MAJOR,
                    "tdd-shape",
                    f"Task '{task['id']}' looks like a standalone test bucket — prefer a vertical slice that pairs the behavior test with minimal implementation",
                    task_id=task["id"],
                )
            )

        if (
            has_test_pointer
            and not is_standalone_test_bucket
            and not is_harness_setup
            and not any(
                re.search(pattern, text, re.IGNORECASE)
                for pattern in test_first_patterns
            )
        ):
            issues.append(
                issue(
                    MAJOR,
                    "tdd-shape",
                    f"Task '{task['id']}' lacks test-first language (for example 'failing test', 'test-first', or 'red-green-refactor') despite having a TEST code pointer",
                    task_id=task["id"],
                )
            )

        if (
            _is_test_only_slice_task(task)
            and not is_standalone_test_bucket
            and not is_harness_setup
        ):
            issues.append(
                issue(
                    MAJOR,
                    "tdd-shape",
                    f"Task '{task['id']}' has a TEST pointer but only test-file CREATE/MODIFY — pair the failing test with minimal production code in the same task (vertical slice)",
                    task_id=task["id"],
                )
            )

    for task in tasks:
        if not _prod_create_modify_pointers(task):
            continue
        for dep_id in task.get("depends_on", []):
            dep = task_by_id.get(dep_id)
            if not dep:
                continue
            dep_text = f"{dep.get('title', '')}\n{dep.get('description', '')}"
            if _is_test_only_slice_task(dep) and not _is_test_harness_setup_task(
                dep_text
            ):
                issues.append(
                    issue(
                        MAJOR,
                        "tdd-shape",
                        f"Task '{task['id']}' depends on '{dep_id}' which is a test-only task — merge the failing test and implementation into one vertical-slice task instead of splitting across PRs",
                        task_id=task["id"],
                    )
                )

    return issues


def check_task_buildability(tasks: list[dict]) -> list[dict]:
    """MAJOR if task descriptions contain placeholder/vague planning language.

    This keeps tasks close to the "writing-plans" bar: an implementer with low
    context should not get stuck on vague instructions or TODO-style filler.
    """
    issues = []
    placeholder_patterns = [
        r"\bTBD\b",
        r"\bTODO\b",
        r"\bFIXME\b",
        r"\bimplement later\b",
        r"\bfill in details\b",
        r"\bsimilar to task\b",
    ]
    vague_patterns = [
        r"add appropriate error handling",
        r"add validation",
        r"handle edge cases",
        r"write tests for the above",
    ]

    for task in tasks:
        desc = task.get("description", "")
        has_placeholder_issue = False

        for pattern in placeholder_patterns:
            if re.search(pattern, desc, re.IGNORECASE):
                issues.append(
                    issue(
                        MAJOR,
                        "task-buildability",
                        f"Task '{task['id']}' contains placeholder text or incomplete planning language",
                        task_id=task["id"],
                    )
                )
                has_placeholder_issue = True
                break

        if not has_placeholder_issue:
            for pattern in vague_patterns:
                if re.search(pattern, desc, re.IGNORECASE):
                    issues.append(
                        issue(
                            MAJOR,
                            "task-buildability",
                            f"Task '{task['id']}' is too vague for execution — replace generic instruction text with specific, buildable guidance",
                            task_id=task["id"],
                        )
                    )
                    break

    return issues


def check_buildability_placeholders(tasks: list[dict]) -> list[dict]:
    """Backward-compatible alias for task buildability validation."""
    return check_task_buildability(tasks)


def _gantt_id_sanitized(task_id: str) -> str:
    """Sanitize a task ID for Mermaid Gantt node identifiers."""
    return task_id.replace(".", "_").replace("-", "_")


def check_gantt_ids(content: str, tasks: list[dict]) -> list[dict]:
    """Validate Mermaid Gantt node IDs: no dots or hyphens, and all after-references resolve."""
    issues = []

    gantt_match = re.search(r"```mermaid\s*\ngantt\b(.*?)```", content, re.DOTALL)
    if not gantt_match:
        return issues

    gantt_body = gantt_match.group(1)

    declared_ids: set[str] = set()
    referenced_ids: set[str] = set()

    def _flag_unsanitized_id(node_id: str, context: str) -> None:
        if "." in node_id or "-" in node_id:
            issues.append(
                issue(
                    CRITICAL,
                    "gantt-sanitized-id",
                    f"Gantt {context} '{node_id}' contains '.' or '-' — Mermaid silently breaks "
                    f"`after` references. Sanitize task IDs for Gantt: replace '-' and '.' with '_' "
                    f"(e.g. '{_gantt_id_sanitized(node_id)}')",
                )
            )

    for line in gantt_body.splitlines():
        line = line.strip()
        if (
            not line
            or line.startswith("title")
            or line.startswith("dateFormat")
            or line.startswith("axisFormat")
            or line.startswith("section")
        ):
            continue

        id_match = re.search(r":([A-Za-z0-9_.-]+)\s*,", line)
        if id_match:
            node_id = id_match.group(1)
            declared_ids.add(node_id)
            _flag_unsanitized_id(node_id, "node ID")

        for after_match in re.finditer(r"after\s+([A-Za-z0-9_.-]+)", line):
            ref_id = after_match.group(1)
            referenced_ids.add(ref_id)
            _flag_unsanitized_id(ref_id, "`after` reference")

    unresolved = referenced_ids - declared_ids
    for ref_id in sorted(unresolved):
        if "." not in ref_id and "-" not in ref_id:
            issues.append(
                issue(
                    MAJOR,
                    "gantt-unresolved-ref",
                    f"Gantt `after` references '{ref_id}' which is not declared as a node ID",
                )
            )

    return issues


def check_frd_coverage(parsed: dict, frd_path: str = None) -> list[dict]:
    """Optional: check that all FR-XXX IDs in the FRD have at least one implementing group."""
    issues = []

    # Collect all FR-XXX IDs covered by groups AND tasks
    covered = set()
    for phase in parsed.get("phases", []):
        for group in phase.get("groups", []):
            covered.update(group.get("implements_frd", []))
            for task in group.get("tasks", []):
                covered.update(task.get("implements_frd", []))

    if frd_path:
        try:
            with open(frd_path) as f:
                content = f.read()
        except OSError as e:
            issues.append(issue(MINOR, "frd-coverage", f"Could not read FRD: {e}"))
            return issues

        frd_ids = set(re.findall(r"FR-\d+", content))
        if not frd_ids:
            return issues

        for fr in sorted(frd_ids - covered):
            issues.append(
                issue(
                    MAJOR,
                    "frd-coverage",
                    f"{fr} appears in FRD but has no implementing group",
                )
            )

    return issues


# ---------------------------------------------------------------------------
# Report formatting
# ---------------------------------------------------------------------------

ICONS = {CRITICAL: "CRITICAL", MAJOR: "WARNING", MINOR: "INFO"}
ORDER = {CRITICAL: 0, MAJOR: 1, MINOR: 2}


def format_text(all_issues: list[dict]) -> str:
    if not all_issues:
        return "All checks passed — tasks.md is valid.\n"

    by_severity = defaultdict(list)
    for iss in all_issues:
        by_severity[iss["severity"]].append(iss)

    lines = []
    for severity in (CRITICAL, MAJOR, MINOR):
        group = by_severity.get(severity, [])
        if not group:
            continue
        lines.append(f"\n{severity.upper()} ({len(group)}):")
        for iss in group:
            loc = f" [{iss['task_id']}]" if iss.get("task_id") else ""
            lines.append(f"  [{iss['check']}]{loc} {iss['message']}")

    totals = [
        f"{s.upper()}: {len(by_severity[s])}"
        for s in (CRITICAL, MAJOR, MINOR)
        if by_severity.get(s)
    ]
    lines.insert(0, "tasks.md validation: " + "  ".join(totals))
    return "\n".join(lines) + "\n"


# ---------------------------------------------------------------------------
# Entry point
# ---------------------------------------------------------------------------


def main():
    args = parse_args()

    if not Path(args.input).is_file():
        print(f"Error: File not found: {args.input}", file=sys.stderr)
        sys.exit(2)

    try:
        parsed = parse_tasks_md(args.input)
    except OSError as e:
        print(f"Error: Cannot read {args.input}: {e}", file=sys.stderr)
        sys.exit(2)

    all_issues = []

    all_issues.extend(check_front_matter(parsed["front_matter"]))
    all_issues.extend(check_phase_structure(parsed))

    tasks = collect_tasks(parsed)
    all_issues.extend(check_task_id_format(tasks))
    all_issues.extend(check_referential_integrity(tasks))
    all_issues.extend(check_cycles(tasks))
    all_issues.extend(check_cross_unit_dependency(tasks))
    all_issues.extend(check_frd_traceability(parsed))
    all_issues.extend(check_summary_counts(parsed, tasks))
    all_issues.extend(check_task_priority(tasks))
    all_issues.extend(check_task_implements(tasks, parsed))
    all_issues.extend(check_task_repo(tasks))
    all_issues.extend(check_task_code_pointers(tasks))
    all_issues.extend(check_cross_repo_bridge(tasks))
    all_issues.extend(check_ac_format(tasks))
    all_issues.extend(check_tdd_shape(tasks))
    all_issues.extend(check_task_buildability(tasks))

    with open(args.input, "r") as f:
        raw_content = f.read()
    all_issues.extend(check_gantt_ids(raw_content, tasks))

    if args.frd:
        all_issues.extend(check_frd_coverage(parsed, frd_path=args.frd))

    if args.json:
        print(json.dumps(all_issues, indent=2))
    else:
        print(format_text(all_issues))

    critical = sum(1 for i in all_issues if i["severity"] == CRITICAL)
    major = sum(1 for i in all_issues if i["severity"] == MAJOR)

    if critical > 0:
        sys.exit(2)
    elif major > 0:
        sys.exit(1)
    else:
        sys.exit(0)


if __name__ == "__main__":
    main()
