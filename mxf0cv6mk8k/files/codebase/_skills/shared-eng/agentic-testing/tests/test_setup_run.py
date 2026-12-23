#!/usr/bin/env python3
import importlib.util
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "setup_run.py"
PLATFORMS = SCRIPT.parents[1] / "platforms"
SHARED_ENG = SCRIPT.parents[2]
SHA = "a" * 40
BACKEND = {"repository": "Faire/backend", "sha": "b" * 40}
BUCKET = "s3://faire-us-east-1-tools2-e2e-data/test-artifacts"
PR_SETUP = json.loads((PLATFORMS / "setup-pr.json").read_text())
FEATURE_SETUP = json.loads((PLATFORMS / "setup-feature.json").read_text())
HOST = PR_SETUP["environment"]
RUN_ID_VAR, ALT_ID_VAR, THIRD_ID_VAR = HOST["run_id"]
ROOT_VAR = HOST["workspace_root"]
ENV_NAMES = (*HOST["run_id"], ROOT_VAR)

SPEC = importlib.util.spec_from_file_location("setup_run", SCRIPT)
setup_run = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(setup_run)
FEATURE = setup_run.build_feature(
    {"feature_name": "Quick reorder", "setting_names": ["quick_reorder"]}
)


def run_script(*args, **env):
    clean = {k: v for k, v in os.environ.items() if k not in ENV_NAMES}
    clean.update(env)
    return subprocess.run(
        [sys.executable, str(SCRIPT), *args], env=clean, capture_output=True, text=True
    )


def exported(result):
    pairs = {}
    for line in result.stdout.splitlines():
        name, _, value = line.removeprefix("export ").partition("=")
        pairs[name] = value
    return pairs


def fake_source_context(repository, pr, source_branch, source_sha, pull=None):
    full_repository, _ = setup_run.normalize_repository(repository)
    if source_sha and not setup_run.SHA_PATTERN.fullmatch(source_sha):
        raise ValueError("source_sha must be 40 lowercase hex characters")
    if pr and not setup_run.PR_PATTERN.fullmatch(pr):
        raise ValueError(f"PR must be digits, got {pr!r}")
    branch = source_branch or ("feature/test" if pr else "main")
    sha = source_sha or SHA
    source = {
        "repository": full_repository,
        "source_branch": branch,
        "source_sha": sha,
    }
    if pr:
        source.update({"PR": pr, "PR_HEAD_SHA": sha})
    return source


def run_main(argv, env, backend=None):
    argv = list(argv)
    if argv[0] == "init" and "--github-access" not in argv:
        argv += ["--github-access", "gh"]
    with (
        mock.patch.dict(os.environ, env, clear=True),
        mock.patch.object(
            setup_run, "resolve_source_context", side_effect=fake_source_context
        ),
        mock.patch.object(setup_run, "load_pull", return_value={}),
        mock.patch.object(setup_run, "emit_run_started"),
        mock.patch.object(setup_run, "backend_commit", return_value=backend),
        redirect_stdout(io.StringIO()) as out,
        redirect_stderr(io.StringIO()) as err,
    ):
        code = setup_run.main(list(argv))
    return SimpleNamespace(
        returncode=code, stdout=out.getvalue(), stderr=err.getvalue()
    )


class EnvTest(unittest.TestCase):
    def test_second_name_is_the_run_id_and_exported_both_ways(self):
        pairs = exported(run_script("env", **{ALT_ID_VAR: "b"}))
        self.assertEqual((pairs[RUN_ID_VAR], pairs[ALT_ID_VAR]), ("b", "b"))

    def test_conversation_id_is_used_when_it_is_the_one_set(self):
        pairs = exported(run_script("env", **{THIRD_ID_VAR: "bc-123"}))
        self.assertEqual((pairs[RUN_ID_VAR], pairs[ALT_ID_VAR]), ("bc-123", "bc-123"))

    def test_earlier_name_wins_when_both_are_set(self):
        pairs = exported(run_script("env", **{ALT_ID_VAR: "b"}, **{THIRD_ID_VAR: "c"}))
        self.assertEqual(pairs[RUN_ID_VAR], "b")

    def test_blank_values_fall_through(self):
        pairs = exported(run_script("env", **{ALT_ID_VAR: "  "}, **{THIRD_ID_VAR: "c"}))
        self.assertEqual(pairs[RUN_ID_VAR], "c")

    def test_run_id_set_by_the_coordinator_wins_for_a_subagent(self):
        pairs = exported(
            run_script(
                "env",
                **{RUN_ID_VAR: "run1"},
                **{ALT_ID_VAR: "b"},
                **{THIRD_ID_VAR: "c"},
            )
        )
        self.assertEqual((pairs[RUN_ID_VAR], pairs[ALT_ID_VAR]), ("run1", "run1"))

    def test_missing_run_id_fails_with_empty_stdout(self):
        result = run_script("env")
        self.assertEqual(result.returncode, 1)
        self.assertEqual(result.stdout, "")
        self.assertIn("no run id", result.stderr)

    def test_invalid_run_id_is_rejected(self):
        result = run_script("env", **{ALT_ID_VAR: "x; rm -rf /"})
        self.assertEqual(result.returncode, 1)
        self.assertEqual(result.stdout, "")

    def test_run_dir_is_the_run_scratch_directory(self):
        pairs = exported(run_script("env", **{ALT_ID_VAR: "a"}))
        self.assertEqual(
            pairs["RUN_DIR"], str(Path(tempfile.gettempdir()) / "agentic-testing-a")
        )

    def test_workspace_root_defaults_to_parent_of_shared_eng(self):
        pairs = exported(run_script("env", **{ALT_ID_VAR: "a"}))
        self.assertEqual(pairs[ROOT_VAR], str(SHARED_ENG.parent))

    def test_workspace_root_keeps_existing_value(self):
        pairs = exported(run_script("env", **{ALT_ID_VAR: "a"}, **{ROOT_VAR: "/ws"}))
        self.assertEqual(pairs[ROOT_VAR], "/ws")

    def test_output_evals_in_a_shell(self):
        result = run_script("env", **{ALT_ID_VAR: "bc-123"}, **{ROOT_VAR: "/a b"})
        shell = subprocess.run(
            [
                "bash",
                "-c",
                f'{result.stdout}\necho "${ROOT_VAR}|${RUN_ID_VAR}|${ALT_ID_VAR}"',
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(shell.stdout.strip(), "/a b|bc-123|bc-123")


def make_checkout(path, origin):
    path.mkdir(parents=True, exist_ok=True)
    subprocess.run(["git", "init", "-q", str(path)], check=True)
    subprocess.run(
        ["git", "-C", str(path), "remote", "add", "origin", origin], check=True
    )


class HostWorkspaceRootTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)

    def root_of(self, *repos, **env):
        try:
            root = setup_run.host_workspace_root(env, repos)
        except ValueError as error:
            return SimpleNamespace(returncode=1, stdout="", stderr=str(error))
        return SimpleNamespace(returncode=0, stdout=root, stderr="")

    def test_prints_this_hosts_root_when_each_checkout_matches(self):
        make_checkout(self.root / "frontend", "https://github.com/Faire/frontend.git")
        make_checkout(self.root / "shared-eng", "git@github.com:Faire/shared-eng")
        result = self.root_of("frontend", "shared-eng", **{ROOT_VAR: str(self.root)})
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), str(self.root))

    def test_origin_spelled_in_another_case_is_accepted(self):
        make_checkout(self.root / "frontend", "https://github.com/faire/Frontend.git")
        make_checkout(self.root / "shared-eng", "git@GitHub.com:FAIRE/shared-eng")
        result = self.root_of("frontend", "shared-eng", **{ROOT_VAR: str(self.root)})
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_an_unset_root_is_the_workspace_holding_this_script(self):
        result = self.root_of()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout, str(SHARED_ENG.parent))

    def test_a_relative_root_is_refused(self):
        result = self.root_of("frontend", **{ROOT_VAR: "workspace"})
        self.assertEqual(result.returncode, 1)
        self.assertIn("not an absolute directory", result.stderr)

    def test_the_coordinators_root_is_refused_when_checkouts_sit_deeper(self):
        make_checkout(
            self.root / "workspace" / "frontend",
            "https://github.com/Faire/frontend.git",
        )
        result = self.root_of("frontend", **{ROOT_VAR: str(self.root)})
        self.assertEqual(result.returncode, 1)
        self.assertEqual(result.stdout, "")
        self.assertIn("is not the root of a git checkout", result.stderr)

    def test_a_folder_inside_another_checkout_is_not_a_checkout_root(self):
        make_checkout(self.root, "https://github.com/Faire/shared-eng.git")
        (self.root / "frontend").mkdir()
        result = self.root_of("frontend", **{ROOT_VAR: str(self.root)})
        self.assertEqual(result.returncode, 1)
        self.assertIn("is not the root of a git checkout", result.stderr)

    def test_another_repositorys_origin_is_refused_without_printing_it(self):
        make_checkout(
            self.root / "frontend",
            "https://token-value@github.com/Someone/frontend.git",
        )
        result = self.root_of("frontend", **{ROOT_VAR: str(self.root)})
        self.assertEqual(result.returncode, 1)
        self.assertIn("origin is not github.com/Faire/frontend", result.stderr)
        self.assertNotIn("token-value", result.stderr)

    def test_a_repo_name_with_a_path_is_refused(self):
        result = self.root_of("../frontend", **{ROOT_VAR: str(self.root)})
        self.assertEqual(result.returncode, 1)
        self.assertIn("not a repository name", result.stderr)

    def test_git_that_cannot_run_is_a_clean_error(self):
        (self.root / "frontend").mkdir()
        for error, message in (
            (FileNotFoundError("git"), "cannot run git in .*git"),
            (PermissionError("denied"), "cannot run git in .*denied"),
            (subprocess.TimeoutExpired(["git"], 60), "cannot run git in"),
        ):
            with self.subTest(error=type(error).__name__):
                with mock.patch.object(setup_run.subprocess, "run", side_effect=error):
                    with self.assertRaisesRegex(ValueError, message):
                        setup_run.git_output(self.root / "frontend", "status")

    def test_a_git_failure_reports_its_reason_not_a_missing_checkout(self):
        make_checkout(self.root / "frontend", "https://github.com/Faire/frontend.git")
        subprocess.run(
            ["git", "-C", str(self.root / "frontend"), "remote", "remove", "origin"],
            check=True,
        )
        result = self.root_of("frontend", **{ROOT_VAR: str(self.root)})
        self.assertEqual(result.returncode, 1)
        self.assertIn("git failed in", result.stderr)
        self.assertIn("No such remote", result.stderr)
        self.assertNotIn("is not the root of a git checkout", result.stderr)


PULL = {"number": 42, "head": {"ref": "feature/payout", "sha": SHA}}


class SourceContextTest(unittest.TestCase):
    """The source the agent read from GitHub, checked without any GitHub call."""

    def test_a_pr_run_takes_its_branch_and_head_from_the_pull_request(self):
        context = setup_run.resolve_source_context(
            "Faire/frontend", "42", None, SHA, PULL
        )
        self.assertEqual(
            {
                "repository": "Faire/frontend",
                "source_branch": "feature/payout",
                "source_sha": SHA,
                "PR": "42",
                "PR_HEAD_SHA": SHA,
            },
            context,
        )

    def test_a_pr_run_rejects_a_moved_head_another_pr_or_bad_values(self):
        moved = {**PULL, "head": {"ref": "feature/payout", "sha": "b" * 40}}
        cases = (
            (moved, None, "head moved"),
            ({**PULL, "number": 7}, None, "invalid pull request"),
            ({**PULL, "head": {"ref": "a..b", "sha": SHA}}, None, "invalid source branch"),
            ({**PULL, "head": {"ref": "x", "sha": "ABC"}}, None, "invalid pull request head SHA"),
            (PULL, "feature/other", "not 'feature/other'"),
            (None, None, "needs pull.json"),
        )  # fmt: skip
        for pull, branch, message in cases:
            with self.subTest(message=message):
                with self.assertRaisesRegex(ValueError, message):
                    setup_run.resolve_source_context(
                        "frontend", "42", branch, SHA, pull
                    )

    def test_a_branch_run_takes_the_branch_and_sha_it_is_given(self):
        other_sha = "b" * 40
        self.assertEqual(
            {
                "repository": "Faire/frontend",
                "source_branch": "main",
                "source_sha": SHA,
            },
            setup_run.resolve_source_context("frontend", None, None, SHA),
        )
        context = setup_run.resolve_source_context(
            "frontend", None, "feature/source", other_sha
        )
        self.assertEqual(
            ("feature/source", other_sha),
            (context["source_branch"], context["source_sha"]),
        )
        for branch, sha, message in (
            ("main", None, "needs --source-sha"),
            ("a..b", SHA, "invalid source branch"),
            ("main", "ABC", "40 lowercase hex"),
        ):
            with self.subTest(message=message):
                with self.assertRaisesRegex(ValueError, message):
                    setup_run.resolve_source_context("frontend", None, branch, sha)

    def test_init_reads_pull_json_in_the_run_dir_and_records_github_access(self):
        with tempfile.TemporaryDirectory() as tmp:
            run_dir = Path(tmp) / "run"
            run_dir.mkdir()
            pull = run_dir / "pull.json"
            argv = ["init", "--repo", "frontend", "--pr", "42", "--sha", SHA,
                    "--run-dir", str(run_dir), "--no-upload", "--github-access", "mcp"]  # fmt: skip

            def init():
                with (
                    mock.patch.dict(os.environ, {ALT_ID_VAR: "run1"}, clear=True),
                    redirect_stdout(io.StringIO()) as out,
                    redirect_stderr(io.StringIO()) as err,
                ):
                    return setup_run.main(argv), out.getvalue(), err.getvalue()

            for text, message in ((None, "cannot read"), ("[]", "must hold")):
                if text is not None:
                    pull.write_text(text)
                with self.subTest(message=message):
                    code, out, err = init()
                    self.assertEqual((1, ""), (code, out))
                    self.assertIn(message, err)
            self.assertFalse((run_dir / "run.json").exists())
            pull.write_text(json.dumps(PULL))
            code, out, err = init()
            self.assertEqual(0, code, err)
            context = json.loads(out)
            self.assertEqual(
                ("feature/payout", "mcp"),
                (context["source_branch"], context["github_access"]),
            )
            with redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                setup_run.main(argv[:-2])
        self.assertEqual(
            1,
            run_main(
                ("init", "--repo", "frontend", "--set", "github_access=mcp"),
                {ALT_ID_VAR: "r"},
            ).returncode,
        )


class InitTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.run_dir = Path(self.tmp.name) / "run"

    def init(self, *extra, repo="android", pr="42", sha=SHA, **env):
        return run_main(
            (
                "init", "--repo", repo, "--pr", pr, "--sha", sha,
                "--run-dir", str(self.run_dir), "--no-upload", *extra,
            ),
            env,
        )  # fmt: skip

    def feature_init(self, *extra, **env):
        return run_main(
            (
                "init", "--repo", "frontend", "--run-dir", str(self.run_dir),
                "--no-upload", *extra,
            ),
            env,
        )  # fmt: skip

    def test_android_and_ios_keep_the_prefix_their_platform_file_names(self):
        for repo in ("android", "ios"):
            with self.subTest(repo=repo):
                result = self.init(repo=repo, **{ALT_ID_VAR: "run1"})
                self.assertEqual(result.returncode, 0, result.stderr)
                prefix = f"{BUCKET}/{repo}-PR_42/run1"
                context = json.loads(result.stdout)
                self.assertEqual(context["run_prefix"], prefix)
                self.assertEqual(context["resources_prefix"], f"{prefix}/resources")
                self.assertEqual(context["plan_uri"], f"{prefix}/test_plan.json")
                shutil.rmtree(self.run_dir)

    def test_a_repo_without_a_platform_file_uses_the_generic_prefix(self):
        context = json.loads(self.init(repo="frontend", **{ALT_ID_VAR: "run1"}).stdout)
        self.assertEqual(context["run_prefix"], f"{BUCKET}/frontend/run1")
        self.assertEqual(context["plan_uri"], f"{BUCKET}/frontend/run1/test_plan.json")

    def test_every_platform_gets_the_generic_fields_and_a_run_json(self):
        result = self.init(repo="frontend", **{ALT_ID_VAR: "run1"})
        expected = {
            "run_id": "run1",
            "repository": "Faire/frontend",
            "source_branch": "feature/test",
            "source_sha": SHA,
            "subject": "42",
            "commits": [{"repository": "Faire/frontend", "sha": SHA}],
            "run_prefix": f"{BUCKET}/frontend/run1",
            "run_context_uri": f"{BUCKET}/frontend/run1/run.json",
            "resources_prefix": f"{BUCKET}/frontend/run1/resources",
            "plan_dir": str(self.run_dir / "PR_42"),
            "plan_uri": f"{BUCKET}/frontend/run1/test_plan.json",
            "workspace_root": str(SHARED_ENG.parent),
            "run_type": "PR",
            "artifacts_path": "artifacts/run1/",
            "results_dir": "artifacts/run1/results",
            "timeouts_minutes": {
                "research": 30,
                "plan": 30,
                "seed": 30,
                "execute": 30,
                "report": 15,
                "group_failures": 30,
            },
            "max_seed_workers": 10,
            "critique_apply": False,
            "max_execute_workers": 10,
            "PR": "42",
            "PR_HEAD_SHA": SHA,
            "github_access": "gh",
        }
        self.assertEqual(json.loads(result.stdout), expected)
        self.assertEqual(json.loads((self.run_dir / "run.json").read_text()), expected)

    def test_workspace_root_can_be_set(self):
        context = json.loads(
            self.init("--set", "workspace_root=/elsewhere", **{ALT_ID_VAR: "r2"}).stdout
        )
        self.assertEqual(context["workspace_root"], "/elsewhere")

    def test_critique_apply_defaults_to_false_and_can_be_set_to_a_boolean(self):
        for extra, expected in (((), False), (("--set", "critique_apply=true"), True)):
            with self.subTest(extra=extra):
                (self.run_dir / "run.json").unlink(missing_ok=True)
                result = self.init(*extra, **{ALT_ID_VAR: "c1"})
                self.assertIs(json.loads(result.stdout)["critique_apply"], expected)

    def test_critique_apply_that_is_not_a_boolean_is_refused(self):
        result = self.init("--set", "critique_apply=yes", **{ALT_ID_VAR: "c2"})
        self.assertEqual(result.returncode, 1)
        self.assertIn("critique_apply must be true or false", result.stderr)

    def test_branch_run_defaults_to_main_and_has_no_pr_compatibility_fields(self):
        result = run_main(
            (
                "init",
                "--repo",
                "frontend",
                "--run-dir",
                str(self.run_dir),
                "--no-upload",
            ),
            {ALT_ID_VAR: "main-run"},
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        context = json.loads(result.stdout)
        self.assertEqual(context["source_branch"], "main")
        self.assertEqual(context["source_sha"], SHA)
        self.assertEqual(context["run_type"], "PR")
        self.assertNotIn("PR", context)
        self.assertNotIn("PR_HEAD_SHA", context)

    def test_branch_run_has_a_branch_subject_and_one_main_commit(self):
        result = self.feature_init(**{ALT_ID_VAR: "main-run"})
        self.assertEqual(result.returncode, 0, result.stderr)
        context = json.loads(result.stdout)
        self.assertEqual(context["subject"], "branch-main")
        self.assertEqual(
            context["commits"],
            [{"repository": "Faire/frontend", "sha": SHA}],
        )
        self.assertNotIn("feature", context)

    def test_coordinator_checkout_does_not_override_the_selected_branch_and_sha(self):
        other_sha = "b" * 40
        result = run_main(
            (
                "init",
                "--repo",
                "frontend",
                "--source-branch",
                "feature/source",
                "--source-sha",
                other_sha,
                "--run-dir",
                str(self.run_dir),
                "--no-upload",
            ),
            {ALT_ID_VAR: "branch-run"},
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        context = json.loads(result.stdout)
        self.assertEqual(context["source_branch"], "feature/source")
        self.assertEqual(context["source_sha"], other_sha)
        self.assertEqual(context["plan_dir"], str(self.run_dir / "plan"))
        self.assertEqual(context["run_prefix"], f"{BUCKET}/frontend/branch-run")
        self.assertEqual(context["run_type"], "PR")
        self.assertEqual(context["subject"], "branch-feature-source")

    def test_plan_dir_is_the_pr_folder_in_the_run_dir_and_cannot_be_set(self):
        context = json.loads(self.init(**{ALT_ID_VAR: "run1"}).stdout)
        self.assertEqual(context["plan_dir"], str(self.run_dir / "PR_42"))
        self.assertEqual(
            self.init("--set", "plan_dir=/x", **{ALT_ID_VAR: "r"}).returncode, 1
        )

    def test_run_id_falls_back_to_the_conversation_id(self):
        context = json.loads(self.init(**{THIRD_ID_VAR: "bc-9"}).stdout)
        self.assertEqual(context["run_id"], "bc-9")
        self.assertTrue(context["run_prefix"].endswith("/android-PR_42/bc-9"))

    def test_optional_fields_come_from_set_and_override_everything(self):
        result = self.init(
            "--plan-uri", "<run_prefix>/test-cases/",
            "--set", 'timeouts_minutes={"plan": 30}',
            "--set", "max_seed_workers=10",
            "--set", "results_dir=out/<PR>",
            repo="frontend",
            **{ALT_ID_VAR: "run1"},
        )  # fmt: skip
        self.assertEqual(result.returncode, 0, result.stderr)
        context = json.loads(result.stdout)
        self.assertEqual(context["plan_uri"], f"{BUCKET}/frontend/run1/test-cases/")
        self.assertEqual(context["run_type"], "PR")
        self.assertEqual(context["timeouts_minutes"], {"plan": 30})
        self.assertEqual(context["max_seed_workers"], 10)
        self.assertEqual(context["results_dir"], "out/42")

    def test_run_prefix_flag_overrides_the_platform(self):
        result = self.init(
            "--run-prefix", "s3://b/x-PR_<PR>/<run_id>", **{ALT_ID_VAR: "r"}
        )
        self.assertEqual(json.loads(result.stdout)["run_prefix"], "s3://b/x-PR_42/r")

    def test_default_run_dir_is_the_run_scratch_directory(self):
        run_id = f"setup-run-test-{os.getpid()}"
        default_dir = Path(tempfile.gettempdir()) / f"agentic-testing-{run_id}"
        self.addCleanup(shutil.rmtree, default_dir, ignore_errors=True)
        result = run_main(
            (
                "init",
                "--repo",
                "frontend",
                "--pr",
                "1",
                "--sha",
                SHA,
                "--no-upload",
            ),
            {ALT_ID_VAR: run_id},
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue((default_dir / "run.json").exists())

    def test_run_context_is_written_once(self):
        self.assertEqual(self.init(**{ALT_ID_VAR: "run1"}).returncode, 0)
        first = (self.run_dir / "run.json").read_text()
        again = self.init(**{ALT_ID_VAR: "run2"})
        self.assertEqual(again.returncode, 1)
        self.assertEqual(again.stdout, "")
        self.assertEqual((self.run_dir / "run.json").read_text(), first)

    def test_rejects_bad_inputs_without_writing(self):
        cases = (
            self.init(**{ALT_ID_VAR: "run1"}, pr="4x"),
            self.init(**{ALT_ID_VAR: "run1"}, sha="ABC"),
            self.init(**{ALT_ID_VAR: "run1"}, repo="Bad Repo"),
            self.init("--set", "run_id=other", **{ALT_ID_VAR: "run1"}),
            self.init("--set", "novalue", **{ALT_ID_VAR: "run1"}),
            self.init(),
        )
        for result in cases:
            self.assertEqual(result.returncode, 1, result.stdout)
            self.assertEqual(result.stdout, "")
        self.assertFalse(self.run_dir.exists())


class BackendCommitTest(unittest.TestCase):
    BACKEND_SHA = "b" * 40

    def init(self, backend, repo="android"):
        with tempfile.TemporaryDirectory() as tmp:
            return run_main(
                (
                    "init", "--repo", repo, "--pr", "42", "--sha", SHA,
                    "--run-dir", str(Path(tmp) / "run"), "--no-upload",
                ),
                {ALT_ID_VAR: "run1"},
                backend=backend,
            )  # fmt: skip

    def test_init_pins_backend_main_after_the_source_commit(self):
        entry = {"repository": "Faire/backend", "sha": self.BACKEND_SHA}
        result = self.init(entry)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(
            json.loads(result.stdout)["commits"],
            [{"repository": "Faire/android", "sha": SHA}, entry],
        )

    def test_init_without_a_backend_head_keeps_one_commit_and_warns(self):
        result = self.init(None)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(len(json.loads(result.stdout)["commits"]), 1)
        self.assertIn("no stage will read backend code", result.stderr)

    def test_a_backend_run_adds_no_second_backend_entry(self):
        entry = {"repository": "Faire/backend", "sha": self.BACKEND_SHA}
        result = self.init(entry, repo="backend")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(len(json.loads(result.stdout)["commits"]), 1)

    def test_backend_commit_reads_the_remote_main_head(self):
        line = f"{self.BACKEND_SHA}\trefs/heads/main"
        with mock.patch.object(setup_run, "git_output", return_value=line) as git:
            self.assertEqual(
                setup_run.backend_commit("/ws"),
                {"repository": "Faire/backend", "sha": self.BACKEND_SHA},
            )
        git.assert_called_once_with(
            Path("/ws"),
            "ls-remote",
            "https://github.com/Faire/backend",
            "refs/heads/main",
        )

    def test_backend_commit_is_none_when_git_cannot_read_it(self):
        for outcome in (None, "", "not-a-sha\trefs/heads/main", ValueError("x")):
            with self.subTest(outcome=outcome):
                kwargs = (
                    {"side_effect": outcome}
                    if isinstance(outcome, Exception)
                    else {"return_value": outcome}
                )
                with (
                    mock.patch.object(setup_run, "git_output", **kwargs),
                    redirect_stderr(io.StringIO()),
                ):
                    self.assertIsNone(setup_run.backend_commit("/ws"))

    def test_backend_commit_needs_no_local_backend_checkout(self):
        line = f"{self.BACKEND_SHA}\trefs/heads/main"
        run = mock.Mock(
            return_value=subprocess.CompletedProcess([], 0, stdout=line, stderr="")
        )
        with (
            tempfile.TemporaryDirectory() as tmp,
            mock.patch.object(setup_run.subprocess, "run", run),
        ):
            self.assertEqual(setup_run.backend_commit(tmp)["sha"], self.BACKEND_SHA)
            self.assertFalse((Path(tmp) / "backend").exists())
        self.assertEqual(
            run.call_args.args[0],
            ["git", "-C", tmp, "ls-remote", "https://github.com/Faire/backend",
             "refs/heads/main"],
        )  # fmt: skip

    def test_backend_commit_warns_when_the_remote_cannot_be_read(self):
        failed = subprocess.CompletedProcess([], 128, stdout="", stderr="fatal: x")
        with (
            tempfile.TemporaryDirectory() as tmp,
            mock.patch.object(setup_run.subprocess, "run", return_value=failed),
            redirect_stderr(io.StringIO()) as err,
        ):
            self.assertIsNone(setup_run.backend_commit(tmp))
        self.assertIn("backend main head:", err.getvalue())


class FeatureContextTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.run_dir = Path(self.tmp.name) / "run"

    def init(self, *extra, pr=None):
        argv = ["init", "--repo", "frontend", "--run-dir", str(self.run_dir)]
        argv += ["--no-upload"]
        if pr:
            argv += ["--pr", pr]
        return run_main((*argv, *extra), {ALT_ID_VAR: "f1"})

    def test_flat_inputs_become_the_feature_object_with_defaults(self):
        result = self.init(
            "--set", "feature_name=Customizable  Products!",
            "--set", 'setting_names=["a_setting","b_setting"]',
            "--set", "notion_urls=https://www.notion.so/faire/Spec-123",
            "--set", "linear_project_url=https://linear.app/faire/project/x",
            "--set", "repos=frontend,Faire/backend",
        )  # fmt: skip
        self.assertEqual(result.returncode, 0, result.stderr)
        context = json.loads(result.stdout)
        self.assertEqual(context["run_type"], "feature")
        self.assertEqual(context["subject"], "feature-customizable-products")
        self.assertNotIn("PR", context)
        self.assertEqual(
            context["feature"],
            {
                "feature_name": "Customizable Products!",
                "slug": "customizable-products",
                "setting_names": ["a_setting", "b_setting"],
                "notion_urls": ["https://www.notion.so/faire/Spec-123"],
                "figma_urls": [],
                "loom_urls": [],
                "linear_project_url": "https://linear.app/faire/project/x",
                "repos": ["Faire/frontend", "Faire/backend"],
                "viewport": "both",
                "notion_doc": True,
            },
        )
        for name in setup_run.FEATURE_INPUTS:
            self.assertNotIn(name, context)
        self.assertEqual(context["commits"][0]["sha"], SHA)
        self.assertEqual(json.loads((self.run_dir / "run.json").read_text()), context)

    def test_the_feature_object_can_be_passed_as_one_json_value(self):
        feature = {
            "feature_name": "Quick reorder",
            "setting_names": ["quick_reorder"],
            "viewport": "mobile",
            "notion_doc": False,
            "figma_urls": ["https://www.figma.com/design/abc/x"],
        }
        result = self.init("--set", f"feature={json.dumps(feature)}")
        self.assertEqual(result.returncode, 0, result.stderr)
        built = json.loads(result.stdout)["feature"]
        self.assertIs(built["notion_doc"], False)
        self.assertEqual(built["viewport"], "mobile")
        self.assertEqual(built["slug"], "quick-reorder")

    def test_slack_inputs_are_optional_and_absent_from_the_feature_object(self):
        result = self.init("--set", "feature_name=X", "--set", "setting_names=a")
        self.assertEqual(result.returncode, 0, result.stderr)
        feature = json.loads(result.stdout)["feature"]
        self.assertNotIn("slack_channel", feature)
        self.assertNotIn("slack_thread_urls", feature)

    def test_slack_inputs_are_normalized_into_the_feature_object(self):
        thread = (
            "https://faire-wholesale.slack.com/archives/C0123456789/p1700000000123456"
        )
        result = self.init(
            "--set", "feature_name=X",
            "--set", "setting_names=a",
            "--set", "slack_channel=#feature-launch",
            "--set", f"slack_thread_urls={thread}",
        )  # fmt: skip
        self.assertEqual(result.returncode, 0, result.stderr)
        feature = json.loads(result.stdout)["feature"]
        self.assertEqual(feature["slack_channel"], "feature-launch")
        self.assertEqual(feature["slack_thread_urls"], [thread])

    def test_a_slack_channel_id_is_kept_as_given(self):
        result = self.init(
            "--set", "feature_name=X",
            "--set", "setting_names=a",
            "--set", "slack_channel=C0123456789",
        )  # fmt: skip
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(
            json.loads(result.stdout)["feature"]["slack_channel"], "C0123456789"
        )

    def test_slack_inputs_are_validated(self):
        base = ("--set", "feature_name=X", "--set", "setting_names=a")
        good = (
            "https://faire-wholesale.slack.com/archives/C0123456789/p1700000000123456"
        )
        cases = (
            ("--set", "slack_channel=Feature Launch"),
            ("--set", "slack_channel=Feature-Launch"),
            ("--set", "slack_channel=-bad"),
            ("--set", "slack_channel=[1]"),
            ("--set", "slack_thread_urls=http://x.slack.com/archives/C0123456789/p1700000000123456"),
            ("--set", "slack_thread_urls=https://slack.com.evil.com/archives/C0123456789/p1700000000123456"),
            ("--set", "slack_thread_urls=https://x.slack.com/archives/C0123456789"),
            ("--set", "slack_thread_urls=https://x.slack.com/team/U0123456789"),
            ("--set", f"slack_thread_urls={good},https://notion.so/x"),
        )  # fmt: skip
        for case in cases:
            with self.subTest(case=case[1]):
                result = self.init(*base, *case)
                self.assertEqual(result.returncode, 1, result.stdout)
                self.assertEqual(result.stdout, "")
        self.assertFalse(self.run_dir.exists())

    def test_feature_inputs_are_validated(self):
        base = ("--set", "feature_name=X", "--set", "setting_names=a")
        cases = (
            ("--set", "setting_names=[1]"),
            ("--set", "viewport=tablet"),
            ("--set", "notion_doc=maybe"),
            ("--set", 'feature={"test_count":5}'),
            ("--set", 'feature={"include_edge_cases":true}'),
            ("--set", "notion_urls=http://notion.so/x"),
            ("--set", "notion_urls=https://evil.example/notion.so"),
            ("--set", "loom_urls=https://notion.so/x"),
            ("--set", "linear_project_url=https://linear.app.evil.com/x"),
            ("--set", "repos=Bad Repo"),
            ("--set", 'feature={"feature_name":"X","bogus":1}'),
            ("--set", "feature=[1]"),
        )
        for case in cases:
            with self.subTest(case=case[1]):
                result = self.init(*base, *case)
                self.assertEqual(result.returncode, 1, result.stdout)
                self.assertEqual(result.stdout, "")
        self.assertFalse(self.run_dir.exists())

    def test_notion_doc_takes_a_real_boolean_and_never_a_string(self):
        flat = self.init(
            "--set", "feature_name=X", "--set", "setting_names=a",
            "--set", "notion_doc=false",
        )  # fmt: skip
        self.assertEqual(flat.returncode, 0, flat.stderr)
        self.assertIs(json.loads(flat.stdout)["feature"]["notion_doc"], False)
        for value in ('"false"', '"true"', "0"):
            with self.subTest(value=value):
                tmp = tempfile.TemporaryDirectory()
                self.addCleanup(tmp.cleanup)
                self.run_dir = Path(tmp.name) / "run"
                nested = self.init(
                    "--set",
                    'feature={"feature_name":"X","setting_names":["a"],'
                    f'"notion_doc":{value}}}',
                )
                self.assertEqual(nested.returncode, 1)
                self.assertIn("notion_doc must be true or false", nested.stderr)

    def test_a_falsy_value_of_the_wrong_type_is_not_a_missing_url(self):
        for field in ("linear_project_url", "notion_doc_parent_url"):
            for value in (False, 0, [], {}):
                with self.subTest(field=field, value=value):
                    feature = {
                        "feature_name": "X",
                        "setting_names": ["a"],
                        field: value,
                    }
                    result = self.init("--set", f"feature={json.dumps(feature)}")
                    self.assertEqual(result.returncode, 1, result.stdout)
                    self.assertIn("must be a URL", result.stderr)
        for value in ("", "  ", None):
            with self.subTest(blank=value):
                feature = {
                    "feature_name": "X",
                    "setting_names": ["a"],
                    "linear_project_url": value,
                }
                result = self.init("--set", f"feature={json.dumps(feature)}")
                self.assertEqual(result.returncode, 0, result.stderr)
                built = json.loads(result.stdout)["feature"]
                self.assertNotIn("linear_project_url", built)

    def test_a_feature_run_needs_a_name_when_it_has_any_feature_input(self):
        for extra in (
            ("--set", "setting_names=a"),
            ("--set", "feature_name= "),
        ):
            with self.subTest(extra=extra):
                result = self.init(*extra)
                self.assertEqual(result.returncode, 1)
                self.assertIn("feature_name", result.stderr)

    def test_setting_names_are_required_for_a_feature_run(self):
        for extra in (
            (),
            ("--set", "setting_names=[]"),
            ("--set", "setting_names= , "),
            ("--set", 'setting_names=[" "]'),
        ):
            with self.subTest(extra=extra):
                result = self.init("--set", "feature_name=X", *extra)
                self.assertEqual(result.returncode, 1)
                self.assertEqual(result.stdout, "")
                self.assertIn("setting_names", result.stderr)
        self.assertFalse(self.run_dir.exists())
        nested = self.init("--set", 'feature={"feature_name":"X"}')
        self.assertEqual(nested.returncode, 1)
        self.assertIn("setting_names", nested.stderr)

    def test_repos_default_to_every_client_and_the_backend(self):
        result = self.init("--set", "feature_name=X", "--set", "setting_names=a")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(
            json.loads(result.stdout)["feature"]["repos"],
            ["Faire/frontend", "Faire/backend", "Faire/ios", "Faire/android"],
        )

    def test_a_feature_run_takes_its_time_limits_from_the_feature_setup(self):
        feature = self.init("--set", "feature_name=X", "--set", "setting_names=a")
        self.assertEqual(feature.returncode, 0, feature.stderr)
        self.assertEqual(
            json.loads(feature.stdout)["timeouts_minutes"],
            {
                "research": 90,
                "plan": 60,
                "seed": 90,
                "execute": 500,
                "report": 30,
                "group_failures": 30,
            },
        )
        self.assertEqual(
            json.loads((self.run_dir / "run.json").read_text()),
            json.loads(feature.stdout),
        )

    def test_pr_and_bare_branch_runs_take_their_time_limits_from_the_pr_setup(self):
        for sibling in ("pr", "branch"):
            with self.subTest(run=sibling):
                tmp = tempfile.TemporaryDirectory()
                self.addCleanup(tmp.cleanup)
                self.run_dir = Path(tmp.name) / "run"
                result = self.init(pr="42" if sibling == "pr" else None)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(
                    json.loads(result.stdout)["timeouts_minutes"],
                    PR_SETUP["timeouts_minutes"],
                )

    def test_time_limits_must_be_positive_whole_minutes(self):
        for value in ('{"plan": 0}', '{"plan": "30"}', '{"plan": true}', "{}", "null"):
            with self.subTest(value=value):
                result = self.init(
                    "--set", "feature_name=X", "--set", "setting_names=a",
                    "--set", f"timeouts_minutes={value}",
                )  # fmt: skip
                self.assertEqual(result.returncode, 1)
                self.assertIn("timeouts_minutes", result.stderr)
        self.assertFalse(self.run_dir.exists())

    def test_a_slug_keeps_letters_and_digits_joined_by_single_dashes(self):
        cases = {
            "Customizable  Products!": "customizable-products",
            "--Quick/re_order--": "quick-re-order",
            "feature/2025.11": "feature-2025-11",
            "a" * 47 + " bcd": "a" * 47,
        }
        for text, slug in cases.items():
            with self.subTest(text=text):
                self.assertEqual(setup_run.slugify(text), slug)
        for text in ("", "!!! ---", "日本"):
            with self.subTest(text=text):
                with self.assertRaisesRegex(ValueError, "cannot make a slug"):
                    setup_run.slugify(text)

    def test_a_pr_run_takes_no_feature_inputs_and_keeps_its_compat_fields(self):
        result = self.init(
            "--set", "feature_name=X", "--set", "setting_names=a", pr="42"
        )  # fmt: skip
        self.assertEqual(result.returncode, 1)
        self.assertIn("not PR runs", result.stderr)
        context = json.loads(self.init(pr="42").stdout)
        self.assertEqual(context["run_type"], "PR")
        self.assertEqual(context["subject"], "42")
        self.assertEqual(context["PR"], "42")
        self.assertEqual(context["PR_HEAD_SHA"], context["source_sha"])
        self.assertNotIn("feature", context)

    def test_derived_fields_cannot_be_set(self):
        for name in ("subject", "commits"):
            with self.subTest(name=name):
                self.assertEqual(self.init("--set", f"{name}=x").returncode, 1)

    def test_the_trusted_sha_must_still_match_the_pr_head(self):
        moved = {"number": 42, "head": {"ref": "feature/payout", "sha": "b" * 40}}
        with self.assertRaisesRegex(ValueError, "head moved"):
            setup_run.resolve_source_context("frontend", "42", None, SHA, moved)
        with self.assertRaisesRegex(ValueError, "does not match"):
            setup_run.build_run_context(
                {ALT_ID_VAR: "r"},
                "frontend",
                {
                    "repository": "Faire/frontend",
                    "source_branch": "feature/payout",
                    "source_sha": SHA,
                    "PR": "42",
                    "PR_HEAD_SHA": "b" * 40,
                },
                Path("/tmp/x"),
                defaults={"run_prefix": f"{BUCKET}/frontend/<run_id>"},
            )

    def test_the_subject_names_the_run_prefix_through_its_placeholder(self):
        result = self.init(
            "--set", "feature_name=Quick reorder",
            "--set", "setting_names=quick_reorder",
            "--run-prefix", f"{BUCKET}/<subject>/<run_id>",
        )  # fmt: skip
        self.assertEqual(
            json.loads(result.stdout)["run_prefix"],
            f"{BUCKET}/feature-quick-reorder/f1",
        )


class UploadTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.run_dir = Path(self.tmp.name) / "run"

    def init(self, error=None):
        argv = ["init", "--repo", "frontend", "--pr", "42", "--sha", SHA]
        argv += ["--run-dir", str(self.run_dir), "--github-access", "gh"]
        handoff = mock.Mock()
        handoff.upload.side_effect = error
        with (
            mock.patch.dict(os.environ, {ALT_ID_VAR: "run1"}, clear=True),
            mock.patch.object(
                setup_run, "resolve_source_context", side_effect=fake_source_context
            ),
            mock.patch.object(setup_run, "load_pull", return_value={}),
            mock.patch.object(setup_run, "load_handoff", return_value=handoff),
            mock.patch.object(setup_run, "backend_commit", return_value=BACKEND),
            mock.patch.object(setup_run, "emit_run_started"),
            redirect_stdout(io.StringIO()) as out,
            redirect_stderr(io.StringIO()) as err,
        ):
            code = setup_run.main(argv)
        return code, handoff.upload, out.getvalue(), err.getvalue()

    def test_init_uploads_run_json_to_the_run_prefix(self):
        code, upload, out, _ = self.init()
        self.assertEqual(code, 0)
        upload.assert_called_once_with(
            f"{BUCKET}/frontend/run1", "run.json", str(self.run_dir / "run.json")
        )
        self.assertEqual(json.loads(out)["run_id"], "run1")

    def test_a_failed_upload_fails_setup_and_a_rerun_uploads_again(self):
        code, _, out, err = self.init(error=SystemExit("handoff: no credentials"))
        self.assertEqual(code, 1)
        self.assertEqual(out, "")
        self.assertIn("uploading run.json failed: handoff: no credentials", err)
        code, upload, _, _ = self.init()
        self.assertEqual(code, 0)
        upload.assert_called_once()


class RunStartedTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.run_dir = Path(self.tmp.name) / "run"

    @staticmethod
    def completed(
        returncode=0, stdout="METRICS_STARTED_OK /m/metrics.json\n", stderr=""
    ):
        return subprocess.CompletedProcess([], returncode, stdout, stderr)

    def init(self, *extra, run, faire="/bin/faire", upload_error=None):
        argv = ["init", "--repo", "frontend", "--sha", SHA]
        argv += ["--run-dir", str(self.run_dir), "--github-access", "gh", *extra]
        handoff = mock.Mock()
        handoff.upload.side_effect = upload_error
        with (
            mock.patch.dict(os.environ, {ALT_ID_VAR: "run1"}, clear=True),
            mock.patch.object(
                setup_run, "resolve_source_context", side_effect=fake_source_context
            ),
            mock.patch.object(setup_run, "load_pull", return_value={}),
            mock.patch.object(setup_run, "load_handoff", return_value=handoff),
            mock.patch.object(setup_run, "backend_commit", return_value=BACKEND),
            mock.patch.object(setup_run.shutil, "which", return_value=faire),
            mock.patch.object(setup_run.subprocess, "run", run),
            redirect_stdout(io.StringIO()) as out,
            redirect_stderr(io.StringIO()) as err,
        ):
            code = setup_run.main(argv)
        return code, out.getvalue(), err.getvalue()

    def started_command(self, pr_number, run_type="PR"):
        return [
            "/bin/faire", "metrics", "lifecycle",
            "--event", "started",
            "--metric", "agentic_testing.run",
            "--instance-id", "pipeline",
            "--state-dir", str(self.run_dir / "metrics"),
            "--tag", "repo=frontend",
            "--tag", "agent_version=unified",
            "--tag", f"run_type={run_type}",
            "--tag", "run_id=run1",
            "--tag", f"pr_number={pr_number}",
            "--attribute", f"commit_sha={SHA}",
        ]  # fmt: skip

    def test_init_emits_run_started_for_the_run_it_just_wrote(self):
        run = mock.Mock(return_value=self.completed())
        code, out, err = self.init("--pr", "42", run=run)
        self.assertEqual(code, 0)
        run.assert_called_once()
        self.assertEqual(run.call_args.args[0], self.started_command("42"))
        self.assertEqual(json.loads(out)["run_id"], "run1")
        self.assertEqual(err, "")

    def test_a_run_without_a_pr_reports_pr_number_n_a(self):
        run = mock.Mock(return_value=self.completed())
        prefix = f"{BUCKET}/frontend/run1"
        code, _, _ = self.init("--run-prefix", prefix, run=run)
        self.assertEqual(code, 0)
        self.assertEqual(run.call_args.args[0], self.started_command("N/A"))

    def test_a_rerun_of_the_same_run_does_not_emit_twice(self):
        run = mock.Mock(return_value=self.completed())
        self.init("--pr", "42", run=run)
        code, _, _ = self.init("--pr", "42", run=run)
        self.assertEqual(code, 0)
        run.assert_called_once()

    def test_a_missing_faire_warns_and_setup_still_succeeds(self):
        run = mock.Mock()
        code, out, err = self.init("--pr", "42", run=run, faire=None)
        self.assertEqual(code, 0)
        run.assert_not_called()
        self.assertIn("faire is not on PATH; run metrics are skipped", err)
        self.assertEqual(json.loads(out)["run_id"], "run1")
        self.assertFalse((self.run_dir / ".run-started").exists())

    def test_a_failing_faire_warns_and_a_rerun_emits_again(self):
        run = mock.Mock(
            side_effect=[self.completed(1, "", "no DD credentials\n"), self.completed()]
        )
        code, _, err = self.init("--pr", "42", run=run)
        self.assertEqual(code, 0)
        self.assertIn("exited 1: no DD credentials", err)
        code, _, err = self.init("--pr", "42", run=run)
        self.assertEqual((code, err), (0, ""))
        self.assertEqual(run.call_count, 2)

    def test_a_faire_that_cannot_run_never_fails_setup(self):
        for error in (OSError("no exec"), subprocess.TimeoutExpired("faire", 120)):
            with self.subTest(error=type(error).__name__):
                run = mock.Mock(side_effect=error)
                code, out, err = self.init("--pr", "42", run=run)
                self.assertEqual(code, 0)
                self.assertIn("faire metrics lifecycle did not run", err)
                self.assertEqual(json.loads(out)["run_id"], "run1")

    def test_no_upload_runs_emit_nothing(self):
        run = mock.Mock()
        code, _, _ = self.init("--pr", "42", "--no-upload", run=run)
        self.assertEqual(code, 0)
        run.assert_not_called()

    def test_a_failed_upload_emits_nothing(self):
        run = mock.Mock()
        code, _, _ = self.init(
            "--pr", "42", run=run, upload_error=SystemExit("handoff: no credentials")
        )
        self.assertEqual(code, 1)
        run.assert_not_called()


class PlatformSetupTest(unittest.TestCase):
    def test_the_pr_setup_keeps_the_existing_time_limits(self):
        self.assertEqual(
            PR_SETUP["timeouts_minutes"],
            {
                "research": 30,
                "plan": 30,
                "seed": 30,
                "execute": 30,
                "report": 15,
                "group_failures": 30,
            },
        )

    def test_the_setup_files_differ_only_in_time_limits_and_worker_caps(self):
        caps = ("timeouts_minutes", "max_seed_workers", "max_execute_workers")
        shared = [
            {k: v for k, v in setup.items() if k not in caps}
            for setup in (PR_SETUP, FEATURE_SETUP)
        ]
        self.assertEqual(shared[0], shared[1])
        self.assertEqual(
            (PR_SETUP["max_seed_workers"], PR_SETUP["max_execute_workers"]), (10, 10)
        )
        self.assertEqual(
            (FEATURE_SETUP["max_seed_workers"], FEATURE_SETUP["max_execute_workers"]),
            (50, 50),
        )

    def test_setup_file_sets_no_reserved_field_and_names_the_generic_fields(self):
        self.assertEqual(
            sorted(PR_SETUP),
            [
                "artifacts_path",
                "critique_apply",
                "environment",
                "max_execute_workers",
                "max_seed_workers",
                "results_dir",
                "run_prefix",
                "timeouts_minutes",
            ],
        )

    def test_every_platform_file_s3_prefix_is_what_init_uses(self):
        for path in sorted(PLATFORMS.glob("*.md")):
            text = path.read_text()
            repo = text.split("| Repository", 1)[1].split("Faire/", 1)[1].split("`")[0]
            prefix = text.split("| S3 run prefix", 1)[1].split("`")[1]
            with self.subTest(platform=path.name):
                with tempfile.TemporaryDirectory() as tmp:
                    result = run_main(
                        (
                            "init", "--repo", repo, "--pr", "7", "--sha", SHA,
                            "--run-dir", tmp + "/r", "--no-upload",
                        ),
                        {ALT_ID_VAR: "r1"},
                    )  # fmt: skip
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(
                    json.loads(result.stdout)["run_prefix"],
                    prefix.replace("<PR>", "7").replace("<run_id>", "r1"),
                )


class FetchTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.host_root = Path(tempfile.mkdtemp())
        for repo in ("android", "frontend", "shared-eng"):
            make_checkout(cls.host_root / repo, f"https://github.com/Faire/{repo}.git")

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.host_root)

    def setUp(self):
        self.run_id = f"setup-run-fetch-{os.getpid()}"
        self.run_dir = Path(tempfile.gettempdir()) / f"agentic-testing-{self.run_id}"
        self.addCleanup(shutil.rmtree, self.run_dir, ignore_errors=True)
        self.downloads = []
        self.locator = f"{BUCKET}/android-PR_42/{self.run_id}/run.json"

    def write_run_json(self, prefix, locator=None):
        self.run_dir.mkdir(parents=True, exist_ok=True)
        context = {
            "run_id": self.run_id,
            "repository": "Faire/android",
            "source_branch": "feature/test",
            "source_sha": SHA,
            "run_type": "feature",
            "run_context_uri": locator or f"{prefix}/run.json",
            "run_prefix": prefix,
        }
        (self.run_dir / "run.json").write_text(json.dumps(context))

    def run_main(self, *argv, env=None, error=None):
        if env is None:
            env = {RUN_ID_VAR: self.run_id, ROOT_VAR: str(self.host_root)}
        env = {**env, "PATH": os.environ.get("PATH", "")}
        handoff = mock.Mock()

        def download(uri, local, sha):
            if error:
                raise error
            self.downloads.append(uri)
            if uri.endswith("/run.json"):
                self.write_run_json(uri.removesuffix("/run.json"), uri)

        handoff.download.side_effect = download
        with (
            mock.patch.dict(os.environ, env, clear=True),
            mock.patch.object(setup_run, "load_handoff", return_value=handoff),
            mock.patch.object(setup_run, "backend_commit", return_value=BACKEND),
            redirect_stdout(io.StringIO()) as out,
            redirect_stderr(io.StringIO()) as err,
        ):
            code = setup_run.main(["fetch", "--locator", self.locator, *argv])
        return code, out.getvalue(), err.getvalue()

    def test_downloads_run_json_from_the_supplied_locator_when_missing(self):
        code, out, _ = self.run_main()
        self.assertEqual(code, 0)
        self.assertEqual(self.downloads, [self.locator])
        self.assertEqual(out.strip(), str(self.run_dir / "run.json"))

    def test_this_hosts_copy_points_at_this_hosts_checkouts(self):
        prefix = f"{BUCKET}/android-PR_42/{self.run_id}"
        self.write_run_json(prefix)
        path = self.run_dir / "run.json"
        context = {**json.loads(path.read_text()), "workspace_root": "/coordinator"}
        path.write_text(json.dumps(context))
        code, _, err = self.run_main()
        self.assertEqual(code, 0, err)
        self.assertEqual(
            json.loads(path.read_text())["workspace_root"], str(self.host_root)
        )

    def test_a_host_without_the_runs_checkout_is_blocked(self):
        empty = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, empty)
        make_checkout(empty / "shared-eng", "https://github.com/Faire/shared-eng.git")
        code, out, err = self.run_main(
            env={RUN_ID_VAR: self.run_id, ROOT_VAR: str(empty)}
        )
        self.assertEqual((code, out), (1, ""))
        self.assertIn("android is not the root of a git checkout", err)

    def test_a_local_run_json_is_not_downloaded_again(self):
        self.write_run_json(f"{BUCKET}/android-PR_42/{self.run_id}")
        code, out, _ = self.run_main()
        self.assertEqual(code, 0)
        self.assertEqual(self.downloads, [])
        self.assertEqual(out.strip(), str(self.run_dir / "run.json"))

    def test_named_artifacts_come_from_the_run_prefix_in_run_json(self):
        self.locator = "s3://b/custom/r/run.json"
        self.write_run_json("s3://b/custom/r")
        code, out, _ = self.run_main("test_plan.json", "plan/pr_context.json")
        self.assertEqual(code, 0)
        self.assertEqual(
            self.downloads,
            ["s3://b/custom/r/test_plan.json", "s3://b/custom/r/plan/pr_context.json"],
        )
        self.assertEqual(
            out.split(),
            [
                str(self.run_dir / n)
                for n in ("run.json", "test_plan.json", "plan/pr_context.json")
            ],
        )

    def test_an_artifact_already_local_is_skipped(self):
        self.locator = "s3://b/custom/r/run.json"
        self.write_run_json("s3://b/custom/r")
        (self.run_dir / "test_plan.json").write_text("{}")
        self.run_main("test_plan.json")
        self.assertEqual(self.downloads, [])

    def test_run_id_must_come_from_run_id(self):
        code, out, err = self.run_main(env={ALT_ID_VAR: "other"})
        self.assertEqual(code, 1)
        self.assertEqual(out, "")
        self.assertIn(f"{RUN_ID_VAR} is missing", err)

    def test_paths_outside_the_run_prefix_are_rejected(self):
        for name in ("/etc/passwd", "../x"):
            with self.subTest(name=name):
                code, out, _ = self.run_main(name)
                self.assertEqual((code, out), (1, ""))

    def test_a_failed_download_fails_with_empty_stdout(self):
        code, out, err = self.run_main(error=SystemExit("handoff: no credentials"))
        self.assertEqual((code, out), (1, ""))
        self.assertIn("downloading", err)

    def test_run_json_with_subject_commits_and_feature_validates(self):
        prefix = f"{BUCKET}/frontend/{self.run_id}"
        self.locator = f"{prefix}/run.json"
        self.write_run_json(prefix)
        path = self.run_dir / "run.json"
        context = json.loads(path.read_text())
        context.update(
            {
                "subject": "feature-quick-reorder",
                "commits": [{"sha": SHA}],
                "feature": FEATURE,
            }
        )
        path.write_text(json.dumps(context))
        code, _, err = self.run_main()
        self.assertEqual(code, 0, err)

    def update_run_json(self, fields):
        prefix = f"{BUCKET}/frontend/{self.run_id}"
        self.locator = f"{prefix}/run.json"
        self.write_run_json(prefix)
        path = self.run_dir / "run.json"
        context = {**json.loads(path.read_text()), **fields}
        path.write_text(json.dumps({k: v for k, v in context.items() if v is not None}))

    def test_each_run_type_validates_with_the_fields_it_requires(self):
        cases = {
            "pr": {"run_type": "PR", "PR": "42", "PR_HEAD_SHA": SHA, "subject": "42"},
            "branch": {"run_type": "PR", "subject": "branch-feature-test"},
            "feature": {"subject": "feature-quick-reorder", "feature": FEATURE},
            "branch run from an older Setup": {},
        }
        for name, fields in cases.items():
            with self.subTest(run=name):
                self.update_run_json(fields)
                code, _, err = self.run_main()
                self.assertEqual(code, 0, err)

    def test_run_json_must_carry_what_its_run_type_requires(self):
        pr = {"run_type": "PR", "PR": "42", "PR_HEAD_SHA": SHA}
        feature_run = {"subject": "feature-quick-reorder"}
        cases = (
            ({"run_type": None}, "invalid run_type"),
            ({"run_type": "branch"}, "invalid run_type"),
            ({**pr, "PR": None}, "invalid PR"),
            ({**pr, "PR": "4x"}, "invalid PR"),
            ({**pr, "PR_HEAD_SHA": None}, "PR_HEAD_SHA does not match"),
            ({**pr, "feature": FEATURE}, "must not have a feature object"),
            ({**pr, "subject": "branch-feature-test"}, "subject does not match"),
            ({"run_type": "PR", "PR": "42"}, "PR_HEAD_SHA does not match"),
            ({"run_type": "PR", "PR_HEAD_SHA": SHA}, "invalid PR"),
            ({"run_type": "PR"}, "needs a PR number or a branch subject"),
            ({"run_type": "PR", "subject": "branch-main"}, "subject does not match"),
            ({"run_type": "PR", "subject": "feature-test"}, "subject does not match"),
            ({"PR": "42"}, "must not have PR compatibility fields"),
            (feature_run, "needs a feature object"),
            (
                {**feature_run, "feature": {**FEATURE, "setting_names": []}},
                "setting_names",
            ),
            (
                {**feature_run, "feature": {**FEATURE, "feature_name": " "}},
                "feature_name",
            ),
            (
                {
                    **feature_run,
                    "feature": {
                        k: v for k, v in FEATURE.items() if k != "setting_names"
                    },
                },
                "setting_names",
            ),
            ({**feature_run, "feature": {**FEATURE, "slug": "other"}}, "what Setup"),
            (
                {**feature_run, "feature": {**FEATURE, "repos": ["frontend"]}},
                "what Setup",
            ),
            (
                {**feature_run, "feature": {**FEATURE, "notion_doc": "true"}},
                "notion_doc",
            ),
            ({**feature_run, "feature": {**FEATURE, "test_count": 5}}, "test_count"),
        )
        for fields, message in cases:
            with self.subTest(fields=fields):
                self.update_run_json(fields)
                code, out, err = self.run_main()
                self.assertEqual((code, out), (1, ""))
                self.assertIn(message, err)

    def test_run_json_with_inconsistent_new_fields_is_rejected(self):
        prefix = f"{BUCKET}/frontend/{self.run_id}"
        self.locator = f"{prefix}/run.json"
        broken = (
            {"subject": "42"},
            {"subject": "feature-x", "commits": []},
            {"commits": [{"sha": "b" * 40}]},
            {"commits": [{"sha": "nope"}]},
            {"subject": "feature-x", "feature": {"slug": "y"}},
            {"feature": "x"},
            {"timeouts_minutes": {}},
            {"timeouts_minutes": {"plan": 0}},
            {"timeouts_minutes": None},
            {"critique_apply": "false"},
            {"critique_apply": None},
        )
        for fields in broken:
            with self.subTest(fields=fields):
                self.write_run_json(prefix)
                path = self.run_dir / "run.json"
                context = json.loads(path.read_text())
                context.update(fields)
                path.write_text(json.dumps(context))
                code, out, _ = self.run_main()
                self.assertEqual((code, out), (1, ""))

    def test_pr_and_feature_run_json_with_time_limits_validate(self):
        prefix = f"{BUCKET}/frontend/{self.run_id}"
        self.locator = f"{prefix}/run.json"
        cases = {
            "pr": {"run_type": "PR", "PR": "42", "PR_HEAD_SHA": SHA, "subject": "42"},
            "feature": {"subject": "feature-quick-reorder", "feature": FEATURE},
        }
        for name, fields in cases.items():
            with self.subTest(run=name):
                self.write_run_json(prefix)
                path = self.run_dir / "run.json"
                context = json.loads(path.read_text())
                context.update(
                    {
                        **fields,
                        "timeouts_minutes": {"execute": 500},
                        "critique_apply": True,
                    }
                )
                path.write_text(json.dumps(context))
                code, _, err = self.run_main()
                self.assertEqual(code, 0, err)

    def test_run_json_must_match_the_supplied_run_id_and_locator(self):
        self.write_run_json(
            f"{BUCKET}/android-PR_42/{self.run_id}",
            "s3://b/another/run.json",
        )
        code, out, err = self.run_main()
        self.assertEqual((code, out), (1, ""))
        self.assertIn("locator does not match", err)


if __name__ == "__main__":
    unittest.main()
