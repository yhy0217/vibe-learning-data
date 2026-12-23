"""Guard: every workflow `script:` operation must be committed executable.

The agent executor runs script operations via direct invocation (shebang), which
requires the file to carry the executable bit in git (mode 100755). A file
committed as 100644 halts the DAG at that node with a ValidationError:

    Operation '<name>' script must be executable: <path>
    (mark it with `chmod +x` and include a shebang such as `#!/usr/bin/env python3`)

This has regressed twice (route_issue_target.py, prepare_inline_revert_plan.py)
because prior coverage only checked individual scripts. This test walks EVERY
workflow yaml and asserts the committed mode of every referenced script, so the
whole class is covered.
"""

from __future__ import annotations

import subprocess
from pathlib import Path

import pytest
import yaml

REPO_ROOT = Path(__file__).parent.parent.parent
WORKFLOWS_DIR = REPO_ROOT / "faire-agentic-workflows"


def _committed_mode(path: Path) -> str | None:
    """Return the git-tracked mode (e.g. '100755') or None if untracked."""
    result = subprocess.run(
        ["git", "ls-files", "-s", "--", str(path)],
        cwd=REPO_ROOT,
        capture_output=True,
        text=True,
        check=True,
    )
    if not result.stdout.strip():
        return None
    return result.stdout.split()[0]


def _iter_script_operations() -> list[tuple[Path, str, Path]]:
    """Yield (yaml_path, operation_name, resolved_script_path) for each script op."""
    found: list[tuple[Path, str, Path]] = []
    for yaml_path in sorted(WORKFLOWS_DIR.rglob("*.yaml")):
        try:
            doc = yaml.safe_load(yaml_path.read_text())
        except yaml.YAMLError:
            continue
        if not isinstance(doc, dict):
            continue
        operations = doc.get("operations")
        if not isinstance(operations, dict):
            continue
        for op_name, op in operations.items():
            if not isinstance(op, dict):
                continue
            script = op.get("script")
            if not isinstance(script, str) or not script.endswith(".py"):
                continue
            resolved = (yaml_path.parent / script).resolve()
            found.append((yaml_path, op_name, resolved))
    return found


SCRIPT_OPERATIONS = _iter_script_operations()


def test_workflows_directory_has_script_operations():
    # Sanity: the collection actually found script operations, so a silent glob
    # or parse failure cannot make the guard below vacuously pass.
    assert (
        SCRIPT_OPERATIONS
    ), "no script operations discovered under faire-agentic-workflows"


@pytest.mark.parametrize(
    "yaml_path,op_name,script_path",
    SCRIPT_OPERATIONS,
    ids=[f"{y.relative_to(REPO_ROOT)}::{op}" for y, op, _ in SCRIPT_OPERATIONS],
)
def test_script_operation_is_committed_executable(
    yaml_path: Path, op_name: str, script_path: Path
):
    rel = script_path.relative_to(REPO_ROOT)
    assert (
        script_path.exists()
    ), f"{yaml_path.name}:{op_name} references missing script {rel}"
    mode = _committed_mode(script_path)
    assert (
        mode is not None
    ), f"{rel} is referenced by {yaml_path.name}:{op_name} but not tracked in git"
    assert mode == "100755", (
        f"{rel} (used by {yaml_path.name}:{op_name}) is committed as {mode}; "
        "script operations must be executable — run `chmod +x` and `git add`"
    )
