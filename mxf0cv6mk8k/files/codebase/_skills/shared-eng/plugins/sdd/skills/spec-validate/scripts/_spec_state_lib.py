#!/usr/bin/env python3
"""
_spec_state_lib.py — Shared spec metadata and artifact state helpers.

These helpers preserve the legacy validate-all contract while keeping the
artifact-ordering rules in one place for Python callers.
"""

import json
from dataclasses import dataclass
from pathlib import Path

DEFAULT_SPEC_NAME = "Unknown"
DEFAULT_SPEC_TYPE = "product_feature"
VALID_EXECUTION_ENGINES = ("orca", "samurai")
_ARTIFACT_ORDER_BY_TYPE = {
    DEFAULT_SPEC_TYPE: ("prd", "frd", "edd", "tasks"),
    "technical_initiative": ("frd", "edd", "tasks"),
    "quick_change": ("frd", "tasks"),
}


class SpecMetadataError(Exception):
    """Raised when spec.json cannot be loaded."""


@dataclass(frozen=True)
class SpecMetadata:
    """Minimal metadata needed by structural validation."""

    name: str
    spec_type: str
    execution_engine: str | None


@dataclass(frozen=True)
class ArtifactState:
    """Tracks which core spec artifacts currently exist."""

    prd: bool
    frd: bool
    edd: bool
    tasks: bool

    @classmethod
    def from_spec_dir(cls, spec_dir: Path) -> "ArtifactState":
        """Build artifact presence state from a spec directory."""
        return cls(
            prd=(spec_dir / "prd.md").is_file(),
            frd=(spec_dir / "frd.md").is_file(),
            edd=(spec_dir / "edd.md").is_file(),
            tasks=(spec_dir / "tasks.md").is_file(),
        )

    def _required_order(self, spec_type: str) -> tuple[str, ...]:
        """Return the artifact progression for a spec type."""
        return _ARTIFACT_ORDER_BY_TYPE.get(
            spec_type, _ARTIFACT_ORDER_BY_TYPE["technical_initiative"]
        )

    def _has_artifact(self, artifact: str) -> bool:
        """Return whether an artifact exists."""
        return getattr(self, artifact)

    def missing_artifact_count(self, spec_type: str) -> int:
        """
        Count missing artifacts using legacy dependency-aware semantics.

        An artifact is only counted as missing when it is the first required
        artifact for the spec type, or when its immediate prerequisite exists.
        """
        required_order = self._required_order(spec_type)
        missing = 0

        for idx, artifact in enumerate(required_order):
            prerequisite_ready = idx == 0 or self._has_artifact(required_order[idx - 1])
            if prerequisite_ready and not self._has_artifact(artifact):
                missing += 1

        return missing

    def next_artifact(self, spec_type: str) -> str:
        """Return the next missing artifact in the required progression."""
        for artifact in self._required_order(spec_type):
            if not self._has_artifact(artifact):
                return artifact
        return "none"


def load_spec_metadata(spec_json_path: Path) -> SpecMetadata:
    """Load the subset of spec.json metadata needed by structural validation."""
    try:
        spec_data = json.loads(spec_json_path.read_text(encoding="utf-8"))
    except (json.JSONDecodeError, OSError) as exc:
        raise SpecMetadataError(str(exc)) from exc

    if not isinstance(spec_data, dict):
        raise SpecMetadataError("spec.json is not a JSON object")

    spec_section = spec_data.get("spec", {})
    if not isinstance(spec_section, dict):
        spec_section = {}

    spec_name_value = spec_section.get("name", DEFAULT_SPEC_NAME)
    spec_type_value = spec_data.get("type", DEFAULT_SPEC_TYPE)
    spec_name = DEFAULT_SPEC_NAME if spec_name_value is None else str(spec_name_value)
    spec_type = DEFAULT_SPEC_TYPE if spec_type_value is None else str(spec_type_value)
    execution_engine = spec_data.get("execution_engine")
    return SpecMetadata(
        name=spec_name,
        spec_type=spec_type,
        execution_engine=execution_engine,
    )


def validate_execution_engine(value: object) -> list[str]:
    """
    Validate the optional `execution_engine` field on spec.json.

    Returns a list of MINOR issues. The field is optional, so absence is OK; a
    present value must be one of `VALID_EXECUTION_ENGINES`. Anything else
    indicates the field was hand-edited or written by an out-of-date tool, and
    downstream skills will fall back to the Samurai default.
    """
    if value is None:
        return []
    if isinstance(value, str) and value in VALID_EXECUTION_ENGINES:
        return []
    valid_list = ", ".join(repr(v) for v in VALID_EXECUTION_ENGINES)
    return [
        (
            f"spec.json `execution_engine` has invalid value {value!r}; "
            f"expected one of: {valid_list} (or absent). Downstream skills "
            "will fall back to Samurai. Re-run /spec-apply to repopulate."
        )
    ]
