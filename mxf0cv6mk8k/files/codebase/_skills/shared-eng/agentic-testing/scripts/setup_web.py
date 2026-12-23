#!/usr/bin/env python3
"""Start or stop the web dev server one agentic testing Execute drives.

  setup_web.py start --apps NAMES --log FILE [--project NAME] [--route PATH]
                     [--port 3000] [--timeout SECONDS] [--warm ROUTES] [--base REF]
  setup_web.py stop <pid>

`start` runs from the frontend checkout root. It runs Hive's dev server for the apps in `--apps`
(comma-separated Nx project names, each in Hive's `marketplace` group), all on one port, with a
Next app that mounts `/__faire-devtools` first (Hive sends a path no app claims to the first
app); when none is named, the first group app that does is added. It waits until `--route`
answers, then requests the warm routes (by default the devtools status page) so Next compiles
them before a browser asks. It prints one JSON line:
`{"ready": true, "server_url", "projects", "pid", "repairs", "warmed", ...}`, or
`{"ready": false, "reason", "cause", "repairs", ...}` and exit 1.

A failed start is classified from the server log: `cause` is `environment` (the machine), `pr`
(an error in a file the PR changed against `--base`, with `files` and an `excerpt`), or
`unknown`. An environment cause is repaired and the start retried once; `pr` never is. `stop`
ends the server's process group. Standard library only.
"""

import argparse
import collections
import concurrent.futures
import contextlib
import functools
import http.client
import json
import os
import re
import shutil
import signal
import subprocess  # nosec B404 - fixed argv, no shell
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import NamedTuple

DEFAULT_BASE = "origin/main"
# The page every scenario opens first: the devtools status.
WARM_ROUTES = "/__faire-devtools/status"
GIT_SECONDS = 60
AFFECTED_SECONDS = 600
REFRESH_SECONDS = 120
NX_SHOW_AFFECTED = ["yarn", "nx", "show", "projects", "--affected", "--json"]
TAIL_LINES = 5
HIVE_PORTAL = "hive-portal"
HIVE_CONFIG = "hive.config.ts"
LEGACY_ALIASES = {"brand": "brand-portal"}
HIVE_GROUP = "marketplace"
# A Next app that mounts the shared `/__faire-devtools` command routes has this directory.
DEVTOOLS_ROUTE = Path("src") / "app" / "%5F%5Ffaire-devtools"
NO_PORTAL = "--noPortal"
ANSI = re.compile(r"\x1b\[[0-9;]*m")
SERVICE_LINE = re.compile(r"^ *- (\S+) \(port \d+\)", re.MULTILINE)
# Next apps print "✓ Ready"; the webpack and rspack apps (admin, external-developers) print
# "Listening at" once their server is up.
APP_READY = re.compile(r"✓ Ready|Listening at http://localhost:\d+")
# Any exit counts: an app that exits with code 0 (or by a signal, `null`) no longer serves,
# and Hive itself reports only a non-zero code as a failure.
APP_EXITED = re.compile(r"^[a-z0-9-]+ exited with code (?:\d+|null)", re.MULTILINE)
INSTALL_COMMAND = ["yarn", "install", "--immutable"]
WARM_WORKERS = 4
WARM_REQUEST_SECONDS = 90
# A failed start is retried only when this much of --timeout is left.
RETRY_MARGIN_SECONDS = 120
NETWORK_BACKOFF_SECONDS = 15
LOG_WINDOW_LINES = 400
ERROR_LINES_BEFORE = 3
ERROR_LINES_AFTER = 8
EXCERPT_CHARS = 1200
EXIT_LINES = 6
ENVIRONMENT = "environment"
PR = "pr"
UNKNOWN = "unknown"
ERROR_LINE = re.compile(
    r"Module not found|Failed to compile|Build Error|Syntax ?Error|Type error|"
    r"TypeError|ReferenceError|Parsing (?:ecmascript|css) source code failed|"
    r"Unexpected token|Can't resolve|error TS\d+|\bError:",
    re.IGNORECASE,
)
REPO_PATH = re.compile(
    r"(?<![\w.-])(packages/[\w.@()\[\]/-]+\.(?:tsx?|jsx?|mjs|cjs|json|css|scss|mdx?))"
)
# A dev server watching a build output directory that a cold checkout has not made yet.
MISSING_WATCH = re.compile(r"ENOENT: no such file or directory, watch '([^']+)'")
# What the machine, not the PR, makes a start fail with, and the repair for each.
ENVIRONMENT_SIGNALS = {
    "port": re.compile(
        r"EADDRINUSE|address already in use|port \d+ is (?:already )?in use",
        re.IGNORECASE,
    ),
    "network": re.compile(
        r"ETIMEDOUT|ECONNRESET|EAI_AGAIN|ENOTFOUND|socket hang up|registry\.yarnpkg\.com",
        re.IGNORECASE,
    ),
    "install": re.compile(
        r"Cannot find module|run \"?yarn install\"?|node_modules state file|"
        r"^(?!.*⚠).*Can't resolve '[^./'][^']*'",
        re.IGNORECASE | re.MULTILINE,
    ),
    "cache": re.compile(
        r"\.next\S*.*(?:ENOENT|ENOTEMPTY|Unexpected end of JSON|corrupt|Unable to deserialize)|"
        r"(?:ENOENT|ENOTEMPTY|Unexpected end of JSON|corrupt|Unable to deserialize).*\.next",
        re.IGNORECASE,
    ),
    "path": MISSING_WATCH,
    "memory": re.compile(
        r"heap out of memory|allocation failed|ENOMEM|exited with code (?:137|134)\b|"
        r"^Killed\b|signal SIGKILL",
        re.IGNORECASE | re.MULTILINE,
    ),
}
# Signals the PR cannot cause by itself, so a changed file named near them is not blamed.
FIRM_SIGNALS = ("port", "cache", "memory")
# An immutable install that must change yarn.lock means the PR's dependencies are out of step.
LOCKFILE_DRIFT = re.compile(r"lockfile would have been modified|YN0028")
REPAIR_ORDER = ("port", "network", "install", "cache", "path")


class Blocked(Exception):
    def __init__(self, message, retryable=True, cause=None):
        super().__init__(message)
        self.retryable = retryable
        self.cause = cause


class Diagnosis(NamedTuple):
    cause: str
    repairs: tuple
    files: tuple
    excerpt: str


def progress(started, message):
    print(f"[setup_web {int(time.time() - started)}s] {message}", file=sys.stderr)


def run_logged(command, env=None, log=None):
    """Run a command, copying its output to stderr and `log`; return its code and last lines."""
    tail = collections.deque(maxlen=TAIL_LINES)
    with contextlib.ExitStack() as stack:
        sink = None
        if log:
            Path(log).parent.mkdir(parents=True, exist_ok=True)
            sink = stack.enter_context(open(log, "a", encoding="utf-8"))
        process = subprocess.Popen(  # nosec B603 B607 - fixed argv, no shell
            command,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            env=env,
        )
        for line in process.stdout:
            sys.stderr.write(line)
            if sink:
                sink.write(line)
            if line.strip():
                tail.append(line.strip())
        return process.wait(), " ".join(tail)


def normalize(requested):
    name = requested.strip().lower().rstrip("/")
    for prefix in ("frontend/", "packages/"):
        name = name.removeprefix(prefix)
    return name


def is_name_prefix(shorter, longer):
    return longer.startswith(shorter + "-")


def exact_project(requested, candidates):
    """The candidate `requested` names by project name, root, or legacy alias, or None."""
    wanted = normalize(requested)
    by_name = {project["name"]: project for project in candidates}
    by_root = {
        project["root"].removeprefix("packages/"): project for project in candidates
    }
    return (
        by_name.get(wanted)
        or by_root.get(wanted)
        or by_name.get(LEGACY_ALIASES.get(wanted, ""))
    )


def resolve_project(requested, candidates):
    """Map a name to one candidate: exactly, else by hyphen prefix, else as the only one; or None."""
    exact = exact_project(requested, candidates)
    if exact is not None:
        return exact
    wanted = normalize(requested)
    steps = [
        [
            project
            for project in candidates
            if wanted
            and (
                is_name_prefix(wanted, project["name"])
                or is_name_prefix(project["name"], wanted)
            )
        ],
        candidates if len(candidates) == 1 else [],
    ]
    for found in steps:
        if len(found) == 1:
            return found[0]
        if len(found) > 1:
            return None
    return None


def hive_projects(root):
    projects = []
    for config in sorted(Path(root).glob(f"packages/*/*/{HIVE_CONFIG}")):
        project_file = config.parent / "project.json"
        if not project_file.is_file():
            continue
        document = json.loads(project_file.read_text())
        name = document.get("name")
        if name and name != HIVE_PORTAL:
            group = re.search(r"""\bgroup:\s*["']([^"']+)""", config.read_text())
            projects.append(
                {
                    "name": name,
                    "root": config.parent.relative_to(root).as_posix(),
                    "group": group.group(1) if group else "",
                }
            )
    return projects


def entry_route(route):
    if not route or "$" in route:
        return "/"
    return route if route.startswith("/") else f"/{route}"


def http_status(url, timeout):
    try:
        with urllib.request.urlopen(
            url, timeout=timeout
        ) as response:  # nosec B310 - http://localhost only
            return response.status
    except urllib.error.HTTPError as error:
        return error.code
    except (OSError, ValueError, http.client.HTTPException):
        return 0


def port_in_use(port):
    return http_status(f"http://127.0.0.1:{port}/", 1) != 0


class Server:
    def __init__(self, log):
        self.log = Path(log).resolve()
        self.process = None

    def read_log(self):
        try:
            return ANSI.sub("", self.log.read_text(errors="replace"))
        except OSError:
            return ""

    def tail(self):
        return " ".join(self.read_log().splitlines()[-8:])

    def exit_reason(self, log, when=""):
        """Name the app that exited and quote its own last lines, not the log's noisy tail."""
        match = APP_EXITED.search(log)
        app = match.group(0).split()[0]
        lines = [line for line in log.splitlines() if line.startswith(f"{app}:")]
        quoted = " ".join(lines[-EXIT_LINES:]) or self.tail()
        return f"{match.group(0)}{when}: {quoted}"

    def alive(self):
        return self.process is not None and self.process.poll() is None

    def launch(self, command, env, cwd=None):
        self.log.parent.mkdir(parents=True, exist_ok=True)
        with self.log.open("wb") as sink:
            self.process = subprocess.Popen(  # nosec B603 B607 - fixed argv, no shell
                command,
                cwd=cwd,
                env=env,
                stdin=subprocess.DEVNULL,
                stdout=sink,
                stderr=subprocess.STDOUT,
                start_new_session=True,
            )

    def stop(self):
        if self.process is not None:
            stop_group(self.process.pid)
            self.process.poll()
            self.process = None


def stop_group(pid, grace=3):
    if pid <= 1:
        raise ValueError(f"refusing to stop pid {pid}")
    try:
        os.killpg(pid, signal.SIGTERM)
    except (ProcessLookupError, PermissionError):
        return False
    deadline = time.time() + grace
    while time.time() < deadline:
        try:
            os.killpg(pid, 0)
        except (ProcessLookupError, PermissionError):
            return True
        time.sleep(0.2)
    try:
        os.killpg(pid, signal.SIGKILL)
    except (ProcessLookupError, PermissionError):
        pass
    return True


def wait_for_services(server, started, timeout):
    while time.time() - started < timeout:
        log = server.read_log()
        if "Routing between" in log:
            return SERVICE_LINE.findall(log)
        if not server.alive():
            raise Blocked(f"hive exited before it listed its apps: {server.tail()}")
        time.sleep(1)
    raise Blocked(f"hive did not start within {timeout} seconds: {server.tail()}")


def wait_until_serving(
    server, started, timeout, count, base_url, route, breaks_pr=None
):
    while time.time() - started < timeout:
        if not server.alive():
            raise Blocked(f"hive exited before serving: {server.tail()}")
        log = server.read_log()
        if APP_EXITED.search(log):
            raise Blocked(server.exit_reason(log))
        if len(APP_READY.findall(log)) >= count:
            code = http_status(base_url + route, 300)
            if code and code < 500:
                progress(started, f"serving: {route} answered {code}")
                return
            if code and breaks_pr is not None and breaks_pr(server.read_log()):
                raise Blocked(
                    f"{route} answers {code} and the server log shows an error in a"
                    f" file this PR changed: {server.tail()}",
                    retryable=False,
                )
            time.sleep(2)
        else:
            time.sleep(1)
    raise Blocked(
        f"no app answered {base_url}{route} within {timeout} seconds: {server.tail()}"
    )


def free_port(port, started):
    for _ in range(30):
        if not port_in_use(port):
            return
        time.sleep(1)
    progress(started, f"port {port} is still in use; starting anyway")


def hive_env():
    env = {key: value for key, value in os.environ.items() if key != "PREVIEW_BUILD"}
    env.update({"NX_ISOLATE_PLUGINS": "false", "NX_SKIP_NX_CACHE": "true"})
    return env


def served_projects(root=None):
    """The apps in Hive's marketplace group, the only ones `dev` starts."""
    return [
        project
        for project in hive_projects(root or Path.cwd())
        if project["group"] == HIVE_GROUP
    ]


def split_list(text):
    """The non-empty items of a comma- or space-separated list."""
    return [item for item in re.split(r"[,\s]+", text or "") if item]


def chosen_projects(names, catalog):
    """The catalog apps `names` ask for, once each and in the order asked."""
    chosen = []
    for name in names:
        found = exact_project(name, catalog)
        if found is None:
            served = ", ".join(project["name"] for project in catalog)
            raise Blocked(
                f"{name!r} is not an app in the Hive group '{HIVE_GROUP}'; "
                f"the apps in it are {served}",
                retryable=False,
            )
        if found not in chosen:
            chosen.append(found)
    return chosen


def serves_devtools(project):
    return (Path.cwd() / project["root"] / DEVTOOLS_ROUTE).is_dir()


def projects_to_start(args, catalog):
    """The apps a start runs: the ones named, and a devtools host when none of them mounts it."""
    if not args.apps:
        raise Blocked("--apps names no app to start", retryable=False)
    return with_devtools_host(chosen_projects(args.apps, catalog), catalog)


def with_devtools_host(projects, catalog):
    """Add the first catalog app that mounts the devtools routes when none of `projects` does."""
    if any(serves_devtools(project) for project in projects):
        return projects
    host = next((project for project in catalog if serves_devtools(project)), None)
    return [*projects, host] if host else projects


def git(*command, cwd=None, timeout=GIT_SECONDS):
    return subprocess.run(  # nosec B603 B607 - fixed argv, no shell
        ["git", *command], cwd=cwd, capture_output=True, text=True, timeout=timeout
    )


def merge_base(base, cwd=None):
    """The commit `HEAD` shares with `base`; OSError when git cannot say."""
    found = git("merge-base", "HEAD", base, cwd=cwd)
    if found.returncode:
        raise OSError(f"cannot find the merge base with {base}: {found.stderr.strip()}")
    return found.stdout.strip()


def affected_apps(base):
    """The marketplace apps Nx reports affected against `base`.

    Hive's `--affected` runs the same Nx call but keeps every Hive app, and several groups make
    it ask which to start.
    """
    if base == DEFAULT_BASE:
        # The checkout fetches only the pinned SHA, so refresh the ref as Hive does; best effort.
        try:
            git(
                "fetch",
                "--quiet",
                "origin",
                "+refs/heads/main:refs/remotes/origin/main",
                timeout=REFRESH_SECONDS,
            )
        except (OSError, subprocess.SubprocessError) as error:
            progress(time.time(), f"cannot refresh {base}: {error}")
    try:
        command = [*NX_SHOW_AFFECTED, "--base", merge_base(base), "--head", "HEAD"]
        shown = subprocess.run(  # nosec B603 B607 - fixed argv, no shell
            command,
            capture_output=True,
            text=True,
            timeout=AFFECTED_SECONDS,
            env={
                **hive_env(),
                "NX_VERBOSE_LOGGING": "false",
                "NX_ADD_PLUGINS": "false",
            },
        )
        if shown.returncode:
            tail = " ".join(shown.stderr.split()[-40:])
            raise OSError(f"{' '.join(command)} failed: {tail}")
        affected = set(json.loads(shown.stdout))
    except (OSError, ValueError, TypeError, subprocess.SubprocessError) as error:
        raise Blocked(f"cannot list the apps this change affects: {error}") from error
    return [
        project["name"] for project in served_projects() if project["name"] in affected
    ]


def in_hive_order(projects, requested):
    """Order the apps so the one Hive falls back to serves `/__faire-devtools`.

    The `requested` app goes first when it mounts the devtools routes, then the other apps
    that do, then the rest; the order is otherwise kept.
    """
    wanted = resolve_project(requested, projects) if requested else None

    def rank(project):
        if not serves_devtools(project):
            return 2
        return 0 if project is wanted else 1

    return sorted(projects, key=rank)


def parse_routes(text, entry):
    routes = []
    for part in split_list(text):
        route = entry_route(part)
        if route != entry and route not in routes:
            routes.append(route)
    return routes


def warm_routes(base_url, routes, started):
    """Request each route once, in parallel, so Next compiles it before a browser does.

    A route that fails to answer is recorded, never raised: warming only saves time.
    """

    def fetch(route):
        begun = time.time()
        status = http_status(base_url + route, WARM_REQUEST_SECONDS)
        return route, {"status": status, "seconds": round(time.time() - begun, 1)}

    with concurrent.futures.ThreadPoolExecutor(max_workers=WARM_WORKERS) as pool:
        warmed = dict(pool.map(fetch, routes))
    summary = ", ".join(
        f"{route} {timing['status']} in {timing['seconds']}s"
        for route, timing in warmed.items()
    )
    progress(started, f"warmed {len(warmed)} routes: {summary}")
    return warmed


@functools.lru_cache(maxsize=None)
def changed_files(base, checkout):
    """The repository files this PR changed against `base`, or none when git cannot say."""
    try:
        diff = git(
            "diff", "--name-only", merge_base(base, checkout), "HEAD", cwd=checkout
        )
        if diff.returncode:
            raise OSError(diff.stderr.strip())
    except (OSError, subprocess.SubprocessError) as error:
        progress(
            time.time(),
            f"cannot list the files this PR changed against {base}: {error}",
        )
        return frozenset()
    return frozenset(line for line in diff.stdout.splitlines() if line)


def log_window(text):
    return "\n".join(text.splitlines()[-LOG_WINDOW_LINES:])


def error_context(text):
    """The log lines around each compile or runtime error marker."""
    lines = text.splitlines()
    keep = set()
    for index, line in enumerate(lines):
        if ERROR_LINE.search(line):
            keep.update(
                range(
                    max(0, index - ERROR_LINES_BEFORE),
                    min(len(lines), index + ERROR_LINES_AFTER + 1),
                )
            )
    return "\n".join(lines[index] for index in sorted(keep))


def pr_files_in(text, changed):
    """The PR-changed files the error context names, and that context."""
    context = error_context(text)
    return tuple(sorted(set(REPO_PATH.findall(context)) & changed)), context


def diagnose(text, changed, repaired=()):
    """Decide whether a failed start is the machine's, the PR's, or unknown.

    Firm signals (memory, a busy port, a corrupt cache) and a dependency problem not yet
    repaired are the machine's even when a changed file is named nearby. Otherwise a changed
    file in an error is the PR's, any other signal is the machine's, and no signal is unknown.
    """
    text = log_window(text)
    signals = {
        name for name, pattern in ENVIRONMENT_SIGNALS.items() if pattern.search(text)
    }
    files, context = pr_files_in(text, changed)
    install_pending = "install" in signals and "install" not in repaired
    if signals.intersection(FIRM_SIGNALS) or install_pending:
        cause = ENVIRONMENT
    elif files:
        cause = PR
    elif signals:
        cause = ENVIRONMENT
    else:
        cause = UNKNOWN
    repairs = ()
    if cause == ENVIRONMENT:
        repairs = tuple(
            name for name in REPAIR_ORDER if name in signals and name not in repaired
        )
    return Diagnosis(
        cause,
        repairs,
        files if cause == PR else (),
        context[:EXCERPT_CHARS] if cause == PR else "",
    )


def breaks_pr(args):
    """A check for a log whose error context names a file this PR changed."""
    changed = changed_files(args.base, str(Path.cwd()))

    def check(log):
        return bool(changed) and bool(pr_files_in(log_window(log), changed)[0])

    return check


def listening_pids(port):
    inodes = set()
    for table in ("/proc/net/tcp", "/proc/net/tcp6"):
        try:
            rows = Path(table).read_text().splitlines()[1:]
        except OSError:
            continue
        for row in rows:
            fields = row.split()
            if (
                len(fields) > 9
                and fields[3] == "0A"
                and int(fields[1].rsplit(":", 1)[1], 16) == port
            ):
                inodes.add(f"socket:[{fields[9]}]")
    pids = set()
    if not inodes:
        return pids
    for descriptors in Path("/proc").glob("[0-9]*/fd"):
        try:
            if any(os.readlink(entry) in inodes for entry in descriptors.iterdir()):
                pids.add(int(descriptors.parent.name))
        except OSError:
            continue
    return pids


def stop_process(pid, grace=3):
    try:
        os.kill(pid, signal.SIGTERM)
    except (ProcessLookupError, PermissionError):
        return
    deadline = time.time() + grace
    while time.time() < deadline:
        try:
            os.kill(pid, 0)
        except (ProcessLookupError, PermissionError):
            return
        time.sleep(0.2)
    try:
        os.kill(pid, signal.SIGKILL)
    except (ProcessLookupError, PermissionError):
        pass


def repair_port(args, started):
    own = {os.getpid(), os.getppid()}
    pids = sorted(
        pid for pid in listening_pids(args.port) if pid > 1 and pid not in own
    )
    for pid in pids:
        stop_process(pid)
    progress(started, f"repair port: stopped {len(pids)} listener(s) on {args.port}")
    return bool(pids)


def repair_cache(args, started):
    cleared = 0
    for project in projects_to_start(args, served_projects()):
        cache = Path.cwd() / project["root"] / ".next"
        if cache.is_dir():
            shutil.rmtree(cache, ignore_errors=True)
            cleared += 1
    progress(started, f"repair cache: removed {cleared} .next director(ies)")
    return cleared > 0


def git_ignores(path, root):
    result = subprocess.run(  # nosec B603 B607 - fixed argv, no shell
        ["git", "check-ignore", "-q", str(path)],
        cwd=root,
        capture_output=True,
    )
    return result.returncode == 0


def repair_path(args, started):
    root = Path.cwd().resolve()
    window = log_window(Path(args.log).read_text(errors="replace"))
    created = []
    for named in dict.fromkeys(MISSING_WATCH.findall(window)):
        path = Path(named).resolve()
        if root in path.parents and not path.exists() and git_ignores(path, root):
            path.mkdir(parents=True)
            created.append(str(path.relative_to(root)))
    progress(started, f"repair path: created {', '.join(created) or 'nothing'}")
    return bool(created)


def install_dependencies(log, attempts=1):
    """Run the immutable install; None on success, else the (cause, message) of the failure.

    A lockfile that would change is the PR's (its dependencies are out of step); a network
    error is the machine's and is retried once more when `attempts` allows.
    """
    log = Path(log)
    command = " ".join(INSTALL_COMMAND)
    for attempt in range(1, attempts + 1):
        offset = log.stat().st_size if log.exists() else 0
        code, tail = run_logged(INSTALL_COMMAND, hive_env(), log)
        if code == 0:
            return None
        with log.open("rb") as source:
            source.seek(offset)
            output = source.read().decode(errors="replace")
        if LOCKFILE_DRIFT.search(output):
            return PR, f"{command} failed: {tail}"
        if not ENVIRONMENT_SIGNALS["network"].search(output):
            return UNKNOWN, f"{command} failed: {tail}"
        if attempt < attempts:
            time.sleep(NETWORK_BACKOFF_SECONDS)
    return ENVIRONMENT, f"{command} failed: {tail}"


def repair_install(args, started):
    progress(started, f"repair install: {' '.join(INSTALL_COMMAND)}")
    failed = install_dependencies(Path(args.log).resolve().with_suffix(".install.log"))
    if failed:
        cause, message = failed
        raise Blocked(
            message, retryable=False, cause=None if cause == UNKNOWN else cause
        )
    return True


def repair_network(args, started):
    progress(started, f"repair network: waiting {NETWORK_BACKOFF_SECONDS}s")
    time.sleep(NETWORK_BACKOFF_SECONDS)
    return True


REPAIRS = {
    "port": repair_port,
    "network": repair_network,
    "install": repair_install,
    "cache": repair_cache,
    "path": repair_path,
}


def apply_repairs(names, args, started):
    applied = []
    for name in names:
        begun = time.time()
        if REPAIRS[name](args, started):
            applied.append({"repair": name, "seconds": round(time.time() - begun, 1)})
    return applied


def start_dev(server, args, started):
    base_url = f"http://localhost:{args.port}"
    catalog = served_projects()
    if not catalog:
        raise Blocked(
            f"no Hive app is in group '{HIVE_GROUP}'",
            retryable=False,
        )
    projects = in_hive_order(projects_to_start(args, catalog), args.project)
    names = [project["name"] for project in projects]
    if not any(serves_devtools(project) for project in projects):
        progress(
            started,
            f"warning: no app mounts {DEVTOOLS_ROUTE}; Hive will send "
            f"/__faire-devtools to {names[0]}",
        )

    free_port(args.port, started)
    command = ["yarn", "dev", *names, NO_PORTAL]
    progress(started, " ".join(command))
    server.launch(command, hive_env())
    names = wait_for_services(server, started, args.timeout)
    route = entry_route(args.route)
    wait_until_serving(
        server,
        started,
        args.timeout,
        len(names),
        base_url,
        route,
        breaks_pr(args),
    )
    warmed = {}
    routes = parse_routes(args.warm, route)
    if routes:
        warmed = warm_routes(base_url, routes, started)
    if APP_EXITED.search(server.read_log()):
        raise Blocked(server.exit_reason(server.read_log(), " while warming"))
    return names, warmed


def diagnose_failure(server, args):
    return diagnose(
        server.read_log(), changed_files(args.base, str(Path.cwd())), args.repaired
    )


def worth_retrying(error, diagnosis, args, started):
    return (
        error.retryable
        and diagnosis.cause != PR
        and time.time() - started <= args.timeout - RETRY_MARGIN_SECONDS
    )


def failure(args, error, diagnosis, repairs):
    outcome = {
        "ready": False,
        "reason": str(error),
        "cause": error.cause or diagnosis.cause,
        "repairs": repairs,
    }
    if diagnosis.files:
        outcome["files"] = list(diagnosis.files)
        outcome["excerpt"] = diagnosis.excerpt
    return outcome


def keep_first_log(server):
    first = server.log.with_name(f"{server.log.stem}.first{server.log.suffix}")
    shutil.copyfile(server.log, first)
    return first


def start(args):
    """Start the server; repair a machine-caused failure and retry once."""
    started = time.time()
    server = Server(args.log)
    repairs = []
    attempts = 0
    while True:
        attempts += 1
        try:
            projects, warmed = start_dev(server, args, started)
        except Blocked as error:
            args.repaired = tuple(item["repair"] for item in repairs)
            diagnosis = diagnose_failure(server, args)
            server.stop()
            if attempts > 1 or not worth_retrying(error, diagnosis, args, started):
                return failure(args, error, diagnosis, repairs)
            try:
                repairs = apply_repairs(diagnosis.repairs, args, started)
            except Blocked as broken:
                return failure(args, broken, diagnosis, repairs)
            progress(
                started,
                f"retrying the start after {diagnosis.cause} failure: {error}"
                f" (first log: {keep_first_log(server)})",
            )
            continue
        outcome = {
            "ready": True,
            "server_url": f"http://localhost:{args.port}",
            "projects": projects,
            "pid": server.process.pid,
            "started_in_seconds": int(time.time() - started),
            "repairs": repairs,
            "log": str(server.log),
        }
        if warmed:
            outcome["warmed"] = warmed
        return outcome


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    start_parser = commands.add_parser("start")
    start_parser.add_argument("--log", required=True)
    start_parser.add_argument("--apps", required=True, type=split_list)
    start_parser.add_argument("--project", default="")
    start_parser.add_argument("--route", default="")
    start_parser.add_argument("--port", type=int, default=3000)
    start_parser.add_argument("--timeout", type=int, default=900)
    start_parser.add_argument("--warm", default=WARM_ROUTES)
    start_parser.add_argument("--base", default=DEFAULT_BASE)
    start_parser.set_defaults(repaired=())
    stop_parser = commands.add_parser("stop")
    stop_parser.add_argument("pid", type=int)
    return parser


def main(argv=None):
    args = build_parser().parse_args(argv)

    if args.command == "stop":
        try:
            stopped = stop_group(args.pid)
        except ValueError as error:
            sys.exit(f"setup_web: {error}")
        print(json.dumps({"stopped": stopped, "pid": args.pid}))
        return
    outcome = start(args)
    print(json.dumps(outcome))
    sys.exit(0 if outcome["ready"] else 1)


if __name__ == "__main__":
    main()
