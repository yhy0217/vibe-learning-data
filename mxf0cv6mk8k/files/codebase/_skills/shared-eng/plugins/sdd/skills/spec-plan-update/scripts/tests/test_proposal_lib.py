"""Tests for proposal validation and application."""

from __future__ import annotations

import pytest
from _proposal_lib import (
    ValidationError,
    apply_proposal_to_task_map,
    build_orca_mutations,
    task_id_to_orca_slug,
    validate_proposal_with_deps,
)


def _minimal_state(
    tasks: dict,
) -> dict:
    return {
        "version": "1.0",
        "spec_id": "20260302-test-feature",
        "feature": "Test",
        "jira_project": "FD",
        "jira_epic_key": "FD-100",
        "jira_epic_url": "https://fairewholesale.atlassian.net/browse/FD-100",
        "created_at": "2026-03-02T00:00:00Z",
        "last_synced_at": "2026-03-02T12:00:00Z",
        "tasks": tasks,
    }


def _task_rec(**kwargs):
    base = {
        "title": "T",
        "priority": "P1",
        "status": "pending",
        "jira_key": "FD-1",
        "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1",
        "depends_on": [],
        "repo": "git@github.com:Faire/backend.git",
        "samurai_request_token": None,
        "dispatched_at": None,
        "completed_at": None,
        "last_synced_at": "2026-03-02T00:00:00Z",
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
        "replaces_task_id": None,
    }
    base.update(kwargs)
    return base


def test_validate_rejects_bad_frozen_ids():
    state = _minimal_state(
        {
            "P1.A.1": _task_rec(status="completed"),
        }
    )
    proposal = {
        "frozen_task_ids": [],
        "replaceable_task_ids": [],
        "changes": {
            "keep": ["P1.A.1"],
            "add": [],
            "modify": [],
            "remove": [],
            "replace": [],
        },
    }
    with pytest.raises(ValidationError, match="frozen_task_ids"):
        validate_proposal_with_deps(proposal, state, {"P1.A.1"}, {"P1.A.1": []})


def test_validate_replace_rewires_deps():
    state = _minimal_state(
        {
            "P1.A.1": _task_rec(status="completed", jira_key="FD-10"),
            "P1.B.1": _task_rec(status="in_progress", jira_key="FD-11"),
            "P1.C.1": _task_rec(
                status="pending",
                jira_key="FD-12",
                depends_on=["P1.B.1"],
            ),
        }
    )
    proposal = {
        "frozen_task_ids": ["P1.A.1"],
        "replaceable_task_ids": ["P1.B.1"],
        "changes": {
            "keep": ["P1.A.1", "P1.C.1"],
            "add": [],
            "modify": [],
            "remove": [],
            "replace": [
                {
                    "old_task_id": "P1.B.1",
                    "new_task_id": "P1.B.1.v2",
                    "reason": "redo",
                    "new_task": {
                        "title": "B2",
                        "description": "d",
                        "depends_on": ["P1.A.1"],
                        "repo": "git@github.com:Faire/backend.git",
                        "code_pointers": [],
                    },
                }
            ],
        },
    }
    deps = validate_proposal_with_deps(
        proposal,
        state,
        {"P1.A.1", "P1.B.1", "P1.C.1"},
        {"P1.A.1": [], "P1.B.1": ["P1.A.1"], "P1.C.1": ["P1.B.1"]},
    )
    assert deps["P1.C.1"] == ["P1.B.1.v2"]


def test_apply_proposal_replace():
    state = _minimal_state(
        {
            "P1.A.1": _task_rec(status="completed"),
            "P1.B.1": _task_rec(status="in_progress", jira_key="FD-11"),
            "P1.C.1": _task_rec(status="pending", depends_on=["P1.B.1"]),
        }
    )
    proposal = {
        "frozen_task_ids": ["P1.A.1"],
        "replaceable_task_ids": ["P1.B.1"],
        "changes": {
            "keep": ["P1.A.1", "P1.C.1"],
            "add": [],
            "modify": [],
            "remove": [],
            "replace": [
                {
                    "old_task_id": "P1.B.1",
                    "new_task_id": "P1.B.1.v2",
                    "reason": "redo",
                    "new_task": {
                        "title": "B2",
                        "description": "d",
                        "depends_on": ["P1.A.1"],
                        "repo": "git@github.com:Faire/backend.git",
                        "code_pointers": [],
                        "phase_id": 1,
                        "group_id": "BE",
                    },
                }
            ],
        },
    }
    flat = {
        "P1.A.1": {
            "title": "A",
            "priority": "P0",
            "depends_on": [],
            "repo": "git@github.com:Faire/backend.git",
            "phase_id": 1,
            "group_id": "A",
        },
        "P1.B.1": {
            "title": "B",
            "priority": "P1",
            "depends_on": ["P1.A.1"],
            "repo": "git@github.com:Faire/backend.git",
            "phase_id": 1,
            "group_id": "BE",
        },
        "P1.C.1": {
            "title": "C",
            "priority": "P1",
            "depends_on": ["P1.B.1"],
            "repo": "git@github.com:Faire/backend.git",
            "phase_id": 1,
            "group_id": "BE",
        },
    }
    out = apply_proposal_to_task_map(proposal, flat, state)
    assert "P1.B.1" not in out.task_map_flat
    assert "P1.B.1.v2" in out.task_map_flat
    assert out.task_map_flat["P1.C.1"]["depends_on"] == ["P1.B.1.v2"]
    old_merge = out.state_merge["P1.B.1"]
    assert old_merge["status"] == "cancelled"
    assert old_merge["replaced_by"] == "P1.B.1.v2"
    assert old_merge["replaced_at"] is not None
    assert old_merge["replaced_reason"] == "redo"
    assert old_merge["cancelled_at"] is not None
    assert "Superseded by P1.B.1.v2" in old_merge["cancelled_reason"]
    assert out.state_merge["P1.B.1.v2"]["status"] == "pending"


def test_task_id_to_orca_slug_simple():
    assert task_id_to_orca_slug("P1.DB.1") == "p1-db-1"
    assert task_id_to_orca_slug("P2.BE.10") == "p2-be-10"


def test_task_id_to_orca_slug_underscore_in_group():
    # Mirrors Orca's slugify: underscores become dashes (non-alphanumeric collapse).
    assert task_id_to_orca_slug("P1.WEB_API.3") == "p1-web-api-3"
    assert task_id_to_orca_slug("P2.RPC_CONFIG.1") == "p2-rpc-config-1"


def test_build_orca_mutations_empty_proposal():
    proposal = {
        "changes": {
            "keep": [],
            "add": [],
            "modify": [],
            "remove": [],
            "replace": [],
        },
    }
    out = build_orca_mutations(proposal, plan_id="auth-cutover")
    assert out == {"plan_id": "auth-cutover", "mutations": []}


def test_build_orca_mutations_modify_emits_edit_with_slugged_deps():
    proposal = {
        "changes": {
            "keep": ["P1.DB.1"],
            "add": [],
            "modify": [
                {
                    "task_id": "P1.BE.2",
                    "fields": {
                        "title": "New BE title",
                        "description": "New BE desc",
                        "depends_on": ["P1.DB.1"],
                        "repo": "orca",
                    },
                },
            ],
            "remove": [],
            "replace": [],
        },
    }
    out = build_orca_mutations(
        proposal,
        plan_id="auth-cutover",
        group_map={"2:NEW": {"id": "NEW", "name": "New tasks", "phase_id": 2}},
    )
    assert out["plan_id"] == "auth-cutover"
    assert len(out["mutations"]) == 1
    edit = out["mutations"][0]
    assert edit["action"] == "edit"
    assert edit["task_id"] == "P1.BE.2"
    assert edit["slug"] == "p1-be-2"
    assert edit["fields"] == {
        "title": "New BE title",
        "description": "New BE desc",
        "depends_on": ["p1-db-1"],
        "repo": "orca",
    }


def test_build_orca_mutations_modify_filters_unsupported_fields():
    """Fields without an Orca CLI flag (priority, code_pointers, etc.) are dropped."""
    proposal = {
        "changes": {
            "keep": [],
            "add": [],
            "modify": [
                {
                    "task_id": "P1.BE.2",
                    "fields": {
                        "title": "Edited",
                        "priority": "P0",  # not supported by `orca task edit`
                        "code_pointers": [{"action": "create", "target": "x"}],
                    },
                },
            ],
            "remove": [],
            "replace": [],
        },
    }
    out = build_orca_mutations(proposal, plan_id="p")
    assert out["mutations"][0]["fields"] == {"title": "Edited"}


def test_build_orca_mutations_remove_emits_delete_with_reason():
    proposal = {
        "changes": {
            "keep": [],
            "add": [],
            "modify": [],
            "remove": [{"task_id": "P1.DB.3", "reason": "no longer needed"}],
            "replace": [],
        },
    }
    out = build_orca_mutations(proposal, plan_id="p")
    assert out["mutations"] == [
        {
            "action": "delete",
            "task_id": "P1.DB.3",
            "slug": "p1-db-3",
            "reason": "no longer needed",
        }
    ]


def test_build_orca_mutations_add_includes_full_task_payload():
    proposal = {
        "changes": {
            "keep": [],
            "add": [
                {
                    "task_id": "P2.NEW.1",
                    "title": "New",
                    "description": "desc",
                    "priority": "P1",
                    "repo": "orca",
                    "depends_on": ["P1.DB.1"],
                    "phase_id": 2,
                    "group_id": "NEW",
                }
            ],
            "modify": [],
            "remove": [],
            "replace": [],
        },
    }
    out = build_orca_mutations(
        proposal,
        plan_id="auth-cutover",
        group_map={"2:NEW": {"id": "NEW", "name": "New tasks", "phase_id": 2}},
    )
    add = out["mutations"][0]
    assert add["action"] == "add"
    assert add["task_id"] == "P2.NEW.1"
    assert add["slug"] == "p2-new-1"
    assert add["plan_id"] == "auth-cutover"
    assert add["title"] == "New"
    assert add["description"] == "desc"
    assert add["depends_on_slugs"] == ["p1-db-1"]
    assert add["depends_on_sdd_ids"] == ["P1.DB.1"]
    assert add["repo"] == "orca"
    assert add["priority"] == 1  # P1 → 1
    assert add["phase_id"] == 2
    assert add["group_id_sdd"] == "NEW"
    assert add["group"] == {"id": "NEW", "name": "New tasks", "phase_id": 2}
    assert add["orca_group_id"] == "group-2-new"


def test_build_orca_mutations_replace_emits_delete_then_add():
    proposal = {
        "changes": {
            "keep": [],
            "add": [],
            "modify": [],
            "remove": [],
            "replace": [
                {
                    "old_task_id": "P1.OLD.5",
                    "new_task_id": "P2.NEW.5",
                    "reason": "redone",
                    "new_task": {
                        "title": "t5",
                        "description": "d5",
                        "repo": "orca",
                        "depends_on": [],
                        "priority": "P0",
                        "phase_id": 2,
                        "group_id": "NEW",
                    },
                },
            ],
        },
    }
    out = build_orca_mutations(proposal, plan_id="p")
    actions = [m["action"] for m in out["mutations"]]
    assert actions == ["delete", "add"]
    delete = out["mutations"][0]
    assert delete["task_id"] == "P1.OLD.5"
    assert delete["slug"] == "p1-old-5"
    assert delete["reason"] == "redone"
    assert delete["replaced_by"] == "P2.NEW.5"
    add = out["mutations"][1]
    assert add["task_id"] == "P2.NEW.5"
    assert add["slug"] == "p2-new-5"
    assert add["replaces_task_id"] == "P1.OLD.5"
    assert add["replaces_slug"] == "p1-old-5"
    assert add["priority"] == 0


def test_build_orca_mutations_handles_underscore_groups():
    """Slugify mirrors Orca's slugify: underscores collapse to dashes."""
    proposal = {
        "changes": {
            "keep": [],
            "add": [],
            "modify": [
                {
                    "task_id": "P1.WEB_API.3",
                    "fields": {"title": "x", "depends_on": ["P1.RPC_CONFIG.1"]},
                }
            ],
            "remove": [],
            "replace": [],
        },
    }
    out = build_orca_mutations(proposal, plan_id="p")
    edit = out["mutations"][0]
    assert edit["slug"] == "p1-web-api-3"
    assert edit["fields"]["depends_on"] == ["p1-rpc-config-1"]


def test_build_orca_mutations_uses_task_map_after_for_add_fields():
    """When `task_map_after` is provided, add mutations prefer its richer record."""
    proposal = {
        "changes": {
            "keep": [],
            "add": [
                {
                    "task_id": "P2.NEW.1",
                    "title": "Stub title",  # to be overridden by task_map_after
                    "depends_on": [],
                    "phase_id": 2,
                    "group_id": "NEW",
                }
            ],
            "modify": [],
            "remove": [],
            "replace": [],
        },
    }
    task_map_after = {
        "P2.NEW.1": {
            "title": "Resolved title",
            "description": "Resolved desc",
            "priority": "P2",
            "repo": "orca",
            "depends_on": ["P1.DB.1"],
            "phase_id": 2,
            "group_id": "NEW",
        }
    }
    out = build_orca_mutations(proposal, plan_id="p", task_map_after=task_map_after)
    add = out["mutations"][0]
    assert add["title"] == "Resolved title"
    assert add["description"] == "Resolved desc"
    assert add["priority"] == 2  # P2 → 2
    assert add["depends_on_sdd_ids"] == ["P1.DB.1"]
