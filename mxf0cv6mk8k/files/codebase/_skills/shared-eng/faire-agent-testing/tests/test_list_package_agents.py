"""Tests for package manifest agent path enumeration."""

import json
import subprocess
import sys
from pathlib import Path

import pytest
from verify_package import (
    iter_unique_agent_paths_for_manifests,
    load_package_schema,
    validate_package_manifest,
)

LIST_PKG = Path(__file__).resolve().parent.parent / "list_package_agents.py"
REPO_ROOT = Path(__file__).resolve().parent.parent.parent


def test_list_all_agents_when_no_whitelist(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    agents = root / "agents"
    agents.mkdir()
    (agents / "a.yaml").write_text(
        "name: A\nagent_name: a\noperations: {}\n", encoding="utf-8"
    )
    (agents / "b.yaml").write_text(
        "name: B\nagent_name: b\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "bundle.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n",
        encoding="utf-8",
    )
    schema = load_package_schema()
    errs, _ = validate_package_manifest(manifest, tmp_path, schema=schema)
    assert not errs, errs
    paths, enum_errs = iter_unique_agent_paths_for_manifests([manifest], tmp_path)
    assert not enum_errs
    assert {p.name for p in paths} == {"a.yaml", "b.yaml"}


def test_list_respects_whitelist(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    agents = root / "agents"
    agents.mkdir()
    (agents / "a.yaml").write_text(
        "name: A\nagent_name: a\noperations: {}\n", encoding="utf-8"
    )
    (agents / "b.yaml").write_text(
        "name: B\nagent_name: b\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "bundle.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    agents:\n"
        "      - b\n",
        encoding="utf-8",
    )
    schema = load_package_schema()
    errs, _ = validate_package_manifest(manifest, tmp_path, schema=schema)
    assert not errs, errs
    paths, enum_errs = iter_unique_agent_paths_for_manifests([manifest], tmp_path)
    assert not enum_errs
    assert len(paths) == 1
    assert paths[0].name == "b.yaml"


def test_dedupe_across_two_manifests_same_file(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    agents = root / "agents"
    agents.mkdir()
    (agents / "x.yaml").write_text(
        "name: X\nagent_name: x\noperations: {}\n", encoding="utf-8"
    )
    one = root / "one.pkg.yaml"
    one.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: p\n"
        "    path: agents\n",
        encoding="utf-8",
    )
    two = root / "two.pkg.yaml"
    two.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: p\n"
        "    path: agents\n",
        encoding="utf-8",
    )
    schema = load_package_schema()
    for m in (one, two):
        errs, _ = validate_package_manifest(m, tmp_path, schema=schema)
        assert not errs, errs
    paths, enum_errs = iter_unique_agent_paths_for_manifests([one, two], tmp_path)
    assert not enum_errs
    assert len(paths) == 1
    assert paths[0].name == "x.yaml"


def test_working_dir_resolution(tmp_path):
    agents = tmp_path / "agents"
    agents.mkdir()
    (agents / "only.yaml").write_text(
        "name: O\nagent_name: only\noperations: {}\n", encoding="utf-8"
    )
    manifest = tmp_path / "w.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: working-dir\n"
        "packages:\n"
        "  - name: p\n"
        "    path: agents\n",
        encoding="utf-8",
    )
    schema = load_package_schema()
    errs, _ = validate_package_manifest(manifest, tmp_path, schema=schema)
    assert not errs, errs
    paths, enum_errs = iter_unique_agent_paths_for_manifests([manifest], tmp_path)
    assert not enum_errs
    assert len(paths) == 1
    assert paths[0].name == "only.yaml"


def test_missing_external_path_skipped_when_allowed(tmp_path):
    """A missing package path outside the working dir stops aborting enumeration.

    Mirrors test_verify_package.test_missing_external_path_warns_when_allowed for the
    enumerator, which has no warning channel and so simply contributes no paths.
    """
    root = tmp_path / "proj"
    (root / "in-repo").mkdir(parents=True)
    (root / "in-repo" / "a.yaml").write_text(
        "name: A\nagent_name: a\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "spanning.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: local\n"
        "    path: in-repo\n"
        "  - name: sibling-repo\n"
        "    path: ../other-repo/.agent-profiles/agents\n",
        encoding="utf-8",
    )

    _paths, enum_errs = iter_unique_agent_paths_for_manifests([manifest], root)
    assert any("does not exist" in e for e in enum_errs), enum_errs

    paths, enum_errs = iter_unique_agent_paths_for_manifests(
        [manifest], root, allow_missing_external_paths=True
    )
    assert not enum_errs, enum_errs
    assert {p.name for p in paths} == {"a.yaml"}


def test_missing_in_repo_path_still_errors_when_external_allowed(tmp_path):
    """The escape hatch is scoped to paths outside the working dir, nothing else."""
    root = tmp_path / "proj"
    root.mkdir()
    manifest = root / "typo.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: typo\n"
        "    path: agents-typo\n",
        encoding="utf-8",
    )
    _paths, enum_errs = iter_unique_agent_paths_for_manifests(
        [manifest], root, allow_missing_external_paths=True
    )
    assert any("does not exist" in e for e in enum_errs), enum_errs


def test_external_path_that_is_not_a_directory_still_errors(tmp_path):
    """Present-but-not-a-directory is an error even outside the working dir."""
    root = tmp_path / "proj"
    root.mkdir()
    (tmp_path / "sibling-not-a-dir").write_text("not a directory\n", encoding="utf-8")
    manifest = root / "external-file.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: sibling-file\n"
        "    path: ../sibling-not-a-dir\n",
        encoding="utf-8",
    )
    _paths, enum_errs = iter_unique_agent_paths_for_manifests(
        [manifest], root, allow_missing_external_paths=True
    )
    assert any("exists but is not a directory" in e for e in enum_errs), enum_errs


def test_cli_skip_validate_after_structure_ok(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    agents = root / "agents"
    agents.mkdir()
    (agents / "z.yaml").write_text(
        "name: Z\nagent_name: z\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "m.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n",
        encoding="utf-8",
    )
    r = subprocess.run(
        [
            sys.executable,
            str(LIST_PKG),
            str(manifest),
            "--working-dir",
            str(root),
            "--skip-validate",
            "--json",
        ],
        cwd=str(root),
        capture_output=True,
        text=True,
        check=False,
    )
    assert r.returncode == 0, r.stderr + r.stdout
    data = json.loads(r.stdout.strip())
    assert len(data) == 1


def test_cli_relative_manifest_anchors_to_working_dir_not_cwd(tmp_path):
    """Relative manifest paths use --working-dir (CI: uv run --directory faire-agent-testing)."""
    root = tmp_path / "repo"
    root.mkdir()
    tool_home = root / "faire-agent-testing"
    tool_home.mkdir()
    wf = root / "faire-agentic-workflows"
    wf.mkdir()
    agents = wf / "agents"
    agents.mkdir()
    (agents / "z.yaml").write_text(
        "name: Z\nagent_name: z\noperations: {}\n", encoding="utf-8"
    )
    manifest = wf / "m.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n",
        encoding="utf-8",
    )
    r = subprocess.run(
        [
            sys.executable,
            str(LIST_PKG),
            "faire-agentic-workflows/m.pkg.yaml",
            "--working-dir",
            str(root),
            "--skip-validate",
            "--json",
        ],
        cwd=str(tool_home),
        capture_output=True,
        text=True,
        check=False,
    )
    assert r.returncode == 0, r.stderr + r.stdout
    data = json.loads(r.stdout.strip())
    assert len(data) == 1


def test_cli_json_stdout(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    agents = root / "agents"
    agents.mkdir()
    (agents / "z.yaml").write_text(
        "name: Z\nagent_name: z\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "m.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n",
        encoding="utf-8",
    )
    r = subprocess.run(
        [
            sys.executable,
            str(LIST_PKG),
            str(manifest),
            "--working-dir",
            str(root),
            "--json",
        ],
        cwd=str(root),
        capture_output=True,
        text=True,
        check=False,
    )
    assert r.returncode == 0, r.stderr + r.stdout
    data = json.loads(r.stdout.strip())
    assert len(data) == 1
    assert data[0].endswith("z.yaml")


def test_cli_allow_missing_external_paths(tmp_path):
    """The CLI flag applies to both the validation and the enumeration pass."""
    root = tmp_path / "repo"
    (root / "in-repo").mkdir(parents=True)
    (root / "in-repo" / "a.yaml").write_text(
        "name: A\nagent_name: a\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "spanning.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: local\n"
        "    path: in-repo\n"
        "  - name: sibling-repo\n"
        "    path: ../other-repo/.agent-profiles/agents\n",
        encoding="utf-8",
    )
    base_argv = [
        sys.executable,
        str(LIST_PKG),
        str(manifest),
        "--working-dir",
        str(root),
        "--json",
    ]

    without = subprocess.run(
        base_argv, cwd=str(root), capture_output=True, text=True, check=False
    )
    assert without.returncode == 1, without.stdout + without.stderr

    with_flag = subprocess.run(
        [*base_argv, "--allow-missing-external-paths"],
        cwd=str(root),
        capture_output=True,
        text=True,
        check=False,
    )
    assert with_flag.returncode == 0, with_flag.stderr + with_flag.stdout
    data = json.loads(with_flag.stdout.strip())
    assert len(data) == 1
    assert data[0].endswith("a.yaml")
    assert "sibling-repo" in with_flag.stderr


def test_shared_eng_pkg_manifests_list_non_empty():
    wf = REPO_ROOT / "faire-agentic-workflows"
    if not wf.is_dir():
        pytest.skip("faire-agentic-workflows not present")
    manifests = sorted(wf.glob("*.pkg.yaml"))
    if not manifests:
        pytest.skip("no pkg manifests")
    schema = load_package_schema()
    for m in manifests:
        errs, _ = validate_package_manifest(m, REPO_ROOT, schema=schema)
        assert not errs, f"{m}: {errs}"
    paths, enum_errs = iter_unique_agent_paths_for_manifests(manifests, REPO_ROOT)
    assert not enum_errs, enum_errs
    assert paths, "expected at least one agent path from shared-eng manifests"


def test_shared_eng_agent_packages_enumerate():
    """agent-packages/*.pkg.yaml must enumerate the way CI enumerates them.

    Mirrors test_verify_package.test_shared_eng_agent_packages_validate: these
    manifests span sibling repositories, so a single-repo checkout needs
    --allow-missing-external-paths to get past the absent sibling packages.
    """
    pkg_dir = REPO_ROOT / "agent-packages"
    if not pkg_dir.is_dir():
        pytest.skip("agent-packages not present")
    manifests = sorted(pkg_dir.glob("*.pkg.yaml"))
    assert manifests, "expected at least one manifest under agent-packages/"
    paths, enum_errs = iter_unique_agent_paths_for_manifests(
        manifests, REPO_ROOT, allow_missing_external_paths=True
    )
    assert not enum_errs, enum_errs
    assert paths, "expected at least one agent path from agent-packages manifests"
