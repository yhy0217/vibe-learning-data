"""Shared proposal validation and application logic for spec-plan-update."""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from typing import Any


@dataclass
class ValidationError(Exception):
    message: str

    def __str__(self) -> str:  # pragma: no cover - trivial
        return self.message


_NON_ASCII_REPLACEMENTS: list[tuple[str, str]] = [
    ("\u2192", "->"),  # →
    ("\u2190", "<-"),  # ←
    ("\u2018", "'"),  # '
    ("\u2019", "'"),  # '
    ("\u201c", '"'),  # "
    ("\u201d", '"'),  # "
    ("\u2014", "--"),  # —
    ("\u2013", "-"),  # –
    ("\u2026", "..."),  # …
    ("\u00b7", "*"),  # ·
]


def sanitize_for_cli(text: str) -> str:
    """Replace non-ASCII characters that the Orca gRPC transport rejects."""
    for char, replacement in _NON_ASCII_REPLACEMENTS:
        text = text.replace(char, replacement)
    return text.encode("ascii", errors="replace").decode("ascii")


def partition_by_status(state: dict) -> dict[str, list[str]]:
    """Partition task IDs from execution-state by mutability rules."""
    tasks = state.get("tasks", {})
    frozen: list[str] = []
    replaceable: list[str] = []
    mutable: list[str] = []
    other: list[str] = []

    for tid, rec in tasks.items():
        st = rec.get("status", "pending")
        if st == "completed":
            frozen.append(tid)
        elif st in ("in_progress", "failed"):
            replaceable.append(tid)
        elif st == "pending":
            mutable.append(tid)
        else:
            other.append(tid)

    return {
        "frozen": sorted(frozen),
        "replaceable": sorted(replaceable),
        "mutable": sorted(mutable),
        "other": sorted(other),
    }


def _slugify(value: str) -> str:
    """Mirror Orca's slugify(): lowercase, collapse non-alphanumeric runs to dashes.

    Identical to `slugify()` in Orca's `convert_handoff_to_plan.py` so SDD-side
    slugs match Orca-side task ids for surgical mutations.
    """
    slug = re.sub(r"[^a-z0-9]+", "-", value.lower()).strip("-")
    return slug or "x"


def task_id_to_orca_slug(task_id: str) -> str:
    """Translate an SDD task ID to its Orca-side Plan task slug.

    Mirrors `task_id()` in Orca's `convert_handoff_to_plan.py` — it slugifies
    the SDD task id directly. Examples:
        P1.DB.1      -> p1-db-1
        P2.WEB_API.3 -> p2-web-api-3
    """
    return _slugify(task_id)


# Map SDD priority strings ("P0"/"P1"/"P2") to Orca's integer priorities, mirroring
# `PRIORITY_MAP` in Orca's `convert_handoff_to_plan.py`.
_PRIORITY_MAP: dict[str, int] = {"P0": 0, "P1": 1, "P2": 2}


def _priority_to_int(priority: Any) -> int:
    """Coerce an SDD priority string to the int Orca expects (default 0)."""
    if isinstance(priority, int):
        return priority
    if isinstance(priority, str):
        return _PRIORITY_MAP.get(priority.upper(), 0)
    return 0


def _orca_group_id(phase_id: Any, group_id: str) -> str:
    """Compose the Orca-side TaskGroup slug for a phase+group pair.

    Matches `group_id()` in Orca's `convert_handoff_to_plan.py`:
        group-{slugified phase_id}-{slugified group_id}
    """
    phase_slug = _slugify(str(phase_id))
    group_slug = _slugify(group_id)
    return f"group-{phase_slug}-{group_slug}"


def _edit_fields_for_modify(
    task_id: str,
    fields: dict[str, Any],
    *,
    replacement_map: dict[str, str],
) -> dict[str, Any]:
    """Translate an SDD modify entry's `fields` dict into Orca `task edit` kwargs.

    Filters to fields the Orca CLI accepts (`title`, `description`, `repo`,
    `depends_on`) and slugifies dependency IDs. Dropped fields (priority,
    code_pointers, deployment_unit) are SDD-local — they live in tasks.md and
    don't have a 1:1 Orca CLI target.
    """
    out: dict[str, Any] = {}
    if "title" in fields:
        out["title"] = sanitize_for_cli(fields["title"])
    if "description" in fields:
        out["description"] = sanitize_for_cli(fields["description"])
    if "repo" in fields:
        out["repo"] = fields["repo"]
    if "depends_on" in fields:
        rewired = rewire_depends_on(list(fields["depends_on"]), replacement_map)
        out["depends_on"] = [task_id_to_orca_slug(d) for d in rewired]
    return out


def _new_task_mutation(
    *,
    task_id: str,
    plan_id: str,
    record: dict[str, Any],
    replacement_map: dict[str, str],
    group_map: dict[str, dict[str, Any]] | None = None,
    replaces_task_id: str | None = None,
) -> dict[str, Any]:
    """Build a single 'add' mutation entry for a new SDD task."""
    deps_local = rewire_depends_on(
        list(record.get("depends_on") or []), replacement_map
    )
    mutation: dict[str, Any] = {
        "action": "add",
        "task_id": task_id,
        "slug": task_id_to_orca_slug(task_id),
        "plan_id": plan_id,
        "title": sanitize_for_cli(record.get("title", "") or ""),
        "description": sanitize_for_cli(record.get("description", "") or ""),
        "depends_on_slugs": [task_id_to_orca_slug(d) for d in deps_local],
        "depends_on_sdd_ids": deps_local,
        "repo": record.get("repo", "") or "",
        "priority": _priority_to_int(record.get("priority", "P1")),
        "phase_id": record.get("phase_id"),
        "group_id_sdd": record.get("group_id", "") or "",
        "orca_group_id": _orca_group_id(
            record.get("phase_id"), record.get("group_id", "") or ""
        ),
    }
    if replaces_task_id is not None:
        mutation["replaces_task_id"] = replaces_task_id
        mutation["replaces_slug"] = task_id_to_orca_slug(replaces_task_id)
    group_key = f"{record.get('phase_id')}:{record.get('group_id', '') or ''}"
    group = (group_map or {}).get(group_key)
    if isinstance(group, dict):
        mutation["group"] = {
            "id": group.get("id", "") or "",
            "name": group.get("name", "") or "",
            "phase_id": group.get("phase_id"),
        }
    return mutation


def build_orca_mutations(
    sdd_proposal: dict,
    *,
    plan_id: str,
    task_map_after: dict[str, dict[str, Any]] | None = None,
    group_map: dict[str, dict[str, Any]] | None = None,
) -> dict[str, Any]:
    """Translate a validated SDD proposal into a flat Orca mutation list.

    Replaces the deleted `convert_handoff_to_milestone.py --for-replace` flow.
    The output is consumed by SKILL.md Step 6's Orca branch, which executes
    each mutation via `faire orca --agent task edit/delete` or
    `faire orca --agent add` to keep Orca in sync surgically. Completed tasks
    are never touched.

    Mutation actions (in apply order):
      * `edit`   — for each SDD `modify` entry. `fields` is filtered to the
                   Orca CLI's accepted flags (title, description, repo,
                   depends_on as slugs). Other fields stay local to tasks.md.
      * `delete` — for each SDD `remove` entry, plus the *old* side of each
                   `replace` entry. Carries `reason` for the audit trail.
      * `add`    — for each SDD `add` entry, plus the *new* side of each
                   `replace` entry (with `replaces_task_id` / `replaces_slug`
                   set for traceability).

    Each mutation includes both the SDD `task_id` and the Orca-side `slug`
    so callers can reference whichever they need. Dependency lists are
    emitted as both `depends_on_sdd_ids` and `depends_on_slugs`.

    `task_map_after`, when provided, is the post-apply task map produced by
    `apply_proposal_to_task_map()`. It supplies the latest field values for
    add/replace entries — useful when the SDD proposal omits a field that
    later got resolved via merge. When omitted, the function falls back to
    the raw proposal fields.
    `group_map`, when provided, supplies SDD group metadata for add/replace
    entries so new remote groups can be registered without losing names.
    """
    changes = sdd_proposal.get("changes") or {}
    modify_list = changes.get("modify") or []
    remove_list = changes.get("remove") or []
    add_list = changes.get("add") or []
    replace_list = changes.get("replace") or []

    replacement_map = _build_replacement_map(changes)
    post_apply = task_map_after or {}

    mutations: list[dict[str, Any]] = []

    for m in modify_list:
        if not isinstance(m, dict):
            continue
        tid = m.get("task_id")
        if not isinstance(tid, str):
            continue
        fields = m.get("fields") or {}
        if not isinstance(fields, dict):
            continue
        edit_fields = _edit_fields_for_modify(
            tid, fields, replacement_map=replacement_map
        )
        if not edit_fields:
            continue
        mutations.append(
            {
                "action": "edit",
                "task_id": tid,
                "slug": task_id_to_orca_slug(tid),
                "fields": edit_fields,
            }
        )

    for r in remove_list:
        if not isinstance(r, dict):
            continue
        tid = r.get("task_id")
        if not isinstance(tid, str):
            continue
        mutations.append(
            {
                "action": "delete",
                "task_id": tid,
                "slug": task_id_to_orca_slug(tid),
                "reason": r.get("reason", "") or "",
            }
        )

    for r in replace_list:
        if not isinstance(r, dict):
            continue
        old = r.get("old_task_id")
        new_id = r.get("new_task_id")
        new_task = r.get("new_task") or {}
        if not isinstance(old, str) or not isinstance(new_id, str):
            continue
        # Old side: delete with audit reason.
        mutations.append(
            {
                "action": "delete",
                "task_id": old,
                "slug": task_id_to_orca_slug(old),
                "reason": r.get("reason", "") or "",
                "replaced_by": new_id,
            }
        )
        # New side: prefer the post-apply record (richer) when available.
        record = post_apply.get(new_id, new_task)
        mutations.append(
            _new_task_mutation(
                task_id=new_id,
                plan_id=plan_id,
                record=record,
                replacement_map=replacement_map,
                group_map=group_map,
                replaces_task_id=old,
            )
        )

    for a in add_list:
        if not isinstance(a, dict):
            continue
        tid = a.get("task_id")
        if not isinstance(tid, str):
            continue
        record = post_apply.get(tid, a)
        mutations.append(
            _new_task_mutation(
                task_id=tid,
                plan_id=plan_id,
                record=record,
                replacement_map=replacement_map,
                group_map=group_map,
            )
        )

    return {"plan_id": plan_id, "mutations": mutations}


def _build_replacement_map(changes: dict) -> dict[str, str]:
    """old_task_id -> new_task_id from replace entries."""
    out: dict[str, str] = {}
    for r in changes.get("replace", []) or []:
        old = r.get("old_task_id")
        new = r.get("new_task_id")
        if isinstance(old, str) and isinstance(new, str):
            out[old] = new
    return out


def rewire_depends_on(deps: list[str], replacement_map: dict[str, str]) -> list[str]:
    return [replacement_map.get(d, d) for d in deps]


def validate_proposal(
    proposal: dict,
    state: dict,
    task_ids_in_md: set[str],
) -> None:
    """Raise ValidationError if proposal is inconsistent with state and tasks.md."""
    if not isinstance(proposal, dict):
        raise ValidationError("proposal must be a JSON object")

    changes = proposal.get("changes")
    if not isinstance(changes, dict):
        raise ValidationError("proposal.changes must be an object")

    partition = partition_by_status(state)
    frozen = set(partition["frozen"])
    replaceable = set(partition["replaceable"])
    mutable = set(partition["mutable"])

    frozen_decl = set(proposal.get("frozen_task_ids") or [])
    repl_decl = set(proposal.get("replaceable_task_ids") or [])

    if frozen_decl != frozen:
        raise ValidationError(
            f"frozen_task_ids must match completed tasks in state (expected {sorted(frozen)}, got {sorted(frozen_decl)})"
        )
    if repl_decl != replaceable:
        raise ValidationError(
            f"replaceable_task_ids must match in_progress/failed tasks in state (expected {sorted(replaceable)}, got {sorted(repl_decl)})"
        )

    keep = set(changes.get("keep") or [])
    add_list = changes.get("add") or []
    modify_list = changes.get("modify") or []
    remove_list = changes.get("remove") or []
    replace_list = changes.get("replace") or []

    if not isinstance(add_list, list):
        raise ValidationError("changes.add must be an array")
    if not isinstance(modify_list, list):
        raise ValidationError("changes.modify must be an array")
    if not isinstance(remove_list, list):
        raise ValidationError("changes.remove must be an array")
    if not isinstance(replace_list, list):
        raise ValidationError("changes.replace must be an array")

    # Every non-other task must appear exactly once across keep/modify/remove/replace (add are new)
    covered: set[str] = set()
    for tid in keep:
        covered.add(tid)
    for m in modify_list:
        tid = m.get("task_id")
        if not isinstance(tid, str):
            raise ValidationError("modify entry missing task_id")
        covered.add(tid)
    for r in remove_list:
        tid = r.get("task_id")
        if not isinstance(tid, str):
            raise ValidationError("remove entry missing task_id")
        covered.add(tid)
    for r in replace_list:
        old = r.get("old_task_id")
        if not isinstance(old, str):
            raise ValidationError("replace entry missing old_task_id")
        covered.add(old)

    other = set(partition["other"])
    expected_ids = frozen | replaceable | mutable | other
    if covered != expected_ids:
        raise ValidationError(
            f"keep/modify/remove/replace must cover exactly all state tasks (expected {sorted(expected_ids)}, got {sorted(covered)})"
        )

    for tid in keep:
        if tid not in expected_ids:
            raise ValidationError(f"keep references unknown task {tid}")

    for m in modify_list:
        tid = m["task_id"]
        if tid not in mutable:
            raise ValidationError(f"cannot modify non-pending task {tid}")
        fields = m.get("fields")
        if not isinstance(fields, dict):
            raise ValidationError(f"modify.fields for {tid} must be an object")

    for r in remove_list:
        tid = r["task_id"]
        if tid not in mutable:
            raise ValidationError(f"cannot remove non-pending task {tid}")
        if not isinstance(r.get("reason"), str) or not r["reason"].strip():
            raise ValidationError(f"remove for {tid} must include non-empty reason")

    new_ids_from_add: set[str] = set()
    for a in add_list:
        tid = a.get("task_id")
        if not isinstance(tid, str):
            raise ValidationError("add entry missing task_id")
        if tid in task_ids_in_md:
            raise ValidationError(f"add task_id {tid} already exists in tasks.md")
        if tid in new_ids_from_add:
            raise ValidationError(f"duplicate add task_id {tid}")
        new_ids_from_add.add(tid)

    replacement_map = _build_replacement_map(changes)
    for old, new in replacement_map.items():
        if old == new:
            raise ValidationError("replace old_task_id and new_task_id must differ")

    for r in replace_list:
        old = r["old_task_id"]
        new = r["new_task_id"]
        if old not in replaceable:
            raise ValidationError(
                f"replace old_task_id {old} is not in_progress/failed"
            )
        nt = r.get("new_task")
        if not isinstance(nt, dict):
            raise ValidationError(f"replace.new_task for {old} must be an object")
        if not isinstance(r.get("reason"), str) or not r["reason"].strip():
            raise ValidationError(f"replace for {old} must include non-empty reason")
        if new in task_ids_in_md:
            raise ValidationError(f"new_task_id {new} already exists in tasks.md")
        if new in new_ids_from_add:
            raise ValidationError(f"new_task_id {new} duplicates an add task_id")
        new_ids_from_add.add(new)

    # Unique new IDs across add + replace
    all_new = set()
    for a in add_list:
        all_new.add(a["task_id"])
    for r in replace_list:
        all_new.add(r["new_task_id"])
    if len(all_new) != len(add_list) + len(replace_list):
        raise ValidationError("new task IDs from add/replace must be globally unique")

    # Other-status tasks (e.g. cancelled) must appear in keep only
    for tid in other:
        if tid not in keep:
            raise ValidationError(
                f"task {tid} has a terminal/other status; it must appear in keep only"
            )


def validate_proposal_with_deps(
    proposal: dict,
    state: dict,
    task_ids_in_md: set[str],
    task_deps_current: dict[str, list[str]],
) -> dict[str, list[str]]:
    """Full validation including DAG after rewiring. Returns final depends_on map for all tasks in the new plan."""
    validate_proposal(proposal, state, task_ids_in_md)

    changes = proposal["changes"]
    replace_list = changes.get("replace") or []
    remove_list = changes.get("remove") or []
    modify_list = changes.get("modify") or []
    add_list = changes.get("add") or []

    replacement_map = _build_replacement_map(changes)
    removed = {r["task_id"] for r in remove_list}

    # Start with current deps, drop removed tasks
    final_deps: dict[str, list[str]] = {}
    for tid, deps in task_deps_current.items():
        if tid in removed:
            continue
        if tid in replacement_map:
            continue
        new_deps = [d for d in deps if d not in removed]
        new_deps = rewire_depends_on(new_deps, replacement_map)
        final_deps[tid] = new_deps

    for m in modify_list:
        tid = m["task_id"]
        fields = m.get("fields") or {}
        base = list(final_deps.get(tid, task_deps_current.get(tid, [])))
        if "depends_on" in fields:
            base = list(fields["depends_on"])
        base = [d for d in base if d not in removed]
        base = rewire_depends_on(base, replacement_map)
        final_deps[tid] = base

    for r in replace_list:
        new_id = r["new_task_id"]
        nt = r["new_task"]
        deps = list(nt.get("depends_on") or [])
        deps = [d for d in deps if d not in removed]
        deps = rewire_depends_on(deps, replacement_map)
        final_deps[new_id] = deps

    for a in add_list:
        tid = a["task_id"]
        deps = list(a.get("depends_on") or [])
        deps = [d for d in deps if d not in removed]
        deps = rewire_depends_on(deps, replacement_map)
        final_deps[tid] = deps

    # All task IDs in final graph
    all_tasks = set(final_deps.keys())

    # Check references
    for tid, deps in final_deps.items():
        for d in deps:
            if d not in all_tasks:
                raise ValidationError(
                    f"task {tid} depends on unknown task {d} after rewiring"
                )

    # Cycle check
    if _has_cycle(all_tasks, final_deps):
        raise ValidationError("task graph has a cycle after applying proposal")

    return final_deps


def _has_cycle(nodes: set[str], deps: dict[str, list[str]]) -> bool:
    """Directed cycle detection (edges: task -> dependency, matching spec-apply DAG direction)."""
    GRAY, BLACK = 1, 2
    color: dict[str, int] = {}

    def visit(u: str) -> bool:
        color[u] = GRAY
        for v in deps.get(u, []):
            if v not in nodes:
                continue
            c = color.get(v, 0)
            if c == GRAY:
                return True
            if c == BLACK:
                continue
            if visit(v):
                return True
        color[u] = BLACK
        return False

    for n in nodes:
        if color.get(n, 0) == 0:
            if visit(n):
                return True
    return False


@dataclass
class ApplyResult:
    task_map_flat: dict[str, dict[str, Any]]
    jira_actions: list[dict[str, Any]] = field(default_factory=list)
    state_merge: dict[str, dict[str, Any]] = field(default_factory=dict)
    removed_task_ids: list[str] = field(default_factory=list)
    replaced_pairs: list[tuple[str, str]] = field(default_factory=list)


def _full_pending_task_record(
    *,
    title: str,
    priority: str,
    depends_on: list[str],
    repo: str,
    now: str,
    replaces_task_id: str | None = None,
) -> dict[str, Any]:
    """Minimal schema-valid task_record for new pending tasks (merge-state-tasks)."""
    rec: dict[str, Any] = {
        "title": title,
        "priority": priority,
        "status": "pending",
        "jira_key": None,
        "jira_ticket_url": None,
        "depends_on": depends_on,
        "repo": repo,
        "samurai_request_token": None,
        "dispatched_at": None,
        "completed_at": None,
        "last_synced_at": now,
        "cancelled_reason": None,
        "cancelled_at": None,
        "pr_urls": [],
        "jira_comments_synced_at": None,
        "branch_name": None,
        "pull_number": None,
        "deviation": None,
        "replaced_by": None,
        "replaced_at": None,
        "replaced_reason": None,
        "replaces_task_id": replaces_task_id,
    }
    return rec


def apply_proposal_to_task_map(
    proposal: dict,
    task_map_flat: dict[str, dict[str, Any]],
    state: dict,
) -> ApplyResult:
    """Mutate a flat task_map (parse-tasks shape) according to a validated proposal."""
    changes = proposal["changes"]
    remove_list = changes.get("remove") or []
    modify_list = changes.get("modify") or []
    add_list = changes.get("add") or []
    replace_list = changes.get("replace") or []

    out = {k: dict(v) for k, v in task_map_flat.items()}
    replacement_map = _build_replacement_map(changes)
    removed_ids = {r["task_id"] for r in remove_list}

    for tid in removed_ids:
        out.pop(tid, None)

    _ALLOWED_MODIFY = frozenset(
        {
            "title",
            "priority",
            "repo",
            "deployment_unit",
            "depends_on",
            "code_pointers",
            "description",
        }
    )

    for m in modify_list:
        tid = m["task_id"]
        fields = m.get("fields") or {}
        if tid not in out:
            raise ValidationError(f"modify targets missing task {tid}")
        for k, v in fields.items():
            if k not in _ALLOWED_MODIFY:
                continue
            out[tid][k] = v
        if "depends_on" in fields:
            out[tid]["depends_on"] = rewire_depends_on(
                list(fields["depends_on"]), replacement_map
            )

    for r in replace_list:
        old = r["old_task_id"]
        new_id = r["new_task_id"]
        nt = r["new_task"]
        old_meta = out.pop(old, None)
        phase_id = (old_meta or {}).get("phase_id", 1)
        group_id = (old_meta or {}).get("group_id", "GEN")

        new_task = {
            "title": nt.get("title", ""),
            "priority": nt.get("priority", "P1"),
            "repo": nt.get("repo", ""),
            "deployment_unit": nt.get("deployment_unit", ""),
            "depends_on": rewire_depends_on(
                list(nt.get("depends_on") or []), replacement_map
            ),
            "code_pointers": nt.get("code_pointers") or [],
            "description": nt.get("description", ""),
            "phase_id": nt.get("phase_id", phase_id),
            "group_id": nt.get("group_id", group_id),
        }
        if (old_meta or {}).get("bridge_task_type") is not None:
            new_task["bridge_task_type"] = old_meta["bridge_task_type"]
        elif nt.get("bridge_task_type") is not None:
            new_task["bridge_task_type"] = nt["bridge_task_type"]
        else:
            gid = new_task["group_id"]
            if isinstance(gid, str) and gid in ("WEB_API", "BF", "RPC_CONFIG"):
                new_task["bridge_task_type"] = gid
        out[new_id] = new_task

    for a in add_list:
        tid = a["task_id"]
        row = {
            "title": a.get("title", ""),
            "priority": a.get("priority", "P1"),
            "repo": a.get("repo", ""),
            "deployment_unit": a.get("deployment_unit", ""),
            "depends_on": rewire_depends_on(
                list(a.get("depends_on") or []), replacement_map
            ),
            "code_pointers": a.get("code_pointers") or [],
            "description": a.get("description", ""),
            "phase_id": a.get("phase_id", 1),
            "group_id": a.get("group_id", "GEN"),
        }
        if a.get("bridge_task_type") is not None:
            row["bridge_task_type"] = a["bridge_task_type"]
        else:
            gid = row["group_id"]
            if isinstance(gid, str) and gid in ("WEB_API", "BF", "RPC_CONFIG"):
                row["bridge_task_type"] = gid
        out[tid] = row

    # Rewire depends_on for kept tasks that still reference replaced task IDs
    for tid, task in out.items():
        if tid in replacement_map.values():
            continue
        deps = task.get("depends_on") or []
        task["depends_on"] = rewire_depends_on(list(deps), replacement_map)

    # JIRA actions (orchestration hints for the agent)
    jira_actions: list[dict[str, Any]] = []
    for r in remove_list:
        tid = r["task_id"]
        rec = state["tasks"].get(tid, {})
        jk = rec.get("jira_key")
        jira_actions.append(
            {
                "action": "jira_wont_do",
                "task_id": tid,
                "jira_key": jk,
                "comment": f"Task removed from plan: {r['reason']}",
            }
        )
    for m in modify_list:
        jira_actions.append(
            {
                "action": "update",
                "task_id": m["task_id"],
                "fields": m.get("fields") or {},
            }
        )
    for r in replace_list:
        jira_actions.append(
            {
                "action": "replace",
                "old_task_id": r["old_task_id"],
                "new_task_id": r["new_task_id"],
                "reason": r["reason"],
            }
        )
    for a in add_list:
        jira_actions.append({"action": "create", "task_id": a["task_id"]})

    # State merge: patches for update-state + new keys for merge-state-tasks
    state_merge: dict[str, dict[str, Any]] = {}
    now = state.get("last_synced_at", "2026-01-01T00:00:00Z")

    for r in remove_list:
        tid = r["task_id"]
        state_merge[tid] = {
            "status": "cancelled",
            "cancelled_reason": f"Removed by spec-plan-update: {r['reason']}",
            "cancelled_at": now,
        }

    for r in replace_list:
        old = r["old_task_id"]
        new_id = r["new_task_id"]
        state_merge[old] = {
            "status": "cancelled",
            "cancelled_reason": f"Superseded by {new_id} via spec-plan-update: {r['reason']}",
            "cancelled_at": now,
            "replaced_by": new_id,
            "replaced_at": now,
            "replaced_reason": r["reason"],
            "samurai_request_token": None,
            "dispatched_at": None,
        }
        old_rec = state["tasks"].get(old, {})
        jira_actions.append(
            {
                "action": "jira_wont_do",
                "task_id": old,
                "jira_key": old_rec.get("jira_key"),
                "comment": f"Superseded by task {new_id} via spec-plan-update: {r['reason']}",
            }
        )

    # New task state records — merge-state-tasks expects full records; agent fills jira after create
    for a in add_list:
        tid = a["task_id"]
        t = out[tid]
        state_merge[tid] = _full_pending_task_record(
            title=t.get("title", ""),
            priority=t.get("priority", "P1"),
            depends_on=list(t.get("depends_on") or []),
            repo=t.get("repo", ""),
            now=now,
            replaces_task_id=None,
        )

    for r in replace_list:
        new_id = r["new_task_id"]
        t = out[new_id]
        state_merge[new_id] = _full_pending_task_record(
            title=t.get("title", ""),
            priority=t.get("priority", "P1"),
            depends_on=list(t.get("depends_on") or []),
            repo=t.get("repo", ""),
            now=now,
            replaces_task_id=r["old_task_id"],
        )

    return ApplyResult(
        task_map_flat=out,
        jira_actions=jira_actions,
        state_merge=state_merge,
        removed_task_ids=sorted(removed_ids),
        replaced_pairs=[(r["old_task_id"], r["new_task_id"]) for r in replace_list],
    )
