"""Integration tests for `list-candidate-specs.py`.

Spins up a tiny git repo with a few `.specs/{id}/` directories committed by
different authors and asserts that the script partitions them correctly.
"""

from __future__ import annotations

import json
import os
import subprocess
from collections.abc import Iterable
from pathlib import Path

import pytest

_SCRIPT = (Path(__file__).resolve().parent.parent / "list-candidate-specs.py").resolve()


def _git(repo: Path, *args: str, env: dict[str, str] | None = None) -> None:
    full_env = os.environ.copy()
    if env:
        full_env.update(env)
    subprocess.run(
        ["git", *args], cwd=repo, env=full_env, check=True, capture_output=True
    )


def _write_spec(
    repo: Path,
    spec_id: str,
    *,
    name: str,
) -> None:
    spec_dir = repo / ".specs" / spec_id
    spec_dir.mkdir(parents=True, exist_ok=True)
    (spec_dir / "spec.json").write_text(
        json.dumps(
            {
                "version": "1.0",
                "id": spec_id,
                "type": "product_feature",
                "spec": {
                    "name": name,
                    "description": f"Spec {name}",
                    "jira_key": None,
                    "jira_epic_url": None,
                    "slack_channel": None,
                },
            },
            indent=2,
        )
        + "\n"
    )


def _commit_as(
    repo: Path,
    files: Iterable[str],
    *,
    email: str,
    name: str,
    message: str,
    when: str | None = None,
) -> None:
    """Stage files and commit them under the given author identity.

    `when` can be set to an explicit ISO 8601 timestamp so tests don't depend
    on second-resolution wall-clock differences between back-to-back commits.
    """
    _git(repo, "add", *files)
    env = {
        "GIT_AUTHOR_NAME": name,
        "GIT_AUTHOR_EMAIL": email,
        "GIT_COMMITTER_NAME": name,
        "GIT_COMMITTER_EMAIL": email,
    }
    if when:
        env["GIT_AUTHOR_DATE"] = when
        env["GIT_COMMITTER_DATE"] = when
    _git(repo, "commit", "-m", message, env=env)


def _run_script(
    cwd: Path, *extra: str, user: str | None = None
) -> tuple[int, dict, str]:
    cmd = ["python3", str(_SCRIPT), *extra]
    if user is not None:
        cmd += ["--user", user]
    proc = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, check=False)
    parsed: dict = {}
    if proc.stdout.strip():
        parsed = json.loads(proc.stdout)
    return proc.returncode, parsed, proc.stderr


@pytest.fixture()
def repo(tmp_path: Path) -> Path:
    _git(tmp_path, "init", "-q", "-b", "main")
    _git(tmp_path, "config", "user.email", "current@example.com")
    _git(tmp_path, "config", "user.name", "Current User")
    return tmp_path


class TestListCandidateSpecs:
    def test_empty_specs_root_returns_empty(self, repo: Path) -> None:
        code, payload, stderr = _run_script(repo, user="current@example.com")
        assert code == 0, stderr
        assert payload == {
            "user_email": "current@example.com",
            "your_specs": [],
            "other_specs": [],
            "total": 0,
        }

    def test_specs_dir_missing_returns_empty(self, repo: Path) -> None:
        code, payload, stderr = _run_script(
            repo, "--specs-root", "does-not-exist", user="current@example.com"
        )
        assert code == 0, stderr
        assert payload["total"] == 0

    def test_partitions_by_authorship(self, repo: Path) -> None:
        _write_spec(repo, "20260101-mine", name="Mine")
        _commit_as(
            repo,
            [".specs/20260101-mine/spec.json"],
            email="current@example.com",
            name="Current User",
            message="add mine",
        )

        _write_spec(repo, "20260102-theirs", name="Theirs")
        _commit_as(
            repo,
            [".specs/20260102-theirs/spec.json"],
            email="other@example.com",
            name="Other User",
            message="add theirs",
        )

        code, payload, stderr = _run_script(repo, user="current@example.com")
        assert code == 0, stderr
        assert [s["spec_id"] for s in payload["your_specs"]] == ["20260101-mine"]
        assert [s["spec_id"] for s in payload["other_specs"]] == ["20260102-theirs"]
        assert payload["your_specs"][0]["name"] == "Mine"
        assert payload["your_specs"][0]["user_last_commit"] is not None
        assert payload["other_specs"][0]["user_last_commit"] is None
        assert payload["total"] == 2

    def test_your_specs_sorted_by_recent_user_commit(self, repo: Path) -> None:
        _write_spec(repo, "20260101-old", name="Old")
        _commit_as(
            repo,
            [".specs/20260101-old/spec.json"],
            email="current@example.com",
            name="Current User",
            message="add old",
            when="2026-01-15T10:00:00+00:00",
        )
        _write_spec(repo, "20260301-new", name="New")
        _commit_as(
            repo,
            [".specs/20260301-new/spec.json"],
            email="current@example.com",
            name="Current User",
            message="add new",
            when="2026-04-22T13:11:09+00:00",
        )

        code, payload, _ = _run_script(repo, user="current@example.com")
        assert code == 0
        assert [s["spec_id"] for s in payload["your_specs"]] == [
            "20260301-new",
            "20260101-old",
        ]

    def test_falls_back_to_dir_name_when_spec_json_missing(self, repo: Path) -> None:
        # Create a spec dir without spec.json — should still surface, just with
        # the directory name as the human-readable label.
        spec_dir = repo / ".specs" / "20260415-orphan"
        spec_dir.mkdir(parents=True)
        (spec_dir / "README.md").write_text("orphan\n")
        _commit_as(
            repo,
            [".specs/20260415-orphan/README.md"],
            email="current@example.com",
            name="Current User",
            message="orphan",
        )
        code, payload, _ = _run_script(repo, user="current@example.com")
        assert code == 0
        ids = [s["spec_id"] for s in payload["your_specs"]]
        assert "20260415-orphan" in ids
        entry = next(
            s for s in payload["your_specs"] if s["spec_id"] == "20260415-orphan"
        )
        assert entry["name"] == "20260415-orphan"

    def test_uses_git_config_when_user_not_supplied(self, repo: Path) -> None:
        _write_spec(repo, "20260101-mine", name="Mine")
        _commit_as(
            repo,
            [".specs/20260101-mine/spec.json"],
            email="current@example.com",
            name="Current User",
            message="add mine",
        )
        code, payload, stderr = _run_script(repo)
        assert code == 0, stderr
        assert payload["user_email"] == "current@example.com"
        assert [s["spec_id"] for s in payload["your_specs"]] == ["20260101-mine"]

    def test_skips_dotfiles_and_non_dirs(self, repo: Path) -> None:
        (repo / ".specs").mkdir()
        (repo / ".specs" / ".keep").write_text("")
        (repo / ".specs" / "README.md").write_text("")
        _write_spec(repo, "20260101-real", name="Real")
        _commit_as(
            repo,
            [".specs/20260101-real/spec.json"],
            email="current@example.com",
            name="Current User",
            message="add real",
        )
        code, payload, _ = _run_script(repo, user="current@example.com")
        assert code == 0
        all_ids = [s["spec_id"] for s in payload["your_specs"]] + [
            s["spec_id"] for s in payload["other_specs"]
        ]
        assert all_ids == ["20260101-real"]
