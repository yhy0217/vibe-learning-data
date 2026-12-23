"""Tests for _spec_state_lib helper functions."""

import json
import sys
from pathlib import Path

# Ensure scripts directory is on path for direct imports
sys.path.insert(0, str(Path(__file__).parent.parent))

from _spec_state_lib import (
    ArtifactState,
    SpecMetadataError,
    load_spec_metadata,
    validate_execution_engine,
)


def _write_spec_json(spec_dir: Path, payload: dict[str, object] | None = None) -> Path:
    spec_dir.mkdir(parents=True, exist_ok=True)
    spec_json_path = spec_dir / "spec.json"
    content = (
        payload
        if payload is not None
        else {"spec": {"name": "test-spec"}, "type": "product_feature"}
    )
    spec_json_path.write_text(json.dumps(content), encoding="utf-8")
    return spec_json_path


def _touch_artifacts(spec_dir: Path, *artifacts: str) -> None:
    for artifact in artifacts:
        (spec_dir / f"{artifact}.md").write_text(f"# {artifact}\n", encoding="utf-8")


def test_load_spec_metadata_defaults_missing_type(tmp_path: Path) -> None:
    spec_json_path = _write_spec_json(tmp_path, {"spec": {"name": "legacy"}})

    metadata = load_spec_metadata(spec_json_path)

    assert metadata.name == "legacy"
    assert metadata.spec_type == "product_feature"


def test_load_spec_metadata_raises_for_invalid_json(tmp_path: Path) -> None:
    spec_json_path = tmp_path / "spec.json"
    spec_json_path.write_text("{invalid", encoding="utf-8")

    try:
        load_spec_metadata(spec_json_path)
    except SpecMetadataError as exc:
        assert "Expecting property name enclosed in double quotes" in str(exc)
    else:
        raise AssertionError("Expected SpecMetadataError")


def test_artifact_state_product_feature_counts_missing_with_skipped_prereq(
    tmp_path: Path,
) -> None:
    _touch_artifacts(tmp_path, "frd")
    artifact_state = ArtifactState.from_spec_dir(tmp_path)

    assert artifact_state.missing_artifact_count("product_feature") == 2
    assert artifact_state.next_artifact("product_feature") == "prd"


def test_artifact_state_technical_initiative_skips_optional_prd(tmp_path: Path) -> None:
    _touch_artifacts(tmp_path, "prd")
    artifact_state = ArtifactState.from_spec_dir(tmp_path)

    assert artifact_state.missing_artifact_count("technical_initiative") == 1
    assert artifact_state.next_artifact("technical_initiative") == "frd"


def test_artifact_state_quick_change_starts_with_frd(tmp_path: Path) -> None:
    artifact_state = ArtifactState.from_spec_dir(tmp_path)

    assert artifact_state.missing_artifact_count("quick_change") == 1
    assert artifact_state.next_artifact("quick_change") == "frd"


def test_artifact_state_quick_change_progresses_to_tasks(tmp_path: Path) -> None:
    _touch_artifacts(tmp_path, "frd")
    artifact_state = ArtifactState.from_spec_dir(tmp_path)

    assert artifact_state.missing_artifact_count("quick_change") == 1
    assert artifact_state.next_artifact("quick_change") == "tasks"


def test_artifact_state_quick_change_complete_returns_none(tmp_path: Path) -> None:
    _touch_artifacts(tmp_path, "frd", "tasks")
    artifact_state = ArtifactState.from_spec_dir(tmp_path)

    assert artifact_state.missing_artifact_count("quick_change") == 0
    assert artifact_state.next_artifact("quick_change") == "none"


def test_load_spec_metadata_returns_none_execution_engine_when_absent(
    tmp_path: Path,
) -> None:
    spec_json_path = _write_spec_json(
        tmp_path,
        {"spec": {"name": "test"}, "type": "product_feature"},
    )

    metadata = load_spec_metadata(spec_json_path)

    assert metadata.execution_engine is None


def test_load_spec_metadata_returns_execution_engine_when_present(
    tmp_path: Path,
) -> None:
    spec_json_path = _write_spec_json(
        tmp_path,
        {
            "spec": {"name": "test"},
            "type": "product_feature",
            "execution_engine": "orca",
        },
    )

    metadata = load_spec_metadata(spec_json_path)

    assert metadata.execution_engine == "orca"


def test_validate_execution_engine_accepts_none() -> None:
    assert validate_execution_engine(None) == []


def test_validate_execution_engine_accepts_orca() -> None:
    assert validate_execution_engine("orca") == []


def test_validate_execution_engine_accepts_samurai() -> None:
    assert validate_execution_engine("samurai") == []


def test_validate_execution_engine_flags_unknown_value() -> None:
    issues = validate_execution_engine("jenkins")

    assert len(issues) == 1
    assert "execution_engine" in issues[0]
    assert "jenkins" in issues[0]
    assert "samurai" in issues[0] or "orca" in issues[0]


def test_validate_execution_engine_flags_non_string() -> None:
    issues = validate_execution_engine(42)

    assert len(issues) == 1
    assert "execution_engine" in issues[0]


def test_validate_execution_engine_flags_empty_string() -> None:
    issues = validate_execution_engine("")

    assert len(issues) == 1
    assert "execution_engine" in issues[0]
