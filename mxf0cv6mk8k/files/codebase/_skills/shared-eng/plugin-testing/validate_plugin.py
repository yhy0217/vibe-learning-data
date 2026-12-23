#!/usr/bin/env python3
"""Cursor plugin manifest validation script.

Validates .cursor-plugin/plugin.json manifests against the official Cursor JSON
Schema, checks that referenced paths exist, and verifies cross-manifest
consistency between .claude-plugin/ and .cursor-plugin/.

Note: .claude-plugin/plugin.json is validated by the official Claude Code CLI:
  npx @anthropic-ai/claude-code plugin validate <plugin-dir>

Usage:
    python validate_plugin.py [--repo-root <path>] <plugin-dir> [plugin-dir ...]

Examples:
    python validate_plugin.py --repo-root "$(pwd)" plugins/sdd plugins/pr-review
"""

import argparse
import json
import os
import re
import sys
from dataclasses import dataclass
from pathlib import Path

import jsonschema

SCHEMAS_DIR = Path(__file__).parent / "schemas"


@dataclass
class ValidationIssue:
    file: Path
    message: str
    line: int | None = None
    col: int | None = None

    def __str__(self) -> str:
        loc = f":{self.line}" if self.line is not None else ""
        if self.line is not None and self.col is not None:
            loc += f":{self.col}"
        return f"  [{self.file}{loc}] {self.message}"


def _is_github_actions() -> bool:
    return os.environ.get("GITHUB_ACTIONS") == "true"


def _github_annotation(issue: ValidationIssue) -> str:
    """Format a ValidationIssue as a GitHub Actions ::error:: annotation."""
    parts = [f"file={issue.file}"]
    if issue.line is not None:
        parts.append(f"line={issue.line}")
    if issue.col is not None:
        parts.append(f"col={issue.col}")
    parts.append("title=Plugin Validation Error")
    return f"::error {','.join(parts)}::{issue.message}"


def _json_line_for_key(file_path: Path, key: str) -> int | None:
    """Return approximate 1-based line number for a JSON key in the file."""
    try:
        raw = file_path.read_text()
    except OSError:
        return None
    pattern = re.compile(rf'"{re.escape(key)}"\s*:')
    for lineno, line in enumerate(raw.splitlines(), 1):
        if pattern.search(line):
            return lineno
    return None


def load_schema(name: str) -> dict:
    path = SCHEMAS_DIR / f"{name}.schema.json"
    with path.open() as f:
        return json.load(f)


def load_json(path: Path) -> tuple[dict | None, ValidationIssue | None]:
    """Returns (data, issue). issue is None on success."""
    if not path.exists():
        return None, ValidationIssue(file=path, message=f"File not found: {path}")
    try:
        with path.open() as f:
            return json.load(f), None
    except json.JSONDecodeError as e:
        return None, ValidationIssue(
            file=path,
            message=f"Invalid JSON: {e.msg}",
            line=e.lineno,
            col=e.colno,
        )


def validate_against_schema(
    data: dict, schema: dict, path: Path
) -> list[ValidationIssue]:
    issues: list[ValidationIssue] = []
    validator = jsonschema.Draft7Validator(schema)
    for error in sorted(validator.iter_errors(data), key=lambda e: list(e.path)):
        json_path = list(error.path)
        field = ".".join(str(p) for p in json_path) or "(root)"
        # Use the last string key in the path to find an approximate line number
        str_key = next((k for k in reversed(json_path) if isinstance(k, str)), None)
        line = _json_line_for_key(path, str_key) if str_key else None
        issues.append(
            ValidationIssue(file=path, message=f"{field}: {error.message}", line=line)
        )
    return issues


def _check_paths(
    manifest_path: Path,
    plugin_dir: Path,
    data: dict,
    field: str,
    issues: list[ValidationIssue],
) -> None:
    """Check that paths referenced by stringOrStringArray fields exist."""
    value = data.get(field)
    if value is None:
        return
    paths = [value] if isinstance(value, str) else value
    line = _json_line_for_key(manifest_path, field)
    for p in paths:
        resolved = plugin_dir / p
        if not resolved.exists():
            issues.append(
                ValidationIssue(
                    file=manifest_path,
                    message=f"{field}: referenced path does not exist: {resolved}",
                    line=line,
                )
            )


def validate_plugin_dir(plugin_dir: Path) -> list[ValidationIssue]:
    """Validate a plugin directory's Cursor manifest. Returns list of issues."""
    issues: list[ValidationIssue] = []

    # Check if plugin directory exists
    if not plugin_dir.exists():
        issues.append(
            ValidationIssue(
                file=plugin_dir / ".cursor-plugin" / "plugin.json",
                message=f"Plugin directory does not exist: {plugin_dir}",
            )
        )
        return issues

    if not plugin_dir.is_dir():
        issues.append(
            ValidationIssue(
                file=plugin_dir / ".cursor-plugin" / "plugin.json",
                message=f"Plugin path exists but is not a directory: {plugin_dir}",
            )
        )
        return issues

    cursor_plugin_dir = plugin_dir / ".cursor-plugin"
    cursor_manifest_path = cursor_plugin_dir / "plugin.json"
    claude_manifest_path = plugin_dir / ".claude-plugin" / "plugin.json"

    # --- Validate .cursor-plugin/plugin.json ---
    # Claude-only plugins omit the `.cursor-plugin/` directory entirely; treat
    # that as intentional and skip Cursor validation for this plugin.
    if not cursor_plugin_dir.exists():
        cursor_data = None
    else:
        cursor_data, issue = load_json(cursor_manifest_path)
        if issue:
            # Provide clearer error message when manifest is missing from existing directory
            if not cursor_manifest_path.exists():
                issues.append(
                    ValidationIssue(
                        file=cursor_manifest_path,
                        message=f"Plugin directory exists but manifest is missing: {cursor_manifest_path}",
                    )
                )
            else:
                issues.append(issue)
            cursor_data = None
        else:
            schema = load_schema("cursor-plugin")
            issues.extend(
                validate_against_schema(cursor_data, schema, cursor_manifest_path)
            )

    # --- Validate referenced paths (stringOrStringArray fields) ---
    if cursor_data:
        for field in ("skills", "agents", "commands", "rules"):
            _check_paths(cursor_manifest_path, plugin_dir, cursor_data, field, issues)

    # --- Cross-manifest consistency (name/description/version must match) ---
    claude_data, _ = load_json(claude_manifest_path)
    if claude_data and cursor_data:
        for field in ["name", "description", "version"]:
            claude_val = claude_data.get(field)
            cursor_val = cursor_data.get(field)
            if claude_val != cursor_val:
                line = _json_line_for_key(cursor_manifest_path, field)
                issues.append(
                    ValidationIssue(
                        file=cursor_manifest_path,
                        message=(
                            f"Cross-manifest mismatch for '{field}': "
                            f".claude-plugin={claude_val!r} vs .cursor-plugin={cursor_val!r}"
                        ),
                        line=line,
                    )
                )

    return issues


def main() -> int:
    parser = argparse.ArgumentParser(description="Validate Cursor plugin manifests")
    parser.add_argument(
        "plugin_dirs",
        nargs="+",
        type=Path,
        help="Plugin directories to validate (e.g. plugins/sdd)",
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=None,
        help="Repository root for resolving relative plugin paths (defaults to cwd)",
    )
    args = parser.parse_args()

    repo_root = args.repo_root if args.repo_root is not None else Path.cwd()
    all_issues: dict[str, list[ValidationIssue]] = {}

    for plugin_dir in args.plugin_dirs:
        resolved = plugin_dir if plugin_dir.is_absolute() else repo_root / plugin_dir
        label = str(plugin_dir)
        print(f"Validating Cursor plugin: {label}")
        issues = validate_plugin_dir(resolved)
        if issues:
            all_issues[label] = issues
        else:
            print(f"  ✔ {label} — passed")

    if all_issues:
        print("\nValidation FAILED:")
        for label, issues in all_issues.items():
            print(f"\n{label}:")
            for issue in issues:
                print(issue)
                if _is_github_actions():
                    print(_github_annotation(issue))
        return 1

    print("\n✔ All validations passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
