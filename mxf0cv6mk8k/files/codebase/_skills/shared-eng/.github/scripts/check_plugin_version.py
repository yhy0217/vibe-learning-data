"""Validate distributed plugin version sync for changed plugins.

This script enforces two rules:
1. Distributed plugin manifests and marketplace entries must always match.
2. Plugin source changes must also bump the plugin manifest version.

Internal-only plugins such as `agent-plugins` are excluded, and so are
`.fsr.yml` review-routing files at any depth.
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path, PurePosixPath
from typing import Any

INTERNAL_ONLY_PLUGINS = {"agent-plugins"}
IGNORED_PLUGIN_FILES = {"AGENTS.md", "CLAUDE.md"}
IGNORED_PLUGIN_FILE_NAMES_ANY_DEPTH = {".fsr.yml"}
EMPTY_MARKETPLACE: dict[str, list[dict[str, Any]]] = {"plugins": []}


@dataclass(frozen=True)
class PluginCheck:
    plugin_dir: str
    require_bump: bool


def parse_args() -> argparse.Namespace:
    """Parse command-line arguments."""
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-sha", required=True)
    parser.add_argument("--head-sha", required=True)
    parser.add_argument("--repo-root", default=".")
    return parser.parse_args()


def git_output(
    repo_root: Path,
    *args: str,
    check: bool = True,
) -> str:
    """Run a git command and return stdout."""
    result = subprocess.run(
        ["git", *args],
        cwd=repo_root,
        check=check,
        capture_output=True,
        text=True,
    )
    return result.stdout


def diff_files(repo_root: Path, base_sha: str, head_sha: str, *paths: str) -> list[str]:
    """Return changed file paths between two revisions."""
    stdout = git_output(
        repo_root,
        "diff",
        "--name-only",
        base_sha,
        head_sha,
        "--",
        *paths,
    )
    return [line for line in stdout.splitlines() if line]


def load_json_file(path: Path) -> dict[str, Any]:
    """Load JSON from disk."""
    return json.loads(path.read_text())


def load_json_at_revision(repo_root: Path, revision_path: str) -> dict[str, Any]:
    """Load JSON from git at a revision path, or an empty marketplace if missing."""
    result = subprocess.run(
        ["git", "show", revision_path],
        cwd=repo_root,
        check=False,
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        return EMPTY_MARKETPLACE
    return json.loads(result.stdout)


def manifest_version_at_revision(repo_root: Path, revision_path: str) -> str:
    """Return a plugin manifest version from git, defaulting to 0.0.0."""
    result = subprocess.run(
        ["git", "show", revision_path],
        cwd=repo_root,
        check=False,
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        return "0.0.0"
    return json.loads(result.stdout)["version"]


def plugin_source_changes(changed_paths: list[str]) -> set[str]:
    """Return changed plugin directories that count as plugin source edits."""
    plugins: set[str] = set()
    for path in changed_paths:
        parts = PurePosixPath(path).parts
        if len(parts) < 3 or parts[0] != "plugins":
            continue
        plugin_name = parts[1]
        if plugin_name in INTERNAL_ONLY_PLUGINS:
            continue
        if len(parts) == 3 and parts[2] in IGNORED_PLUGIN_FILES:
            continue
        if parts[-1] in IGNORED_PLUGIN_FILE_NAMES_ANY_DEPTH:
            continue
        plugins.add(f"plugins/{plugin_name}")
    return plugins


def marketplace_index(data: dict[str, Any]) -> dict[str, dict[str, Any]]:
    """Index marketplace entries by plugin name."""
    return {entry["name"]: entry for entry in data.get("plugins", [])}


def codex_marketplace_changes(
    repo_root: Path, base_sha: str, head_sha: str
) -> set[str]:
    """Return plugin directories whose Codex marketplace entry changed."""
    head_path = repo_root / ".agents" / "plugins" / "marketplace.json"
    if not head_path.exists():
        return set()
    head_data = load_json_file(head_path)
    base_data = load_json_at_revision(
        repo_root, f"{base_sha}:.agents/plugins/marketplace.json"
    )

    def index_by_name(data: dict[str, Any]) -> dict[str, dict[str, Any]]:
        return {entry["name"]: entry for entry in data.get("plugins", [])}

    head_idx = index_by_name(head_data)
    base_idx = index_by_name(base_data)
    changed_dirs: set[str] = set()
    for name in set(head_idx) | set(base_idx):
        if head_idx.get(name) == base_idx.get(name):
            continue
        entry = head_idx.get(name) or base_idx.get(name)
        if not entry:
            continue
        source = entry.get("source")
        if isinstance(source, dict) and source.get("source") == "local":
            path_val = source.get("path")
            if isinstance(path_val, str) and path_val.startswith("./"):
                changed_dirs.add(path_val.removeprefix("./"))
    return changed_dirs


def marketplace_changes(
    head_cursor: dict[str, dict[str, Any]],
    head_claude: dict[str, dict[str, Any]],
    base_cursor: dict[str, dict[str, Any]],
    base_claude: dict[str, dict[str, Any]],
) -> set[str]:
    """Return plugin directories whose marketplace entries changed."""
    changed: set[str] = set()
    names = sorted(
        set(head_cursor) | set(head_claude) | set(base_cursor) | set(base_claude)
    )
    for name in names:
        if name in INTERNAL_ONLY_PLUGINS:
            continue
        if head_cursor.get(name) != base_cursor.get(name) or head_claude.get(
            name
        ) != base_claude.get(name):
            changed.add(f"plugins/{name}")
    return changed


def resolve_checks(repo_root: Path, base_sha: str, head_sha: str) -> list[PluginCheck]:
    """Resolve plugin checks from source and marketplace changes."""
    source_plugins = plugin_source_changes(
        diff_files(repo_root, base_sha, head_sha, "plugins")
    )

    marketplace_paths = diff_files(
        repo_root,
        base_sha,
        head_sha,
        ".claude-plugin/marketplace.json",
        ".cursor-plugin/marketplace.json",
        ".agents/plugins/marketplace.json",
    )

    head_cursor = marketplace_index(
        load_json_file(repo_root / ".cursor-plugin" / "marketplace.json")
    )
    head_claude = marketplace_index(
        load_json_file(repo_root / ".claude-plugin" / "marketplace.json")
    )
    base_cursor = marketplace_index(
        load_json_at_revision(repo_root, f"{base_sha}:.cursor-plugin/marketplace.json")
    )
    base_claude = marketplace_index(
        load_json_at_revision(repo_root, f"{base_sha}:.claude-plugin/marketplace.json")
    )

    claude_cursor_paths = {
        ".claude-plugin/marketplace.json",
        ".cursor-plugin/marketplace.json",
    }
    marketplace_plugins: set[str] = set()
    changed_marketplace_paths = set(marketplace_paths)
    if changed_marketplace_paths & claude_cursor_paths:
        marketplace_plugins |= marketplace_changes(
            head_cursor, head_claude, base_cursor, base_claude
        )
    if ".agents/plugins/marketplace.json" in changed_marketplace_paths:
        marketplace_plugins |= codex_marketplace_changes(repo_root, base_sha, head_sha)

    checks: list[PluginCheck] = []
    for plugin_dir in sorted(source_plugins | marketplace_plugins):
        plugin_name = plugin_dir.removeprefix("plugins/")
        is_distributed = any(
            plugin_name in marketplace
            for marketplace in (head_cursor, head_claude, base_cursor, base_claude)
        )
        if not is_distributed:
            continue
        checks.append(
            PluginCheck(
                plugin_dir=plugin_dir,
                require_bump=plugin_dir in source_plugins,
            )
        )
    return checks


def version_tuple(version: str) -> tuple[int, ...]:
    """Convert a semver string into a comparable tuple."""
    return tuple(int(part) for part in version.split("."))


def validate_plugin(repo_root: Path, base_sha: str, check: PluginCheck) -> list[str]:
    """Validate one plugin check entry and return error messages."""
    plugin_name = Path(check.plugin_dir).name
    claude_manifest = repo_root / check.plugin_dir / ".claude-plugin" / "plugin.json"
    cursor_plugin_dir = repo_root / check.plugin_dir / ".cursor-plugin"
    cursor_manifest = cursor_plugin_dir / "plugin.json"
    claude_only = not cursor_plugin_dir.exists()
    cursor_marketplace = marketplace_index(
        load_json_file(repo_root / ".cursor-plugin" / "marketplace.json")
    )
    claude_marketplace = marketplace_index(
        load_json_file(repo_root / ".claude-plugin" / "marketplace.json")
    )

    if not claude_manifest.exists():
        # Plugin fully deleted: the Claude manifest is gone. This is a valid
        # removal as long as no marketplace still lists the plugin; otherwise
        # the marketplace entry is dangling and must be cleaned up too.
        dangling = [
            marketplace_file
            for marketplace_file, index in (
                (".claude-plugin/marketplace.json", claude_marketplace),
                (".cursor-plugin/marketplace.json", cursor_marketplace),
            )
            if plugin_name in index
        ]
        if dangling:
            return [
                f"{check.plugin_dir}: plugin manifest deleted but still listed in "
                + ", ".join(dangling)
            ]
        return []
    if not claude_only and not cursor_manifest.exists():
        return [
            f"{check.plugin_dir}: Cursor manifest missing ({cursor_manifest}). "
            "Remove the .cursor-plugin/ directory to mark the plugin as Claude-only."
        ]

    old_version = manifest_version_at_revision(
        repo_root,
        f"{base_sha}:{check.plugin_dir}/.claude-plugin/plugin.json",
    )
    declared_version = load_json_file(claude_manifest)["version"]

    if not claude_only:
        cursor_manifest_version = load_json_file(cursor_manifest)["version"]
        if declared_version != cursor_manifest_version:
            return [
                (
                    f"{check.plugin_dir}: version mismatch - "
                    f".claude-plugin={declared_version} .cursor-plugin={cursor_manifest_version}"
                )
            ]

    codex_manifest = repo_root / check.plugin_dir / ".codex-plugin" / "plugin.json"
    if codex_manifest.exists():
        codex_manifest_version = load_json_file(codex_manifest)["version"]
        if declared_version != codex_manifest_version:
            return [
                (
                    f"{check.plugin_dir}: version mismatch - "
                    f".claude-plugin={declared_version} .codex-plugin={codex_manifest_version}"
                )
            ]

    if check.require_bump:
        if old_version == declared_version:
            return [
                f"{check.plugin_dir}: version unchanged ({old_version}). "
                "Bump when editing plugin source."
            ]
        if version_tuple(declared_version) < version_tuple(old_version):
            return [
                f"{check.plugin_dir}: version decreased ({old_version} -> {declared_version})."
            ]

    claude_marketplace_version = claude_marketplace.get(plugin_name, {}).get(
        "version", "<missing>"
    )
    if claude_only:
        if plugin_name in cursor_marketplace:
            return [
                (
                    f'Plugin "{plugin_name}" is Claude-only '
                    "but still appears in .cursor-plugin/marketplace.json"
                )
            ]
        if declared_version != claude_marketplace_version:
            return [
                (
                    f'Plugin "{plugin_name}" version is {declared_version} but '
                    f".claude-plugin/marketplace.json has {claude_marketplace_version}"
                )
            ]
        return []

    cursor_marketplace_version = cursor_marketplace.get(plugin_name, {}).get(
        "version", "<missing>"
    )
    if (
        declared_version != cursor_marketplace_version
        or declared_version != claude_marketplace_version
    ):
        return [
            (
                f'Plugin "{plugin_name}" version is {declared_version} but:\n'
                f"  .cursor-plugin/marketplace.json has {cursor_marketplace_version}\n"
                f"  .claude-plugin/marketplace.json has {claude_marketplace_version}"
            )
        ]

    return []


def main() -> int:
    """Run validation for all affected distributed plugins."""
    args = parse_args()
    repo_root = Path(args.repo_root).resolve()
    checks = resolve_checks(repo_root, args.base_sha, args.head_sha)

    if not checks:
        print("No distributed plugin changes to check.")
        return 0

    errors: list[str] = []
    for check in checks:
        plugin_errors = validate_plugin(repo_root, args.base_sha, check)
        if plugin_errors:
            errors.extend(plugin_errors)
            continue
        print(f"PASS {check.plugin_dir} require_bump={str(check.require_bump).lower()}")

    if errors:
        for error in errors:
            print(error, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
