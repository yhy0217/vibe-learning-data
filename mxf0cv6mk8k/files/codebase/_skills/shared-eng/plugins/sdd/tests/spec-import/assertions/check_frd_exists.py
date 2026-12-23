"""Assert spec-import produced an FRD artifact in the spec directory."""

from __future__ import annotations

from typing import Any


def _find_file(sandbox_files: dict[str, str], suffix: str) -> str:
    for path, content in sandbox_files.items():
        if path.endswith(suffix):
            return content
    return ""


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context.get("providerResponse", {}).get("metadata", {})
    sandbox_files: dict[str, str] = metadata.get("sandbox_files", {})

    frd = _find_file(sandbox_files, "/frd.md")

    if not frd:
        return {
            "pass": False,
            "score": 0.0,
            "reason": (
                "Expected spec-import to produce frd.md in the spec directory "
                "(imported or drafted via spec-draft frd). "
                f"Sandbox files: {sorted(sandbox_files.keys())}"
            ),
        }

    if not frd.strip():
        return {
            "pass": False,
            "score": 0.0,
            "reason": "frd.md exists but is empty",
        }

    return {
        "pass": True,
        "score": 1.0,
        "reason": "frd.md exists and is non-empty in the spec directory",
    }
