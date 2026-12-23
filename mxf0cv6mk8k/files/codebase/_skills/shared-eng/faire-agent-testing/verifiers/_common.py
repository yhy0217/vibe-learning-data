"""
Re-export verifier_common types so verifiers don't each set up sys.path.
Repo root is added to path on first import; LintError and REPO_ROOT are re-exported.
"""

import sys
from pathlib import Path

_REPO_ROOT = Path(__file__).resolve().parent.parent.parent
if str(_REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(_REPO_ROOT))

from verifier_common import LintError, LintSeverity  # noqa: E402

REPO_ROOT = _REPO_ROOT

__all__ = ["LintError", "LintSeverity", "REPO_ROOT"]
