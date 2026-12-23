#!/usr/bin/env python3
"""
faire_review.py — run Faire Review on local changes, before a PR exists.

`faire agent faire-review` (the faire CLI) runs this file. It is named by
`faire-review.manifest.json` (`launcher_api` 1). See the
`faire-review-maintenance` skill for the interface that the CLI depends on.

Usage:
    faire_review.py --repo <path> --user <id> --summary-file <path>
                    [--base <sha>] [--commit <sha>] [--output <path>]
                    [--skill-timeout-seconds <n>]

Inputs:
    --repo <path>          Git checkout to review. Any folder inside it works.
    --user <id>            User that runs the review. Given by the CLI. The
                           launcher does not use it today.
    --summary-file <path>  The launcher writes a JSON run summary here, on
                           success and on failure. The CLI always passes it
                           and sends the file as telemetry. Without it, the
                           launcher writes no summary.
    --base <sha>           Diff base. Default: `git merge-base origin/main
                           <commit>`, or `origin/HEAD` when there is no
                           `origin/main`. The launcher does not fetch; it
                           prints the base and its date.
    --commit <sha>         Commit to review. Default: HEAD. When HEAD is used
                           and the working tree has changes (tracked or
                           untracked, not ignored), the launcher reviews a
                           snapshot commit of the working tree instead and
                           lists the untracked files that it includes.
                           Untracked files in skill folders (`.agents/skills`,
                           `.agent/skills`, `.claude/skills`, `.cursor/skills`)
                           and in `.stored_answers` are not in the snapshot.
    --output <path>        Also write the review report to this file.
    --skill-timeout-seconds <n>
                           Time limit in seconds for each skill. A skill that
                           runs longer stops, and the other skills still run.
                           Default: no limit. The summary's `skills.timed_out`
                           counts the skills that hit it.

    Flags must be spelled in full; abbreviations are an error.

Environment:
    FAIRE_AGENT_BIN        faire-agent to run. The CLI sets it to the
                           faire-agent that it installed or chose. Default:
                           `faire-agent` on PATH, then
                           ~/.local/bin/faire-agent/faire-agent.

Outputs:
    stdout                 The review report (findings grouped by file). It
                           starts with a warning when some skills did not
                           finish (failed or timed out).
    stderr                 Progress, faire-agent output and error messages.
    --summary-file         JSON run summary (fields: see the skill).

Exit codes:
    0    The review ran (findings or not), or there was nothing to review.
    1    The review failed (faire-agent failed or wrote no report).
    2    Usage error (unknown flag, missing required flag).
    3    Setup failed (missing tool, bad --repo/--base/--commit, worktree).
    130  Interrupted (Ctrl-C, SIGTERM or SIGHUP), or the parent process
         exited (for example, the CLI was killed with SIGKILL).

The user's checkout never changes: its files, index, HEAD, refs, worktrees and
skill folders stay as they are; shared-eng skills are mounted only in the
worktree. The review runs in a temporary detached worktree, because the
orchestrator detaches HEAD (`checkout_sha`) and deletes skill folders
(`restore_trusted_skills`) in its working directory. The repo's
git hooks do not run for the worktree. faire-agent runs in its own process
group, and the launcher stops that whole group before it removes the
worktree, on every exit. When its parent process exits, the launcher stops
itself the same way, so a killed CLI does not leave a review running.
Worktrees left by an earlier run that crashed are
removed at the start of the next run. The launcher removes only worktrees
that it made; it never prunes other worktrees.

Stdlib only. Keep it compatible with the oldest python3 that developer
machines have (3.9).
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import signal
import subprocess  # nosec B404 — runs git and faire-agent only
import sys
import tempfile
import time
import traceback
from pathlib import Path
from typing import Any, Callable, Iterator, NamedTuple, NoReturn

LAUNCHER_API = 1

_PR_OPS_DIR = Path(__file__).resolve().parents[2]
_SHARED_ENG_DIR = _PR_OPS_DIR.parents[1]
_PROFILE = _PR_OPS_DIR / "code-review-orchestrator.yaml"
_SCRIPTS_DIR = _PR_OPS_DIR / "reviews" / "scripts"

if str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

from link_review_skills import link_review_skills  # noqa: E402

# Temporary worktrees live at <tempdir>/faire-review-<pid>-<random>/worktree.
# The pid lets a later run find and remove worktrees of runs that crashed.
_TMP_PREFIX = "faire-review-"
_STALE_WORKTREE = re.compile(r"/faire-review-(\d+)-[^/]+/worktree$")

# Untracked files here are local tooling, not changes to review. Skill copies
# would also hide the shared-eng skill of the same name: `link_skills` skips
# the name, and `restore_trusted_skills` deletes the copy because it is not an
# untracked symlink. Changes to tracked files here are still reviewed.
_SNAPSHOT_UNTRACKED_EXCLUDES = (
    ":(exclude,glob)**/.agents/skills/**",
    ":(exclude,glob)**/.agent/skills/**",
    ":(exclude,glob)**/.claude/skills/**",
    ":(exclude,glob)**/.cursor/skills/**",
    ":(exclude,glob)**/.stored_answers/**",
)

# The launcher lists at most this many untracked files of a snapshot.
_UNTRACKED_LIST_LIMIT = 20

# How long faire-agent's process group gets to stop after SIGTERM.
_CHILD_STOP_SECONDS = 10

# How often the launcher checks that its parent process is still there.
_PARENT_POLL_SECONDS = 1.0

_SNAPSHOT_IDENTITY = {
    "GIT_AUTHOR_NAME": "Faire Review",
    "GIT_AUTHOR_EMAIL": "faire-review@faire.com",
    "GIT_COMMITTER_NAME": "Faire Review",
    "GIT_COMMITTER_EMAIL": "faire-review@faire.com",
}

_TOOL_HINTS = {
    "git": "git is not on PATH. Install it from https://git-scm.com/downloads "
    "(macOS: `xcode-select --install`).",
    "uv": "uv is not on PATH. The orchestrator scripts need it. Install it with "
    "`brew install uv` or `curl -LsSf https://astral.sh/uv/install.sh | sh`.",
    "faire-agent": "faire-agent is not on PATH. Install the latest Faire/ai-executor "
    "release and put the `faire-agent` binary on PATH.",
    "ANTHROPIC_API_KEY": "ANTHROPIC_API_KEY is not set. Create an API key in the "
    "Claude Console, then run `export ANTHROPIC_API_KEY=<key>`.",
}

EXIT_OK = 0
EXIT_REVIEW_FAILED = 1
EXIT_USAGE = 2
EXIT_SETUP_FAILED = 3
EXIT_INTERRUPTED = 130

_INTERRUPT_SIGNALS = (signal.SIGINT, signal.SIGTERM, signal.SIGHUP)


class StepFailed(Exception):
    """A step failed. The message is for the user and names the fix."""


class LauncherError(Exception):
    """A run that did not succeed, with the values for the summary."""

    def __init__(self, message: str, outcome: str, step: str, exit_code: int):
        super().__init__(message)
        self.outcome = outcome
        self.step = step
        self.exit_code = exit_code


class _UsageError(Exception):
    pass


class _ArgumentParser(argparse.ArgumentParser):
    def error(self, message: str) -> NoReturn:
        raise _UsageError(message)


def _add_summary_file(container: Any) -> None:
    # Both parsers declare --summary-file here, so they cannot disagree about
    # where the summary goes.
    container.add_argument("--summary-file", help="write the JSON run summary here")


def _summary_file_parser() -> argparse.ArgumentParser:
    parser = _ArgumentParser(add_help=False, allow_abbrev=False)
    _add_summary_file(parser)
    return parser


def _positive_seconds(value: str) -> float:
    try:
        seconds = float(value)
    except ValueError:
        seconds = float("nan")
    # `not seconds > 0` also rejects nan.
    if not seconds > 0 or seconds == float("inf"):
        raise argparse.ArgumentTypeError(
            f"must be a positive number of seconds, got {value!r}"
        )
    return seconds


def _parser() -> argparse.ArgumentParser:
    parser = _ArgumentParser(
        prog="faire agent faire-review",
        description="Run Faire Review on local changes. The review runs in a "
        "temporary worktree; your checkout does not change.",
        # The CLI passes user arguments through unchanged, so a typo such as
        # `--comm` must be an error, not a silent `--commit`.
        allow_abbrev=False,
    )
    # The flags that users pass come first in --help.
    parser.add_argument(
        "--base",
        help="diff base (default: merge-base of origin/main, or origin/HEAD, "
        "and --commit)",
    )
    parser.add_argument(
        "--commit",
        help="commit to review (default: HEAD, plus a snapshot of uncommitted "
        "and untracked changes)",
    )
    parser.add_argument("--output", help="also write the review report here")
    parser.add_argument(
        "--skill-timeout-seconds",
        type=_positive_seconds,
        metavar="N",
        help="time limit for each skill; a skill that runs longer stops and "
        "the others still run (default: no limit)",
    )
    # Required for parsing, but users never pass these: the CLI does.
    cli = parser.add_argument_group(
        "set by the faire CLI", "`faire agent faire-review` passes these itself."
    )
    cli.add_argument("--repo", required=True, help="git checkout to review")
    cli.add_argument("--user", required=True, help="user id")
    _add_summary_file(cli)
    return parser


def _summary_file_from_argv(argv: list[str]) -> str | None:
    """--summary-file from a command line that the main parser rejected."""
    try:
        known, _ = _summary_file_parser().parse_known_args(argv)
    except _UsageError:
        return None
    return known.summary_file


def _git(repo: Path, *args: str, env: dict[str, str] | None = None) -> str:
    """Run git in `repo` and return stripped stdout. Raise on failure."""
    # The launcher runs git from PATH on purpose: check_tools found it there.
    result = subprocess.run(  # nosec B603 B607
        ["git", "--no-optional-locks", "-C", str(repo), *args],
        capture_output=True,
        text=True,
        env=env,
    )
    if result.returncode != 0:
        raise subprocess.CalledProcessError(
            result.returncode, result.args, result.stdout, result.stderr
        )
    return result.stdout.strip()


def _git_or_none(repo: Path, *args: str) -> str | None:
    try:
        return _git(repo, *args)
    except (subprocess.CalledProcessError, OSError):
        return None


def _no_hooks_env() -> dict[str, str]:
    """Environment in which git, also in child processes, runs no hooks.

    `GIT_CONFIG_COUNT` (git 2.31+) adds config to every git command that
    inherits the environment, so it also covers the orchestrator's own
    `git checkout` calls in the worktree. Entries that are already set stay.
    """
    env = dict(os.environ)
    try:
        count = int(env.get("GIT_CONFIG_COUNT", "0"))
    except ValueError:
        count = 0
    env[f"GIT_CONFIG_KEY_{count}"] = "core.hooksPath"
    env[f"GIT_CONFIG_VALUE_{count}"] = os.devnull
    env["GIT_CONFIG_COUNT"] = str(count + 1)
    return env


class OrchestratorArtifacts(NamedTuple):
    folder: Path
    report: Path
    findings: Path


def orchestrator_artifacts(
    worktree: Path, repo_name: str, commit_sha: str
) -> OrchestratorArtifacts:
    """Where the orchestrator writes its local-mode output in SHA mode.

    These paths are the `output_local_comments` args in
    code-review-orchestrator.yaml, with `resolve_target_id.target_id` =
    `sha_<first 12 of commit_sha>`. test_faire_review_launcher.py renders
    the YAML and fails when they no longer match.
    """
    folder = (
        worktree
        / ".stored_answers"
        / "code-review-orchestrator"
        / f"{repo_name}_sha_{commit_sha[:12]}"
    )
    return OrchestratorArtifacts(
        folder=folder,
        report=folder / "local_review.txt",
        findings=folder / "conflict" / "surviving_findings.json",
    )


def _ms(seconds: float) -> int:
    return int(round(seconds * 1000))


class Run:
    """One launcher run. `execute()` does the work; `summary()` reports it.

    `summary()` is valid at any point, also after a failure. `step` names the
    step in progress; it goes into the summary as `failure_step`.
    """

    def __init__(self, args: argparse.Namespace) -> None:
        self.args = args
        self.started = time.monotonic()
        self.review_started: float | None = None
        self.review_ended: float | None = None
        self.step = "check_tools"
        self.repo_dir: Path | None = None
        self.repo_name: str | None = None
        self.base_sha: str | None = None
        self.commit_sha: str | None = None
        self.snapshot = False
        self.changed_files: int | None = None
        self.faire_agent: str | None = None
        self.faire_agent_version: str | None = None
        self.tmp_root: Path | None = None
        self.worktree: Path | None = None
        self.parent_pid = os.getppid()
        self.worktree_admin: Path | None = None
        self.findings: list[dict[str, Any]] = []
        self.skills: dict[str, int] | None = None

    def execute(self) -> str | None:
        """Run the review. Return the report, or None when there is nothing
        to review. Raise LauncherError on failure. Always clean up."""
        try:
            for step, action in self._setup_steps():
                self.step = step
                self._check_parent()
                action()
            if self.changed_files == 0:
                self.step = "worktree"
                _remove_stale_worktrees(self.repo_dir)
                return None
            for step, action in (
                ("worktree", self._add_worktree),
                (
                    "link_skills",
                    lambda: link_review_skills(_SHARED_ENG_DIR, self.worktree),
                ),
            ):
                self.step = step
                self._check_parent()
                action()
            self.step = "review"
            self._check_parent()
            return self._review()
        except StepFailed as err:
            raise self._error(str(err), EXIT_SETUP_FAILED) from None
        except KeyboardInterrupt:
            raise self._error("interrupted.", EXIT_INTERRUPTED) from None
        except Exception as err:  # noqa: BLE001 — every failure gets a summary
            traceback.print_exc()
            raise self._error(f"{self.step} failed: {err}", EXIT_SETUP_FAILED) from None
        finally:
            # A second interrupt must not stop the clean-up.
            for sig in _INTERRUPT_SIGNALS:
                signal.signal(sig, signal.SIG_IGN)
            self._cleanup()

    def summary(self, outcome: str, failure_step: str | None) -> dict[str, Any]:
        now = time.monotonic()
        setup_end = self.review_started if self.review_started is not None else now
        review_ms = 0
        if self.review_started is not None:
            review_ms = _ms((self.review_ended or now) - self.review_started)
        return {
            "launcher_api": LAUNCHER_API,
            "shared_eng_sha": _shared_eng_sha(),
            "faire_agent_version": self.faire_agent_version,
            "repo": self.repo_name,
            "base_sha": self.base_sha,
            "commit_sha": self.commit_sha,
            "snapshot": self.snapshot,
            "changed_files": self.changed_files,
            "outcome": outcome,
            "failure_step": failure_step,
            "durations_ms": {
                "setup": _ms(setup_end - self.started),
                "review": review_ms,
                "total": _ms(now - self.started),
            },
            "findings": {
                "total": len(self.findings),
                "by_severity": _by_severity(self.findings),
            },
            "skills": self.skills,
        }

    # --- steps -------------------------------------------------------------

    def _setup_steps(self) -> list[tuple[str, Callable[[], None]]]:
        return [
            ("check_tools", self._check_tools),
            ("repo", self._resolve_repo),
            ("commit", self._resolve_commit),
            ("base", self._resolve_base),
        ]

    def _error(self, message: str, exit_code: int) -> LauncherError:
        if self.step == "review":
            outcome = "review_failed"
            if exit_code == EXIT_SETUP_FAILED:
                exit_code = EXIT_REVIEW_FAILED
        else:
            outcome = "setup_failed"
        return LauncherError(message, outcome, self.step, exit_code)

    def _check_tools(self) -> None:
        missing = [tool for tool in ("git", "uv") if shutil.which(tool) is None]
        self.faire_agent = _find_faire_agent()
        if self.faire_agent is None:
            missing.append("faire-agent")
        else:
            self.faire_agent_version = _faire_agent_version(self.faire_agent)
        if not os.environ.get("ANTHROPIC_API_KEY"):
            missing.append("ANTHROPIC_API_KEY")
        if missing:
            raise StepFailed("\n".join(_TOOL_HINTS[item] for item in missing))

    def _resolve_repo(self) -> None:
        top = _git_or_none(Path(self.args.repo), "rev-parse", "--show-toplevel")
        if top is None:
            raise StepFailed(f"--repo {self.args.repo} is not a git checkout.")
        self.repo_dir = Path(top)
        url = _git_or_none(self.repo_dir, "remote", "get-url", "origin")
        if not url:
            raise StepFailed(
                f"{self.repo_dir} has no `origin` remote. Faire Review takes the "
                "repo name from the origin URL."
            )
        self.repo_name = _repo_name_from_url(url)

    def _resolve_commit(self) -> None:
        if self.args.commit:
            self.commit_sha = self._rev(self.args.commit, "--commit")
            return
        if self._rev_or_none("HEAD") is None:
            raise StepFailed(f"{self.repo_dir} has no commits yet.")
        head = self._rev("HEAD", "HEAD")
        # Explicit, because `status.showUntrackedFiles=no` would hide them.
        if not _git(self.repo_dir, "status", "--porcelain", "--untracked-files=normal"):
            self.commit_sha = head
            return
        self.step = "snapshot"
        self.commit_sha = self._snapshot(head)
        self.snapshot = self.commit_sha != head
        if self.snapshot:
            self._print_untracked_in_snapshot()

    def _resolve_base(self) -> None:
        if self.args.base:
            self.base_sha = self._rev(self.args.base, "--base")
        else:
            self.base_sha = self._default_base()
        try:
            _git(
                self.repo_dir,
                "merge-base",
                "--is-ancestor",
                self.base_sha,
                self.commit_sha,
            )
        except subprocess.CalledProcessError:
            raise StepFailed(
                f"Base {self.base_sha} is not an ancestor of commit {self.commit_sha}. "
                "Pass a --base that the commit contains."
            ) from None
        names = _git(
            self.repo_dir, "diff", "--name-only", self.base_sha, self.commit_sha
        )
        self.changed_files = len([line for line in names.splitlines() if line])

    def _add_worktree(self) -> None:
        _remove_stale_worktrees(self.repo_dir)
        self.tmp_root = Path(
            tempfile.mkdtemp(prefix=f"{_TMP_PREFIX}{os.getpid()}-")
        ).resolve()
        self.worktree = self.tmp_root / "worktree"
        try:
            # No hooks: repo hooks (husky, lefthook) must not run for a review.
            _git(
                self.repo_dir,
                "worktree",
                "add",
                "--detach",
                "--quiet",
                str(self.worktree),
                self.commit_sha,
                env=_no_hooks_env(),
            )
        except subprocess.CalledProcessError as err:
            raise StepFailed(
                f"git worktree add failed:\n{err.stderr.strip()}"
            ) from None
        # Kept so that the clean-up can remove the registration even if the
        # worktree folder is gone.
        self.worktree_admin = Path(
            _git(self.worktree, "rev-parse", "--absolute-git-dir")
        )

    def _review(self) -> str:
        artifacts = orchestrator_artifacts(
            self.worktree, self.repo_name, self.commit_sha
        )
        artifacts.folder.mkdir(parents=True, exist_ok=True)
        argv = [
            self.faire_agent,
            "execute-profile",
            str(_PROFILE),
            "--working-dir",
            str(self.worktree),
            "--output",
            str(artifacts.folder / "operations.json"),
            "--template-var",
            f"repo={self.repo_name}",
            "--template-var",
            f"commit_sha={self.commit_sha}",
            "--template-var",
            f"base_sha={self.base_sha}",
            "--template-var",
            "mode=local",
        ]
        if self.args.skill_timeout_seconds is not None:
            argv += [
                "--template-var",
                # repr keeps the exact value (`:g` would round 1234567 to 1.23457e+06).
                f"skill_timeout_seconds={self.args.skill_timeout_seconds!r}",
            ]
        self.review_started = time.monotonic()
        # faire-agent progress goes to stderr; stdout is for the report. Its
        # own process group lets the launcher stop its child processes too
        # (uv scripts, MCP servers) before the worktree is removed.
        proc = subprocess.Popen(  # nosec B603
            argv,
            cwd=self.worktree,
            stdout=sys.stderr,
            stdin=subprocess.DEVNULL,
            env=_no_hooks_env(),
            start_new_session=True,
        )
        try:
            while True:
                try:
                    returncode = proc.wait(timeout=_PARENT_POLL_SECONDS)
                    break
                except subprocess.TimeoutExpired:
                    self._check_parent()
        finally:
            # Also on the normal path: no process may outlive the worktree.
            for sig in _INTERRUPT_SIGNALS:
                signal.signal(sig, signal.SIG_IGN)
            _stop_process_group(proc)
            self.review_ended = time.monotonic()
            for sig in _INTERRUPT_SIGNALS:
                signal.signal(sig, _raise_interrupt)
        # Also when faire-agent failed: the counts show whether skills timed out.
        self.skills = _skill_counts(artifacts.folder / "operations.json")
        if returncode != 0:
            raise StepFailed(f"faire-agent execute-profile failed (exit {returncode}).")
        return self._read_report(artifacts)

    def _check_parent(self) -> None:
        """Stop the run when the parent process exited.

        The CLI forwards SIGINT, SIGTERM and SIGHUP, but no process can
        forward SIGKILL. When the CLI dies, the launcher is re-parented (to
        init or a subreaper), so `os.getppid()` changes. The check raises
        KeyboardInterrupt, so the run takes the same path as Ctrl-C: it stops
        faire-agent, removes the worktree and writes the summary. It runs in
        the main thread, between the setup steps and while the review runs,
        and needs no stdin pipe.
        """
        if os.getppid() == self.parent_pid:
            return
        try:
            print(
                "faire-review: the parent process exited; stopping.",
                file=sys.stderr,
                flush=True,
            )
        except OSError:
            # The parent read stderr through a pipe, and the pipe died with
            # it. Every later write would fail too.
            _silence_stdio()
        raise KeyboardInterrupt

    def _read_report(self, artifacts: OrchestratorArtifacts) -> str:
        if not artifacts.report.is_file() or not artifacts.findings.is_file():
            raise StepFailed(
                "faire-agent finished but wrote no review report. See its output above."
            )
        try:
            payload = json.loads(artifacts.findings.read_text(encoding="utf-8"))
        except (OSError, ValueError) as err:
            raise StepFailed(f"Cannot read {artifacts.findings.name}: {err}") from None
        findings = payload.get("findings") if isinstance(payload, dict) else None
        self.findings = [f for f in findings or [] if isinstance(f, dict)]
        return _incomplete_warning(self.skills) + artifacts.report.read_text(
            encoding="utf-8"
        )

    def _cleanup(self) -> None:
        """Remove this run's worktree. Safe to call more than once."""
        if self.repo_dir is not None and self.worktree is not None:
            _remove_own_worktree(self.repo_dir, self.worktree, self.worktree_admin)
        if self.tmp_root is not None:
            shutil.rmtree(self.tmp_root, ignore_errors=True)

    # --- helpers -----------------------------------------------------------

    def _rev_or_none(self, ref: str) -> str | None:
        return _git_or_none(
            self.repo_dir, "rev-parse", "--verify", "--quiet", f"{ref}^{{commit}}"
        )

    def _rev(self, ref: str, label: str) -> str:
        sha = self._rev_or_none(ref)
        if sha is None:
            raise StepFailed(f"{label} {ref} is not a commit in {self.repo_dir}.")
        return sha

    def _default_base(self) -> str:
        """merge-base with origin/main, else origin/HEAD. No fetch."""
        for ref in ("refs/remotes/origin/main", "refs/remotes/origin/HEAD"):
            if self._rev_or_none(ref) is not None:
                break
        else:
            raise StepFailed(
                "origin/main not found. Run `git fetch origin main`, or pass "
                "--base <sha>."
            )
        base = _git_or_none(self.repo_dir, "merge-base", ref, self.commit_sha)
        if not base:
            raise StepFailed(
                f"No merge-base of {ref} and the commit. In a shallow clone, run "
                "`git fetch --unshallow origin`, or pass --base <sha>."
            )
        date = _git_or_none(self.repo_dir, "show", "-s", "--format=%cs", base)
        short_ref = ref[len("refs/remotes/") :]
        print(
            f"faire-review: base {base[:12]} (merge-base with {short_ref}, "
            f"committed {date}). The launcher does not fetch; run "
            "`git fetch origin` first if that is old.",
            file=sys.stderr,
        )
        return base

    def _snapshot(self, head: str) -> str:
        """Commit the working tree with a temporary index.

        The user's index, HEAD and refs do not change: the commit object is
        made with `commit-tree` and no ref points to it.
        """
        # `--git-path` is relative to the repo unless it is outside it.
        real_index = self.repo_dir / _git(
            self.repo_dir, "rev-parse", "--git-path", "index"
        )
        with tempfile.TemporaryDirectory(prefix=_TMP_PREFIX + "index-") as tmp:
            env = dict(os.environ, **_SNAPSHOT_IDENTITY)
            env["GIT_INDEX_FILE"] = str(Path(tmp) / "index")
            # Start from a copy of the real index so `git add -A` can use its
            # stat cache. The copy, not the real index, gets the changes.
            if real_index.is_file():
                shutil.copyfile(real_index, env["GIT_INDEX_FILE"])
            else:
                _git(self.repo_dir, "read-tree", head, env=env)
            try:
                _git(
                    self.repo_dir,
                    "add",
                    "-A",
                    "--",
                    ".",
                    *_SNAPSHOT_UNTRACKED_EXCLUDES,
                    env=env,
                )
                # Tracked changes under the excluded paths are still reviewed.
                _git(self.repo_dir, "add", "-u", env=env)
                tree = _git(self.repo_dir, "write-tree", env=env)
                if tree == _git(self.repo_dir, "rev-parse", f"{head}^{{tree}}"):
                    return head
                return _git(
                    self.repo_dir,
                    "commit-tree",
                    tree,
                    "-p",
                    head,
                    "-m",
                    "Faire Review snapshot of uncommitted changes",
                    env=env,
                )
            except subprocess.CalledProcessError as err:
                raise StepFailed(
                    f"Cannot snapshot the working tree:\n{err.stderr.strip()}"
                ) from None

    def _print_untracked_in_snapshot(self) -> None:
        """Show which untracked files go to the model with the snapshot."""
        out = _git_or_none(
            self.repo_dir,
            "ls-files",
            "--others",
            "--exclude-standard",
            "--",
            ".",
            *_SNAPSHOT_UNTRACKED_EXCLUDES,
        )
        names = [line for line in (out or "").splitlines() if line]
        if not names:
            return
        shown = ", ".join(names[:_UNTRACKED_LIST_LIMIT])
        more = len(names) - _UNTRACKED_LIST_LIMIT
        suffix = f", and {more} more" if more > 0 else ""
        print(
            f"faire-review: the snapshot includes {len(names)} untracked "
            f"file(s): {shown}{suffix}",
            file=sys.stderr,
        )


def _silence_stdio() -> None:
    """Point stdout and stderr at /dev/null, so writes cannot fail."""
    devnull = os.open(os.devnull, os.O_WRONLY)
    for fd in (1, 2):
        os.dup2(devnull, fd)
    os.close(devnull)


def _stop_process_group(proc: subprocess.Popen) -> None:
    """Stop every process in the process group of `proc`.

    SIGTERM gives the group time to shut down, then SIGKILL stops what is
    left. `proc.wait()` waits only for faire-agent itself, so the launcher
    also polls the group: a child can ignore SIGTERM or outlive faire-agent.
    """
    pgid = proc.pid
    try:
        os.killpg(pgid, signal.SIGTERM)
    except ProcessLookupError:
        proc.wait()
        return
    deadline = time.monotonic() + _CHILD_STOP_SECONDS
    while time.monotonic() < deadline:
        proc.poll()
        try:
            os.killpg(pgid, 0)
        except ProcessLookupError:
            break
        time.sleep(0.1)
    try:
        os.killpg(pgid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    proc.wait()


def _shared_eng_sha() -> str | None:
    """HEAD of the shared-eng checkout, or None if it is not a checkout.

    Checks the top level so that a cache inside another repo (for example a
    dotfiles repo at ~) does not report that repo's HEAD.
    """
    top = _git_or_none(_SHARED_ENG_DIR, "rev-parse", "--show-toplevel")
    if top is None or Path(top).resolve() != _SHARED_ENG_DIR.resolve():
        return None
    return _git_or_none(_SHARED_ENG_DIR, "rev-parse", "HEAD")


def _is_executable_file(path: str) -> bool:
    return os.path.isfile(path) and os.access(path, os.X_OK)


def _find_faire_agent() -> str | None:
    """FAIRE_AGENT_BIN (set by the CLI), then PATH, then the bundle path."""
    chosen = os.environ.get("FAIRE_AGENT_BIN")
    if chosen:
        if _is_executable_file(chosen):
            return chosen
        print(
            f"faire-review: FAIRE_AGENT_BIN={chosen} is not an executable file; "
            "looking for faire-agent on PATH.",
            file=sys.stderr,
        )
    found = shutil.which("faire-agent")
    if found and Path(found).is_file():
        return found
    # The PyInstaller bundle unpacks to a folder named faire-agent.
    bundled = Path.home() / ".local" / "bin" / "faire-agent" / "faire-agent"
    if bundled.is_file() and os.access(bundled, os.X_OK):
        return str(bundled)
    return None


def _faire_agent_version(faire_agent: str) -> str | None:
    try:
        out = subprocess.run(  # nosec B603
            [faire_agent, "--version"], capture_output=True, text=True, timeout=60
        ).stdout
    except (OSError, subprocess.SubprocessError):
        return None
    match = re.search(r"version\s+(\S+)", out)
    return match.group(1) if match else (out.strip() or None)


def _repo_name_from_url(url: str) -> str:
    """`git@github.com:Faire/frontend.git` and `https://…/frontend` → `frontend`."""
    name = re.split(r"[/:]", url.rstrip("/"))[-1]
    return name[: -len(".git")] if name.endswith(".git") else name


def _pid_alive(pid: int) -> bool:
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return False
    except PermissionError:
        return True
    return True


def _registered_worktrees(repo: Path) -> Iterator[str]:
    out = _git_or_none(repo, "worktree", "list", "--porcelain") or ""
    for line in out.splitlines():
        if line.startswith("worktree "):
            yield line[len("worktree ") :]


def _admin_dir_for(repo: Path, worktree: str) -> Path | None:
    """The `.git/worktrees/<name>` folder that registers `worktree`."""
    common = _git_or_none(
        repo, "rev-parse", "--path-format=absolute", "--git-common-dir"
    )
    if common is None:
        return None
    target = os.path.realpath(os.path.join(worktree, ".git"))
    for admin in sorted((Path(common) / "worktrees").glob("*")):
        try:
            gitdir = (admin / "gitdir").read_text(encoding="utf-8").strip()
        except OSError:
            continue
        if os.path.realpath(gitdir) == target:
            return admin
    return None


def _remove_own_worktree(repo: Path, worktree: Path, admin: Path | None) -> None:
    """Remove one worktree that the launcher made, and nothing else.

    No `git worktree prune`: it would also drop the registration of the
    user's own worktrees whose folder is missing (an unmounted drive).
    """
    _git_or_none(repo, "worktree", "remove", "--force", str(worktree))
    if admin is None:
        admin = _admin_dir_for(repo, str(worktree))
    if admin is not None and admin.parent.name == "worktrees":
        shutil.rmtree(admin, ignore_errors=True)


def _is_launcher_temp_path(path: str) -> bool:
    """True for a path that the launcher's own naming puts in the temp dir."""
    temp = os.path.realpath(tempfile.gettempdir())
    real = os.path.realpath(path)
    return os.path.commonpath([temp, real]) == temp and bool(
        _STALE_WORKTREE.search(real)
    )


def _remove_stale_worktrees(repo: Path) -> None:
    """Remove worktrees of earlier launcher runs whose process is gone."""
    for path in _registered_worktrees(repo):
        match = _STALE_WORKTREE.search(path)
        if not match or not _is_launcher_temp_path(path):
            continue
        if _pid_alive(int(match.group(1))):
            continue
        print(f"Removing a worktree left by an earlier run: {path}", file=sys.stderr)
        _remove_own_worktree(repo, Path(path), None)
        shutil.rmtree(Path(path).parent, ignore_errors=True)


def _skill_counts(operations_file: Path) -> dict[str, int] | None:
    """Count `perform_reviews` skills: `total`, `failed` and `timed_out`.

    Reads faire-agent's `--output` file, where each loop item of
    `operations.perform_reviews.iterations` has `success` and `timed_out`
    (true only for an item that hit `--skill-timeout-seconds`). A timed-out
    skill also counts as failed. None when the file or the step is missing.
    This function never raises: the summary must always be written.
    """
    try:
        payload = json.loads(operations_file.read_text(encoding="utf-8"))
        iterations = payload["operations"]["perform_reviews"]["iterations"]
        items = [item for item in iterations if isinstance(item, dict)]
    except (OSError, ValueError, KeyError, TypeError):
        return None
    return {
        "total": len(items),
        "failed": sum(1 for item in items if item.get("success") is not True),
        "timed_out": sum(1 for item in items if item.get("timed_out") is True),
    }


def _incomplete_warning(skills: dict[str, int] | None) -> str:
    """A line for the top of the report when some skills did not finish.

    Without it, a review whose skills all timed out reads `NO_COMMENTS`,
    which looks like a clean diff.
    """
    if not skills or not skills["failed"]:
        return ""
    detail = f" ({skills['timed_out']} timed out)" if skills["timed_out"] else ""
    return (
        f"Warning: {skills['failed']} of {skills['total']} review skills did not "
        f"finish{detail}. This review is incomplete.\n\n"
    )


def _by_severity(findings: list[dict[str, Any]]) -> dict[str, int]:
    """Count findings per priority tier (P0..P3), as Faire Review labels them.

    Findings carry `severity` as a float in 0..1; `finding_priority` maps it
    to the tier. A finding without a usable severity counts as `unknown`.
    This function never raises: the summary must always be written.
    """
    try:
        from finding_priority import severity_priority_level
    except Exception:  # noqa: BLE001 — a broken import must not lose the summary
        severity_priority_level = None
    counts: dict[str, int] = {}
    for finding in findings:
        try:
            level = severity_priority_level(finding.get("severity"))
        except Exception:  # noqa: BLE001 — counts as unknown
            level = None
        key = f"P{level}" if isinstance(level, int) else "unknown"
        counts[key] = counts.get(key, 0) + 1
    return dict(sorted(counts.items()))


def _write_summary(path: str | None, summary: dict[str, Any]) -> None:
    if not path:
        return
    try:
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    except OSError as err:
        print(f"Cannot write the summary file {path}: {err}", file=sys.stderr)


def _raise_interrupt(signum: int, frame: object) -> None:
    raise KeyboardInterrupt


def main(argv: list[str] | None = None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    parser = _parser()
    try:
        args = parser.parse_args(argv)
    except _UsageError as err:
        parser.print_usage(sys.stderr)
        print(f"error: {err}", file=sys.stderr)
        summary = Run(argparse.Namespace()).summary("setup_failed", "args")
        _write_summary(_summary_file_from_argv(argv), summary)
        return EXIT_USAGE

    # SIGHUP comes when the terminal closes. Like SIGTERM, it must clean up.
    for sig in _INTERRUPT_SIGNALS:
        signal.signal(sig, _raise_interrupt)
    run = Run(args)
    outcome, failure_step, exit_code = "success", None, EXIT_OK
    try:
        report = run.execute()
    except LauncherError as err:
        # Record the outcome before any output: stderr can be a dead pipe.
        outcome, failure_step, exit_code = err.outcome, err.step, err.exit_code
        print(f"faire-review: {err}", file=sys.stderr)
    except KeyboardInterrupt:
        # An interrupt that `execute()` could not turn into a LauncherError
        # (it came during its own error handling). Never report success.
        outcome = "review_failed" if run.step == "review" else "setup_failed"
        failure_step, exit_code = run.step, EXIT_INTERRUPTED
        print("faire-review: interrupted.", file=sys.stderr)
    else:
        if report is None:
            print(
                "No changes between base and commit. Nothing to review.",
                file=sys.stderr,
            )
        else:
            sys.stdout.write(report)
            sys.stdout.flush()
            if args.output:
                # The review succeeded; a failed copy is only a warning.
                try:
                    Path(args.output).write_text(report, encoding="utf-8")
                except OSError as err:
                    print(
                        f"faire-review: cannot write --output {args.output}: {err}",
                        file=sys.stderr,
                    )
    finally:
        _write_summary(args.summary_file, run.summary(outcome, failure_step))
    return exit_code


if __name__ == "__main__":
    raise SystemExit(main())
