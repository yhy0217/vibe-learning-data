#!/usr/bin/env python3
"""Validate marketplace.json files for Claude, Cursor, and Codex plugins.

Checks:
1. Plugin source paths start with './' for relative paths
2. Plugin source paths resolve to actual plugin directories
3. Referenced plugins have valid manifests (.claude-plugin/plugin.json,
   .cursor-plugin/plugin.json, or .codex-plugin/plugin.json for Codex)
4. Cross-marketplace consistency between Claude and Cursor versions
5. No use of pluginRoot metadata (documentation-only, causes confusion)
6. Codex repo marketplace: local source objects with path under repo root

Usage:
    python validate_marketplace.py [--repo-root <path>]

Examples:
    python validate_marketplace.py
    python validate_marketplace.py --repo-root /path/to/repo
"""

import argparse
import sys
from pathlib import Path
from typing import Any, NotRequired, TypedDict

from validate_plugin import (
    ValidationIssue,
    _github_annotation,
    _is_github_actions,
    _json_line_for_key,
    load_json,
)


class PluginMetadata(TypedDict):
    """Metadata block in marketplace.json."""

    description: NotRequired[str]
    version: NotRequired[str]
    pluginRoot: NotRequired[str]


class PluginAuthor(TypedDict):
    """Author information for a plugin."""

    name: str
    email: NotRequired[str]


class GitHubSource(TypedDict):
    """GitHub source type."""

    source: str  # "github"
    repo: str
    ref: NotRequired[str]
    sha: NotRequired[str]


class PluginEntry(TypedDict):
    """Plugin entry in marketplace.json."""

    name: str
    source: str | GitHubSource | dict[str, Any]
    description: NotRequired[str]
    version: NotRequired[str]
    category: NotRequired[str]
    tags: NotRequired[list[str]]
    author: NotRequired[PluginAuthor]


class MarketplaceOwner(TypedDict):
    """Owner information for marketplace."""

    name: str
    email: NotRequired[str]


class MarketplaceData(TypedDict):
    """Top-level marketplace.json structure."""

    name: str
    owner: MarketplaceOwner
    metadata: NotRequired[PluginMetadata]
    plugins: list[PluginEntry]


def validate_marketplace(
    marketplace_path: Path, repo_root: Path, platform: str
) -> list[ValidationIssue]:
    """Validate a marketplace.json file.

    Args:
        marketplace_path: Path to marketplace.json
        repo_root: Repository root directory
        platform: 'claude', 'cursor', or 'codex'

    Returns:
        List of validation issues (empty if valid)
    """
    issues: list[ValidationIssue] = []

    # Load marketplace.json
    data, load_issue = load_json(marketplace_path)
    if load_issue:
        return [load_issue]

    # Type hint for the loaded data
    marketplace: MarketplaceData = data  # type: ignore

    # Check for pluginRoot metadata (discouraged - documentation only, causes confusion)
    metadata = marketplace.get("metadata", {})
    if "pluginRoot" in metadata:
        line = _json_line_for_key(marketplace_path, "pluginRoot")
        issues.append(
            ValidationIssue(
                file=marketplace_path,
                message=(
                    "metadata.pluginRoot is discouraged: it's documentation-only and doesn't "
                    "affect path resolution. Use full relative paths (e.g., './plugins/name') instead."
                ),
                line=line,
            )
        )

    # Validate each plugin entry
    plugins: list[PluginEntry] = marketplace.get("plugins", [])
    for idx, plugin in enumerate(plugins):
        plugin_name: str = plugin.get("name", f"<plugin {idx}>")
        source: str | dict[str, Any] | None = plugin.get("source")

        if not source:
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Plugin '{plugin_name}': missing 'source' field",
                )
            )
            continue

        # Only validate relative path sources (strings starting with ./)
        if not isinstance(source, str):
            # Object sources (github, npm, etc.) are handled by Claude CLI
            continue

        # Check that relative paths start with './'
        if not source.startswith("./"):
            line = _json_line_for_key(marketplace_path, "source")
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': source path must start with './' "
                        f"(got: {source!r}). Relative paths resolve from repo root."
                    ),
                    line=line,
                )
            )
            continue

        # Resolve plugin directory path safely
        # Paths are relative to marketplace root (repo root), not to .claude-plugin/
        # Use Path() to normalize and reject path traversal attempts
        try:
            plugin_path = (repo_root / source).resolve()
            # Ensure the resolved path is within repo_root (prevent path traversal)
            plugin_path.relative_to(repo_root.resolve())
        except (ValueError, RuntimeError):
            line = _json_line_for_key(marketplace_path, "source")
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': source path escapes repository root "
                        f"(got: {source!r}). Paths must stay within the repository."
                    ),
                    line=line,
                )
            )
            continue

        # Check that plugin directory exists
        if not plugin_path.exists():
            line = _json_line_for_key(marketplace_path, "source")
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Plugin '{plugin_name}': source path does not exist: {plugin_path}",
                    line=line,
                )
            )
            continue

        if not plugin_path.is_dir():
            line = _json_line_for_key(marketplace_path, "source")
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Plugin '{plugin_name}': source path is not a directory: {plugin_path}",
                    line=line,
                )
            )
            continue

        # Check that plugin has valid manifest for this platform
        if platform == "claude":
            manifest_path = plugin_path / ".claude-plugin" / "plugin.json"
        elif platform == "codex":
            manifest_path = plugin_path / ".codex-plugin" / "plugin.json"
        else:
            manifest_path = plugin_path / ".cursor-plugin" / "plugin.json"

        if not manifest_path.exists():
            line = _json_line_for_key(marketplace_path, "source")
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': referenced plugin directory exists but "
                        f"manifest not found: {manifest_path}"
                    ),
                    line=line,
                )
            )

    return issues


def validate_codex_marketplace(
    marketplace_path: Path, repo_root: Path
) -> list[ValidationIssue]:
    """Validate OpenAI Codex repo marketplace (.agents/plugins/marketplace.json).

    Expects each plugin ``source`` to be ``{"source": "local", "path": "./..."}``
    and a ``.codex-plugin/plugin.json`` under the resolved plugin directory.
    """
    issues: list[ValidationIssue] = []

    data, load_issue = load_json(marketplace_path)
    if load_issue:
        return [load_issue]

    marketplace: dict[str, Any] = data  # type: ignore[assignment]

    plugins_raw = marketplace.get("plugins", [])
    if not isinstance(plugins_raw, list):
        issues.append(
            ValidationIssue(
                file=marketplace_path,
                message="Codex marketplace: top-level 'plugins' must be a list",
            )
        )
        return issues

    for idx, plugin_any in enumerate(plugins_raw):
        if not isinstance(plugin_any, dict):
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Codex marketplace: plugins[{idx}] must be an object",
                )
            )
            continue

        plugin: dict[str, Any] = plugin_any
        plugin_name: str = str(plugin.get("name", f"<plugin {idx}>"))
        source = plugin.get("source")

        if not source:
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Plugin '{plugin_name}': missing 'source' field",
                )
            )
            continue

        if isinstance(source, str):
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': Codex marketplace expects "
                        f'"source": {{"source": "local", "path": "./..."}}, not a string'
                    ),
                )
            )
            continue

        if not isinstance(source, dict):
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Plugin '{plugin_name}': 'source' must be an object",
                )
            )
            continue

        kind = source.get("source")
        if kind != "local":
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': only local Codex sources are validated "
                        f"here (got source.source={kind!r})"
                    ),
                )
            )
            continue

        rel_path = source.get("path")
        if not rel_path or not isinstance(rel_path, str):
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Plugin '{plugin_name}': local source missing string 'path'",
                )
            )
            continue

        if not rel_path.startswith("./"):
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': source.path must start with './' "
                        f"(got: {rel_path!r}). Paths resolve from repo root."
                    ),
                )
            )
            continue

        try:
            plugin_path = (repo_root / rel_path).resolve()
            plugin_path.relative_to(repo_root.resolve())
        except (ValueError, RuntimeError):
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': source.path escapes repository root "
                        f"(got: {rel_path!r})"
                    ),
                )
            )
            continue

        if not plugin_path.exists():
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': source.path does not exist: {plugin_path}"
                    ),
                )
            )
            continue

        if not plugin_path.is_dir():
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': source.path is not a directory: {plugin_path}"
                    ),
                )
            )
            continue

        manifest_path = plugin_path / ".codex-plugin" / "plugin.json"
        if not manifest_path.exists():
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=(
                        f"Plugin '{plugin_name}': Codex manifest not found: {manifest_path}"
                    ),
                )
            )

        policy = plugin.get("policy")
        if not isinstance(policy, dict):
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Plugin '{plugin_name}': missing or invalid 'policy' object",
                )
            )
        else:
            if "installation" not in policy:
                issues.append(
                    ValidationIssue(
                        file=marketplace_path,
                        message=(
                            f"Plugin '{plugin_name}': policy.installation is required "
                            "for Codex marketplace entries"
                        ),
                    )
                )
            if "authentication" not in policy:
                issues.append(
                    ValidationIssue(
                        file=marketplace_path,
                        message=(
                            f"Plugin '{plugin_name}': policy.authentication is required "
                            "for Codex marketplace entries"
                        ),
                    )
                )

        if "category" not in plugin:
            issues.append(
                ValidationIssue(
                    file=marketplace_path,
                    message=f"Plugin '{plugin_name}': 'category' is required for Codex marketplace entries",
                )
            )

    return issues


def validate_cross_marketplace_consistency(
    claude_path: Path,
    cursor_path: Path,
) -> list[ValidationIssue]:
    """Check that Claude and Cursor marketplace.json files are consistent."""
    issues: list[ValidationIssue] = []

    claude_data, claude_issue = load_json(claude_path)
    cursor_data, cursor_issue = load_json(cursor_path)

    if claude_issue or cursor_issue:
        # Already reported by individual validation
        return []

    # Type hints for loaded data
    claude_marketplace: MarketplaceData = claude_data  # type: ignore
    cursor_marketplace: MarketplaceData = cursor_data  # type: ignore

    # Check that plugin lists match (same names and sources)
    claude_plugins = {
        p["name"]: p.get("source") for p in claude_marketplace.get("plugins", [])
    }
    cursor_plugins = {
        p["name"]: p.get("source") for p in cursor_marketplace.get("plugins", [])
    }

    # Plugins only in Claude — allowed when the plugin opts out of Cursor by
    # omitting the `.cursor-plugin/` directory. Otherwise, flag as mismatch.
    claude_only = set(claude_plugins.keys()) - set(cursor_plugins.keys())
    repo_root = claude_path.parent.parent
    unintended_claude_only = sorted(
        name
        for name in claude_only
        if (repo_root / (claude_plugins[name] or "") / ".cursor-plugin").is_dir()
    )
    if unintended_claude_only:
        issues.append(
            ValidationIssue(
                file=cursor_path,
                message=(
                    "Plugins in Claude marketplace but not Cursor "
                    f"(and still have a .cursor-plugin/ directory): "
                    f"{', '.join(unintended_claude_only)}"
                ),
            )
        )

    # Plugins only in Cursor
    cursor_only = set(cursor_plugins.keys()) - set(claude_plugins.keys())
    if cursor_only:
        issues.append(
            ValidationIssue(
                file=claude_path,
                message=f"Plugins in Cursor marketplace but not Claude: {', '.join(sorted(cursor_only))}",
            )
        )

    # Check that common plugins have same sources
    common_plugins = set(claude_plugins.keys()) & set(cursor_plugins.keys())
    for name in common_plugins:
        claude_src = claude_plugins[name]
        cursor_src = cursor_plugins[name]
        if claude_src != cursor_src:
            issues.append(
                ValidationIssue(
                    file=cursor_path,
                    message=(
                        f"Plugin '{name}' has different sources: "
                        f"Claude={claude_src!r} vs Cursor={cursor_src!r}"
                    ),
                )
            )

    return issues


def main() -> int:
    parser = argparse.ArgumentParser(description="Validate marketplace.json files")
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=None,
        help="Repository root (defaults to parent of .claude-plugin/)",
    )
    args = parser.parse_args()

    # Find marketplace.json files
    if args.repo_root:
        repo_root = args.repo_root
    else:
        # Assume we're running from plugin-testing/ directory
        repo_root = Path(__file__).parent.parent

    claude_marketplace = repo_root / ".claude-plugin" / "marketplace.json"
    cursor_marketplace = repo_root / ".cursor-plugin" / "marketplace.json"

    all_issues: list[ValidationIssue] = []

    # Validate Claude marketplace
    if claude_marketplace.exists():
        print(f"Validating Claude marketplace: {claude_marketplace}")
        issues = validate_marketplace(claude_marketplace, repo_root, "claude")
        if issues:
            all_issues.extend(issues)
        else:
            print("  ✔ Claude marketplace — passed")
    else:
        print(f"⚠ Claude marketplace not found: {claude_marketplace}")

    # Validate Cursor marketplace
    if cursor_marketplace.exists():
        print(f"Validating Cursor marketplace: {cursor_marketplace}")
        issues = validate_marketplace(cursor_marketplace, repo_root, "cursor")
        if issues:
            all_issues.extend(issues)
        else:
            print("  ✔ Cursor marketplace — passed")
    else:
        print(f"⚠ Cursor marketplace not found: {cursor_marketplace}")

    codex_marketplace = repo_root / ".agents" / "plugins" / "marketplace.json"
    if codex_marketplace.exists():
        print(f"Validating Codex marketplace: {codex_marketplace}")
        issues = validate_codex_marketplace(codex_marketplace, repo_root)
        if issues:
            all_issues.extend(issues)
        else:
            print("  ✔ Codex marketplace — passed")
    else:
        print(f"⚠ Codex marketplace not found: {codex_marketplace}")

    # Check cross-marketplace consistency
    if claude_marketplace.exists() and cursor_marketplace.exists():
        print("Checking cross-marketplace consistency...")
        issues = validate_cross_marketplace_consistency(
            claude_marketplace, cursor_marketplace
        )
        if issues:
            all_issues.extend(issues)
        else:
            print("  ✔ Cross-marketplace consistency — passed")

    # Report results
    if all_issues:
        print("\n❌ Validation FAILED:")
        for issue in all_issues:
            print(issue)
            if _is_github_actions():
                print(_github_annotation(issue))
        return 1

    print("\n✅ All marketplace validations passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
