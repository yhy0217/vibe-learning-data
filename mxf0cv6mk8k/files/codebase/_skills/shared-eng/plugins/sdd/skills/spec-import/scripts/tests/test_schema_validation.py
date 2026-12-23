"""Tests validating .spec-export.json fixtures against the spec-export schema."""

from __future__ import annotations

import json
from pathlib import Path

import jsonschema
import pytest

SCHEMA_PATH = Path(__file__).resolve().parents[2] / "schema" / "spec-export.schema.json"
FIXTURES_DIR = Path(__file__).resolve().parent / "fixtures"


@pytest.fixture()
def schema() -> dict:
    return json.loads(SCHEMA_PATH.read_text())


def _load_fixture(name: str) -> dict:
    return json.loads((FIXTURES_DIR / name / ".spec-export.json").read_text())


class TestValidManifests:
    def test_prd_only_manifest_passes(self, schema: dict) -> None:
        manifest = _load_fixture("valid-prd-only")
        jsonschema.validate(instance=manifest, schema=schema)

    def test_prd_frd_manifest_passes(self, schema: dict) -> None:
        manifest = _load_fixture("valid-prd-frd")
        jsonschema.validate(instance=manifest, schema=schema)

    def test_prd_frd_manifest_has_metadata(self, schema: dict) -> None:
        manifest = _load_fixture("valid-prd-frd")
        assert "metadata" in manifest
        assert manifest["metadata"]["project"] == "retailer-reorder-reminders"

    def test_watson_format_passes_schema(self, schema: dict) -> None:
        """Watson manifests may aggregate multiple source files for one artifact."""
        manifest = _load_fixture("watson-format")
        jsonschema.validate(instance=manifest, schema=schema)
        assert manifest["artifacts"]["frd"]["files"] == [
            "overview.md",
            "entities.md",
            "flows.md",
        ]


class TestInvalidManifests:
    def test_invalid_format_rejected(self, schema: dict) -> None:
        manifest = _load_fixture("invalid-format")
        with pytest.raises(jsonschema.ValidationError, match="completely-unknown"):
            jsonschema.validate(instance=manifest, schema=schema)

    def test_missing_version_rejected(self, schema: dict) -> None:
        manifest = _load_fixture("missing-required-field")
        with pytest.raises(jsonschema.ValidationError, match="version"):
            jsonschema.validate(instance=manifest, schema=schema)

    def test_empty_artifacts_rejected(self, schema: dict) -> None:
        manifest = _load_fixture("empty-artifacts")
        with pytest.raises(jsonschema.ValidationError):
            jsonschema.validate(instance=manifest, schema=schema)


class TestSchemaStructure:
    def test_schema_is_valid_json(self) -> None:
        data = json.loads(SCHEMA_PATH.read_text())
        assert "$schema" in data

    def test_schema_has_required_properties(self, schema: dict) -> None:
        assert set(schema["required"]) == {"source", "version", "artifacts"}

    def test_schema_has_artifact_entry_def(self, schema: dict) -> None:
        assert "artifact_entry" in schema["$defs"]
        entry = schema["$defs"]["artifact_entry"]
        assert set(entry["required"]) == {"files", "format"}

    def test_format_enum_values(self, schema: dict) -> None:
        fmt = schema["$defs"]["artifact_entry"]["properties"]["format"]
        assert set(fmt["enum"]) == {"sdd-native", "watson-blueprint-v1"}

    def test_schema_has_examples(self, schema: dict) -> None:
        assert "examples" in schema
        assert len(schema["examples"]) >= 1

    def test_embedded_examples_validate(self, schema: dict) -> None:
        for _i, example in enumerate(schema["examples"]):
            jsonschema.validate(instance=example, schema=schema)
