#!/usr/bin/env python3
import json
import os
import socket
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

SCRIPTS = Path(__file__).resolve().parents[1] / "scripts"
sys.path.insert(0, str(SCRIPTS))
import setup_web  # noqa: E402

SCRIPT = SCRIPTS / "build_web.py"
SHA = "a" * 40


def write_executable(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text)
    path.chmod(0o755)


def write_project(checkout, root, document):
    directory = checkout / root
    directory.mkdir(parents=True)
    (directory / "project.json").write_text(json.dumps(document))


DEV_YARN_STUB = """#!{python}
import http.server, os, sys
from pathlib import Path

state = Path(os.environ["FAKE_STATE"])
shown = sys.argv[1:4] == ["nx", "show", "projects"]
with (state / "events.log").open("a") as events:
    events.write("yarn " + " ".join(sys.argv[1:4] if shown else sys.argv[1:]) + "\\n")
if shown:
    if os.environ.get("FAKE_NX_FAILS"):
        print(os.environ["FAKE_NX_FAILS"], file=sys.stderr, flush=True)
        sys.exit(1)
    print(os.environ.get("FAKE_AFFECTED", '["retailer", "visitor", "libs-core"]'))
    sys.exit(0)
if sys.argv[1:2] == ["install"]:
    if os.environ.get("FAKE_YARN_FAILS"):
        print(os.environ["FAKE_YARN_FAILS"], flush=True)
        sys.exit(1)
    sys.exit(0)
if os.environ.get("FAKE_DEV_FAILS"):
    print(os.environ["FAKE_DEV_FAILS"], flush=True)
    sys.exit(1)
names = [arg for arg in sys.argv[2:] if not arg.startswith("--")]
print("Routing between", flush=True)
for name in names:
    print(f" - {{name}} (port 3100)", flush=True)
for _ in names:
    print("\\u2713 Ready", flush=True)


class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        with (state / "requests.log").open("a") as requests:
            requests.write(self.path + "\\n")
        self.send_response(200)
        self.end_headers()

    def log_message(self, *args):
        pass


http.server.HTTPServer(("127.0.0.1", int(os.environ["FAKE_PORT"])), Handler).serve_forever()
"""
PR_FILE = "packages/retailer/retailer/src/page.tsx"
COMPILE_ERROR = (
    f"Failed to compile.\n./{PR_FILE}\nModule not found: Can't resolve './missing'\n"
)
DEV_START = "yarn dev retailer visitor --noPortal"
INSTALL = "yarn install --immutable"
AFFECTED = "yarn nx show projects"


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


class DevCheckTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.checkout = self.root / "checkout"
        self.state = self.root / "state"
        self.bin = self.root / "bin"
        self.state.mkdir()
        self.port = free_port()
        write_executable(self.bin / "yarn", DEV_YARN_STUB.format(python=sys.executable))
        for name, group in (
            ("retailer", "marketplace"),
            ("visitor", "marketplace"),
            ("hive-portal", "portal"),
        ):
            root = f"packages/{name}/{name}"
            write_project(self.checkout, root, {"name": name})
            (self.checkout / root / "hive.config.ts").write_text(
                f'export default {{ group: "{group}" }};'
            )
        self.env = {
            "PATH": f"{self.bin}{os.pathsep}{os.environ['PATH']}",
            "HOME": str(self.root / "home"),
            "FAKE_STATE": str(self.state),
            "FAKE_PORT": str(self.port),
        }
        self.init_repo()

    def init_repo(self):
        self.git("init", "-q", "-b", "main")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "base")
        self.git("branch", "base")

    def git(self, *command):
        identity = {
            "GIT_AUTHOR_NAME": "t",
            "GIT_AUTHOR_EMAIL": "t@example.com",
            "GIT_COMMITTER_NAME": "t",
            "GIT_COMMITTER_EMAIL": "t@example.com",
        }
        subprocess.run(
            ["git", "-c", "commit.gpgsign=false", *command],
            cwd=self.checkout,
            check=True,
            capture_output=True,
            env={**os.environ, **identity},
        )

    def commit_pr_change(self):
        changed = self.checkout / PR_FILE
        changed.parent.mkdir(parents=True)
        changed.write_text("export const page = 2;")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "the pr")

    def check(self, *extra, **env):
        return subprocess.run(
            [
                sys.executable,
                str(SCRIPT),
                SHA,
                "--log",
                str(self.root / "build.log"),
                "--port",
                str(self.port),
                *([] if "--base" in extra else ["--base", "base"]),
                *extra,
            ],
            cwd=self.checkout,
            capture_output=True,
            text=True,
            env={**self.env, **env},
        )

    def events(self):
        path = self.state / "events.log"
        return path.read_text().splitlines() if path.exists() else []

    def listening(self):
        try:
            with socket.create_connection(("127.0.0.1", self.port), timeout=1):
                return True
        except OSError:
            return False

    def test_a_server_that_starts_passes_and_is_stopped_again(self):
        result = self.check()

        self.assertEqual(0, result.returncode, result.stderr)
        outcome = json.loads(result.stdout)
        self.assertEqual("passed", outcome["status"])
        self.assertEqual(SHA, outcome["sha"])
        self.assertEqual(["retailer", "visitor"], outcome["projects"])
        self.assertIsNone(outcome["blocked_reason"])
        self.assertIsNone(outcome["cause"])
        self.assertEqual([], outcome["repairs"])
        self.assertEqual(["retailer", "visitor"], outcome["affected"])
        self.assertEqual(["/__faire-devtools/status"], list(outcome["warmed"]))
        self.assertEqual([INSTALL, AFFECTED, DEV_START], self.events())
        deadline = time.time() + 5
        while time.time() < deadline and self.listening():
            time.sleep(0.2)
        self.assertFalse(self.listening())

    def test_only_the_affected_apps_are_started(self):
        result = self.check(FAKE_AFFECTED='["visitor", "libs-core", "cms"]')

        self.assertEqual(0, result.returncode, result.stderr)
        outcome = json.loads(result.stdout)
        self.assertEqual("passed", outcome["status"])
        self.assertEqual(["visitor"], outcome["affected"])
        self.assertEqual(["visitor"], outcome["projects"])
        self.assertEqual(
            [INSTALL, AFFECTED, "yarn dev visitor --noPortal"], self.events()
        )

    def test_a_change_that_affects_no_served_app_starts_nothing_and_passes(self):
        result = self.check(FAKE_AFFECTED='["libs-core", "hive-portal"]')

        self.assertEqual(0, result.returncode, result.stderr)
        outcome = json.loads(result.stdout)
        self.assertEqual("passed", outcome["status"])
        self.assertEqual([], outcome["projects"])
        self.assertEqual([], outcome["affected"])
        self.assertIn("No marketplace app", outcome["note"])
        self.assertIsNone(outcome["blocked_reason"])
        self.assertEqual([INSTALL, AFFECTED], self.events())
        self.assertFalse(self.listening())

    def test_affected_apps_that_cannot_be_listed_block_the_build(self):
        result = self.check(FAKE_NX_FAILS="NX Failed to build the project graph")

        self.assertEqual(1, result.returncode)
        outcome = json.loads(result.stdout)
        self.assertEqual("blocked", outcome["status"])
        self.assertEqual("unknown", outcome["cause"])
        self.assertIn("project graph", outcome["blocked_reason"])
        self.assertEqual([INSTALL, AFFECTED], self.events())

    def test_a_base_with_no_merge_base_blocks_the_build(self):
        result = self.check("--base", "no-such-ref")

        self.assertEqual(1, result.returncode)
        outcome = json.loads(result.stdout)
        self.assertEqual("blocked", outcome["status"])
        self.assertIn("merge base", outcome["blocked_reason"])
        self.assertEqual([INSTALL], self.events())

    def test_stdout_is_only_the_return_json(self):
        result = self.check()

        self.assertEqual(1, len(result.stdout.strip().splitlines()))
        self.assertIn("serving:", result.stderr)

    def test_an_error_in_a_file_the_pr_changed_blocks_with_the_evidence(self):
        self.commit_pr_change()

        result = self.check(FAKE_DEV_FAILS=COMPILE_ERROR)

        self.assertEqual(1, result.returncode)
        outcome = json.loads(result.stdout)
        self.assertEqual("blocked", outcome["status"])
        self.assertEqual("pr", outcome["cause"])
        self.assertEqual([PR_FILE], outcome["files"])
        self.assertIn("Module not found", outcome["excerpt"])
        self.assertTrue(outcome["blocked_reason"])
        self.assertEqual([], outcome["repairs"])
        self.assertEqual([INSTALL, AFFECTED, DEV_START], self.events())

    def test_a_machine_failure_is_retried_once_and_reported_when_it_persists(self):
        result = self.check(
            FAKE_DEV_FAILS="Error: listen EADDRINUSE: address already in use :::3000"
        )

        self.assertEqual(1, result.returncode)
        outcome = json.loads(result.stdout)
        self.assertEqual("blocked", outcome["status"])
        self.assertEqual("environment", outcome["cause"])
        self.assertNotIn("files", outcome)
        self.assertEqual(2, self.events().count(DEV_START))

    def test_a_lockfile_the_install_cannot_keep_is_the_prs(self):
        lockfile = "YN0028: The lockfile would have been modified by this install"

        result = self.check(FAKE_YARN_FAILS=lockfile)

        self.assertEqual(1, result.returncode)
        outcome = json.loads(result.stdout)
        self.assertEqual("blocked", outcome["status"])
        self.assertEqual("pr", outcome["cause"])
        self.assertIn("install --immutable failed", outcome["blocked_reason"])
        self.assertEqual([INSTALL], self.events())

    def test_an_install_failure_with_no_known_cause_is_unknown(self):
        result = self.check(FAKE_YARN_FAILS="YN0000: something broke")

        outcome = json.loads(result.stdout)
        self.assertEqual("blocked", outcome["status"])
        self.assertEqual("unknown", outcome["cause"])
        self.assertEqual([INSTALL], self.events())

    def install_with(self, answers):
        log = self.root / "install.log"
        remaining = list(answers)

        def fake_install(command, env, destination):
            code, tail = remaining.pop(0)
            if code:
                with destination.open("a") as sink:
                    sink.write("getaddrinfo ENOTFOUND registry.yarnpkg.com\n")
            return code, tail

        with (
            mock.patch.object(setup_web.time, "sleep") as sleep,
            mock.patch.object(setup_web, "run_logged", side_effect=fake_install) as run,
        ):
            failed = setup_web.install_dependencies(log, attempts=2)
        return failed, run.call_count, sleep

    def test_a_network_failure_on_install_is_retried_once(self):
        failed, calls, sleep = self.install_with([(1, "ENOTFOUND"), (0, "")])

        self.assertIsNone(failed)
        self.assertEqual(2, calls)
        sleep.assert_called_once_with(setup_web.NETWORK_BACKOFF_SECONDS)

    def test_a_network_failure_that_persists_is_the_machines(self):
        failed, calls, _ = self.install_with([(1, "ENOTFOUND"), (1, "ENOTFOUND")])

        self.assertEqual(setup_web.ENVIRONMENT, failed[0])
        self.assertEqual(2, calls)


if __name__ == "__main__":
    unittest.main()
