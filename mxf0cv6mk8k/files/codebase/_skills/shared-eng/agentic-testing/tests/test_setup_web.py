#!/usr/bin/env python3
import argparse
import json
import os
import signal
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

SCRIPT = SCRIPTS / "setup_web.py"

SERVER = """#!{python}
import http.server, json, os, subprocess, sys, time
from pathlib import Path

state = Path(os.environ["FAKE_STATE"])
watched = (
    "NEXTJS_APPLICATION", "BUILDER_IO_API_KEY", "BACKEND_URL", "HOSTNAME",
    "NEXT_SERVER_ACTIONS_ENCRYPTION_KEY", "PORT", "NODE_ENV", "ENVIRONMENT",
    "LOCAL_PROD", "OPTIMIZED", "DISABLE_HOT_RELOADING", "NODE_ARGS",
)
with (state / "{name}_calls").open("a") as log:
    log.write(json.dumps({{
        "argv": sys.argv[1:],
        "cwd": os.getcwd(),
        "env": {{key: os.environ.get(key) for key in watched}},
    }}) + "\\n")
{prelude}
class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        with (state / "requests").open("a") as requests:
            requests.write(self.path + "\\n")
        if self.path == os.environ.get("FAKE_EXIT_ON"):
            code = os.environ.get("FAKE_EXIT_CODE", "1")
            print("retailer exited with code " + code, flush=True)
        broken = os.environ.get("FAKE_BAD_ROUTE")
        status = 500 if broken and self.path.startswith(broken) else None
        self.send_response(status or int(os.environ.get("FAKE_STATUS", "200")))
        self.end_headers()

    def log_message(self, *args):
        pass

http.server.HTTPServer(("127.0.0.1", int(os.environ["{port_variable}"])), Handler).serve_forever()
"""

YARN_PRELUDE = """
if os.environ.get("FAKE_CRASH"):
    print("retailer exited with code 1", flush=True)
args = [a for a in sys.argv[2:] if a != "--noPortal"]
print("Routing between", flush=True)
for name in args:
    print(f" - {name} (port 3100)", flush=True)
listening = int(os.environ.get("FAKE_LISTENING_APPS", "0"))
for index, _ in enumerate(args):
    if index < len(args) - listening:
        print("\\u2713 Ready", flush=True)
    else:
        print("Listening at http://localhost:3100/", flush=True)
if os.environ.get("FAKE_STARTUP_LOG"):
    print(os.environ["FAKE_STARTUP_LOG"], flush=True)
"""

RETRY_PRELUDE = (
    """
if sys.argv[1:2] == ["install"]:
    if os.environ.get("FAKE_INSTALL_FAILS"):
        print(os.environ["FAKE_INSTALL_FAILS"], flush=True)
        sys.exit(1)
    print("install done", flush=True)
    sys.exit(0)
calls = [json.loads(line)["argv"] for line in (state / "yarn_calls").read_text().splitlines()]
attempt = sum(1 for argv in calls if argv[:1] != ["install"])
failure = os.environ.get("FAKE_FAIL_ALWAYS") or (
    os.environ.get("FAKE_FIRST_LOG") if attempt == 1 else None
)
if failure:
    if os.environ.get("FAKE_LISTENER") and attempt == 1:
        listener = subprocess.Popen(
            [
                sys.executable,
                "-c",
                "import os, socket, time\\n"
                "s = socket.socket()\\n"
                "s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)\\n"
                "s.bind(('127.0.0.1', int(os.environ['FAKE_PORT'])))\\n"
                "s.listen()\\n"
                "time.sleep(60)",
            ],
            start_new_session=True,
        )
        (state / "listener.pid").write_text(str(listener.pid))
        time.sleep(0.5)
    print(failure, flush=True)
    sys.exit(1)
"""
    + YARN_PRELUDE
)


def write_executable(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text)
    path.chmod(0o755)


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def write_project(root, path, name, hive=True, group="marketplace"):
    directory = root / path
    directory.mkdir(parents=True)
    (directory / "project.json").write_text(json.dumps({"name": name}))
    if hive:
        (directory / "hive.config.ts").write_text(
            f'export default {{ group: "{group}" }};'
        )


def project(name, root=None):
    return {"name": name, "root": root or f"packages/{name}/{name}"}


class ResolveProjectTests(unittest.TestCase):
    def names(self, *names):
        return [project(name) for name in names]

    def test_an_exact_nx_name_wins(self):
        found = setup_web.resolve_project(
            "brand-portal", self.names("brand-portal", "retailer")
        )

        self.assertEqual("brand-portal", found["name"])

    def test_the_legacy_brand_name_maps_to_brand_portal(self):
        found = setup_web.resolve_project(
            "brand", self.names("brand-portal", "brand-onboarding", "retailer")
        )

        self.assertEqual("brand-portal", found["name"])

    def test_a_project_root_and_case_are_accepted(self):
        candidates = self.names("visitor", "retailer")

        self.assertEqual(
            "visitor",
            setup_web.resolve_project("frontend/packages/visitor/visitor", candidates)[
                "name"
            ],
        )
        self.assertEqual(
            "retailer", setup_web.resolve_project("Retailer", candidates)["name"]
        )

    def test_a_sole_candidate_is_the_build_whatever_the_name(self):
        found = setup_web.resolve_project("checkout-app", self.names("brand-portal"))

        self.assertEqual("brand-portal", found["name"])

    def test_several_candidates_and_an_unknown_name_do_not_guess(self):
        candidates = self.names("brand-portal", "retailer")

        self.assertIsNone(setup_web.resolve_project("checkout-app", candidates))
        self.assertIsNone(
            setup_web.resolve_project("bran", self.names("brand-portal", "brand-x"))
        )

    def test_hive_projects_skip_the_portal_and_projects_without_a_hive_config(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_project(root, "packages/retailer/retailer", "retailer")
            write_project(root, "packages/internal-apps/hive-portal", "hive-portal")
            write_project(root, "packages/help/help-center", "help-center", hive=False)

            found = setup_web.hive_projects(root)

        self.assertEqual(
            [
                {
                    "name": "retailer",
                    "root": "packages/retailer/retailer",
                    "group": "marketplace",
                }
            ],
            found,
        )

    def test_the_entry_route_falls_back_to_the_root(self):
        self.assertEqual("/", setup_web.entry_route(""))
        self.assertEqual("/", setup_web.entry_route("/orders/${ORDER_TOKEN}"))
        self.assertEqual("/brand/orders", setup_web.entry_route("brand/orders"))
        self.assertEqual("/brand/orders", setup_web.entry_route("/brand/orders"))


PR_FILE = "packages/retailer/retailer/src/page.tsx"
OTHER_FILE = "packages/retailer/retailer/src/untouched.tsx"
CHANGED = frozenset({PR_FILE, "packages/core/slate/src/Button.tsx"})
COMPILE_ERROR = (
    "Failed to compile.\n"
    f"./{PR_FILE}\n"
    "Module not found: Can't resolve './missing'\n"
)
BARE_IMPORT_ERROR = (
    "Failed to compile.\n"
    f"./{PR_FILE}\n"
    "Module not found: Can't resolve 'left-pad'\n"
)
PORT_ERROR = "Error: listen EADDRINUSE: address already in use :::3000"
MEMORY_ERROR = (
    "FATAL ERROR: Reached heap limit Allocation failed - JavaScript heap out of memory"
)
CACHE_ERROR = (
    "Error: ENOENT: no such file or directory, open 'x/.next/cache/webpack/0.pack'"
)
NETWORK_ERROR = "Error: getaddrinfo ENOTFOUND registry.yarnpkg.com"
WATCH_ERROR = "Error: ENOENT: no such file or directory, watch '/repo/static/js'"


class DiagnoseTests(unittest.TestCase):
    def diagnose(self, text, changed=CHANGED, repaired=()):
        return setup_web.diagnose(text, changed, repaired)

    def test_an_error_in_a_file_the_pr_changed_is_the_prs(self):
        found = self.diagnose(COMPILE_ERROR)

        self.assertEqual(setup_web.PR, found.cause)
        self.assertEqual((PR_FILE,), found.files)
        self.assertEqual((), found.repairs)
        self.assertIn("Module not found", found.excerpt)

    def test_an_error_in_a_file_the_pr_left_alone_is_unknown(self):
        found = self.diagnose(COMPILE_ERROR.replace(PR_FILE, OTHER_FILE))

        self.assertEqual(setup_web.UNKNOWN, found.cause)
        self.assertEqual((), found.files)
        self.assertEqual((), found.repairs)
        self.assertEqual("", found.excerpt)

    def test_a_changed_file_far_from_any_error_is_not_blamed(self):
        banner = f"watching {PR_FILE}\n" + "ready\n" * 30 + "Error: something odd\n"

        self.assertEqual(setup_web.UNKNOWN, self.diagnose(banner).cause)

    def test_an_optional_dependency_warning_is_not_a_missing_install(self):
        warning = (
            "brand-portal:   ⚠ Module not found: Can't resolve 'bufferutil' "
            "in '/repo/node_modules/ws/lib'\n"
        )

        found = self.diagnose(warning)

        self.assertEqual(setup_web.UNKNOWN, found.cause)
        self.assertEqual((), found.repairs)

    def test_each_machine_signal_names_its_repair(self):
        for text, repair in (
            (PORT_ERROR, "port"),
            (CACHE_ERROR, "cache"),
            (NETWORK_ERROR, "network"),
            ("Error: Cannot find module 'left-pad'", "install"),
            (WATCH_ERROR, "path"),
        ):
            with self.subTest(repair=repair):
                found = self.diagnose(text)

                self.assertEqual(setup_web.ENVIRONMENT, found.cause)
                self.assertEqual((repair,), found.repairs)

    def test_a_missing_watch_beside_a_changed_file_is_the_prs(self):
        text = f"{WATCH_ERROR}\n    at Server.<anonymous> (/repo/{PR_FILE}:93:8)\n"

        found = self.diagnose(text)

        self.assertEqual(setup_web.PR, found.cause)
        self.assertEqual((PR_FILE,), found.files)

    def test_running_out_of_memory_is_the_machines_and_has_no_repair(self):
        for text in (MEMORY_ERROR, "retailer exited with code 137"):
            with self.subTest(text=text):
                found = self.diagnose(text)

                self.assertEqual(setup_web.ENVIRONMENT, found.cause)
                self.assertEqual((), found.repairs)

    def test_repairs_run_in_a_fixed_order_and_only_once(self):
        text = "\n".join([MEMORY_ERROR, NETWORK_ERROR, PORT_ERROR])

        self.assertEqual(("port", "network"), self.diagnose(text).repairs)
        self.assertEqual(("network",), self.diagnose(text, repaired=("port",)).repairs)

    def test_a_firm_machine_signal_outranks_a_changed_file_in_the_same_log(self):
        for signal_text in (PORT_ERROR, MEMORY_ERROR, CACHE_ERROR):
            with self.subTest(signal=signal_text):
                found = self.diagnose(COMPILE_ERROR + signal_text)

                self.assertEqual(setup_web.ENVIRONMENT, found.cause)
                self.assertEqual((), found.files)

    def test_a_dependency_error_is_the_machines_until_the_install_ran(self):
        before = self.diagnose(BARE_IMPORT_ERROR)
        after = self.diagnose(BARE_IMPORT_ERROR, repaired=("install",))

        self.assertEqual(setup_web.ENVIRONMENT, before.cause)
        self.assertEqual(("install",), before.repairs)
        self.assertEqual(setup_web.PR, after.cause)
        self.assertEqual((PR_FILE,), after.files)

    def test_a_relative_import_is_not_a_dependency_problem(self):
        self.assertEqual(setup_web.PR, self.diagnose(COMPILE_ERROR).cause)

    def test_a_soft_machine_signal_next_to_a_changed_file_goes_to_the_pr(self):
        found = self.diagnose(COMPILE_ERROR + NETWORK_ERROR)

        self.assertEqual(setup_web.PR, found.cause)
        self.assertEqual((), found.repairs)

    def test_without_the_pr_file_list_nothing_is_blamed_on_the_pr(self):
        found = self.diagnose(COMPILE_ERROR, changed=frozenset())

        self.assertEqual(setup_web.UNKNOWN, found.cause)

    def test_a_log_with_no_error_is_unknown(self):
        self.assertEqual(setup_web.UNKNOWN, self.diagnose("all quiet\n").cause)

    def test_only_the_end_of_a_long_log_is_read(self):
        log = PORT_ERROR + "\n" + "fine\n" * (setup_web.LOG_WINDOW_LINES + 5)

        self.assertEqual(setup_web.UNKNOWN, self.diagnose(log).cause)

    def test_the_excerpt_is_bounded(self):
        error = "Error: boom\n" + f"./{PR_FILE}\n" * 500

        self.assertLessEqual(len(self.diagnose(error).excerpt), setup_web.EXCERPT_CHARS)

    def test_warm_routes_drop_the_entry_route_and_repeats(self):
        self.assertEqual(
            ["/a", "/b"],
            setup_web.parse_routes("/a, b ,/a,/,/b\n/", "/"),
        )
        self.assertEqual(["/"], setup_web.parse_routes("/,/orders", "/orders"))
        self.assertEqual([], setup_web.parse_routes("", "/"))

    def test_repairing_the_network_only_waits(self):
        with mock.patch.object(setup_web.time, "sleep") as sleep:
            applied = setup_web.apply_repairs(["network"], argparse.Namespace(), 0)

        sleep.assert_called_once_with(setup_web.NETWORK_BACKOFF_SECONDS)
        self.assertEqual(["network"], [item["repair"] for item in applied])


class SetupWebTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.checkout = self.root / "checkout"
        self.state = self.root / "state"
        self.bin = self.root / "bin"
        for directory in (self.checkout, self.state):
            directory.mkdir()
        self.port = free_port()
        write_executable(
            self.bin / "yarn",
            SERVER.format(
                python=sys.executable,
                name="yarn",
                prelude=YARN_PRELUDE,
                port_variable="FAKE_PORT",
            ),
        )
        self.env = {
            "PATH": f"{self.bin}{os.pathsep}{os.environ['PATH']}",
            "HOME": str(self.root / "home"),
            "FAKE_STATE": str(self.state),
            "FAKE_PORT": str(self.port),
        }
        self.pids = []
        self.addCleanup(self.stop_servers)

    def stop_servers(self):
        for pid in self.pids:
            try:
                os.killpg(pid, signal.SIGKILL)
            except (ProcessLookupError, PermissionError):
                pass

    def group_apps(self):
        return ",".join(app["name"] for app in setup_web.served_projects(self.checkout))

    def start(self, *args, **env):
        apps = [] if "--apps" in args else ["--apps", self.group_apps()]
        result = subprocess.run(
            [
                sys.executable,
                str(SCRIPT),
                "start",
                *apps,
                "--port",
                str(self.port),
                "--timeout",
                "30",
                "--log",
                str(self.root / "server.log"),
                "--warm",
                "",
                *args,
            ],
            cwd=self.checkout,
            capture_output=True,
            text=True,
            env={**self.env, **env},
        )
        outcome = json.loads(result.stdout.strip().splitlines()[-1])
        if outcome.get("pid"):
            self.pids.append(outcome["pid"])
        return result, outcome

    def calls(self, name):
        path = self.state / f"{name}_calls"
        lines = path.read_text().splitlines() if path.exists() else []
        return [json.loads(line) for line in lines]

    def commands(self, name):
        return [" ".join(call["argv"]) for call in self.calls(name)]

    def write_hive_app(self, path, name, group="marketplace"):
        write_project(self.checkout, path, name, group=group)

    def test_dev_serves_only_the_named_apps(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.write_hive_app("packages/signup/signup", "signup")
        self.write_hive_app("packages/visitor/visitor", "visitor")

        result, outcome = self.start("--apps", "visitor, signup,visitor")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(outcome["ready"])
        self.assertEqual(f"http://localhost:{self.port}", outcome["server_url"])
        self.assertEqual(["visitor", "signup"], outcome["projects"])
        self.assertEqual(["dev visitor signup --noPortal"], self.commands("yarn"))

    def test_an_app_agentic_testing_does_not_serve_is_not_started(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.write_hive_app("packages/visitor/visitor", "visitor")
        self.write_hive_app("packages/dev-portal/cms", "cms", group="cms")
        self.write_hive_app(
            "packages/design/prototype-playground",
            "prototype-playground",
            group="prototype-playground",
        )

        for named in ("cms", "prototype-playground"):
            result, outcome = self.start("--apps", f"retailer,{named}")

            self.assertEqual(1, result.returncode)
            self.assertFalse(outcome["ready"])
            self.assertIn(
                "is not an app in the Hive group 'marketplace'", outcome["reason"]
            )
            self.assertIn("retailer, visitor", outcome["reason"])
        self.assertEqual([], self.commands("yarn"))

    def test_an_app_name_is_matched_exactly_never_by_prefix_or_as_the_only_app(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.write_hive_app("packages/visitor/visitor", "visitor")

        _, prefixed = self.start("--apps", "retailer-onboarding")
        self.assertFalse(prefixed["ready"])
        self.assertIn("is not an app in the Hive group", prefixed["reason"])

        (self.checkout / "packages/visitor").rename(self.root / "visitor-moved")
        _, sole = self.start("--apps", "no-such-app")
        self.assertFalse(sole["ready"])
        self.assertIn("'no-such-app'", sole["reason"])
        self.assertEqual([], self.commands("yarn"))

    def test_an_app_is_named_by_project_name_root_or_legacy_alias(self):
        self.write_hive_app("packages/brand-portal/brand-portal", "brand-portal")
        self.write_hive_app("packages/retailer/retailer", "retailer")

        for named, expected in (
            ("brand-portal", ["brand-portal"]),
            ("retailer/retailer", ["retailer"]),
            ("brand", ["brand-portal"]),
        ):
            with self.subTest(named=named):
                result, outcome = self.start("--apps", named)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertEqual(expected, outcome["projects"])
                self.stop_servers()

    def test_no_named_app_is_not_ready(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start("--apps", " , ")

        self.assertEqual(1, result.returncode)
        self.assertFalse(outcome["ready"])
        self.assertIn("names no app", outcome["reason"])
        self.assertEqual([], self.commands("yarn"))

    def test_a_devtools_app_is_added_when_none_of_the_named_apps_mounts_it(self):
        self.write_hive_app("packages/admin/admin", "admin")
        self.write_devtools_app("packages/brand-portal/brand-portal", "brand-portal")
        self.write_devtools_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start("--apps", "admin", "--project", "admin")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["brand-portal", "admin"], outcome["projects"])
        self.assertEqual(["dev brand-portal admin --noPortal"], self.commands("yarn"))

    def test_a_named_devtools_app_is_not_joined_by_another(self):
        self.write_devtools_app("packages/brand-portal/brand-portal", "brand-portal")
        self.write_devtools_app("packages/retailer/retailer", "retailer")

        _, outcome = self.start("--apps", "retailer")

        self.assertEqual(["retailer"], outcome["projects"])

    def test_dev_mode_runs_yarn_dev(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start()

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["dev retailer --noPortal"], self.commands("yarn"))

    def test_webpack_apps_that_say_listening_count_as_ready(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.write_hive_app("packages/admin/admin", "admin")
        self.write_hive_app(
            "packages/external-developers/external-developers", "external-developers"
        )

        result, outcome = self.start("--timeout", "20", FAKE_LISTENING_APPS="2")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            ["admin", "external-developers", "retailer"], sorted(outcome["projects"])
        )

    def write_devtools_app(self, path, name):
        self.write_hive_app(path, name)
        (self.checkout / path / setup_web.DEVTOOLS_ROUTE).mkdir(parents=True)

    def test_hive_falls_back_to_the_requested_app_when_it_serves_devtools(self):
        self.write_hive_app("packages/admin/admin", "admin")
        self.write_devtools_app("packages/brand-portal/brand-portal", "brand-portal")
        self.write_devtools_app("packages/retailer/retailer", "retailer")

        result, _ = self.start("--project", "retailer")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            ["dev retailer brand-portal admin --noPortal"], self.commands("yarn")
        )

    def test_an_app_without_devtools_is_never_first(self):
        self.write_hive_app("packages/admin/admin", "admin")
        self.write_devtools_app("packages/brand-portal/brand-portal", "brand-portal")

        result, _ = self.start("--project", "admin")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["dev brand-portal admin --noPortal"], self.commands("yarn"))

    def test_no_app_in_the_marketplace_group_is_not_ready(self):
        self.write_hive_app("packages/dev-portal/cms", "cms", group="cms")

        result, outcome = self.start()

        self.assertEqual(1, result.returncode)
        self.assertFalse(outcome["ready"])
        self.assertIn("no Hive app is in group 'marketplace'", outcome["reason"])

    def test_an_app_that_exits_is_not_ready(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start(FAKE_CRASH="1")

        self.assertEqual(1, result.returncode)
        self.assertIn("exited", outcome["reason"])

    def test_a_server_error_on_the_entry_route_is_not_ready(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start("--timeout", "4", FAKE_STATUS="500")

        self.assertEqual(1, result.returncode)
        self.assertFalse(outcome["ready"])
        self.assertIn("within 4 seconds", outcome["reason"])

    def use_scripted_yarn(self):
        write_executable(
            self.bin / "yarn",
            SERVER.format(
                python=sys.executable,
                name="yarn",
                prelude=RETRY_PRELUDE,
                port_variable="FAKE_PORT",
            ),
        )

    def git_checkout(self, **changed):
        env = {
            **os.environ,
            "GIT_AUTHOR_NAME": "t",
            "GIT_AUTHOR_EMAIL": "t@example.com",
            "GIT_COMMITTER_NAME": "t",
            "GIT_COMMITTER_EMAIL": "t@example.com",
        }

        def git(*command):
            subprocess.run(
                ["git", "-c", "commit.gpgsign=false", *command],
                cwd=self.checkout,
                check=True,
                capture_output=True,
                env=env,
            )

        git("init", "-q", "-b", "main")
        git("add", "-A")
        git("commit", "-q", "-m", "base")
        git("branch", "base")
        for path, text in changed.items():
            target = self.checkout / path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text)
        git("add", "-A")
        git("commit", "-q", "-m", "the pr", "--allow-empty")

    def requests(self):
        path = self.state / "requests"
        return path.read_text().splitlines() if path.exists() else []

    def retried_start(self, *args, **env):
        self.use_scripted_yarn()
        return self.start("--timeout", "300", *args, **env)

    def dev_launches(self):
        return [c for c in self.commands("yarn") if not c.startswith("install")]

    def test_hive_never_starts_the_portal_or_passes_an_nx_parallel_flag(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.write_hive_app("packages/internal-apps/hive-portal", "hive-portal")

        _, outcome = self.start()

        self.assertEqual(["retailer"], outcome["projects"])
        self.assertEqual(["dev retailer --noPortal"], self.commands("yarn"))

    def test_dev_requests_each_warm_route_once_and_reports_the_timings(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start(
            "--warm", "/__faire-devtools/status, /brand-login,/"
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            ["/__faire-devtools/status", "/brand-login"], list(outcome["warmed"])
        )
        for timing in outcome["warmed"].values():
            self.assertEqual(200, timing["status"])
            self.assertGreaterEqual(timing["seconds"], 0)
        self.assertEqual(1, self.requests().count("/brand-login"))
        self.assertIn("warmed 2 routes", result.stderr)

    def test_the_entry_route_is_not_warmed_again(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        _, outcome = self.start(
            "--route", "/brand-login", "--warm", "/brand-login,/admin2"
        )

        self.assertEqual(["/admin2"], list(outcome["warmed"]))

    def test_a_route_that_fails_to_warm_is_recorded_and_never_blocks(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start(
            "--warm", "/fine,/broken", FAKE_BAD_ROUTE="/broken"
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(outcome["ready"])
        self.assertEqual(200, outcome["warmed"]["/fine"]["status"])
        self.assertEqual(500, outcome["warmed"]["/broken"]["status"])

    def test_the_default_warm_routes_are_the_pages_every_scenario_opens(self):
        args = setup_web.build_parser().parse_args(
            ["start", "--apps", "retailer", "--log", "x"]
        )

        self.assertEqual(setup_web.WARM_ROUTES, args.warm)
        self.assertEqual(
            ["/__faire-devtools/status"], setup_web.parse_routes(args.warm, "/")
        )

    def test_no_warm_routes_means_no_warm_up(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        _, outcome = self.start()

        self.assertNotIn("warmed", outcome)
        self.assertEqual([], outcome["repairs"])

    def test_an_app_that_exits_while_warming_is_not_ready(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start("--warm", "/doomed", FAKE_EXIT_ON="/doomed")

        self.assertEqual(1, result.returncode)
        self.assertFalse(outcome["ready"])
        self.assertIn("exited with code 1 while warming", outcome["reason"])

    def test_an_app_that_exits_cleanly_while_warming_is_not_ready(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start(
            "--warm",
            "/doomed",
            FAKE_EXIT_ON="/doomed",
            FAKE_EXIT_CODE="0",
        )

        self.assertEqual(1, result.returncode)
        self.assertIn("exited with code 0 while warming", outcome["reason"])

    def test_a_failed_start_with_no_known_cause_is_unknown(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.start(FAKE_CRASH="1")

        self.assertEqual(1, result.returncode)
        self.assertEqual("unknown", outcome["cause"])
        self.assertEqual([], outcome["repairs"])
        self.assertNotIn("files", outcome)

    def test_a_stale_install_is_repaired_and_the_start_retried(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.retried_start(
            FAKE_FIRST_LOG="Error: Cannot find module 'left-pad'"
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(outcome["ready"])
        self.assertEqual(["install"], [item["repair"] for item in outcome["repairs"]])
        self.assertEqual(
            [
                "dev retailer --noPortal",
                "install --immutable",
                "dev retailer --noPortal",
            ],
            self.commands("yarn"),
        )
        first = self.root / "server.first.log"
        self.assertIn("Cannot find module", first.read_text())
        self.assertNotIn("Cannot find module", (self.root / "server.log").read_text())

    def test_a_busy_port_is_freed_by_stopping_only_its_listener(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.retried_start(
            FAKE_FIRST_LOG=PORT_ERROR, FAKE_LISTENER="1"
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["port"], [item["repair"] for item in outcome["repairs"]])
        listener = int((self.state / "listener.pid").read_text())
        deadline = time.time() + 5
        while time.time() < deadline and self.running(listener):
            time.sleep(0.1)
        self.assertFalse(self.running(listener))
        self.assertTrue(self.running(outcome["pid"]))
        self.assertEqual(2, len(self.dev_launches()))

    def running(self, pid):
        try:
            state = Path(f"/proc/{pid}/stat").read_text().rsplit(")", 1)[1].split()[0]
        except OSError:
            return False
        return state != "Z"

    def test_a_corrupt_next_cache_is_cleared_before_the_retry(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        cache = self.checkout / "packages/retailer/retailer/.next/cache"
        cache.mkdir(parents=True)
        (cache / "0.pack").write_text("half written")
        source = self.checkout / "packages/retailer/retailer/src/page.tsx"
        source.parent.mkdir(parents=True)
        source.write_text("export const page = 1;")

        result, outcome = self.retried_start(FAKE_FIRST_LOG=CACHE_ERROR)

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["cache"], [item["repair"] for item in outcome["repairs"]])
        self.assertFalse((self.checkout / "packages/retailer/retailer/.next").exists())
        self.assertEqual("export const page = 1;", source.read_text())

    def watch_error(self, path):
        return f"Error: ENOENT: no such file or directory, watch '{path}'"

    def test_the_cache_repair_clears_only_the_apps_the_start_runs(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.write_hive_app("packages/visitor/visitor", "visitor")
        for app in ("retailer", "visitor"):
            (self.checkout / f"packages/{app}/{app}/.next").mkdir()

        self.retried_start("--apps", "visitor", FAKE_FIRST_LOG=CACHE_ERROR)

        self.assertTrue((self.checkout / "packages/retailer/retailer/.next").is_dir())
        self.assertFalse((self.checkout / "packages/visitor/visitor/.next").exists())

    def test_a_missing_ignored_output_directory_is_made_before_the_retry(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        (self.checkout / ".gitignore").write_text("static/\n")
        self.git_checkout()
        output = self.checkout / "packages/retailer/retailer/static/js"

        result, outcome = self.retried_start(
            "--base", "base", FAKE_FIRST_LOG=self.watch_error(output)
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["path"], [item["repair"] for item in outcome["repairs"]])
        self.assertTrue(output.is_dir())

    def test_a_missing_directory_that_git_does_not_ignore_is_left_alone(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.git_checkout()
        tracked = self.checkout / "packages/retailer/retailer/src"
        outside = self.root / "elsewhere/static/js"

        _, outcome = self.retried_start(
            "--base",
            "base",
            FAKE_FIRST_LOG=self.watch_error(tracked) + "\n" + self.watch_error(outside),
        )

        self.assertTrue(outcome["ready"])
        self.assertEqual([], outcome["repairs"])
        self.assertFalse(tracked.exists())
        self.assertFalse(outside.exists())

    def test_running_out_of_memory_is_retried_with_the_same_apps(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.write_hive_app("packages/visitor/visitor", "visitor")

        result, outcome = self.retried_start(FAKE_FIRST_LOG=MEMORY_ERROR)

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["retailer", "visitor"], outcome["projects"])
        self.assertEqual([], outcome["repairs"])
        self.assertEqual(["dev retailer visitor --noPortal"] * 2, self.dev_launches())

    def test_an_error_with_no_known_cause_is_retried_once_without_a_repair(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.retried_start(FAKE_FIRST_LOG="something odd happened")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(outcome["ready"])
        self.assertEqual([], outcome["repairs"])
        self.assertEqual(2, len(self.dev_launches()))

    def test_a_start_that_keeps_failing_is_retried_at_most_once(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.retried_start(FAKE_FAIL_ALWAYS=PORT_ERROR)

        self.assertEqual(1, result.returncode)
        self.assertFalse(outcome["ready"])
        self.assertEqual("environment", outcome["cause"])
        self.assertEqual(2, len(self.dev_launches()))

    def test_a_failure_is_not_retried_without_time_to_spare(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.use_scripted_yarn()

        result, outcome = self.start(FAKE_FIRST_LOG=PORT_ERROR)

        self.assertEqual(1, result.returncode)
        self.assertEqual("environment", outcome["cause"])
        self.assertEqual([], outcome["repairs"])
        self.assertEqual(1, len(self.dev_launches()))

    def test_an_error_in_a_file_the_pr_changed_is_reported_and_never_repaired(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.git_checkout(**{PR_FILE: "export const page = 2;"})

        result, outcome = self.retried_start(
            "--base", "base", FAKE_FAIL_ALWAYS=COMPILE_ERROR
        )

        self.assertEqual(1, result.returncode)
        self.assertEqual("pr", outcome["cause"])
        self.assertEqual([], outcome["repairs"])
        self.assertEqual([PR_FILE], outcome["files"])
        self.assertIn("Module not found", outcome["excerpt"])
        self.assertEqual(1, len(self.dev_launches()))
        self.assertEqual(
            "export const page = 2;", (self.checkout / PR_FILE).read_text()
        )

    def test_an_error_in_an_untouched_file_is_not_the_prs(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.git_checkout(**{PR_FILE: "export const page = 2;"})

        _, outcome = self.retried_start(
            "--base",
            "base",
            FAKE_FAIL_ALWAYS=COMPILE_ERROR.replace(PR_FILE, OTHER_FILE),
        )

        self.assertEqual("unknown", outcome["cause"])
        self.assertNotIn("files", outcome)
        self.assertEqual(2, len(self.dev_launches()))

    def test_a_machine_failure_beside_a_changed_file_is_still_repaired(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.git_checkout(**{PR_FILE: "export const page = 2;"})

        _, outcome = self.retried_start(
            "--base",
            "base",
            FAKE_FIRST_LOG=COMPILE_ERROR + PORT_ERROR,
            FAKE_LISTENER="1",
        )

        self.assertTrue(outcome["ready"])
        self.assertEqual(["port"], [item["repair"] for item in outcome["repairs"]])

    def test_a_dev_server_that_answers_500_for_a_changed_file_stops_at_once(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        self.git_checkout(**{PR_FILE: "export const page = 2;"})
        started = time.time()

        result, outcome = self.start(
            "--base",
            "base",
            FAKE_STATUS="500",
            FAKE_STARTUP_LOG=COMPILE_ERROR,
        )

        self.assertEqual(1, result.returncode)
        self.assertLess(time.time() - started, 20)
        self.assertEqual("pr", outcome["cause"])
        self.assertEqual([PR_FILE], outcome["files"])
        self.assertIn("this PR changed", outcome["reason"])
        self.assertEqual(1, len(self.dev_launches()))

    def test_an_install_that_cannot_keep_the_lockfile_is_the_prs(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        result, outcome = self.retried_start(
            FAKE_FIRST_LOG="Error: Cannot find module 'left-pad'",
            FAKE_INSTALL_FAILS="YN0028: The lockfile would have been modified by this install",
        )

        self.assertEqual(1, result.returncode)
        self.assertEqual("pr", outcome["cause"])
        self.assertIn("install --immutable failed", outcome["reason"])
        self.assertEqual(
            ["dev retailer --noPortal", "install --immutable"], self.commands("yarn")
        )

    def test_an_install_that_fails_for_another_reason_stays_the_machines(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")

        _, outcome = self.retried_start(
            FAKE_FIRST_LOG="Error: Cannot find module 'left-pad'",
            FAKE_INSTALL_FAILS="YN0000: disk quota exceeded",
        )

        self.assertFalse(outcome["ready"])
        self.assertEqual("environment", outcome["cause"])
        self.assertIn("install --immutable failed", outcome["reason"])

    def test_stop_ends_the_server_process_group(self):
        self.write_hive_app("packages/retailer/retailer", "retailer")
        _, outcome = self.start()

        result = subprocess.run(
            [sys.executable, str(SCRIPT), "stop", str(outcome["pid"])],
            capture_output=True,
            text=True,
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(json.loads(result.stdout)["stopped"])
        time.sleep(0.5)
        with self.assertRaises(ProcessLookupError):
            os.killpg(outcome["pid"], 0)

    def test_stop_refuses_a_pid_that_could_be_the_system(self):
        result = subprocess.run(
            [sys.executable, str(SCRIPT), "stop", "1"], capture_output=True, text=True
        )

        self.assertNotEqual(0, result.returncode)
        self.assertIn("refusing", result.stderr)

    def test_stop_of_a_process_that_is_gone_is_not_an_error(self):
        result = subprocess.run(
            [sys.executable, str(SCRIPT), "stop", "4194303"],
            capture_output=True,
            text=True,
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertFalse(json.loads(result.stdout)["stopped"])


class AffectedAppsTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        checkout = Path(self.directory.name)
        write_project(checkout, "packages/visitor/visitor", "visitor")
        write_project(checkout, "packages/retailer/retailer", "retailer")
        write_project(checkout, "packages/dev-portal/cms", "cms", group="cms")
        write_project(
            checkout,
            "packages/design/prototype-playground",
            "prototype-playground",
            group="prototype-playground",
        )
        previous = os.getcwd()
        os.chdir(checkout)
        self.addCleanup(os.chdir, previous)

    def answer(self, *answers):
        completed = [
            (
                answer
                if isinstance(answer, Exception)
                else subprocess.CompletedProcess([], *answer)
            )
            for answer in answers
        ]
        return mock.patch.object(setup_web.subprocess, "run", side_effect=completed)

    def test_only_the_marketplace_group_apps_nx_reports_are_kept(self):
        nx = '["cms", "libs-core", "visitor", "prototype-playground", "retailer"]'

        with self.answer((0, "", ""), (0, "abc123\n", ""), (0, nx, "")) as run:
            apps = setup_web.affected_apps("origin/main")

        self.assertEqual(["retailer", "visitor"], apps)
        fetch, merge_base, show = (call.args[0] for call in run.call_args_list)
        self.assertEqual(
            [
                "git",
                "fetch",
                "--quiet",
                "origin",
                "+refs/heads/main:refs/remotes/origin/main",
            ],
            fetch,
        )
        self.assertEqual(["git", "merge-base", "HEAD", "origin/main"], merge_base)
        self.assertEqual(
            ["yarn", "nx", "show", "projects", "--affected", "--json"], show[:6]
        )
        self.assertEqual(["--base", "abc123", "--head", "HEAD"], show[6:])

    def test_nx_is_run_without_plugins_or_cache_noise(self):
        with self.answer((0, "abc123\n", ""), (0, "[]", "")) as run:
            setup_web.affected_apps("base")

        env = run.call_args_list[1].kwargs["env"]
        self.assertEqual("false", env["NX_ADD_PLUGINS"])
        self.assertEqual("false", env["NX_VERBOSE_LOGGING"])
        self.assertEqual("true", env["NX_SKIP_NX_CACHE"])

    def test_a_change_that_reaches_no_served_app_affects_none(self):
        with self.answer((0, "abc123\n", ""), (0, '["cms", "libs-core"]', "")):
            self.assertEqual([], setup_web.affected_apps("base"))

    def test_a_base_other_than_the_default_is_not_refreshed(self):
        with self.answer((0, "abc123\n", ""), (0, "[]", "")) as run:
            setup_web.affected_apps("base")

        self.assertEqual(
            ["git", "merge-base", "HEAD", "base"], run.call_args_list[0].args[0]
        )

    def test_a_refresh_that_fails_does_not_stop_the_lookup(self):
        timed_out = subprocess.TimeoutExpired("git", 1)

        with self.answer(timed_out, (0, "abc123\n", ""), (0, "[]", "")):
            self.assertEqual([], setup_web.affected_apps("origin/main"))

    def test_a_missing_merge_base_is_blocked_without_running_nx(self):
        with self.answer((128, "", "fatal: Not a valid object name base")) as run:
            with self.assertRaisesRegex(setup_web.Blocked, "merge base with base"):
                setup_web.affected_apps("base")

        self.assertEqual(1, run.call_count)

    def test_a_failing_nx_is_blocked_with_the_end_of_its_error(self):
        with self.answer((0, "abc123\n", ""), (1, "", "NX Failed to build the graph")):
            with self.assertRaises(setup_web.Blocked) as caught:
                setup_web.affected_apps("base")

        self.assertIn("Failed to build the graph", str(caught.exception))

    def test_output_that_is_not_a_project_list_is_blocked(self):
        for output in ("NX warning, no json", "42", ""):
            with self.answer((0, "abc123\n", ""), (0, output, "")):
                with self.assertRaisesRegex(setup_web.Blocked, "cannot list the apps"):
                    setup_web.affected_apps("base")


if __name__ == "__main__":
    unittest.main()
