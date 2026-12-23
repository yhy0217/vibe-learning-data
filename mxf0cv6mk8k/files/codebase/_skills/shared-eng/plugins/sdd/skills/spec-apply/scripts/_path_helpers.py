#!/usr/bin/env python3
"""
_path_helpers.py — Shared CLI flag helpers for spec-apply scripts

Provides add_path_flags() and validate_spec_dir() so that --spec-dir validation
logic is not duplicated across every script.

Dependencies: stdlib only (argparse, pathlib, sys)
"""

import argparse
import sys
from pathlib import Path


def add_path_flags(parser: argparse.ArgumentParser) -> None:
    """Add the --spec-dir optional flag to an argparse parser.

    Args:
        parser: The ArgumentParser instance to add flags to.
    """
    parser.add_argument(
        "--spec-dir",
        default=None,
        help=(
            "Path to the spec artifact directory (.specs/{spec_id}/). "
            "When provided, spec artifacts (tasks.md, execution-state.json, etc.) "
            "are resolved relative to this directory."
        ),
    )


def validate_spec_dir(path: str) -> Path:
    """Validate that a spec directory exists and contains spec.json.

    Args:
        path: The path string provided via --spec-dir.

    Returns:
        The resolved Path if valid.

    Exits:
        exit(1) with "Spec directory not found: {path}" if the directory does not exist.
        exit(1) with "No spec.json found in: {path}" if spec.json is absent.
    """
    spec_dir = Path(path)
    if not spec_dir.is_dir():
        print(f"Spec directory not found: {path}", file=sys.stderr)
        sys.exit(1)
    if not (spec_dir / "spec.json").is_file():
        print(f"No spec.json found in: {path}", file=sys.stderr)
        sys.exit(1)
    return spec_dir
