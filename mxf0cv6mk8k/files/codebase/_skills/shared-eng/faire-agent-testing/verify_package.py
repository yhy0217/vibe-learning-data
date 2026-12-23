#!/usr/bin/env python3
"""
Validate agent package manifest YAML (e.g. *.pkg.yaml) for structure, paths, and package graph.

Parity target: ai-executor / faire-bot runtime loading (not the Notion spec, which may lag).
If ai-executor publishes a JSON Schema URL for manifests, prefer loading it with a local fallback
like verifiers/schema.py does for agent profiles.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.error
import urllib.request
from collections import defaultdict
from graphlib import CycleError, TopologicalSorter
from pathlib import Path
from typing import Dict, List, Optional, Set, Tuple

import yaml
from jsonschema import Draft202012Validator

REPO_ROOT = Path(__file__).resolve().parent.parent
SCHEMA_PATH = REPO_ROOT / "faire-agent" / "schema" / "agent-packages.schema.json"
SCHEMA_URL = "https://pr-bot.webhook.faire.team/external/github/text/shared-eng/faire-agent/schema/agent-packages.schema.json"

# Align with agent profile agent_name (faire-agent/schema/agent-profiles.schema.json).
AGENT_NAME_RE = re.compile(r"^[a-z0-9_-]+$")
AGENT_PKG_NAME_PART = re.compile(r"\.agent-pkg\.", re.IGNORECASE)


def _load_schema() -> dict:
    try:
        with urllib.request.urlopen(SCHEMA_URL, timeout=30) as resp:  # nosec B310
            return json.load(resp)
    except (OSError, urllib.error.URLError, json.JSONDecodeError):
        pass
    with SCHEMA_PATH.open() as f:
        return json.load(f)


def load_package_schema() -> dict:
    """Load JSON Schema for agent package manifests (remote URL with local fallback)."""
    return _load_schema()


def resolve_manifest_path(manifest: Path, working_dir: Path) -> Path:
    """Resolve a manifest path for CLI use.

    Relative paths are anchored at ``working_dir`` (same base as ``--working-dir``),
    not the process current working directory. Needed when tools run via
    ``uv run --directory faire-agent-testing`` but manifests are given as paths
    relative to the repository root.
    """
    wd = working_dir.resolve()
    if manifest.is_absolute():
        return manifest.resolve()
    return (wd / manifest).resolve()


def _normalize_stem(stem: str) -> str:
    return stem.replace("-", "_")


def _is_package_manifest_filename(path: Path) -> bool:
    lower = path.name.lower()
    if lower.endswith(".pkg.yaml") or lower.endswith(".pkg.yml"):
        return True
    if AGENT_PKG_NAME_PART.search(lower):
        return True
    return False


def _iter_agent_yaml_files(package_dir: Path) -> List[Path]:
    found: List[Path] = []
    if not package_dir.is_dir():
        return found
    for p in sorted(package_dir.iterdir()):
        if not p.is_file():
            continue
        if p.suffix.lower() not in (".yaml", ".yml"):
            continue
        if _is_package_manifest_filename(p):
            continue
        found.append(p)
    return found


def _effective_agent_name(agent_path: Path) -> Optional[str]:
    try:
        with agent_path.open() as f:
            data = yaml.safe_load(f)
    except (OSError, yaml.YAMLError):
        return None
    if not isinstance(data, dict):
        return None
    raw = data.get("agent_name")
    if raw is not None:
        if isinstance(raw, str) and AGENT_NAME_RE.match(raw):
            return raw
        return None
    return _normalize_stem(agent_path.stem)


def _collect_agent_names(package_dir: Path) -> Tuple[Dict[str, Path], List[str]]:
    """Map effective agent name -> yaml path; warnings for duplicates / bad files."""
    names: Dict[str, Path] = {}
    warnings: List[str] = []
    for p in _iter_agent_yaml_files(package_dir):
        eff = _effective_agent_name(p)
        if eff is None:
            warnings.append(
                f"Skipping unreadable or invalid agent file (no valid agent_name): {p}"
            )
            continue
        if eff in names:
            warnings.append(
                f"Duplicate effective agent name '{eff}' in package directory "
                f"({names[eff]} and {p}); using first file"
            )
            continue
        names[eff] = p
    return names, warnings


def _resolve_package_path(
    manifest_path: Path,
    path_str: str,
    resolve_mode: Optional[str],
    working_dir: Path,
) -> Path:
    if resolve_mode == "package-file":
        base = manifest_path.resolve().parent
    else:
        base = working_dir.resolve()
    return (base / path_str).resolve()


def _is_outside_working_dir(resolved: Path, working_dir: Path) -> bool:
    try:
        resolved.relative_to(working_dir)
    except ValueError:
        return True
    return False


def iter_agent_paths_from_manifest_file(
    manifest_path: Path,
    working_dir: Path,
    *,
    allow_missing_external_paths: bool = False,
) -> Tuple[List[Path], List[str]]:
    """
    Enumerate agent YAML paths referenced by one manifest (no schema validation).

    Semantics match package path / whitelist handling in validate_package_manifest:
    - If ``agents`` is set, emit one path per listed name (first file per name from
      _collect_agent_names).
    - If omitted, emit every non-manifest *.yaml / *.yml in the package directory.

    Args:
        allow_missing_external_paths: when True, a package whose path resolves outside
            ``working_dir`` and is absent contributes no paths and no error, instead of
            aborting enumeration. Same scope as the identically named argument on
            validate_package_manifest: a missing path *inside* ``working_dir`` is still
            an error (it is a typo, not a sibling repo), and a path that exists but is
            not a directory is an error wherever it resolves. Needed so a single-repo
            checkout can enumerate a manifest that spans sibling repositories (e.g.
            agent-packages/analyze.pkg.yaml). Skipped packages are not reported here —
            this function has no warning channel — but validate_package_manifest emits
            a warning per skipped package, so callers that validate first (which is
            every caller not passing --skip-validate) still see them.

    Returns:
        (paths, errors). Non-empty errors mean the manifest could not be enumerated
        (missing file, bad YAML, missing package path, etc.).
    """
    errors: List[str] = []
    paths: List[Path] = []

    if not manifest_path.is_file():
        return [], [f"Package file not found: {manifest_path}"]

    try:
        with manifest_path.open() as f:
            data = yaml.safe_load(f)
    except yaml.YAMLError as e:
        return [], [f"Invalid YAML: {e}"]

    if not isinstance(data, dict):
        return [], ["Root document must be a mapping"]

    packages = data.get("packages")
    if not isinstance(packages, list):
        return [], ["packages must be a list"]

    resolve_mode = data.get("resolve_paths_from")
    wd = working_dir.resolve()
    mp = manifest_path.resolve()

    for pkg in packages:
        if not isinstance(pkg, dict):
            errors.append("Package entry must be a mapping")
            continue
        name = pkg.get("name", "?")
        rel = pkg.get("path")
        if not isinstance(rel, str):
            errors.append(f"Package '{name}' missing or invalid path")
            continue

        resolved = _resolve_package_path(mp, rel, resolve_mode, wd)
        if not resolved.is_dir():
            if resolved.exists():
                # Present but not a directory: always an error, mirroring
                # validate_package_manifest. The tolerance below covers absence only.
                errors.append(
                    f"Package '{name}' path exists but is not a directory: {resolved}"
                )
                continue
            if allow_missing_external_paths and _is_outside_working_dir(resolved, wd):
                continue
            errors.append(
                f"Package '{name}' path does not exist or is not a directory: {resolved}"
            )
            continue

        whitelist = pkg.get("agents")
        if whitelist:
            if not isinstance(whitelist, list):
                errors.append(f"Package '{name}' agents must be a list")
                continue
            by_name, _warns = _collect_agent_names(resolved)
            for agent in whitelist:
                if not isinstance(agent, str):
                    continue
                if agent in by_name:
                    paths.append(by_name[agent])
        else:
            paths.extend(_iter_agent_yaml_files(resolved))

    return paths, errors


def iter_unique_agent_paths_for_manifests(
    manifest_paths: List[Path],
    working_dir: Path,
    *,
    allow_missing_external_paths: bool = False,
) -> Tuple[List[Path], List[str]]:
    """Enumerate agent YAML paths across manifests, de-duplicated by resolved path.

    ``allow_missing_external_paths`` is forwarded verbatim to
    iter_agent_paths_from_manifest_file; see its docstring for the exact scope.
    """
    seen: Set[str] = set()
    unique: List[Path] = []
    all_errors: List[str] = []

    for m in manifest_paths:
        paths, errs = iter_agent_paths_from_manifest_file(
            m.resolve(),
            working_dir,
            allow_missing_external_paths=allow_missing_external_paths,
        )
        all_errors.extend(errs)
        for p in paths:
            key = str(p.resolve())
            if key not in seen:
                seen.add(key)
                unique.append(p)

    return unique, all_errors


def validate_package_manifest(
    manifest_path: Path,
    working_dir: Path,
    *,
    schema: Optional[dict] = None,
    allow_missing_external_paths: bool = False,
) -> Tuple[List[str], List[str]]:
    """
    Validate one package manifest file.

    Args:
        allow_missing_external_paths: when True, a package whose path resolves outside
            ``working_dir`` and is absent is reported as a warning instead of an error,
            and its per-package path/agent checks are skipped. A path that exists but is
            not a directory stays an error wherever it resolves. Needed for manifests that
            span sibling repositories (e.g. agent-packages/analyze.pkg.yaml, loaded on a
            box where android/, backend/, ... sit next to shared-eng/): a single-repo CI
            checkout cannot see those directories, so requiring them would make every run
            red. Everything repo-local — schema, mcpServers attachments, the dependency
            graph, name uniqueness, in-repo package paths — is still fully enforced.

    Returns:
        (errors, warnings) — errors are fatal; warnings mirror non-fatal runtime checks.
    """
    errors: List[str] = []
    warnings: List[str] = []

    # 1) Basic file/document sanity checks.
    if not manifest_path.is_file():
        return ([f"Package file not found: {manifest_path}"], [])

    try:
        with manifest_path.open() as f:
            data = yaml.safe_load(f)
    except yaml.YAMLError as e:
        return ([f"Invalid YAML: {e}"], [])

    if not isinstance(data, dict):
        return (["Root document must be a mapping"], [])

    # 2) Schema load + schema validation.
    if schema is None:
        try:
            schema = load_package_schema()
        except (OSError, json.JSONDecodeError) as e:
            return ([f"Could not load package schema: {e}"], [])

    validator = Draft202012Validator(schema)
    for err in validator.iter_errors(data):
        errors.append(f"Schema: {err.json_path} {err.message}")

    if errors:
        return (errors, warnings)

    # 3) Resolve mode validation.
    packages = data["packages"]
    resolve_mode = data.get("resolve_paths_from")
    if resolve_mode is not None and resolve_mode not in ("package-file", "working-dir"):
        errors.append(f"Invalid resolve_paths_from: {resolve_mode!r}")
        return (errors, warnings)

    # 4) Package name uniqueness checks.
    names_in_order = [p["name"] for p in packages]
    seen: Set[str] = set()
    for name in names_in_order:
        if name in seen:
            errors.append(f"Duplicate package name '{name}' in manifest")
        seen.add(name)

    name_set = set(names_in_order)
    edges: Dict[str, List[str]] = defaultdict(list)

    # 4b) Every attached MCP server must be declared at file level.
    # Mirrors PackageFile._validate_mcp_server_attachments in ai-executor; JSON
    # Schema cannot cross-reference a package's list against the mcpServers keys.
    declared_servers = sorted(data.get("mcpServers") or {})
    for pkg in packages:
        for server_name in pkg.get("mcp_servers") or []:
            if server_name not in declared_servers:
                errors.append(
                    f"Package '{pkg['name']}' attaches unknown MCP server "
                    f"'{server_name}'; declared servers are: {declared_servers}"
                )

    # 5) depends_on targets must exist in-manifest; collect graph edges.
    for pkg in packages:
        name = pkg["name"]
        for dep in pkg.get("depends_on") or []:
            if dep not in name_set:
                errors.append(
                    f"Package '{name}' depends_on unknown package '{dep}' "
                    f"(must be defined in the same manifest)"
                )
            else:
                edges[name].append(dep)

    # 6) Dependency graph must be acyclic.
    graph = {n: set(edges.get(n, [])) for n in name_set}
    try:
        TopologicalSorter(graph).prepare()
    except CycleError as e:
        cycle_path = e.args[1]
        errors.append(
            f"Circular package dependency detected: {' -> '.join(cycle_path)}"
        )

    # 7) Package path and agent-file checks.
    wd = working_dir.resolve()

    for pkg in packages:
        name = pkg["name"]
        rel = pkg["path"]
        resolved = _resolve_package_path(manifest_path, rel, resolve_mode, wd)
        outside = _is_outside_working_dir(resolved, wd)
        if not resolved.is_dir():
            if resolved.exists():
                # Present but not a directory (a file, a symlink to one): always an
                # error. --allow-missing-external-paths tolerates absence, never a
                # path that resolves to the wrong kind of thing.
                errors.append(
                    f"Package '{name}' path exists but is not a directory: {resolved}"
                )
                continue
            if allow_missing_external_paths and outside:
                warnings.append(
                    f"Package '{name}' path '{resolved}' is outside working directory "
                    f"{wd} and not present here; skipping its path and agent checks"
                )
                continue
            errors.append(
                f"Package '{name}' path does not exist or is not a directory: {resolved}"
            )
            continue

        if outside:
            warnings.append(
                f"Package '{name}' path '{resolved}' is outside working directory {wd}"
            )

        agent_files = _iter_agent_yaml_files(resolved)
        if not agent_files:
            warnings.append(
                f"Package '{name}' at {resolved} contains no agent YAML files "
                f"(*.yaml / *.yml, non-manifest)"
            )

        # 8) Optional agents whitelist must map to concrete agent files.
        whitelist = pkg.get("agents")
        if whitelist:
            by_name, ag_warnings = _collect_agent_names(resolved)
            warnings.extend(ag_warnings)
            for agent in whitelist:
                if agent not in by_name:
                    errors.append(
                        f"Package '{name}' specifies agent '{agent}' but no matching "
                        f"agent file found in {resolved}"
                    )

    return (errors, warnings)


def main(argv: Optional[List[str]] = None) -> None:
    parser = argparse.ArgumentParser(
        description="Validate agent package manifest YAML (parity target: ai-executor)",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=__doc__,
    )
    parser.add_argument(
        "manifests",
        nargs="+",
        type=Path,
        help="Paths to package manifest files (*.pkg.yaml, etc.)",
    )
    parser.add_argument(
        "--working-dir",
        type=Path,
        default=Path.cwd(),
        help="Working directory for path resolution when resolve_paths_from is working-dir "
        "(default: current directory)",
    )
    parser.add_argument(
        "-v",
        "--verbose",
        action="store_true",
        help="Print warnings to stderr",
    )
    parser.add_argument(
        "--allow-missing-external-paths",
        action="store_true",
        help="Warn instead of failing when a package path resolves outside --working-dir "
        "and is absent. Use for manifests that span sibling repositories, which a "
        "single-repo checkout cannot see; repo-local checks still fail hard, as does an "
        "external path that exists but is not a directory.",
    )
    args = parser.parse_args(argv)

    try:
        schema = load_package_schema()
    except (OSError, json.JSONDecodeError) as e:
        print(f"❌ Could not load package schema: {e}", file=sys.stderr)
        sys.exit(1)

    wd = args.working_dir.resolve()
    all_errors: List[str] = []
    for m in args.manifests:
        mp = resolve_manifest_path(m, wd)
        errs, warns = validate_package_manifest(
            mp,
            wd,
            schema=schema,
            allow_missing_external_paths=args.allow_missing_external_paths,
        )
        for w in warns:
            if args.verbose:
                print(f"⚠️  {m}: {w}", file=sys.stderr)
        for e in errs:
            all_errors.append(f"{m}: {e}")
            print(f"❌ {m}: {e}", file=sys.stderr)

    if all_errors:
        print(f"\n❌ {len(all_errors)} package manifest error(s)", file=sys.stderr)
        sys.exit(1)
    print("✅ All package manifests validated successfully")
    sys.exit(0)


if __name__ == "__main__":
    main()
