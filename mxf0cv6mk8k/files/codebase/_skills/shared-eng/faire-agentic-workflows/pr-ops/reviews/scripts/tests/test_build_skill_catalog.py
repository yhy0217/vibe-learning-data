"""
test_build_skill_catalog.py — pytest tests for build_skill_catalog.py.

Covers normal skills, a symlinked skill directory (the runner's trusted-skill
mounts), nested module skill dirs, duplicate names, malformed or nameless
frontmatter, a missing description, and a repo without skills.
"""

from __future__ import annotations

import io
import json
import textwrap
from pathlib import Path
from unittest.mock import patch

import build_skill_catalog
import pytest


def _write_skill(path: Path, body: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(textwrap.dedent(body).lstrip(), encoding="utf-8")


def _skill(name: str, description: str) -> str:
    return f"""
    ---
    name: {name}
    description: {description}
    ---
    """


def _run_cli(repo: Path) -> tuple[int, dict]:
    argv = ["build_skill_catalog.py", "--repo-dir", str(repo)]
    buf = io.StringIO()
    with patch("sys.argv", argv), patch("sys.stdout", buf):
        code = build_skill_catalog.main(argv[1:])
    stdout = buf.getvalue()
    return code, json.loads(stdout) if stdout else {}


def _read_catalog(stdout: dict) -> list[dict]:
    return json.loads(stdout["catalog"])["skills"]


def test_lists_name_description_and_resolved_path(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    skills = repo / ".agents" / "skills"
    _write_skill(
        skills / "beta" / "SKILL.md",
        """
        ---
        name: beta
        description: Beta conventions.
        always_review: true
        ---
        body
        """,
    )
    _write_skill(
        skills / "nested" / "alpha" / "SKILL.md", _skill("alpha", "Alpha conventions.")
    )

    code, stdout = _run_cli(repo)

    assert code == 0
    assert (stdout["skill_count"], stdout["skipped_count"]) == (2, 0)
    assert _read_catalog(stdout) == [
        {
            "name": "beta",
            "description": "Beta conventions.",
            "path": str((skills / "beta" / "SKILL.md").resolve()),
        },
        {
            "name": "alpha",
            "description": "Alpha conventions.",
            "path": str((skills / "nested" / "alpha" / "SKILL.md").resolve()),
        },
    ]


def test_catalog_has_one_skill_per_line(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    for name in ("a", "b", "c"):
        _write_skill(
            repo / ".agents" / "skills" / name / "SKILL.md",
            f"""
            ---
            name: {name}
            description: |
              Multi-line
              description for {name}.
            ---
            """,
        )

    code, stdout = _run_cli(repo)

    assert code == 0
    assert len(stdout["catalog"].splitlines()) == 2 + 3
    assert [e["name"] for e in _read_catalog(stdout)] == ["a", "b", "c"]


def test_follows_symlinked_skill_dir_and_dedupes(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    shared = tmp_path / "shared-eng" / "skills" / "mounted"
    _write_skill(shared / "SKILL.md", _skill("mounted", "Mounted from shared-eng."))
    skills = repo / ".agents" / "skills"
    skills.mkdir(parents=True)
    (skills / "mounted").symlink_to(shared)
    # A second link to the same skill must not produce a second entry.
    (skills / "mounted-again").symlink_to(shared)

    code, stdout = _run_cli(repo)

    assert code == 0
    assert stdout["skill_count"] == 1
    assert _read_catalog(stdout) == [
        {
            "name": "mounted",
            "description": "Mounted from shared-eng.",
            "path": str((shared / "SKILL.md").resolve()),
        }
    ]


def test_adds_module_skill_dirs_but_skips_pruned_and_linked_trees(
    tmp_path: Path,
) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "root-skill" / "SKILL.md",
        _skill("root-skill", "Root."),
    )
    module_skill = (
        repo / "backend" / "payments" / ".agents" / "skills" / "pay" / "SKILL.md"
    )
    _write_skill(module_skill, _skill("pay", "Payments feature spec."))
    # Local agent worktrees and dependency trees hold copies, not module skills.
    for pruned in (".claude/worktrees/copy", "web/node_modules/pkg"):
        _write_skill(
            repo / pruned / ".agents" / "skills" / "copy" / "SKILL.md",
            _skill("copy", "Should not be listed."),
        )
    # A symlinked nested skills dir is not a git blob from the PR base.
    outside = tmp_path / "outside"
    _write_skill(
        outside / "planted" / "SKILL.md", _skill("planted", "Should not be listed.")
    )
    (repo / "web" / ".agents").mkdir(parents=True)
    (repo / "web" / ".agents" / "skills").symlink_to(outside)

    code, stdout = _run_cli(repo)

    assert code == 0
    catalog = _read_catalog(stdout)
    assert sorted(e["name"] for e in catalog) == ["pay", "root-skill"]
    assert {
        "name": "pay",
        "description": "Payments feature spec.",
        "path": str(module_skill.resolve()),
    } in catalog


def test_keeps_both_skills_with_the_same_name_and_warns(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    repo = tmp_path / "repo"
    for module in ("payments", "backend/payments"):
        _write_skill(
            repo / module / ".agents" / "skills" / "faire-pay" / "SKILL.md",
            _skill("faire-pay", "Faire Pay."),
        )

    code, stdout = _run_cli(repo)

    assert code == 0
    assert [e["name"] for e in _read_catalog(stdout)] == ["faire-pay", "faire-pay"]
    assert "Skill name 'faire-pay' is used by both" in caplog.text


def test_skips_bad_or_nameless_frontmatter_and_keeps_missing_description(
    tmp_path: Path,
) -> None:
    repo = tmp_path / "repo"
    skills = repo / ".agents" / "skills"
    _write_skill(skills / "no-frontmatter" / "SKILL.md", "# Just a heading\n")
    _write_skill(
        skills / "malformed" / "SKILL.md",
        """
        ---
        name: [unclosed
        ---
        """,
    )
    _write_skill(
        skills / "nameless" / "SKILL.md",
        """
        ---
        description: No name here.
        ---
        """,
    )
    _write_skill(
        skills / "no-description" / "SKILL.md",
        """
        ---
        name: no-description
        ---
        """,
    )

    code, stdout = _run_cli(repo)

    assert code == 0
    assert (stdout["skill_count"], stdout["skipped_count"]) == (1, 3)
    assert _read_catalog(stdout) == [
        {
            "name": "no-description",
            "description": None,
            "path": str((skills / "no-description" / "SKILL.md").resolve()),
        }
    ]


def test_no_skills_gives_empty_catalog(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()

    code, stdout = _run_cli(repo)

    assert code == 0
    assert stdout == {
        "skill_count": 0,
        "skipped_count": 0,
        "catalog": '{"skills": []}\n',
    }


def test_missing_repo_dir_exits_1(tmp_path: Path) -> None:
    code, stdout = _run_cli(tmp_path / "missing")

    assert code == 1
    assert stdout == {}


def test_use_in_faire_review_false_is_left_out_of_catalog(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    skills = repo / ".agents" / "skills"
    _write_skill(skills / "keep" / "SKILL.md", _skill("keep", "Kept."))
    _write_skill(
        skills / "off" / "SKILL.md",
        """
        ---
        name: off
        description: Opted out.
        use_in_faire_review: false
        ---
        """,
    )
    _write_skill(
        repo / "mod" / ".agents" / "skills" / "off-mod" / "SKILL.md",
        """
        ---
        name: off-mod
        description: Opted out module skill.
        use_in_faire_review: false
        ---
        """,
    )
    code, stdout = _run_cli(repo)
    assert code == 0
    assert [e["name"] for e in _read_catalog(stdout)] == ["keep"]
    assert stdout["skipped_count"] == 2


def test_use_in_faire_review_true_or_non_boolean_stays_in_catalog(
    tmp_path: Path,
) -> None:
    repo = tmp_path / "repo"
    skills = repo / ".agents" / "skills"
    _write_skill(
        skills / "a" / "SKILL.md",
        """
        ---
        name: a
        description: Explicit true.
        use_in_faire_review: true
        ---
        """,
    )
    _write_skill(
        skills / "b" / "SKILL.md",
        """
        ---
        name: b
        description: String value is ignored.
        use_in_faire_review: "false"
        ---
        """,
    )
    code, stdout = _run_cli(repo)
    assert code == 0
    assert [e["name"] for e in _read_catalog(stdout)] == ["a", "b"]
