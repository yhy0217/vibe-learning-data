#!/usr/bin/env python3
"""
_parse_tasks_lib.py — Shared tasks.md parser for spec-apply scripts

Provides extract_front_matter, _parse_task_block, and parse_tasks_md.
Imported by parse-tasks.py and create-initial-execution-state.py.

Dependencies: stdlib only (re)
"""

import re


def extract_front_matter(content: str) -> tuple[dict, str]:
    """Extract YAML front-matter between --- delimiters.

    Returns (front_matter_dict, rest_of_content).
    """
    fm = {}
    rest = content

    match = re.match(r"^---\s*\n(.*?)\n---\s*\n", content, re.DOTALL)
    if match:
        fm_text = match.group(1)
        rest = content[match.end() :]
        for line in fm_text.splitlines():
            kv = re.match(r"^(\w+):\s*(.*)$", line.strip())
            if kv:
                key, val = kv.group(1), kv.group(2).strip().strip('"').strip("'")
                try:
                    fm[key] = int(val)
                    continue
                except ValueError:
                    pass
                fm[key] = val

    return fm, rest


def _parse_task_block(
    task_id: str, task_title: str, body: str, phase_id: int, group_id: str
) -> dict:
    """Parse a single task block into a structured dict."""
    task = {
        "id": task_id,
        "title": task_title,
        "priority": "P1",  # default
        "repo": "",
        "deployment_unit": "",
        "depends_on": [],
        "code_pointers": [],
        "description": "",
        "_phase_id": phase_id,
        "_group_id": group_id,
    }

    # Parse table rows: | Field | Value |
    table_rows = re.findall(r"^\|\s*(.+?)\s*\|\s*(.+?)\s*\|$", body, re.MULTILINE)
    for field, value in table_rows:
        field_lower = field.strip().lower()
        value = value.strip()
        if field_lower == "priority":
            task["priority"] = value
        elif field_lower == "repo":
            task["repo"] = value
        elif field_lower == "deployment unit":
            task["deployment_unit"] = value
        elif field_lower == "depends on":
            if value and value not in ("_(none)_", "(none)", "none", ""):
                deps = [d.strip() for d in value.split(",") if d.strip()]
                task["depends_on"] = deps

    # Parse code pointers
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
            action_match = re.match(r"`([A-Z_]+)`", line)
            if not action_match:
                continue
            action = action_match.group(1)
            rest_line = line[action_match.end() :].strip().lstrip("—–-").strip()
            parts = re.split(r"\s*[—–]\s*", rest_line, maxsplit=1)
            target = parts[0].strip().strip("`")
            note = parts[1].strip() if len(parts) > 1 else None
            task["code_pointers"].append(
                {"action": action, "target": target, "note": note}
            )

    # Parse description (everything under **Description:**)
    desc_match = re.search(
        r"\*\*Description:\*\*\s*\n(.*?)(?=^---|\Z)", body, re.MULTILINE | re.DOTALL
    )
    if desc_match:
        task["description"] = desc_match.group(1).strip()

    return task


def parse_tasks_md(path: str) -> dict:
    """Parse tasks.md into a structured dict with phases → groups → tasks.

    Returns:
        {
            "front_matter": {...},
            "phases": [
                {
                    "id": 1,
                    "name": "...",
                    "groups": [
                        {
                            "id": "DB",
                            "name": "...",
                            "tasks": [
                                {
                                    "id": "sdd.p1.db.1",
                                    "title": "...",
                                    "priority": "P0",
                                    "repo": "...",
                                    "depends_on": [],
                                    "code_pointers": [...],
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

    result = {"front_matter": front_matter, "phases": []}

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

            group = {"id": group_id, "name": group_name, "tasks": []}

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
