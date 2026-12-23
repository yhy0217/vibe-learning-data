"""Tests for verify_package.py agent package manifest validation."""

import subprocess
import sys
from pathlib import Path
from typing import Tuple

import pytest
import verify_package
from verify_package import REPO_ROOT, validate_package_manifest

VERIFY_PKG = Path(__file__).resolve().parent.parent / "verify_package.py"


def test_shared_eng_pkg_files_validate():
    wf = REPO_ROOT / "faire-agentic-workflows"
    if not wf.is_dir():
        pytest.skip("faire-agentic-workflows not present")
    for manifest in sorted(wf.glob("*.pkg.yaml")):
        errs, _warns = validate_package_manifest(manifest, REPO_ROOT)
        assert not errs, f"{manifest}: {errs}"


def test_package_file_path_resolution(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    pkg_dir = root / "my-pkg"
    pkg_dir.mkdir()
    (pkg_dir / "agent.yaml").write_text(
        "name: Agent\nagent_name: agent\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "bundle.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: my-pkg\n",
        encoding="utf-8",
    )
    errs, warns = validate_package_manifest(manifest, tmp_path)
    assert not errs, errs
    assert not warns


def test_working_dir_path_resolution(tmp_path):
    agents = tmp_path / "agents"
    agents.mkdir()
    (agents / "a.yaml").write_text(
        "name: A\nagent_name: a\noperations: {}\n", encoding="utf-8"
    )
    manifest = tmp_path / "w.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: working-dir\n"
        "packages:\n"
        "  - name: p\n"
        "    path: agents\n",
        encoding="utf-8",
    )
    errs, _ = validate_package_manifest(manifest, tmp_path)
    assert not errs, errs


def test_missing_package_path_errors(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    manifest = root / "bad.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: missing\n"
        "    path: does-not-exist\n",
        encoding="utf-8",
    )
    errs, _ = validate_package_manifest(manifest, REPO_ROOT)
    assert errs
    assert any("does not exist" in e for e in errs)


def test_missing_external_path_warns_when_allowed(tmp_path):
    """A missing package path outside the working dir is a warning, not an error."""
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

    errs, _ = validate_package_manifest(manifest, root)
    assert any("does not exist" in e for e in errs)

    errs, warns = validate_package_manifest(
        manifest, root, allow_missing_external_paths=True
    )
    assert not errs, errs
    assert any("sibling-repo" in w and "not present here" in w for w in warns)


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
    errs, _ = validate_package_manifest(
        manifest, root, allow_missing_external_paths=True
    )
    assert any("does not exist" in e for e in errs)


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
    errs, warns = validate_package_manifest(
        manifest, root, allow_missing_external_paths=True
    )
    assert any("exists but is not a directory" in e for e in errs), errs
    assert not any("not present here" in w for w in warns), warns


def test_shared_eng_agent_packages_validate():
    """agent-packages/*.pkg.yaml must validate the way CI validates them."""
    pkg_dir = REPO_ROOT / "agent-packages"
    if not pkg_dir.is_dir():
        pytest.skip("agent-packages not present")
    manifests = sorted(pkg_dir.glob("*.pkg.yaml"))
    assert manifests, "expected at least one manifest under agent-packages/"
    for manifest in manifests:
        errs, _warns = validate_package_manifest(
            manifest, REPO_ROOT, allow_missing_external_paths=True
        )
        assert not errs, f"{manifest}: {errs}"


def test_unknown_depends_on_errors(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    a = root / "a"
    a.mkdir()
    (a / "x.yaml").write_text(
        "name: X\nagent_name: x\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "bad.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: one\n"
        "    path: a\n"
        "    depends_on:\n"
        "      - ghost\n",
        encoding="utf-8",
    )
    errs, _ = validate_package_manifest(manifest, REPO_ROOT)
    assert any("unknown package 'ghost'" in e for e in errs)


def test_cycle_errors(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    for name in ("a", "b"):
        d = root / name
        d.mkdir()
        (d / "x.yaml").write_text(
            "name: X\nagent_name: x\noperations: {}\n", encoding="utf-8"
        )
    manifest = root / "cyclic.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pa\n"
        "    path: a\n"
        "    depends_on:\n"
        "      - pb\n"
        "  - name: pb\n"
        "    path: b\n"
        "    depends_on:\n"
        "      - pa\n",
        encoding="utf-8",
    )
    errs, _ = validate_package_manifest(manifest, REPO_ROOT)
    assert any("Circular package dependency" in e for e in errs)


def test_agents_whitelist_missing_file_errors(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    d = root / "agents"
    d.mkdir()
    (d / "present.yaml").write_text(
        "name: P\nagent_name: present\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "bad.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    agents:\n"
        "      - present\n"
        "      - missing\n",
        encoding="utf-8",
    )
    errs, _ = validate_package_manifest(manifest, REPO_ROOT)
    assert any("missing" in e and "agent" in e for e in errs)


def test_agents_whitelist_snake_case_matches_agent_name(tmp_path):
    """agents: entries use same id rules as agent profile agent_name (snake_case ok)."""
    root = tmp_path / "proj"
    root.mkdir()
    d = root / "agents"
    d.mkdir()
    (d / "posthog_session_reviewer.yaml").write_text(
        "name: PostHog Reviewer\n"
        "agent_name: posthog_session_reviewer\n"
        "operations: {}\n",
        encoding="utf-8",
    )
    manifest = root / "bundle.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    agents:\n"
        "      - posthog_session_reviewer\n",
        encoding="utf-8",
    )
    errs, _ = validate_package_manifest(manifest, tmp_path)
    assert not errs, errs


def _manifest_with_agent_dir(tmp_path: Path, body: str) -> Tuple[Path, Path]:
    """Write a package dir with one agent plus a manifest, returning (manifest, root)."""
    root = tmp_path / "proj"
    root.mkdir()
    agents = root / "agents"
    agents.mkdir()
    (agents / "a.yaml").write_text(
        "name: A\nagent_name: a\noperations: {}\n", encoding="utf-8"
    )
    manifest = root / "m.pkg.yaml"
    manifest.write_text(body, encoding="utf-8")
    return manifest, root


def test_mcp_servers_declared_and_attached_validates(tmp_path):
    """File-level camelCase mcpServers + per-package snake_case mcp_servers."""
    manifest, root = _manifest_with_agent_dir(
        tmp_path,
        "resolve_paths_from: package-file\n"
        "mcpServers:\n"
        "  github-remote:\n"
        "    type: http\n"
        "    url: https://mcp-bot-api.faire.team/mcp/github\n"
        "    headers:\n"
        "      Authorization: 'Bearer ${PR_BOT_MCP_TOKEN}'\n"
        "    tools:\n"
        "      - fetch_github_pull_request\n"
        "  playwright:\n"
        "    type: stdio\n"
        "    command: npx\n"
        "    args: ['@playwright/mcp@latest', '--browser', 'chromium']\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    mcp_servers:\n"
        "      - github-remote\n"
        "      - playwright\n",
    )
    errs, _ = validate_package_manifest(manifest, root)
    assert not errs, errs


def test_mcp_server_partial_override_and_tools_only_validate(tmp_path):
    """Entries without 'type' are partial overrides merged with the box config."""
    manifest, root = _manifest_with_agent_dir(
        tmp_path,
        "resolve_paths_from: package-file\n"
        "mcpServers:\n"
        "  jira:\n"
        "    tools:\n"
        "      - fetch_jira_issue\n"
        "  datadog:\n"
        "    timeout: 60\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    mcp_servers: [jira, datadog]\n",
    )
    errs, _ = validate_package_manifest(manifest, root)
    assert not errs, errs


def test_unknown_mcp_server_attachment_errors(tmp_path):
    manifest, root = _manifest_with_agent_dir(
        tmp_path,
        "resolve_paths_from: package-file\n"
        "mcpServers:\n"
        "  github-remote:\n"
        "    type: http\n"
        "    url: https://mcp-bot-api.faire.team/mcp/github\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    mcp_servers:\n"
        "      - github-remote\n"
        "      - jira\n",
    )
    errs, _ = validate_package_manifest(manifest, root)
    assert any("attaches unknown MCP server 'jira'" in e for e in errs), errs


def test_mcp_server_definition_must_be_an_object(tmp_path):
    manifest, root = _manifest_with_agent_dir(
        tmp_path,
        "resolve_paths_from: package-file\n"
        "mcpServers:\n"
        "  github-remote: https://mcp-bot-api.faire.team/mcp/github\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n",
    )
    errs, _ = validate_package_manifest(manifest, root)
    assert any("is not of type 'object'" in e for e in errs), errs


def test_url_based_mcp_server_requires_url(tmp_path):
    manifest, root = _manifest_with_agent_dir(
        tmp_path,
        "resolve_paths_from: package-file\n"
        "mcpServers:\n"
        "  github-remote:\n"
        "    type: http\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    mcp_servers: [github-remote]\n",
    )
    errs, _ = validate_package_manifest(manifest, root)
    assert any("'url' is a required property" in e for e in errs), errs


def test_stdio_mcp_server_requires_command(tmp_path):
    manifest, root = _manifest_with_agent_dir(
        tmp_path,
        "resolve_paths_from: package-file\n"
        "mcpServers:\n"
        "  playwright:\n"
        "    type: stdio\n"
        "    args: ['@playwright/mcp@latest']\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    mcp_servers: [playwright]\n",
    )
    errs, _ = validate_package_manifest(manifest, root)
    assert any("'command' is a required property" in e for e in errs), errs


def test_mcp_server_attachment_must_be_a_list_of_names(tmp_path):
    manifest, root = _manifest_with_agent_dir(
        tmp_path,
        "resolve_paths_from: package-file\n"
        "mcpServers:\n"
        "  github-remote:\n"
        "    type: http\n"
        "    url: https://mcp-bot-api.faire.team/mcp/github\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    mcp_servers:\n"
        "      github-remote: true\n",
    )
    errs, _ = validate_package_manifest(manifest, root)
    assert any("is not of type 'array'" in e for e in errs), errs


def test_duplicate_mcp_server_attachment_errors(tmp_path):
    manifest, root = _manifest_with_agent_dir(
        tmp_path,
        "resolve_paths_from: package-file\n"
        "mcpServers:\n"
        "  github-remote:\n"
        "    type: http\n"
        "    url: https://mcp-bot-api.faire.team/mcp/github\n"
        "packages:\n"
        "  - name: pkg\n"
        "    path: agents\n"
        "    mcp_servers:\n"
        "      - github-remote\n"
        "      - github-remote\n",
    )
    errs, _ = validate_package_manifest(manifest, root)
    assert any("non-unique" in e for e in errs), errs


def test_cli_success(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    agents = root / "agents"
    agents.mkdir()
    (agents / "valid_agent.yaml").write_text(
        "name: Valid Agent\nagent_name: valid_agent\noperations: {}\n",
        encoding="utf-8",
    )
    manifest = root / "valid.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: valid\n"
        "    path: agents\n"
        "    agents:\n"
        "      - valid_agent\n",
        encoding="utf-8",
    )
    r = subprocess.run(
        [
            sys.executable,
            str(VERIFY_PKG),
            str(manifest),
            "--working-dir",
            str(root),
        ],
        cwd=str(root),
        capture_output=True,
        text=True,
        check=False,
    )
    assert r.returncode == 0, r.stderr + r.stdout


def test_cli_relative_manifest_anchors_to_working_dir_not_cwd(tmp_path):
    """Relative manifest args use --working-dir (e.g. uv run --directory faire-agent-testing)."""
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
            str(VERIFY_PKG),
            "faire-agentic-workflows/m.pkg.yaml",
            "--working-dir",
            str(root),
        ],
        cwd=str(tool_home),
        capture_output=True,
        text=True,
        check=False,
    )
    assert r.returncode == 0, r.stderr + r.stdout


def test_cli_failure(tmp_path):
    root = tmp_path / "proj"
    root.mkdir()
    manifest = root / "bad.pkg.yaml"
    manifest.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: x\n"
        "    path: nope\n",
        encoding="utf-8",
    )
    r = subprocess.run(
        [
            sys.executable,
            str(VERIFY_PKG),
            str(manifest),
            "--working-dir",
            str(REPO_ROOT),
        ],
        cwd=str(REPO_ROOT),
        capture_output=True,
        text=True,
        check=False,
    )
    assert r.returncode != 0


def test_cli_loads_schema_once_for_multiple_manifests(tmp_path, monkeypatch):
    root = tmp_path / "proj"
    root.mkdir()
    agents = root / "agents"
    agents.mkdir()
    (agents / "valid_agent.yaml").write_text(
        "name: Valid Agent\nagent_name: valid_agent\noperations: {}\n",
        encoding="utf-8",
    )

    manifest_one = root / "one.pkg.yaml"
    manifest_one.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: one\n"
        "    path: agents\n"
        "    agents:\n"
        "      - valid_agent\n",
        encoding="utf-8",
    )
    manifest_two = root / "two.pkg.yaml"
    manifest_two.write_text(
        "resolve_paths_from: package-file\n"
        "packages:\n"
        "  - name: two\n"
        "    path: agents\n"
        "    agents:\n"
        "      - valid_agent\n",
        encoding="utf-8",
    )

    load_count = 0
    real_load_schema = verify_package._load_schema

    def counting_load_schema():
        nonlocal load_count
        load_count += 1
        return real_load_schema()

    monkeypatch.setattr(verify_package, "_load_schema", counting_load_schema)

    with pytest.raises(SystemExit) as exc:
        verify_package.main(
            [
                str(manifest_one),
                str(manifest_two),
                "--working-dir",
                str(root),
            ]
        )

    assert exc.value.code == 0
    assert load_count == 1
