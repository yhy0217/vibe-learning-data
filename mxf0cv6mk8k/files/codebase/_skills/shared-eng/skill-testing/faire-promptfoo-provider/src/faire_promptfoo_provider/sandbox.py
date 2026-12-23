"""Sandbox management for faire-promptfoo-provider.

This module provides utilities for creating isolated temporary workspaces
(sandboxes) for agent execution and capturing the resulting filesystem state.

Responsibilities:
- Create a temporary directory, optionally pre-populated from a fixture directory.
- Capture the final state of the sandbox (text files → content mapping, binary
  file list) after agent execution completes.
"""

from __future__ import annotations

import contextlib
import shutil
import tempfile
from pathlib import Path
from typing import Generator

# ---------------------------------------------------------------------------
# Sandbox creation
# ---------------------------------------------------------------------------


def create_sandbox(fixture_dir: str | Path | None) -> tempfile.TemporaryDirectory[str]:
    """Create an isolated temporary sandbox directory.

    If *fixture_dir* is provided, all files within it are copied into the new
    temporary directory before it is returned.  The caller is responsible for
    managing the lifecycle of the returned :class:`tempfile.TemporaryDirectory`
    (i.e. calling ``.cleanup()`` or using it as a context manager).

    Args:
        fixture_dir: Path to a directory whose contents should be copied into
            the sandbox, or ``None`` to start with an empty sandbox.

    Returns:
        A :class:`tempfile.TemporaryDirectory` whose ``name`` attribute is the
        absolute path to the sandbox directory.

    Raises:
        FileNotFoundError: If *fixture_dir* is provided but does not exist or
            is not a directory.  The message is
            ``"Fixture directory not found: {path}"``.
    """
    if fixture_dir is not None:
        fixture_path = Path(fixture_dir).resolve()
        if not fixture_path.is_dir():
            raise FileNotFoundError(f"Fixture directory not found: {fixture_dir}")

    tmp = tempfile.TemporaryDirectory()

    if fixture_dir is not None:
        shutil.copytree(str(fixture_path), tmp.name, dirs_exist_ok=True)

    return tmp


# ---------------------------------------------------------------------------
# State capture
# ---------------------------------------------------------------------------


def capture_sandbox_state(
    sandbox_path: str | Path,
) -> tuple[dict[str, str], list[str]]:
    """Capture the final filesystem state of a sandbox directory.

    Walks *sandbox_path* recursively.  Each file is read as UTF-8 text.  Files
    that cannot be decoded (i.e. binary files) are recorded separately.

    Args:
        sandbox_path: Absolute or relative path to the sandbox directory to
            inspect.

    Returns:
        A two-element tuple ``(sandbox_files, sandbox_binary_files)`` where:

        * ``sandbox_files`` maps each text file's POSIX-style path (relative to
          *sandbox_path*) to its UTF-8 decoded content.
        * ``sandbox_binary_files`` is a list of POSIX-style relative paths for
          files that could not be decoded as UTF-8.
    """
    root = Path(sandbox_path)
    sandbox_files: dict[str, str] = {}
    sandbox_binary_files: list[str] = []

    for file_path in sorted(root.rglob("*")):
        if not file_path.is_file():
            continue

        relative = file_path.relative_to(root)
        posix_key = relative.as_posix()

        try:
            content = file_path.read_text(encoding="utf-8")
            sandbox_files[posix_key] = content
        except (UnicodeDecodeError, ValueError):
            sandbox_binary_files.append(posix_key)

    return sandbox_files, sandbox_binary_files


# ---------------------------------------------------------------------------
# Convenience context manager
# ---------------------------------------------------------------------------


@contextlib.contextmanager
def sandbox(
    fixture_dir: str | Path | None,
) -> Generator[tuple[str, dict[str, str], list[str]], None, None]:
    """Context manager that creates a sandbox and captures its state on exit.

    Combines :func:`create_sandbox` and :func:`capture_sandbox_state` into a
    single convenience wrapper.  The sandbox directory is cleaned up
    automatically when the context exits.

    Args:
        fixture_dir: Path to a fixture directory to copy into the sandbox, or
            ``None`` for an empty sandbox.

    Yields:
        A three-element tuple ``(sandbox_dir, sandbox_files, sandbox_binary_files)``
        where *sandbox_dir* is the path to the temporary directory (populated
        lazily — ``sandbox_files`` and ``sandbox_binary_files`` are empty dicts/
        lists until the context exits).

    Raises:
        FileNotFoundError: Propagated from :func:`create_sandbox` when
            *fixture_dir* does not exist.

    Example::

        with sandbox("tests/fixtures/my_skill") as (path, files, binary):
            # run the agent inside `path`
            ...
        # after the `with` block, `files` and `binary` are populated
    """
    tmp = create_sandbox(fixture_dir)
    sandbox_files: dict[str, str] = {}
    sandbox_binary_files: list[str] = []

    try:
        yield tmp.name, sandbox_files, sandbox_binary_files
    finally:
        captured_files, captured_binary = capture_sandbox_state(tmp.name)
        sandbox_files.update(captured_files)
        sandbox_binary_files.extend(captured_binary)
        tmp.cleanup()
