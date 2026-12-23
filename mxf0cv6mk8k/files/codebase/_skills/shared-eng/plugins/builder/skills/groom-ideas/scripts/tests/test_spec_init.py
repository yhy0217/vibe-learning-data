"""Tests for spec_init.py (spec-meta generator; no filesystem bootstrap)."""

import json
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from spec_init import build_spec_meta, generate_name, main, to_title_case


def test_generate_name_spaces():
    assert generate_name("My New Feature") == "my-new-feature"


def test_generate_name_special_chars():
    result = generate_name("Brand: False OOS (Nudge)!")
    assert "--" not in result
    assert not result.startswith("-")
    assert not result.endswith("-")
    assert result == "brand-false-oos-nudge"


def test_generate_name_long_description():
    long_desc = "a" * 60
    result = generate_name(long_desc)
    assert len(result) <= 50


def test_to_title_case_simple():
    assert to_title_case("my-feature") == "My Feature"


def test_to_title_case_multi():
    assert to_title_case("brand-false-oos-nudge") == "Brand False Oos Nudge"


def _run_main_capture(monkeypatch, argv):
    import io
    from contextlib import redirect_stdout

    monkeypatch.setattr(sys, "argv", argv)
    buf = io.StringIO()
    with redirect_stdout(buf):
        main()
    return buf.getvalue()


def test_json_output_spec_meta(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    output = _run_main_capture(
        monkeypatch,
        [
            "spec_init.py",
            "--description",
            "My Test Feature",
            "--owner",
            "test@example.com",
            "--json",
        ],
    )
    result = json.loads(output)
    assert result["success"] is True
    data = result["spec_meta"]
    assert data["spec"]["description"] == "My Test Feature"
    assert data["version"] == "2.0"
    assert data["tier"] == 1
    assert data["edd_required"] is False
    assert data["linear"] == {
        "team": None,
        "project": None,
        "checkpoints": {},
        "tasks": {},
    }
    assert "spec_dir" not in result
    assert "spec_file" not in result


def test_owner_is_not_inferred_from_git(monkeypatch):
    """Owner comes from Linear (passed via --owner), never from git config."""
    output = _run_main_capture(
        monkeypatch,
        ["spec_init.py", "--description", "My Test Feature", "--json"],
    )
    assert json.loads(output)["owner"] == ""


def test_missing_description_exits(monkeypatch):
    monkeypatch.setattr(sys, "argv", ["spec_init.py"])
    with pytest.raises(SystemExit) as exc_info:
        main()
    assert exc_info.value.code != 0


def test_tier_and_flags_are_recorded(monkeypatch):
    output = _run_main_capture(
        monkeypatch,
        [
            "spec_init.py",
            "--description",
            "Revamp brand onboarding",
            "--tier",
            "3",
            "--edd",
            "--learning-xp",
            "--json",
        ],
    )
    result = json.loads(output)
    data = result["spec_meta"]

    assert result["success"] is True
    assert data["tier"] == 3
    assert data["edd_required"] is True
    assert data["learning_xp"] is True


def test_invalid_tier_rejected(monkeypatch):
    monkeypatch.setattr(
        sys, "argv", ["spec_init.py", "--description", "Nope", "--tier", "4"]
    )
    with pytest.raises(SystemExit) as exc:
        main()
    assert exc.value.code == 2


def test_build_spec_meta_shape():
    data = build_spec_meta(
        name="foo-bar",
        description="desc",
        tier=2,
        edd_required=True,
        learning_xp=False,
    )
    assert data["id"].endswith("-foo-bar")
    assert data["spec"]["name"] == "Foo Bar"
