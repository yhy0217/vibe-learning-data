"""Re-export path helpers from spec-apply (same repo layout)."""

from __future__ import annotations

import importlib.util
from pathlib import Path

# spec-plan-update/scripts/ -> spec-apply/scripts/
_SPEC_APPLY_HELPERS = (
    Path(__file__).resolve().parent.parent.parent
    / "spec-apply"
    / "scripts"
    / "_path_helpers.py"
)

_spec = importlib.util.spec_from_file_location(
    "_spec_apply_path_helpers", _SPEC_APPLY_HELPERS
)
_mod = importlib.util.module_from_spec(_spec)  # type: ignore[arg-type]
_spec.loader.exec_module(_mod)  # type: ignore[union-attr]

add_path_flags = _mod.add_path_flags
validate_spec_dir = _mod.validate_spec_dir

__all__ = ["add_path_flags", "validate_spec_dir"]
