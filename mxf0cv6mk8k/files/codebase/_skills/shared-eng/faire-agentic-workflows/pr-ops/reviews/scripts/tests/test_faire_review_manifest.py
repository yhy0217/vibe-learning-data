"""Tests for faire-review.manifest.json, read by `faire agent faire-review`."""

from __future__ import annotations

import json
import os
import re
from pathlib import Path

import pytest

_MANIFEST_PATH = Path(__file__).parents[3] / "faire-review.manifest.json"

# Faire/ai-executor release tags, for example v2026.10.08-174049.
_RELEASE_TAG = re.compile(r"v\d{4}\.\d{2}\.\d{2}-\d{6}")

_EXPECTED_TYPES = {
    "launcher_api": int,
    "launcher": str,
    "min_faire_agent_version": str,
}


@pytest.fixture
def manifest() -> dict:
    data = json.loads(_MANIFEST_PATH.read_text())
    assert isinstance(data, dict)
    return data


def test_manifest_has_the_required_keys(manifest: dict) -> None:
    # Extra keys are allowed: the CLI ignores keys that it does not know.
    assert set(_EXPECTED_TYPES) <= set(manifest)


def test_manifest_values_have_the_expected_types(manifest: dict) -> None:
    for key, expected_type in _EXPECTED_TYPES.items():
        value = manifest[key]
        # bool is a subclass of int; `true` is not a valid launcher_api.
        assert not isinstance(value, bool), key
        assert isinstance(value, expected_type), key


def test_launcher_api_is_a_positive_integer(manifest: dict) -> None:
    assert manifest["launcher_api"] >= 1


def test_min_faire_agent_version_is_a_release_tag(manifest: dict) -> None:
    assert _RELEASE_TAG.fullmatch(manifest["min_faire_agent_version"])


def test_launcher_path_exists_and_is_executable(manifest: dict) -> None:
    launcher = Path(manifest["launcher"])
    assert not launcher.is_absolute()

    manifest_dir = _MANIFEST_PATH.parent.resolve()
    resolved = (manifest_dir / launcher).resolve()
    assert resolved.is_relative_to(manifest_dir)
    assert resolved.is_file()
    assert os.access(resolved, os.X_OK)
