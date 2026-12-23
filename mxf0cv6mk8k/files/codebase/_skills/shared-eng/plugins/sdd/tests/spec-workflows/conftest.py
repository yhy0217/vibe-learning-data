"""Path setup for the cross-skill spec-workflow contract tests.

These tests import production libraries from two different skills, so both script
directories are placed on sys.path here rather than in each test.
"""

import sys
from pathlib import Path

SDD_ROOT = Path(__file__).resolve().parents[2]
SPEC_VALIDATE_SCRIPTS = SDD_ROOT / "skills" / "spec-validate" / "scripts"
SPEC_DRAFT_SCRIPTS = SDD_ROOT / "skills" / "spec-draft" / "scripts"

for _scripts_dir in (SPEC_VALIDATE_SCRIPTS, SPEC_DRAFT_SCRIPTS):
    _path = str(_scripts_dir)
    if _path not in sys.path:
        sys.path.insert(0, _path)
