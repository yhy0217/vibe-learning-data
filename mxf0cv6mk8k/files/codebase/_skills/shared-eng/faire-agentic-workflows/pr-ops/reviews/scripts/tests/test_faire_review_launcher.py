"""End-to-end tests for reviews/launcher/faire_review.py.

Each test uses real temporary git repos (a bare `origin` and a clone) and a
fake `faire-agent` on PATH. No model is called.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import signal
import subprocess
import sys
import textwrap
import time
from pathlib import Path
from typing import Any

import jinja2
import pytest
import yaml

_PR_OPS_DIR = Path(__file__).resolve().parents[3]
_LAUNCHER = _PR_OPS_DIR / "reviews" / "launcher" / "faire_review.py"
_SHARED_ENG_SKILLS = _PR_OPS_DIR.parents[1] / "skills"

_FAKE_FAIRE_AGENT = textwrap.dedent(
    """\
    #!{python}
    # Fake faire-agent. It acts like the orchestrator in the ways that matter
    # to the launcher: it detaches HEAD and deletes a tracked skill folder in
    # its working dir, then writes the local-mode artifacts.
    import json, os, pathlib, shutil, subprocess, sys, time

    if sys.argv[1:] == ["--version"]:
        print("faire-agent, version v2026.10.09-183929")
        sys.exit(0)

    args = sys.argv[1:]
    assert args[0] == "execute-profile", args
    work = pathlib.Path(args[args.index("--working-dir") + 1])
    tvars = dict(
        args[i + 1].split("=", 1) for i, a in enumerate(args) if a == "--template-var"
    )

    def git(*a):
        return subprocess.run(
            ["git", "-C", str(work), *a], capture_output=True, text=True, check=True
        ).stdout.strip()

    commit, base = tvars["commit_sha"], tvars["base_sha"]
    skills = work / ".agents" / "skills"
    record = {{
        "argv": args,
        "cwd": os.getcwd(),
        "template_vars": tvars,
        "worktree_head": git("rev-parse", "HEAD"),
        "changed": git("diff", "--name-only", base, commit).splitlines(),
        "files": {{
            name: git("show", f"{{commit}}:{{name}}")
            for name in git("ls-tree", "-r", "--name-only", commit).splitlines()
            if not name.startswith(".agents/")
        }},
        "skills": {{
            p.name: p.is_symlink() for p in sorted(skills.iterdir())
        }} if skills.is_dir() else {{}},
    }}
    pathlib.Path(os.environ["FAKE_FAIRE_AGENT_RECORD"]).write_text(json.dumps(record))

    # What checkout_sha and restore_trusted_skills do to the working dir.
    git("checkout", "--quiet", "--detach", commit)
    if (skills / "repo-skill").is_dir():
        shutil.rmtree(skills / "repo-skill")

    skill_results = os.environ.get("FAKE_FAIRE_AGENT_SKILLS")
    if skill_results is not None:
        # faire-agent's --output file: one loop item per perform_reviews skill.
        ops_file = pathlib.Path(args[args.index("--output") + 1])
        ops_file.parent.mkdir(parents=True, exist_ok=True)
        ops_file.write_text(json.dumps(
            {{"operations": {{"perform_reviews": {{"iterations": json.loads(skill_results)}}}}}}
        ))

    mode = os.environ.get("FAKE_FAIRE_AGENT_MODE", "ok")
    time.sleep(float(os.environ.get("FAKE_FAIRE_AGENT_SLEEP", "0")))
    if mode == "fail":
        sys.exit(7)
    if mode == "hang":
        # A child process, like the model calls and uv scripts of the real one.
        # It ignores SIGTERM, so only SIGKILL of the process group stops it.
        child = subprocess.Popen(["sh", "-c", "trap '' TERM; exec sleep 4242"])
        record_path = os.environ["FAKE_FAIRE_AGENT_RECORD"]
        pathlib.Path(record_path + ".child").write_text(str(child.pid))
        pathlib.Path(record_path + ".started").touch()
        time.sleep(120)
    if mode == "noreport":
        sys.exit(0)
    if mode == "orphan":
        # A child that ignores SIGTERM and outlives this process, like an MCP
        # server that faire-agent does not stop. The launcher must stop it.
        child = subprocess.Popen(["sh", "-c", "trap '' TERM; exec sleep 4242"])
        pathlib.Path(os.environ["FAKE_FAIRE_AGENT_RECORD"] + ".child").write_text(
            str(child.pid)
        )

    out = (
        work / ".stored_answers" / "code-review-orchestrator"
        / f"{{tvars['repo']}}_sha_{{commit[:12]}}"
    )
    (out / "conflict").mkdir(parents=True, exist_ok=True)
    findings = [
        {{"file_path": "app.txt", "line_range": [1, 1], "description": "a", "severity": 0.9}},
        {{"file_path": "app.txt", "line_range": [2, 2], "description": "b", "severity": 0.7}},
        {{"file_path": "app.txt", "line_range": [3, 3], "description": "c", "severity": 0.3}},
        {{"file_path": "app.txt", "line_range": [4, 4], "description": "d"}},
    ]
    (out / "conflict" / "surviving_findings.json").write_text(
        json.dumps({{"findings": findings}})
    )
    (out / "local_review.txt").write_text("4 finding(s) survived review filtering.\\n")
    """
)


def _git(repo: Path, *args: str) -> str:
    return subprocess.run(
        ["git", "--no-optional-locks", "-C", str(repo), *args],
        capture_output=True,
        text=True,
        check=True,
    ).stdout.strip()


class Env:
    def __init__(self, tmp_path: Path) -> None:
        self.tmp = tmp_path
        self.record = tmp_path / "record.json"
        self.summary = tmp_path / "out" / "summary.json"
        self.bin = tmp_path / "bin"
        self.bin.mkdir()
        fake = self.bin / "faire-agent"
        fake.write_text(_FAKE_FAIRE_AGENT.format(python=sys.executable))
        fake.chmod(0o755)

        self.tempdir = tmp_path / "launcher-tmp"
        self.tempdir.mkdir()
        self.env = {
            **os.environ,
            "PATH": f"{self.bin}{os.pathsep}{os.environ['PATH']}",
            "ANTHROPIC_API_KEY": "test-key",
            "FAKE_FAIRE_AGENT_RECORD": str(self.record),
            "TMPDIR": str(self.tempdir),
            "GIT_CONFIG_GLOBAL": str(tmp_path / "gitconfig"),
            "GIT_CONFIG_NOSYSTEM": "1",
        }
        (tmp_path / "gitconfig").write_text(
            "[user]\n\tname = Test\n\temail = test@example.com\n"
            "[init]\n\tdefaultBranch = main\n"
        )

        origin = tmp_path / "remote" / "frontend.git"
        self._run_git("init", "--quiet", "--bare", str(origin))
        self.repo = tmp_path / "frontend"
        self._run_git("clone", "--quiet", str(origin), str(self.repo))
        (self.repo / ".gitignore").write_text("ignored.log\n")
        (self.repo / "app.txt").write_text("one\n")
        skill = self.repo / ".agents" / "skills" / "repo-skill"
        skill.mkdir(parents=True)
        (skill / "SKILL.md").write_text("repo skill\n")
        # Same name as a shared-eng skill: the repo copy must win.
        shadow = self.repo / ".agents" / "skills" / "faire-review-maintenance"
        shadow.mkdir(parents=True)
        (shadow / "SKILL.md").write_text("repo copy\n")
        self.commit("main commit")
        self.git("push", "--quiet", "origin", "HEAD:main")
        self.git("fetch", "--quiet", "origin")
        self.main_sha = self.git("rev-parse", "HEAD")
        self.git("checkout", "--quiet", "-b", "feature")

    def _run_git(self, *args: str) -> None:
        subprocess.run(["git", *args], check=True, env=self.env, capture_output=True)

    def git(self, *args: str) -> str:
        return subprocess.run(
            ["git", "--no-optional-locks", "-C", str(self.repo), *args],
            capture_output=True,
            text=True,
            check=True,
            env=self.env,
        ).stdout.strip()

    def commit(self, message: str) -> str:
        self.git("add", "-A")
        self.git("commit", "--quiet", "-m", message)
        return self.git("rev-parse", "HEAD")

    def user_state(self) -> dict[str, Any]:
        index = self.git("rev-parse", "--git-path", "index")
        return {
            "status": self.git("status", "--porcelain=v2", "--untracked-files=all"),
            "head": self.git("rev-parse", "HEAD"),
            "branch": self.git("symbolic-ref", "--quiet", "HEAD"),
            "index": hashlib.sha256((self.repo / index).read_bytes()).hexdigest(),
            "refs": self.git("for-each-ref"),
            "skills": sorted(
                (str(p.relative_to(self.repo)), p.is_symlink())
                for p in (self.repo / ".agents" / "skills").rglob("*")
            ),
            "files": {
                str(p.relative_to(self.repo)): p.read_bytes()
                for p in self.repo.rglob("*")
                if p.is_file() and ".git" not in p.relative_to(self.repo).parts
            },
        }

    def launch(self, *extra: str, mode: str = "ok", env: dict[str, str] | None = None):
        run_env = {**self.env, "FAKE_FAIRE_AGENT_MODE": mode, **(env or {})}
        return subprocess.run(
            [
                sys.executable,
                str(_LAUNCHER),
                "--repo",
                str(self.repo),
                "--user",
                "someone",
                "--summary-file",
                str(self.summary),
                *extra,
            ],
            capture_output=True,
            text=True,
            env=run_env,
            timeout=120,
        )

    def summary_json(self) -> dict[str, Any]:
        return json.loads(self.summary.read_text())

    def record_json(self) -> dict[str, Any]:
        return json.loads(self.record.read_text())

    def assert_no_leftovers(self) -> None:
        worktrees = [
            line
            for line in self.git("worktree", "list", "--porcelain").splitlines()
            if line.startswith("worktree ")
        ]
        assert worktrees == [f"worktree {self.repo.resolve()}"]
        assert [p.name for p in self.tempdir.iterdir()] == []


@pytest.fixture
def env(tmp_path: Path) -> Env:
    return Env(tmp_path)


def _assert_summary_shape(summary: dict[str, Any]) -> None:
    assert set(summary) == {
        "launcher_api",
        "shared_eng_sha",
        "faire_agent_version",
        "repo",
        "base_sha",
        "commit_sha",
        "snapshot",
        "changed_files",
        "outcome",
        "failure_step",
        "durations_ms",
        "findings",
        "skills",
    }
    assert summary["launcher_api"] == 1
    assert set(summary["durations_ms"]) == {"setup", "review", "total"}
    assert set(summary["findings"]) == {"total", "by_severity"}


def test_clean_head_reviews_head_against_merge_base(env: Env) -> None:
    (env.repo / "app.txt").write_text("one\ntwo\n")
    head = env.commit("feature commit")  # never pushed
    before = env.user_state()

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert result.stdout == "4 finding(s) survived review filtering.\n"
    record = env.record_json()
    assert record["template_vars"] == {
        "repo": "frontend",
        "commit_sha": head,
        "base_sha": env.main_sha,
        "mode": "local",
    }
    assert record["argv"][1] == str(_PR_OPS_DIR / "code-review-orchestrator.yaml")
    assert record["worktree_head"] == head
    assert record["cwd"] != str(env.repo)
    assert record["changed"] == ["app.txt"]

    summary = env.summary_json()
    _assert_summary_shape(summary)
    assert summary["outcome"] == "success"
    assert summary["failure_step"] is None
    assert summary["repo"] == "frontend"
    assert summary["commit_sha"] == head
    assert summary["base_sha"] == env.main_sha
    assert summary["snapshot"] is False
    assert summary["changed_files"] == 1
    assert summary["faire_agent_version"] == "v2026.10.09-183929"
    assert summary["findings"] == {
        "total": 4,
        "by_severity": {"P0": 1, "P1": 1, "P3": 1, "unknown": 1},
    }
    assert summary["durations_ms"]["total"] >= summary["durations_ms"]["review"]
    assert summary["shared_eng_sha"] == _git(_PR_OPS_DIR, "rev-parse", "HEAD")

    assert env.user_state() == before
    env.assert_no_leftovers()


def test_skills_are_linked_into_the_worktree_only(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    before = env.user_state()

    assert env.launch().returncode == 0

    skills = env.record_json()["skills"]
    assert skills["repo-skill"] is False
    assert skills["faire-review-maintenance"] is False
    shared = {p.name for p in _SHARED_ENG_SKILLS.iterdir() if p.is_dir()}
    for name in shared - {"faire-review-maintenance"}:
        assert skills[name] is True, name
    # The fake deleted repo-skill in the worktree; the user's copy is intact.
    assert env.user_state() == before


def test_uncommitted_changes_are_reviewed_as_a_snapshot(env: Env) -> None:
    head = env.git("rev-parse", "HEAD")
    (env.repo / "app.txt").write_text("staged\n")
    env.git("add", "app.txt")
    (env.repo / "app.txt").write_text("staged\nunstaged\n")
    before = env.user_state()

    result = env.launch()

    assert result.returncode == 0, result.stderr
    record = env.record_json()
    snapshot = record["template_vars"]["commit_sha"]
    assert snapshot != head
    assert env.git("rev-parse", f"{snapshot}^") == head
    assert record["files"]["app.txt"] == "staged\nunstaged"
    summary = env.summary_json()
    assert summary["snapshot"] is True
    assert summary["commit_sha"] == snapshot
    assert summary["base_sha"] == env.main_sha
    assert env.user_state() == before
    env.assert_no_leftovers()


def test_untracked_files_are_in_the_snapshot_and_ignored_files_are_not(
    env: Env,
) -> None:
    (env.repo / "new_file.txt").write_text("new\n")
    (env.repo / "ignored.log").write_text("noise\n")
    before = env.user_state()

    result = env.launch()

    assert result.returncode == 0, result.stderr
    record = env.record_json()
    assert record["files"]["new_file.txt"] == "new"
    assert "ignored.log" not in record["files"]
    assert record["changed"] == ["new_file.txt"]
    assert env.summary_json()["snapshot"] is True
    assert env.summary_json()["changed_files"] == 1
    assert env.user_state() == before
    env.assert_no_leftovers()


def test_explicit_commit_that_was_never_pushed(env: Env) -> None:
    (env.repo / "app.txt").write_text("first\n")
    first = env.commit("first")
    (env.repo / "app.txt").write_text("second\n")
    second = env.commit("second")
    assert "origin" not in env.git("branch", "-r", "--contains", second)
    (env.repo / "dirty.txt").write_text("not reviewed\n")

    result = env.launch("--commit", second[:10], "--base", first)

    assert result.returncode == 0, result.stderr
    record = env.record_json()
    assert record["template_vars"]["commit_sha"] == second
    assert record["template_vars"]["base_sha"] == first
    assert "dirty.txt" not in record["files"]
    assert env.summary_json()["snapshot"] is False


def test_output_file_gets_the_report(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    output = env.tmp / "report.txt"

    result = env.launch("--output", str(output))

    assert result.returncode == 0, result.stderr
    assert output.read_text() == result.stdout


def test_review_failure_cleans_up_and_writes_the_summary(env: Env) -> None:
    (env.repo / "untracked.txt").write_text("x\n")
    before = env.user_state()

    result = env.launch(mode="fail")

    assert result.returncode == 1
    assert "faire-agent execute-profile failed (exit 7)" in result.stderr
    summary = env.summary_json()
    _assert_summary_shape(summary)
    assert summary["outcome"] == "review_failed"
    assert summary["failure_step"] == "review"
    assert summary["snapshot"] is True
    assert summary["findings"] == {"total": 0, "by_severity": {}}
    assert env.user_state() == before
    env.assert_no_leftovers()


def test_missing_report_is_a_review_failure(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch(mode="noreport")

    assert result.returncode == 1
    assert env.summary_json()["outcome"] == "review_failed"
    env.assert_no_leftovers()


def _pid_alive(pid: int) -> bool:
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return False
    # A zombie is gone for our purposes.
    stat = Path(f"/proc/{pid}/stat")
    return not (stat.exists() and stat.read_text().split(") ")[-1].startswith("Z"))


@pytest.mark.parametrize(
    ("sig", "to_group"),
    [
        (signal.SIGINT, False),
        (signal.SIGTERM, False),
        (signal.SIGHUP, False),
        # Ctrl-C in a terminal: one SIGINT to the whole foreground process
        # group. The CLI does not forward it again.
        (signal.SIGINT, True),
    ],
)
def test_interrupt_stops_faire_agent_children_and_cleans_up(
    env: Env, sig: signal.Signals, to_group: bool
) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    before = env.user_state()
    proc = subprocess.Popen(
        [
            sys.executable,
            str(_LAUNCHER),
            "--repo",
            str(env.repo),
            "--user",
            "someone",
            "--summary-file",
            str(env.summary),
        ],
        env={**env.env, "FAKE_FAIRE_AGENT_MODE": "hang"},
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        # Its own process group, like a foreground job in a terminal.
        start_new_session=True,
    )
    started = Path(str(env.record) + ".started")
    deadline = time.monotonic() + 60
    while not started.exists():
        assert proc.poll() is None, proc.communicate()
        assert time.monotonic() < deadline
        time.sleep(0.1)

    child_pid = int(Path(str(env.record) + ".child").read_text())
    assert _pid_alive(child_pid)

    if to_group:
        os.killpg(proc.pid, sig)
    else:
        proc.send_signal(sig)
    _, stderr = proc.communicate(timeout=60)

    assert proc.returncode == 130, stderr
    assert stderr.count(b"interrupted") == 1
    assert not _pid_alive(child_pid)
    summary = env.summary_json()
    assert summary["outcome"] == "review_failed"
    # The step that was running when the signal came.
    assert summary["failure_step"] == "review"
    assert env.user_state() == before
    env.assert_no_leftovers()


def test_stale_worktree_from_a_crashed_run_is_removed(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    # A pid that is not running: larger than any pid_max.
    stale = env.tempdir / "faire-review-99999999-crashed" / "worktree"
    env.git("worktree", "add", "--quiet", "--detach", str(stale), "HEAD")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert "left by an earlier run" in result.stderr
    env.assert_no_leftovers()


def test_missing_anthropic_api_key_and_uv_fail_setup(env: Env, tmp_path: Path) -> None:
    only_git = tmp_path / "only-git"
    only_git.mkdir()
    git_path = subprocess.run(
        ["which", "git"], capture_output=True, text=True, check=True
    ).stdout.strip()
    (only_git / "git").symlink_to(git_path)
    (only_git / "faire-agent").symlink_to(env.bin / "faire-agent")
    run_env = {**env.env, "PATH": str(only_git), "ANTHROPIC_API_KEY": ""}
    before = env.user_state()

    result = env.launch(env=run_env)

    assert result.returncode == 3
    assert "uv is not on PATH" in result.stderr
    assert "ANTHROPIC_API_KEY is not set" in result.stderr
    assert "git is not on PATH" not in result.stderr
    summary = env.summary_json()
    _assert_summary_shape(summary)
    assert summary["outcome"] == "setup_failed"
    assert summary["failure_step"] == "check_tools"
    assert not env.record.exists()
    assert env.user_state() == before


def test_missing_origin_main_fails_setup_with_a_fix(env: Env) -> None:
    env.git("update-ref", "-d", "refs/remotes/origin/main")
    env.git("update-ref", "-d", "--no-deref", "refs/remotes/origin/HEAD")
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch()

    assert result.returncode == 3
    assert "git fetch origin main" in result.stderr
    assert env.summary_json()["failure_step"] == "base"


def test_bad_commit_fails_setup(env: Env) -> None:
    result = env.launch("--commit", "does-not-exist")

    assert result.returncode == 3
    assert "--commit does-not-exist is not a commit" in result.stderr
    assert env.summary_json()["failure_step"] == "commit"


def test_no_changes_is_a_success_without_a_review(env: Env) -> None:
    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert "Nothing to review" in result.stderr
    assert not env.record.exists()
    summary = env.summary_json()
    assert summary["outcome"] == "success"
    assert summary["changed_files"] == 0
    env.assert_no_leftovers()


def test_unknown_flag_prints_usage_and_writes_the_summary(env: Env) -> None:
    result = env.launch("--variant", "x")

    assert result.returncode == 2
    assert "usage:" in result.stderr
    assert "unrecognized arguments: --variant x" in result.stderr
    summary = env.summary_json()
    _assert_summary_shape(summary)
    assert summary["outcome"] == "setup_failed"
    assert summary["failure_step"] == "args"


@pytest.mark.parametrize(
    ("value", "passed"),
    [
        ("180", "180.0"),
        ("2.5", "2.5"),
        ("1234567", "1234567.0"),
        ("180.1234567", "180.1234567"),
    ],
)
def test_skill_timeout_seconds_is_passed_to_the_orchestrator(
    env: Env, value: str, passed: str
) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch("--skill-timeout-seconds", value)

    assert result.returncode == 0, result.stderr
    assert env.record_json()["template_vars"]["skill_timeout_seconds"] == passed


@pytest.mark.parametrize("value", ["0", "-5", "abc", "nan", "inf"])
def test_bad_skill_timeout_seconds_is_a_usage_error(env: Env, value: str) -> None:
    result = env.launch("--skill-timeout-seconds", value)

    assert result.returncode == 2
    assert "must be a positive number of seconds" in result.stderr
    assert not env.record.exists()
    assert env.summary_json()["failure_step"] == "args"


_SKILL_RESULTS = json.dumps(
    [
        {"success": True, "timed_out": None},
        {"success": False, "timed_out": True},
        {"success": False, "timed_out": None},
        {"success": False, "timed_out": True},
    ]
)


def test_summary_counts_timed_out_skills(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch(
        "--skill-timeout-seconds",
        "60",
        env={"FAKE_FAIRE_AGENT_SKILLS": _SKILL_RESULTS},
    )

    assert result.returncode == 0, result.stderr
    summary = env.summary_json()
    _assert_summary_shape(summary)
    assert summary["skills"] == {"total": 4, "failed": 3, "timed_out": 2}
    assert result.stdout == (
        "Warning: 3 of 4 review skills did not finish (2 timed out). "
        "This review is incomplete.\n\n"
        "4 finding(s) survived review filtering.\n"
    )


def test_failed_skills_without_timeouts_still_warn(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    skill_results = json.dumps(
        [{"success": True, "timed_out": None}, {"success": False, "timed_out": None}]
    )

    result = env.launch(env={"FAKE_FAIRE_AGENT_SKILLS": skill_results})

    assert result.returncode == 0, result.stderr
    assert result.stdout.startswith(
        "Warning: 1 of 2 review skills did not finish. This review is incomplete.\n\n"
    )


def test_all_skills_finished_means_no_warning(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    skill_results = json.dumps([{"success": True, "timed_out": None}])

    result = env.launch(env={"FAKE_FAIRE_AGENT_SKILLS": skill_results})

    assert result.returncode == 0, result.stderr
    assert result.stdout == "4 finding(s) survived review filtering.\n"


def test_summary_counts_skills_when_the_review_fails(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch(mode="fail", env={"FAKE_FAIRE_AGENT_SKILLS": _SKILL_RESULTS})

    assert result.returncode == 1
    summary = env.summary_json()
    assert summary["outcome"] == "review_failed"
    assert summary["skills"] == {"total": 4, "failed": 3, "timed_out": 2}


def test_summary_skills_is_null_without_operations_file(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert env.summary_json()["skills"] is None


def test_help_prints_usage() -> None:
    result = subprocess.run(
        [sys.executable, str(_LAUNCHER), "--help"],
        capture_output=True,
        text=True,
    )

    assert result.returncode == 0
    # Skip the usage block: it wraps, so a flag can start one of its lines.
    out = result.stdout.split("\n\n", 1)[1]
    heading = out.index("set by the faire CLI:")
    # The flags that users pass come first; the CLI's own flags come under
    # their own heading.
    for flag in ("--base", "--commit", "--output"):
        assert out.index(f"  {flag} ") < heading, flag
    for flag in ("--repo", "--user", "--summary-file"):
        assert out.index(f"  {flag} ") > heading, flag


def test_without_summary_file_the_review_still_runs(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = subprocess.run(
        [sys.executable, str(_LAUNCHER), "--repo", str(env.repo), "--user", "u"],
        capture_output=True,
        text=True,
        env={**env.env, "FAKE_FAIRE_AGENT_MODE": "ok"},
        timeout=120,
    )

    assert result.returncode == 0, result.stderr
    assert "4 finding(s)" in result.stdout
    assert not env.summary.exists()
    env.assert_no_leftovers()


def test_repo_git_hooks_do_not_run(env: Env, tmp_path: Path) -> None:
    hooks = tmp_path / "hooks"
    hooks.mkdir()
    marker = tmp_path / "hook-ran"
    hook = hooks / "post-checkout"
    hook.write_text(f'#!/bin/sh\necho "$PWD" >> {marker}\n')
    hook.chmod(0o755)
    env.git("config", "core.hooksPath", str(hooks))
    (env.repo / "app.txt").write_text("changed\n")
    env.git("add", "app.txt")
    env.git("commit", "--quiet", "-m", "feature commit")
    marker.unlink(missing_ok=True)

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert not marker.exists(), marker.read_text()


def test_untracked_files_are_found_when_status_hides_them(env: Env) -> None:
    env.git("config", "status.showUntrackedFiles", "no")
    (env.repo / "new_file.txt").write_text("new\n")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert env.record_json()["files"]["new_file.txt"] == "new"
    assert env.summary_json()["snapshot"] is True


def test_untracked_skill_copies_and_artifacts_are_not_in_the_snapshot(
    env: Env,
) -> None:
    shared_name = sorted(
        p.name
        for p in _SHARED_ENG_SKILLS.iterdir()
        if p.is_dir() and p.name != "faire-review-maintenance"
    )[0]
    for rel in (
        f".agents/skills/{shared_name}/SKILL.md",
        ".agents/skills/local-only/SKILL.md",
        "nested/.claude/skills/x/SKILL.md",
        ".stored_answers/old/run.json",
    ):
        path = env.repo / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("local\n")
    # A change to a tracked skill file is a real change and is reviewed.
    (env.repo / ".agents/skills/repo-skill/SKILL.md").write_text("edited\n")
    before = env.user_state()

    result = env.launch()

    assert result.returncode == 0, result.stderr
    record = env.record_json()
    assert record["changed"] == [".agents/skills/repo-skill/SKILL.md"]
    assert not any(
        ".stored_answers" in name or "nested/" in name for name in record["files"]
    )
    assert record["skills"][shared_name] is True
    assert "local-only" not in record["skills"]
    assert env.summary_json()["snapshot"] is True
    assert env.user_state() == before
    env.assert_no_leftovers()


def test_only_untracked_skill_copies_is_not_a_snapshot(env: Env) -> None:
    path = env.repo / ".agents/skills/local-only/SKILL.md"
    path.parent.mkdir(parents=True)
    path.write_text("local\n")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert "Nothing to review" in result.stderr
    summary = env.summary_json()
    assert summary["snapshot"] is False
    assert summary["commit_sha"] == env.main_sha


def test_output_write_failure_is_a_warning(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch("--output", str(env.tmp / "missing-dir" / "report.txt"))

    assert result.returncode == 0, result.stderr
    assert "cannot write --output" in result.stderr
    assert env.summary_json()["outcome"] == "success"


def test_no_merge_base_fails_setup_with_a_fix(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    tree = env.git("rev-parse", "HEAD^{tree}")
    unrelated = env.git("commit-tree", tree, "-m", "unrelated root")
    env.git("update-ref", "refs/remotes/origin/main", unrelated)

    result = env.launch()

    assert result.returncode == 3
    assert "git fetch --unshallow origin" in result.stderr
    assert env.summary_json()["failure_step"] == "base"


def test_repo_without_commits_fails_setup(env: Env, tmp_path: Path) -> None:
    empty = tmp_path / "empty"
    subprocess.run(["git", "init", "--quiet", str(empty)], check=True, env=env.env)
    subprocess.run(
        [
            "git",
            "-C",
            str(empty),
            "remote",
            "add",
            "origin",
            "git@github.com:Faire/x.git",
        ],
        check=True,
        env=env.env,
    )
    env.repo = empty

    result = env.launch()

    assert result.returncode == 3
    assert "has no commits yet" in result.stderr
    assert env.summary_json()["failure_step"] == "commit"


def _launcher_module():
    spec = importlib.util.spec_from_file_location("faire_review_launcher", _LAUNCHER)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _registered(env: Env) -> list[str]:
    return [
        line[len("worktree ") :]
        for line in env.git("worktree", "list", "--porcelain").splitlines()
        if line.startswith("worktree ")
    ]


def test_users_own_worktrees_are_not_pruned(env: Env, tmp_path: Path) -> None:
    # A worktree whose folder is missing, for example on an unmounted drive.
    # `git worktree prune` would drop it; the launcher must not.
    away = tmp_path / "drive" / "wt"
    env.git("worktree", "add", "--quiet", "--detach", str(away), "HEAD")
    hidden = tmp_path / "drive-unmounted"
    (tmp_path / "drive").rename(hidden)
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert str(away) in _registered(env)
    hidden.rename(tmp_path / "drive")
    assert env.git("-C", str(away), "rev-parse", "--is-inside-work-tree") == "true"
    assert len(_registered(env)) == 2
    assert [p.name for p in env.tempdir.iterdir()] == []


def test_stale_worktree_whose_folder_is_gone_is_removed(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    # A crashed run whose temp folder the OS already cleaned.
    stale_root = env.tempdir / "faire-review-99999999-cleaned"
    env.git(
        "worktree", "add", "--quiet", "--detach", str(stale_root / "worktree"), "HEAD"
    )
    subprocess.run(["rm", "-rf", str(stale_root)], check=True)

    result = env.launch()

    assert result.returncode == 0, result.stderr
    env.assert_no_leftovers()


def test_launcher_named_worktree_outside_the_temp_dir_is_kept(
    env: Env, tmp_path: Path
) -> None:
    mine = tmp_path / "elsewhere" / "faire-review-99999999-x" / "worktree"
    env.git("worktree", "add", "--quiet", "--detach", str(mine), "HEAD")
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert str(mine) in _registered(env)
    assert mine.is_dir()


def test_stale_worktree_is_removed_when_there_is_nothing_to_review(env: Env) -> None:
    stale = env.tempdir / "faire-review-99999999-crashed" / "worktree"
    env.git("worktree", "add", "--quiet", "--detach", str(stale), "HEAD")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert "Nothing to review" in result.stderr
    env.assert_no_leftovers()


def test_children_of_faire_agent_are_stopped_after_a_normal_run(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch(mode="orphan")

    assert result.returncode == 0, result.stderr
    child_pid = int(Path(str(env.record) + ".child").read_text())
    assert not _pid_alive(child_pid)
    env.assert_no_leftovers()


@pytest.mark.parametrize(
    "flags",
    [["--comm", "HEAD"], ["--out", "{tmp}/x.txt"], ["--summary", "{tmp}/x.json"]],
)
def test_abbreviated_flags_are_an_error(env: Env, flags: list[str]) -> None:
    flags = [flag.format(tmp=env.tmp) for flag in flags]

    result = env.launch(*flags)

    assert result.returncode == 2
    assert f"unrecognized arguments: {' '.join(flags)}" in result.stderr
    assert not env.record.exists()
    # The real --summary-file still gets the summary.
    assert env.summary_json()["failure_step"] == "args"
    assert not (env.tmp / "x.txt").exists()
    assert not (env.tmp / "x.json").exists()


def test_abbreviated_summary_flag_does_not_name_the_summary_file(
    env: Env, tmp_path: Path
) -> None:
    target = tmp_path / "abbrev.json"

    result = subprocess.run(
        [
            sys.executable,
            str(_LAUNCHER),
            "--repo",
            str(env.repo),
            "--user",
            "u",
            "--summary",
            str(target),
        ],
        capture_output=True,
        text=True,
        env=env.env,
    )

    assert result.returncode == 2
    assert not target.exists()


def test_default_base_falls_back_to_origin_head(env: Env) -> None:
    env.git("update-ref", "refs/remotes/origin/trunk", env.main_sha)
    env.git("update-ref", "-d", "refs/remotes/origin/main")
    env.git("symbolic-ref", "refs/remotes/origin/HEAD", "refs/remotes/origin/trunk")
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    assert env.summary_json()["base_sha"] == env.main_sha
    date = env.git("show", "-s", "--format=%cs", env.main_sha)
    assert (
        f"base {env.main_sha[:12]} (merge-base with origin/HEAD, committed {date})"
        in result.stderr
    )


def test_default_base_is_printed_with_its_date(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch()

    date = env.git("show", "-s", "--format=%cs", env.main_sha)
    assert (
        f"base {env.main_sha[:12]} (merge-base with origin/main, committed {date})"
        in result.stderr
    )
    # An explicit --base is not announced.
    assert "merge-base with" not in env.launch("--base", env.main_sha).stderr


def test_untracked_files_in_the_snapshot_are_listed(env: Env) -> None:
    for i in range(25):
        (env.repo / f"new_{i:02d}.txt").write_text("x\n")
    local = env.repo / ".agents/skills/local-only/SKILL.md"
    local.parent.mkdir(parents=True)
    local.write_text("local\n")

    result = env.launch()

    assert result.returncode == 0, result.stderr
    line = next(
        line for line in result.stderr.splitlines() if "untracked file(s)" in line
    )
    assert "includes 25 untracked file(s): new_00.txt, " in line
    assert "new_19.txt, and 5 more" in line
    assert "new_20.txt" not in line
    assert "local-only" not in line


def test_by_severity_never_raises() -> None:
    by_severity = _launcher_module()._by_severity

    counts = by_severity(
        [
            {"severity": 0.95},
            {"severity": "high"},
            {"severity": float("nan")},
            {"severity": {"x": 1}},
            {"severity": True},
            {},
        ]
    )

    assert counts["P0"] == 1
    assert sum(counts.values()) == 6


def test_by_severity_counts_unknown_when_finding_priority_cannot_load(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    by_severity = _launcher_module()._by_severity
    # None in sys.modules makes `import finding_priority` raise ImportError.
    monkeypatch.setitem(sys.modules, "finding_priority", None)

    assert by_severity([{"severity": 0.9}, {"severity": 0.3}]) == {"unknown": 2}


def test_orchestrator_artifact_paths_match_the_profile() -> None:
    """The launcher reads what `output_local_comments` writes. If the YAML
    paths change, this test fails before users get "wrote no report"."""
    from resolve_target_id import resolve_target_id

    profile = yaml.safe_load(
        (_PR_OPS_DIR / "code-review-orchestrator.yaml").read_text()
    )
    op = profile["operations"]["output_local_comments"]
    assert "mode == 'local'" in op["when"]
    commit, base = "a" * 40, "b" * 40
    target_id = resolve_target_id(commit_sha=commit, base_sha=base)

    def render(template: str) -> str:
        return jinja2.Template(template).render(
            repo="frontend", resolve_target_id={"target_id": target_id}
        )

    worktree = Path("/wt")
    expected = _launcher_module().orchestrator_artifacts(worktree, "frontend", commit)
    assert worktree / render(op["args"]["report-out"]) == expected.report
    assert worktree / render(op["args"]["surviving-findings"]) == expected.findings


def test_faire_agent_bin_is_used_first(env: Env, tmp_path: Path) -> None:
    marker = tmp_path / "chosen-ran"
    chosen = tmp_path / "chosen" / "faire-agent"
    chosen.parent.mkdir()
    chosen.write_text(
        f'#!/bin/sh\ntouch {marker}\nexec {env.bin / "faire-agent"} "$@"\n'
    )
    chosen.chmod(0o755)
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    result = env.launch(env={"FAIRE_AGENT_BIN": str(chosen)})

    assert result.returncode == 0, result.stderr
    assert marker.exists()
    assert env.record_json()["argv"][0] == "execute-profile"


@pytest.mark.parametrize("value", ["{tmp}/missing", "{tmp}"])
def test_bad_faire_agent_bin_falls_back_to_path(
    env: Env, tmp_path: Path, value: str
) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    bad = value.format(tmp=tmp_path)

    result = env.launch(env={"FAIRE_AGENT_BIN": bad})

    assert result.returncode == 0, result.stderr
    assert f"FAIRE_AGENT_BIN={bad} is not an executable file" in result.stderr
    assert env.record.exists()


_PARENT = textwrap.dedent(
    """\
    # A stand-in for the faire CLI: start the launcher, record its pid, wait.
    import pathlib, subprocess, sys

    # "pipe": read nothing, like a CLI whose pipe dies with it.
    out = subprocess.PIPE if sys.argv[2] == "pipe" else open(sys.argv[2], "w")
    proc = subprocess.Popen(sys.argv[3:], stdout=out, stderr=out)
    pathlib.Path(sys.argv[1]).write_text(str(proc.pid))
    proc.wait()
    """
)


@pytest.mark.parametrize("stdio", ["file", "pipe"])
def test_launcher_stops_when_its_parent_is_killed(
    env: Env, tmp_path: Path, stdio: str
) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    before = env.user_state()
    launcher_pid_file = tmp_path / "launcher.pid"
    launcher_log = tmp_path / "launcher.log"
    parent = subprocess.Popen(
        [
            sys.executable,
            "-c",
            _PARENT,
            str(launcher_pid_file),
            str(launcher_log) if stdio == "file" else "pipe",
            sys.executable,
            str(_LAUNCHER),
            "--repo",
            str(env.repo),
            "--user",
            "someone",
            "--summary-file",
            str(env.summary),
        ],
        env={**env.env, "FAKE_FAIRE_AGENT_MODE": "hang"},
    )
    started = Path(str(env.record) + ".started")
    deadline = time.monotonic() + 60
    while not started.exists():
        assert parent.poll() is None
        assert time.monotonic() < deadline
        time.sleep(0.1)
    launcher_pid = int(launcher_pid_file.read_text())
    child_pid = int(Path(str(env.record) + ".child").read_text())

    # SIGKILL cannot be forwarded: this is what `timeout -k` does to the CLI.
    parent.kill()
    parent.wait()

    # The child ignores SIGTERM, so the launcher waits _CHILD_STOP_SECONDS
    # before SIGKILL; it must still be gone well within this deadline.
    deadline = time.monotonic() + 30
    while _pid_alive(launcher_pid):
        assert time.monotonic() < deadline
        time.sleep(0.1)
    assert not _pid_alive(child_pid)
    if stdio == "file":
        log = launcher_log.read_text()
        assert "faire-review: the parent process exited; stopping." in log
    summary = env.summary_json()
    _assert_summary_shape(summary)
    assert summary["outcome"] == "review_failed"
    assert summary["failure_step"] == "review"
    assert env.user_state() == before
    env.assert_no_leftovers()


def test_parent_check_does_not_fire_in_a_normal_run(env: Env) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")

    # Long enough for several polls of the parent pid.
    result = env.launch(env={"FAKE_FAIRE_AGENT_SLEEP": "2.5"})

    assert result.returncode == 0, result.stderr
    assert "parent process exited" not in result.stderr
    assert env.summary_json()["outcome"] == "success"


def test_parent_that_exits_during_setup_stops_before_the_review(
    env: Env,
) -> None:
    (env.repo / "app.txt").write_text("changed\n")
    env.commit("feature commit")
    before = env.user_state()
    # The parent PID changes after Run() records it, as when the CLI is
    # killed while the setup steps run.
    script = textwrap.dedent(
        f"""\
        import importlib.util, os, sys
        spec = importlib.util.spec_from_file_location("launcher", {str(_LAUNCHER)!r})
        launcher = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(launcher)

        init = launcher.Run.__init__
        def __init__(self, args):
            init(self, args)
            self.parent_pid = -1
        launcher.Run.__init__ = __init__
        sys.exit(launcher.main(sys.argv[1:]))
        """
    )

    result = subprocess.run(
        [
            sys.executable,
            "-c",
            script,
            "--repo",
            str(env.repo),
            "--user",
            "someone",
            "--summary-file",
            str(env.summary),
        ],
        capture_output=True,
        text=True,
        env=env.env,
        timeout=60,
    )

    assert result.returncode == 130, result.stderr
    assert "the parent process exited; stopping." in result.stderr
    assert not Path(str(env.record) + ".started").exists()
    summary = env.summary_json()
    assert summary["outcome"] == "setup_failed"
    assert summary["failure_step"] == "check_tools"
    assert env.user_state() == before
    env.assert_no_leftovers()


def test_interrupt_that_escapes_execute_is_not_reported_as_success(
    env: Env,
) -> None:
    # Run.execute raises KeyboardInterrupt itself, as when a signal comes
    # during its own error handling. main() must still report an interrupt.
    script = textwrap.dedent(
        f"""\
        import importlib.util, sys
        spec = importlib.util.spec_from_file_location("launcher", {str(_LAUNCHER)!r})
        launcher = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(launcher)

        def execute(self):
            self.step = "review"
            raise KeyboardInterrupt

        launcher.Run.execute = execute
        sys.exit(launcher.main(sys.argv[1:]))
        """
    )

    result = subprocess.run(
        [
            sys.executable,
            "-c",
            script,
            "--repo",
            str(env.repo),
            "--user",
            "someone",
            "--summary-file",
            str(env.summary),
        ],
        capture_output=True,
        text=True,
        env=env.env,
        timeout=60,
    )

    assert result.returncode == 130, result.stderr
    summary = env.summary_json()
    assert summary["outcome"] == "review_failed"
    assert summary["failure_step"] == "review"
