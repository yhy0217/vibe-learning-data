"""Tests for spec_init.py"""

import json
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from spec_init import generate_name, main, to_title_case

# --- generate_name ---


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


# --- to_title_case ---


def test_to_title_case_simple():
    assert to_title_case("my-feature") == "My Feature"


def test_to_title_case_multi():
    assert to_title_case("brand-false-oos-nudge") == "Brand False Oos Nudge"


# --- integration tests via main() ---


def _run_main_capture(monkeypatch, argv, tmp_path):
    import io
    from contextlib import redirect_stdout

    monkeypatch.setattr(sys, "argv", argv)
    buf = io.StringIO()
    with redirect_stdout(buf):
        main()
    return buf.getvalue()


def test_successful_init(tmp_path, monkeypatch):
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
        tmp_path,
    )
    result = json.loads(output)
    assert result["success"] is True
    spec_file = tmp_path / result["spec_file"]
    assert spec_file.exists()
    data = json.loads(spec_file.read_text())
    assert data["spec"]["description"] == "My Test Feature"
    assert data["type"] == "product_feature"


def test_duplicate_spec_exits(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)

    monkeypatch.setattr(
        sys, "argv", ["spec_init.py", "--description", "Duplicate Test"]
    )
    main()  # first run succeeds

    monkeypatch.setattr(
        sys, "argv", ["spec_init.py", "--description", "Duplicate Test"]
    )
    with pytest.raises(SystemExit) as exc_info:
        main()
    assert exc_info.value.code == 1


def test_missing_description_exits(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(sys, "argv", ["spec_init.py"])
    with pytest.raises(SystemExit) as exc_info:
        main()
    assert exc_info.value.code != 0


def test_invalid_type_exits(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(
        sys,
        "argv",
        ["spec_init.py", "--description", "Test", "--type", "invalid_type"],
    )
    with pytest.raises(SystemExit) as exc_info:
        main()
    assert exc_info.value.code != 0


def test_quick_change_type_accepted(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    output = _run_main_capture(
        monkeypatch,
        [
            "spec_init.py",
            "--description",
            "Fix the false OOS nudge",
            "--type",
            "quick_change",
            "--json",
        ],
        tmp_path,
    )
    result = json.loads(output)
    spec_file = tmp_path / result["spec_file"]
    data = json.loads(spec_file.read_text())

    assert result["success"] is True
    assert data["type"] == "quick_change"


def test_json_output(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    output = _run_main_capture(
        monkeypatch,
        ["spec_init.py", "--description", "JSON Output Test", "--json"],
        tmp_path,
    )
    result = json.loads(output)
    assert result["success"] is True
    assert "spec_dir" in result
    assert "spec_name" in result
    assert "spec_file" in result


def test_uses_existing_local_gitignore_pattern(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    gitignore = tmp_path / ".gitignore"
    gitignore.write_text(".local/\n", encoding="utf-8")

    _run_main_capture(
        monkeypatch,
        ["spec_init.py", "--description", "Existing Local Pattern", "--json"],
        tmp_path,
    )

    assert gitignore.read_text(encoding="utf-8") == ".local/\n"


def test_does_not_add_legacy_draft_gitignore_pattern(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)

    _run_main_capture(
        monkeypatch,
        ["spec_init.py", "--description", "Draft Ignore Test", "--json"],
        tmp_path,
    )

    gitignore = tmp_path / ".gitignore"
    assert ".specs/**/.local/" in gitignore.read_text(encoding="utf-8")
    assert ".specs/**/.draft/" not in gitignore.read_text(encoding="utf-8")
