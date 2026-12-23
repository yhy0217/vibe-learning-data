"""Serialize tasks.md from a flat task map (parse-tasks.py shape)."""

from __future__ import annotations

import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

_SPEC_APPLY_SCRIPTS = (
    Path(__file__).resolve().parent.parent.parent / "spec-apply" / "scripts"
)
if str(_SPEC_APPLY_SCRIPTS) not in sys.path:
    sys.path.insert(0, str(_SPEC_APPLY_SCRIPTS))

from _parse_tasks_lib import extract_front_matter, parse_tasks_md  # noqa: E402


def _fmt_depends(val: list[str]) -> str:
    if not val:
        return "_(none)_"
    return ", ".join(val)


def _fmt_code_pointers(cps: list[dict]) -> str:
    lines = []
    for cp in cps:
        action = cp.get("action", "CREATE")
        target = cp.get("target", "")
        note = cp.get("note")
        line = f"- `{action}` — `{target}`"
        if note:
            line += f" — {note}"
        lines.append(line)
    return "\n".join(lines) if lines else "- _(none)_"


def _emit_task_block(task_id: str, t: dict[str, Any]) -> str:
    title = t.get("title", "")
    priority = t.get("priority", "P1")
    repo = t.get("repo", "")
    dep = _fmt_depends(list(t.get("depends_on") or []))
    du = t.get("deployment_unit", "")
    cps = t.get("code_pointers") or []
    desc = (t.get("description") or "").strip()

    table = [
        "| Field           | Value                            |",
        "| --------------- | ---------------------------------- |",
        f"| Priority        | {priority}                                 |",
    ]
    if repo:
        table.append(f"| Repo            | `{repo}` |")
    else:
        table.append("| Repo            |                                    |")
    table.append(f"| Depends on      | {dep}                            |")
    if du:
        table.append(f"| Deployment unit | {du}                             |")

    lines = [
        f"#### Task {task_id}: {title}",
        "",
        *table,
        "",
        "**Code pointers:**",
        "",
        _fmt_code_pointers(cps) if isinstance(cps, list) else "",
        "",
        "**Description:**",
        "",
        desc if desc else "_(TBD)_",
        "",
    ]
    return "\n".join(lines)


def serialize_tasks_md(
    original_tasks_md_path: str,
    flat_tasks: dict[str, dict[str, Any]],
) -> str:
    """Rebuild tasks.md from flat task map, preserving the preamble before the first ## Phase."""
    with open(original_tasks_md_path, encoding="utf-8") as f:
        raw = f.read()

    fm, body = extract_front_matter(raw)
    fm = dict(fm)
    fm["last_modified_at"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    fm_lines = ["---"]
    for k, v in fm.items():
        if isinstance(v, list):
            fm_lines.append(f"{k}:")
            for item in v:
                fm_lines.append(f"  - {item}")
        else:
            fm_lines.append(f"{k}: {v}")
    fm_lines.append("---")

    phase_match = re.search(r"^## Phase \d+:", body, re.MULTILINE)
    if phase_match:
        preamble = body[: phase_match.start()].rstrip() + "\n\n"
    else:
        preamble = body.rstrip() + "\n\n"

    parsed = parse_tasks_md(original_tasks_md_path)
    phase_names: dict = {}
    group_names: dict = {}
    for ph in parsed.get("phases", []):
        pid = ph.get("id")
        phase_names[pid] = ph.get("name", f"Phase {pid}")
        for g in ph.get("groups", []):
            gid = g.get("id")
            group_names[(pid, gid)] = g.get("name", str(gid))

    keys_seen: set[tuple] = set()
    for _tid, t in flat_tasks.items():
        pid = t.get("phase_id", 1)
        gid = t.get("group_id", "GEN")
        keys_seen.add((pid, gid))

    ordered_pairs: list[tuple] = []
    for ph in parsed.get("phases", []):
        pid = ph.get("id")
        for g in ph.get("groups", []):
            gid = g.get("id")
            pair = (pid, gid)
            if pair in keys_seen and pair not in ordered_pairs:
                ordered_pairs.append(pair)
    for pair in sorted(keys_seen, key=lambda x: (str(x[0]), str(x[1]))):
        if pair not in ordered_pairs:
            ordered_pairs.append(pair)

    original_order: dict[tuple, list[str]] = {}
    for ph in parsed.get("phases", []):
        pid = ph.get("id")
        for g in ph.get("groups", []):
            gid = g.get("id")
            original_order[(pid, gid)] = [x.get("id") for x in g.get("tasks", [])]

    def task_order(pair: tuple) -> list[str]:
        pid, gid = pair
        want = set(
            tid
            for tid, t in flat_tasks.items()
            if t.get("phase_id", 1) == pid and t.get("group_id", "GEN") == gid
        )
        out: list[str] = []
        for tid in original_order.get(pair, []):
            if tid in want:
                out.append(tid)
        for tid in sorted(want):
            if tid not in out:
                out.append(tid)
        return out

    parts: list[str] = ["\n".join(fm_lines), "", preamble]
    phases_emitted: set = set()

    for pid, gid in ordered_pairs:
        if pid not in phases_emitted:
            pname = phase_names.get(pid, f"Phase {pid}")
            parts.append(f"## Phase {pid}: {pname}")
            parts.append("")
            phases_emitted.add(pid)
        gname = group_names.get((pid, gid), str(gid))
        parts.append(f"### Group: {gid} — {gname}")
        parts.append("")
        parts.append("**Implements:** _(plan update)_")
        parts.append("")
        for tid in task_order((pid, gid)):
            if tid in flat_tasks:
                parts.append(_emit_task_block(tid, flat_tasks[tid]))
                parts.append("---")
                parts.append("")

    return "\n".join(parts).rstrip() + "\n"
