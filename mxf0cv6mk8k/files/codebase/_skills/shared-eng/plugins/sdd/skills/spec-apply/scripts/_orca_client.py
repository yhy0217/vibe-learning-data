"""Thin subprocess client for reading Orca execution state from SDD scripts.

SDD scripts that need live Orca state (``partition-state.py``,
``fetch-orca-tasks.py``, ``get-orca-retro-eligible-tasks.py``) shell out
through this module. The preferred provider interface is
``faire orca --agent --json plan show <plan_id> --view=sdd``, which asks
Orca to return the flat SDD task map shape consumed by
``compute-task-diff.py`` and friends.

Provider flow::

    faire orca --agent --json plan show <plan_id> --view=sdd
        |
        v
    {"spec": {"id": "...", "name": "..."},
     "tasks": {"<sdd_task_id>": {..., "status": "<partition_value>", ...}}}

The provider returns statuses in the SDD partition vocabulary
(``completed`` / ``in_progress`` / ``pending`` / ``failed``), so callers
consume ``status`` directly without additional mapping.

Auth: ``faire orca`` talks to the remote Faire sandbox by default, so an
active Faire SSO session is required (``faire sso --check``); see
``spec-plan-update/SKILL.md`` for the auth contract.

Dependencies: stdlib only.
"""

from __future__ import annotations

import json
import re
import shutil
import subprocess
from typing import Any

__all__ = [
    "fetch_orca_plan",
    "fetch_orca_tasks",
    "plan_id_from_spec_id",
    "run_orca",
]


# ---------------------------------------------------------------------------
# Plan id mapping
# ---------------------------------------------------------------------------


_SPEC_DATE_PREFIX_RE = re.compile(r"^\d{8}-")


def plan_id_from_spec_id(spec_id: str) -> str:
    """Derive the Orca Plan id from an SDD spec id."""
    stripped = _SPEC_DATE_PREFIX_RE.sub("", spec_id).strip()
    return stripped or spec_id


# ---------------------------------------------------------------------------
# Subprocess wrappers
# ---------------------------------------------------------------------------


def run_orca(faire_bin: str, *args: str) -> tuple[int, str, str]:
    """Run a ``faire orca ...`` subcommand and return ``(rc, stdout, stderr)``.

    The literal ``orca`` token is prepended automatically so callers pass
    only the Orca-side args. Returns ``rc=127`` with a descriptive
    stderr when the binary is missing, mirroring shell convention.
    """
    try:
        result = subprocess.run(
            [faire_bin, "orca", *args],
            capture_output=True,
            text=True,
            check=False,
        )
        return result.returncode, result.stdout, result.stderr
    except FileNotFoundError:
        return 127, "", f"faire CLI not found at {faire_bin!r}"


def _parse_json_object(text: str, *, command: str) -> dict[str, Any]:
    """Parse command output as a JSON object."""
    try:
        payload = json.loads(text)
    except json.JSONDecodeError as exc:
        raise ValueError(f"could not parse `{command}` output as JSON: {exc}") from exc
    if not isinstance(payload, dict):
        raise ValueError(f"`{command}` returned non-object JSON")
    return payload


def _is_sdd_task_map(payload: dict[str, Any]) -> bool:
    """Return whether ``payload`` matches the top-level SDD task map contract."""
    has_spec_metadata = isinstance(payload.get("spec"), dict) or isinstance(
        payload.get("plan"), dict
    )
    return has_spec_metadata and isinstance(payload.get("tasks"), dict)


def fetch_orca_plan(plan_id: str, faire_bin: str = "faire") -> dict[str, Any]:
    """Run ``faire orca --agent --json plan show <plan_id>`` and parse JSON.

    The ``--json`` flag is required by the Orca CLI to emit JSON instead
    of TOON (the default agent output format). Raises ``RuntimeError``
    when the CLI is missing or the command fails; raises ``ValueError``
    when the JSON is malformed.
    """
    if shutil.which(faire_bin) is None:
        raise RuntimeError(f"faire CLI not found on PATH (looked for {faire_bin!r})")

    return_code, stdout, stderr = run_orca(
        faire_bin, "--agent", "--json", "plan", "show", plan_id
    )
    if return_code != 0:
        raise RuntimeError(
            f"`faire orca --agent --json plan show {plan_id}` failed "
            f"(exit {return_code}): {stderr.strip()}"
        )
    return _parse_json_object(
        stdout,
        command=f"faire orca --agent --json plan show {plan_id}",
    )


def fetch_orca_tasks(plan_id: str, faire_bin: str = "faire") -> dict[str, Any]:
    """Fetch the projected SDD task map for an Orca Plan.

    Returns the flat SDD task map shape ``{"spec": {...},
    "tasks": {sdd_id: {..., "status": "<partition_value>", ...}}}``.
    Uses Orca's public ``faire orca ... --view=sdd`` interface. Raises
    ``RuntimeError`` when the CLI is missing or the command fails. Raises
    ``ValueError`` when the provider emits invalid JSON or a non-SDD task
    map shape.
    """
    if shutil.which(faire_bin) is None:
        raise RuntimeError(f"faire CLI not found on PATH (looked for {faire_bin!r})")

    return_code, stdout, stderr = run_orca(
        faire_bin, "--agent", "--json", "plan", "show", plan_id, "--view=sdd"
    )
    if return_code != 0:
        raise RuntimeError(
            f"`faire orca --agent --json plan show {plan_id} --view=sdd` failed "
            f"(exit {return_code}): {stderr.strip()}"
        )

    projected = _parse_json_object(
        stdout,
        command=f"faire orca --agent --json plan show {plan_id} --view=sdd",
    )
    if not _is_sdd_task_map(projected):
        raise ValueError("`--view=sdd` output does not match the SDD task map shape")
    return projected
