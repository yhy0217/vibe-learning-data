"""Unit tests for faire_promptfoo_provider.sandbox.

Covers:
- create_sandbox: empty sandbox, fixture copying, missing fixture
- capture_sandbox_state: text files, binary files, mixed, empty, nested dirs
"""

from __future__ import annotations

import os
from pathlib import Path

import pytest
from faire_promptfoo_provider.sandbox import (
    capture_sandbox_state,
    create_sandbox,
    sandbox,
)

# ---------------------------------------------------------------------------
# create_sandbox tests
# ---------------------------------------------------------------------------


def test_create_sandbox_empty() -> None:
    """No fixture dir → returns an empty temporary directory."""
    tmp = create_sandbox(None)
    try:
        assert os.path.isdir(tmp.name)
        assert os.listdir(tmp.name) == []
    finally:
        tmp.cleanup()


def test_create_sandbox_with_fixtures(tmp_path: Path) -> None:
    """Fixture dir copied into temp dir — all files are present."""
    fixture_dir = tmp_path / "fixtures"
    fixture_dir.mkdir()
    (fixture_dir / "hello.txt").write_text("hello world", encoding="utf-8")
    (fixture_dir / "sub").mkdir()
    (fixture_dir / "sub" / "data.txt").write_text("nested", encoding="utf-8")

    tmp = create_sandbox(str(fixture_dir))
    try:
        sandbox_root = Path(tmp.name)
        assert (sandbox_root / "hello.txt").read_text(encoding="utf-8") == "hello world"
        assert (sandbox_root / "sub" / "data.txt").read_text(
            encoding="utf-8"
        ) == "nested"
    finally:
        tmp.cleanup()


def test_create_sandbox_missing_fixture_dir(tmp_path: Path) -> None:
    """Non-existent fixture path → FileNotFoundError with expected message."""
    missing = str(tmp_path / "does_not_exist")
    with pytest.raises(
        FileNotFoundError, match=f"Fixture directory not found: {missing}"
    ):
        create_sandbox(missing)


def test_create_sandbox_missing_fixture_dir_is_file(tmp_path: Path) -> None:
    """A path pointing to a file (not a directory) also raises FileNotFoundError."""
    a_file = tmp_path / "file.txt"
    a_file.write_text("oops", encoding="utf-8")
    with pytest.raises(FileNotFoundError, match="Fixture directory not found:"):
        create_sandbox(str(a_file))


# ---------------------------------------------------------------------------
# capture_sandbox_state tests
# ---------------------------------------------------------------------------


def test_capture_sandbox_state_empty(tmp_path: Path) -> None:
    """Empty sandbox directory → empty dict and empty list."""
    files, binary = capture_sandbox_state(tmp_path)
    assert files == {}
    assert binary == []


def test_capture_sandbox_state_text_files(tmp_path: Path) -> None:
    """Text files → sandbox_files dict maps relative POSIX paths to content."""
    (tmp_path / "readme.txt").write_text("Hello!", encoding="utf-8")
    (tmp_path / "notes.md").write_text("# Notes", encoding="utf-8")

    files, binary = capture_sandbox_state(tmp_path)

    assert files == {
        "notes.md": "# Notes",
        "readme.txt": "Hello!",
    }
    assert binary == []


def test_capture_sandbox_state_binary_files(tmp_path: Path) -> None:
    """Binary files → skipped in sandbox_files, listed in sandbox_binary_files."""
    binary_file = tmp_path / "image.png"
    # Write a minimal PNG-like binary blob with non-UTF-8 bytes
    binary_file.write_bytes(
        bytes([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0xFF, 0xFE])
    )

    files, binary = capture_sandbox_state(tmp_path)

    assert files == {}
    assert binary == ["image.png"]


def test_capture_sandbox_state_mixed(tmp_path: Path) -> None:
    """Mix of text and binary files → correctly separated into each output."""
    (tmp_path / "text.txt").write_text("some text", encoding="utf-8")
    (tmp_path / "binary.bin").write_bytes(bytes(range(256)))  # contains non-UTF-8 bytes

    files, binary = capture_sandbox_state(tmp_path)

    assert "text.txt" in files
    assert files["text.txt"] == "some text"
    assert "binary.bin" in binary
    assert "binary.bin" not in files
    assert "text.txt" not in binary


def test_capture_sandbox_state_nested_dirs(tmp_path: Path) -> None:
    """Nested directory structure → relative POSIX paths used as keys."""
    (tmp_path / "a").mkdir()
    (tmp_path / "a" / "b").mkdir()
    (tmp_path / "a" / "file.txt").write_text("level1", encoding="utf-8")
    (tmp_path / "a" / "b" / "deep.txt").write_text("level2", encoding="utf-8")
    (tmp_path / "root.txt").write_text("root", encoding="utf-8")

    files, binary = capture_sandbox_state(tmp_path)

    assert set(files.keys()) == {"root.txt", "a/file.txt", "a/b/deep.txt"}
    assert files["a/file.txt"] == "level1"
    assert files["a/b/deep.txt"] == "level2"
    assert files["root.txt"] == "root"
    # All keys must use forward slashes (POSIX style)
    for key in files:
        assert "\\" not in key


# ---------------------------------------------------------------------------
# sandbox context manager tests
# ---------------------------------------------------------------------------


def test_sandbox_context_manager_captures_state(tmp_path: Path) -> None:
    """Context manager yields sandbox path and captures state on exit."""
    fixture_dir = tmp_path / "fixtures"
    fixture_dir.mkdir()
    (fixture_dir / "input.txt").write_text("initial", encoding="utf-8")

    with sandbox(str(fixture_dir)) as (path, files, binary):
        # Write a new file during "agent execution"
        (Path(path) / "output.txt").write_text("agent result", encoding="utf-8")

    # After context exit, state should be captured
    assert "input.txt" in files
    assert files["input.txt"] == "initial"
    assert "output.txt" in files
    assert files["output.txt"] == "agent result"
    assert binary == []


def test_sandbox_context_manager_empty(tmp_path: Path) -> None:
    """Context manager with no fixture dir yields an empty, writable sandbox."""
    with sandbox(None) as (path, files, binary):
        assert os.path.isdir(path)
        (Path(path) / "created.txt").write_text("new file", encoding="utf-8")

    assert files == {"created.txt": "new file"}
    assert binary == []
