"""Pytest: allow importing sibling spec-apply scripts."""

from __future__ import annotations

import sys
from pathlib import Path

_ROOT = Path(__file__).resolve().parent
_SPEC_APPLY = _ROOT.parent.parent / "spec-apply" / "scripts"
if str(_SPEC_APPLY) not in sys.path:
    sys.path.insert(0, str(_SPEC_APPLY))
if str(_ROOT) not in sys.path:
    sys.path.insert(0, str(_ROOT))
