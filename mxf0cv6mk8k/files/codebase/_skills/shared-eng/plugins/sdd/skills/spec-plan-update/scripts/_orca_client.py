"""Re-export the Orca execution-state provider from spec-apply.

Mirrors the ``_path_helpers.py`` cross-skill import pattern: scripts under
``spec-plan-update/scripts/`` ``from _orca_client import ...`` and the
names are loaded once from the canonical implementation in spec-apply.
That module prefers Orca's public ``plan show --view=sdd`` interface and
keeps spec-plan-update callers aligned with the canonical spec-apply
implementation.
"""

from __future__ import annotations

import importlib.util
from pathlib import Path

_SPEC_APPLY_CLIENT = (
    Path(__file__).resolve().parent.parent.parent
    / "spec-apply"
    / "scripts"
    / "_orca_client.py"
)

_spec = importlib.util.spec_from_file_location(
    "_spec_apply_orca_client", _SPEC_APPLY_CLIENT
)
_mod = importlib.util.module_from_spec(_spec)  # type: ignore[arg-type]
_spec.loader.exec_module(_mod)  # type: ignore[union-attr]

fetch_orca_plan = _mod.fetch_orca_plan
fetch_orca_tasks = _mod.fetch_orca_tasks
plan_id_from_spec_id = _mod.plan_id_from_spec_id
run_orca = _mod.run_orca

__all__ = [
    "fetch_orca_plan",
    "fetch_orca_tasks",
    "plan_id_from_spec_id",
    "run_orca",
]
