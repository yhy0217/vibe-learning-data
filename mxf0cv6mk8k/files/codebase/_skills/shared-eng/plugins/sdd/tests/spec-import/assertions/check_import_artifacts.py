"""Assert spec-import produced PRD (and optionally FRD) artifacts in the spec directory."""

from __future__ import annotations

from typing import Any

PRD_REQUIRED_SECTIONS = [
    "## Opportunity",
    "## Customer Problem",
    "## Business Value",
    "## Objectives",
    "## Success Metrics",
    "## Target Users",
    "## Key Risks",
    "## Constraints",
    "## Dependencies",
]


def _find_spec_artifact(sandbox_files: dict[str, str], suffix: str) -> str:
    """Return content of the first file under a .specs/ directory ending with *suffix*.

    Restricting to .specs/ prevents fixture files (e.g. prd-only/prd.md,
    prd-frd/prd.md) from satisfying the check before spec-import writes its
    own output.
    """
    for path, content in sandbox_files.items():
        if "/.specs/" in path and path.endswith(suffix):
            return content
    return ""


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})

    prd = _find_spec_artifact(sandbox_files, "/prd.md")

    if not prd:
        spec_paths = sorted(p for p in sandbox_files if "/.specs/" in p)
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "Expected spec-import to write prd.md under a .specs/ directory. "
                f"Spec-dir files found: {spec_paths or '(none)'}"
            ),
        }

    checks: dict[str, bool] = {
        "prd has yaml frontmatter": prd.lstrip().startswith("---"),
        "prd has title line": "# PRD:" in prd,
    }

    for section in PRD_REQUIRED_SECTIONS:
        key = f"prd contains '{section}'"
        checks[key] = section in prd

    failures = [name for name, ok in checks.items() if not ok]
    score = (len(checks) - len(failures)) / len(checks)

    return {
        "pass": not failures,
        "score": score,
        "reason": (
            "Imported PRD artifact is structurally valid"
            if not failures
            else f"Missing/failed checks: {failures}"
        ),
    }
