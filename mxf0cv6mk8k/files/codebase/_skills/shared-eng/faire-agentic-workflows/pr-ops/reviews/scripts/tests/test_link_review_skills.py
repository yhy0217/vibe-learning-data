"""Tests for link_review_skills.py (Faire Review shared-eng skill linker)."""

from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path

import pytest
from link_review_skills import TARGET_ROOTS, link_review_skills, main

_SCRIPT = Path(__file__).resolve().parents[1] / "link_review_skills.py"
_PLUGIN = Path("plugins") / "default-eng" / "skills"
_ALL = {"alpha", "beta", "describe-changes"}


def _skill(path: Path) -> Path:
    path.mkdir(parents=True)
    (path / "SKILL.md").write_text(f"---\nname: {path.name}\n---\n")
    return path


def _quiet(_: str) -> None:
    return None


def _names(root: Path) -> set[str]:
    return {p.name for p in root.iterdir()}


@pytest.fixture
def shared(tmp_path: Path) -> Path:
    """Flat alpha/beta, plugin describe-changes behind a flat symlink, a README."""
    root = tmp_path / "shared-eng"
    _skill(root / "skills" / "alpha")
    _skill(root / "skills" / "beta")
    _skill(root / _PLUGIN / "describe-changes")
    (root / "skills" / "describe-changes").symlink_to(
        Path("..") / _PLUGIN / "describe-changes"
    )
    (root / "skills" / "README.md").write_text("not a skill\n")
    return root


@pytest.fixture
def repo(tmp_path: Path) -> Path:
    (tmp_path / "repo").mkdir()
    return tmp_path / "repo"


def test_mounts_flat_and_plugin_skills_into_every_root(
    shared: Path, repo: Path
) -> None:
    result = link_review_skills(shared, repo, log=_quiet)

    for rel in TARGET_ROOTS:
        assert _names(repo / rel) == _ALL
        plugin_copy = (shared / _PLUGIN / "describe-changes").resolve()
        assert (repo / rel / "describe-changes").resolve() == plugin_copy
    assert len(result.mounted) == len(_ALL) * len(TARGET_ROOTS)
    assert (result.kept, result.refused) == ([], [])


def test_plugin_copy_wins_and_personal_dirs_are_skipped(
    shared: Path, repo: Path
) -> None:
    plugin_alpha = _skill(shared / _PLUGIN / "alpha")
    _skill(shared / "plugins" / "personal" / "skills" / "mine")
    _skill(shared / _PLUGIN / "personal")
    _skill(shared / "plugins" / "default-eng" / "personal" / "jane" / "hers")
    (shared / "skills" / "hers").symlink_to(
        Path("..") / "plugins" / "default-eng" / "personal" / "jane" / "hers"
    )
    logs: list[str] = []

    link_review_skills(shared, repo, log=logs.append)

    assert _names(repo / ".agents" / "skills") == _ALL
    assert (repo / ".agents" / "skills" / "alpha").resolve() == plugin_alpha.resolve()
    assert [line for line in logs if "same name" in line] == [
        "WARNING: shared-eng skills/alpha has the same name as "
        "plugins/default-eng/skills/alpha; mounting that one."
    ]


def test_sources_escaping_shared_eng_or_without_skill_md_are_refused(
    shared: Path, repo: Path, tmp_path: Path
) -> None:
    outside = _skill(tmp_path / "evil" / "evil-skill")
    _skill(tmp_path / "evil" / "skills" / "via-plugin-dir")
    (shared / "skills" / "evil-skill").symlink_to(outside)
    (shared / "skills" / "dotdot").symlink_to(Path("..") / ".." / "evil" / "evil-skill")
    (shared / "skills" / "root").symlink_to("..")
    (shared / "plugins" / "linked").symlink_to(tmp_path / "evil")
    (shared / "skills" / "dangling").symlink_to(Path("..") / "missing")
    (shared / "skills" / "no-skill-md").mkdir()

    result = link_review_skills(shared, repo, log=_quiet)

    assert sorted(result.refused) == [
        "plugins/linked/skills/via-plugin-dir",
        "skills/dangling",
        "skills/dotdot",
        "skills/evil-skill",
        "skills/no-skill-md",
        "skills/root",
    ]
    for rel in TARGET_ROOTS:
        assert _names(repo / rel) == _ALL


def test_existing_repo_entries_are_never_replaced(
    shared: Path, repo: Path, tmp_path: Path
) -> None:
    agents = repo / ".agents" / "skills"
    _skill(agents / "alpha")
    links = {"beta": str(tmp_path / "old-clone" / "skills" / "beta"), "x": "../y"}
    (agents / "describe-changes").symlink_to(links["x"])
    (agents / "beta").symlink_to(links["beta"])
    logs: list[str] = []

    result = link_review_skills(shared, repo, log=logs.append)

    assert not (agents / "alpha").is_symlink()
    assert os.readlink(agents / "beta") == links["beta"]
    assert os.readlink(agents / "describe-changes") == links["x"]
    assert sorted(result.kept) == [f".agents/skills/{n}" for n in sorted(_ALL)]
    assert sum("keeping repo" in line for line in logs) == 3
    assert _names(repo / ".claude" / "skills") == _ALL


def test_symlinked_skill_roots_are_not_written_through(
    shared: Path, repo: Path, tmp_path: Path
) -> None:
    (repo / ".claude" / "skills").mkdir(parents=True)
    (repo / ".agents").mkdir()
    (repo / ".agents" / "skills").symlink_to(Path("..") / ".claude" / "skills")
    outside = tmp_path / "outside"
    outside.mkdir()
    (repo / ".agent").symlink_to(outside)

    result = link_review_skills(shared, repo, log=_quiet)

    assert result.skipped_roots == [".agent/skills"]
    assert list(outside.iterdir()) == []
    assert (repo / ".agents" / "skills").is_symlink()
    assert sorted(result.mounted) == [f".claude/skills/{n}" for n in sorted(_ALL)]


def test_rerun_is_a_no_op(shared: Path, repo: Path) -> None:
    first = link_review_skills(shared, repo, log=_quiet)
    second = link_review_skills(shared, repo, log=_quiet)

    assert second.mounted == [] and second.kept == []
    assert sorted(second.already_mounted) == sorted(first.mounted)


def test_cli(shared: Path, repo: Path, tmp_path: Path) -> None:
    proc = subprocess.run(  # nosec B603
        [sys.executable, str(_SCRIPT), "--shared-eng-root", str(shared)]
        + ["--repo-root", str(repo)],
        capture_output=True,
        text=True,
        check=False,
        env={**os.environ, "PYTHONPATH": ""},
    )
    assert proc.returncode == 0, proc.stderr
    assert json.loads(proc.stdout) == {
        "mounted": 9,
        "already_mounted": 0,
        "kept": 0,
        "refused": 0,
    }

    missing = str(tmp_path / "nope")
    assert main(["--shared-eng-root", missing, "--repo-root", str(repo)]) == 1
    assert main(["--shared-eng-root", str(shared), "--repo-root", missing]) == 1
    assert main(["--shared-eng-root", str(shared), "--repo-root", str(shared)]) == 2
    with pytest.raises(SystemExit) as err:
        main(["--shared-eng", str(shared), "--repo-root", str(repo)])
    assert err.value.code == 2
