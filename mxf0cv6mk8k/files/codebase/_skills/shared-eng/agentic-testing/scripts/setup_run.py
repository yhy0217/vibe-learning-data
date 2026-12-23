#!/usr/bin/env python3
"""Initialise one agentic-testing run and write its run context.

Usage:
  setup_run.py init --repository <owner/repo> [--pr <PR>]
                    [--source-branch <branch>] [--source-sha <sha>]
                    [--run-prefix <prefix>] [--plan-uri <uri>] [--run-dir <dir>]
                    [--set key=value ...] [--no-upload]
                    --github-access gh|mcp
  setup_run.py env
  setup_run.py fetch --locator <run-context-uri> [name ...]

`init` also emits agentic_testing.run.started with `faire metrics lifecycle` once
run.json is uploaded, unless --no-upload is given. A missing or failing `faire`
only warns on stderr; it never fails Setup.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import re
import shlex
import shutil
import subprocess  # nosec B404 - fixed git and faire argv, no shell
import sys
import tempfile
from pathlib import Path
from typing import Any, Mapping, Sequence
from urllib.parse import urlparse

RUN_ID_PATTERN = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]*")
PR_PATTERN = re.compile(r"[0-9]+")
SHA_PATTERN = re.compile(r"[0-9a-f]{40}")
RESERVED_FIELDS = (
    "github_access",
    "subject",
    "commits",
    "feature",
    "run_id",
    "repository",
    "source_branch",
    "source_sha",
    "run_context_uri",
    "run_type",
    "PR",
    "PR_HEAD_SHA",
    "resources_prefix",
    "plan_dir",
)
SHARED_ENG_ROOT = Path(__file__).resolve().parents[2]
PLATFORMS_DIR = SHARED_ENG_ROOT / "agentic-testing" / "platforms"
REPO_NAME = re.compile(r"[a-z][a-z0-9-]*")
BRANCH_PATTERN = re.compile(r"[A-Za-z0-9][A-Za-z0-9._/-]*")
PR_SETUP_FILE = "setup-pr.json"
FEATURE_SETUP_FILE = "setup-feature.json"
METRICS_NAMESPACE = "agentic_testing"
RUN_STARTED_MARKER = ".run-started"
FAIRE_TIMEOUT_SECONDS = 120
FEATURE_PREFIX = "feature-"
BRANCH_PREFIX = "branch-"
SLUG_PATTERN = re.compile(r"[a-z0-9]+(?:-[a-z0-9]+)*")
SLUG_LIMIT = 48
SLACK_CHANNEL_ID = re.compile(r"C[A-Z0-9]{8,}")
SLACK_CHANNEL_NAME = re.compile(r"[a-z0-9][a-z0-9_-]{0,79}")
SLACK_THREAD_PATH = re.compile(r"/archives/[CG][A-Z0-9]{8,}/p\d{10,}")
FEATURE_VIEWPORTS = ("desktop", "mobile", "both")
DEFAULT_FEATURE_REPOS = (
    "Faire/frontend",
    "Faire/backend",
    "Faire/ios",
    "Faire/android",
)
FEATURE_URL_HOSTS = {
    "notion_urls": ("notion.so", "notion.com", "notion.site"),
    "linear_project_url": ("linear.app",),
    "figma_urls": ("figma.com",),
    "loom_urls": ("loom.com",),
    "slack_thread_urls": ("slack.com",),
    "notion_doc_parent_url": ("notion.so", "notion.com", "notion.site"),
}
FEATURE_INPUTS = (
    "feature_name",
    "setting_names",
    "notion_urls",
    "linear_project_url",
    "figma_urls",
    "loom_urls",
    "slack_channel",
    "slack_thread_urls",
    "repos",
    "viewport",
    "notion_doc",
    "notion_doc_parent_url",
)
PULL_FILE = "pull.json"
BACKEND_REPOSITORY = "Faire/backend"
BACKEND_REMOTE = f"https://github.com/{BACKEND_REPOSITORY}"
HANDOFF = SHARED_ENG_ROOT / "agentic-testing" / "scripts" / "handoff.py"


def read_setup(
    platforms_dir: Path = PLATFORMS_DIR, file_name: str = PR_SETUP_FILE
) -> dict:
    setup_file = platforms_dir / file_name
    try:
        setup = json.loads(setup_file.read_text())
    except (OSError, json.JSONDecodeError) as error:
        raise ValueError(f"cannot read {setup_file}: {error}") from error
    if not isinstance(setup, dict):
        raise ValueError(f"{setup_file} must hold a JSON object")
    return setup


def environment(platforms_dir: Path = PLATFORMS_DIR) -> dict:
    """The environment variable names the host provides, from platforms/setup-pr.json."""
    names = read_setup(platforms_dir).get("environment")
    if not (
        isinstance(names, dict)
        and isinstance(names.get("run_id"), list)
        and names["run_id"]
        and isinstance(names.get("exported_run_id"), list)
        and isinstance(names.get("workspace_root"), str)
    ):
        raise ValueError(
            f"{PR_SETUP_FILE} needs an environment with run_id, exported_run_id and workspace_root"
        )
    return names


def resolve_run_id(env: Mapping[str, str]) -> str:
    sources = environment()["run_id"]
    for name in sources:
        value = env.get(name, "").strip()
        if value:
            if not RUN_ID_PATTERN.fullmatch(value):
                raise ValueError(f"{name} is not a valid run id: {value!r}")
            return value
    raise ValueError(f"no run id: set {' or '.join(sources)}")


def resolve_workspace_root(env: Mapping[str, str]) -> str:
    name = environment()["workspace_root"]
    return env.get(name, "").strip() or str(SHARED_ENG_ROOT.parent)


def git_output(path: Path, *args: str) -> str | None:
    """Run git in `path`.

    Returns:
        Stripped stdout, or None when `path` is not a directory or git reports
        it is not a git repository.

    Raises:
        ValueError: git cannot run, times out, or fails for any other reason.
    """
    if not path.is_dir():
        return None
    try:
        result = subprocess.run(  # nosec B603 B607 - fixed git argv, no shell
            ["git", "-C", str(path), *args],
            capture_output=True,
            text=True,
            check=False,
            timeout=60,
        )
    except (OSError, subprocess.TimeoutExpired) as error:
        raise ValueError(f"cannot run git in {path}: {error}") from error
    if result.returncode == 0:
        return result.stdout.strip()
    stderr = result.stderr.strip()
    if "not a git repository" in stderr:
        return None
    # stderr, never the origin URL, which can hold a token
    raise ValueError(f"git failed in {path}: {stderr or f'exit {result.returncode}'}")


def backend_commit(workspace_root: str) -> dict[str, str] | None:
    """Return Faire/backend's main head as a `commits` entry.

    Every stage that reads backend code reads it at this commit. Reads the
    remote, so no local checkout is needed. Returns None when git cannot read
    the remote head; the run then carries no backend entry and no stage reads
    backend code.
    """
    try:
        out = git_output(
            Path(workspace_root), "ls-remote", BACKEND_REMOTE, "refs/heads/main"
        )
    except ValueError as error:
        warn(f"backend main head: {error}")
        return None
    sha = out.split()[0] if out else ""
    if not SHA_PATTERN.fullmatch(sha):
        return None
    return {"repository": BACKEND_REPOSITORY, "sha": sha}


def check_checkout(root: Path, repo: str) -> None:
    """Check that `root/repo` is a checkout root whose origin is Faire/`repo`.

    Raises:
        ValueError: the name is not a repository name, the path is not a
            checkout root, the origin is another repository, or git fails.
    """
    if not REPO_NAME.fullmatch(repo):
        raise ValueError(f"not a repository name: {repo!r}")
    path = root / repo
    toplevel = git_output(path, "rev-parse", "--show-toplevel")
    if toplevel is None or Path(toplevel).resolve() != path.resolve():
        raise ValueError(f"{path} is not the root of a git checkout")
    origin = git_output(path, "remote", "get-url", "origin") or ""
    expected = re.compile(
        rf"(?:https://(?:[^@/]+@)?github\.com/|git@github\.com:|ssh://git@github\.com/)"
        rf"Faire/{re.escape(repo)}(?:\.git)?/?",
        re.IGNORECASE,  # GitHub treats org and repository names as case-insensitive
    )
    if not expected.fullmatch(origin):
        raise ValueError(f"{path} origin is not github.com/Faire/{repo}")


def host_workspace_root(env: Mapping[str, str], repos: Sequence[str]) -> str:
    """This host's workspace root, checked to hold each repository's checkout."""
    root = Path(resolve_workspace_root(env))
    if not root.is_absolute() or not root.is_dir():
        raise ValueError(f"workspace root is not an absolute directory: {str(root)!r}")
    for repo in repos:
        check_checkout(root, repo)
    return str(root)


def default_run_dir(run_id: str) -> Path:
    return Path(tempfile.gettempdir()) / f"agentic-testing-{run_id}"


def render_exports(env: Mapping[str, str]) -> str:
    run_id = resolve_run_id(env)
    names = environment()
    exports = {
        names["workspace_root"]: resolve_workspace_root(env),
        **{name: run_id for name in names["exported_run_id"]},
        "RUN_DIR": str(default_run_dir(run_id)),
    }
    return "".join(f"export {k}={shlex.quote(v)}\n" for k, v in exports.items())


def parse_field(text: str) -> tuple[str, Any]:
    key, separator, raw = text.partition("=")
    if not separator or not key:
        raise ValueError(f"--set needs key=value, got {text!r}")
    try:
        return key, json.loads(raw)
    except json.JSONDecodeError:
        return key, raw


def check_timeouts(value: Any, origin: str) -> None:
    if not (
        isinstance(value, dict)
        and value
        and all(
            isinstance(minutes, int) and not isinstance(minutes, bool) and minutes > 0
            for minutes in value.values()
        )
    ):
        raise ValueError(
            f"{origin} timeouts_minutes must map each stage to a positive number of minutes"
        )


def check_critique_apply(value: Any, origin: str) -> None:
    if not isinstance(value, bool):
        raise ValueError(f"{origin} critique_apply must be true or false")


def slugify(text: str) -> str:
    slug = "-".join(re.findall(r"[a-z0-9]+", text.lower()))[:SLUG_LIMIT].rstrip("-")
    if not slug:
        raise ValueError(f"cannot make a slug from {text!r}")
    return slug


def feature_list(value: Any, name: str) -> list[str]:
    if value is None:
        return []
    items = value.split(",") if isinstance(value, str) else value
    if not isinstance(items, list) or not all(isinstance(i, str) for i in items):
        raise ValueError(f"feature {name} must be a list of strings")
    cleaned = [item.strip() for item in items if item.strip()]
    if any(re.search(r"\s", item) for item in cleaned):
        raise ValueError(f"feature {name} entries must not contain whitespace")
    return cleaned


def feature_url(url: str, name: str) -> str:
    parsed = urlparse(url)
    host = (parsed.hostname or "").lower()
    allowed = FEATURE_URL_HOSTS[name]
    if parsed.scheme != "https" or not any(
        host == suffix or host.endswith(f".{suffix}") for suffix in allowed
    ):
        raise ValueError(f"feature {name} must be an https URL on {', '.join(allowed)}")
    return url


def feature_urls(value: Any, name: str) -> list[str]:
    return [feature_url(url, name) for url in feature_list(value, name)]


def optional_feature_url(value: Any, name: str) -> str | None:
    if value is None or (isinstance(value, str) and not value.strip()):
        return None
    if not isinstance(value, str):
        raise ValueError(f"feature {name} must be a URL")
    return feature_url(value.strip(), name)


def slack_channel(value: Any) -> str:
    if not isinstance(value, str):
        raise ValueError("feature slack_channel must be a channel name or id")
    channel = value.strip().removeprefix("#")
    if not (
        SLACK_CHANNEL_ID.fullmatch(channel) or SLACK_CHANNEL_NAME.fullmatch(channel)
    ):
        raise ValueError(
            "feature slack_channel must be a channel id such as C0123456789 "
            "or a lowercase channel name"
        )
    return channel


def slack_thread_url(url: str) -> str:
    feature_url(url, "slack_thread_urls")
    if not SLACK_THREAD_PATH.fullmatch(urlparse(url).path):
        raise ValueError(
            "feature slack_thread_urls must be message links, "
            "https://<workspace>.slack.com/archives/<channel id>/p<timestamp>"
        )
    return url


def optional_slack_channel(value: Any) -> str | None:
    if not value:
        return None
    return slack_channel(value)


def slack_thread_urls(value: Any) -> list[str] | None:
    urls = [slack_thread_url(url) for url in feature_list(value, "slack_thread_urls")]
    return urls or None


def feature_flag(value: Any, name: str, default: bool) -> bool:
    if value is None:
        return default
    if not isinstance(value, bool):
        raise ValueError(f"feature {name} must be true or false")
    return value


def feature_name(value: Any) -> str:
    if not isinstance(value, str) or not value.strip():
        raise ValueError("feature runs need feature_name")
    name = " ".join(value.split())
    if len(name) > 200:
        raise ValueError("feature_name must be at most 200 characters")
    return name


def feature_setting_names(value: Any) -> list[str]:
    names = feature_list(value, "setting_names")
    if not names:
        raise ValueError("feature runs need at least one setting_names entry")
    return names


def feature_repos(value: Any) -> list[str]:
    repos = feature_list(value, "repos") or list(DEFAULT_FEATURE_REPOS)
    return list(dict.fromkeys(normalize_repository(repo)[0] for repo in repos))


def feature_viewport(value: Any) -> str:
    if value not in FEATURE_VIEWPORTS:
        raise ValueError(
            f"feature viewport must be one of {', '.join(FEATURE_VIEWPORTS)}"
        )
    return value


def build_feature(inputs: Mapping[str, Any]) -> dict[str, Any]:
    """The run's feature object, from the run prompt's inputs, validated and defaulted."""
    unknown = sorted(set(inputs) - set(FEATURE_INPUTS))
    if unknown:
        raise ValueError(f"unknown feature input: {', '.join(unknown)}")
    name = feature_name(inputs.get("feature_name"))
    feature = {
        "feature_name": name,
        "slug": slugify(name),
        "setting_names": feature_setting_names(inputs.get("setting_names")),
        "notion_urls": feature_urls(inputs.get("notion_urls"), "notion_urls"),
        "figma_urls": feature_urls(inputs.get("figma_urls"), "figma_urls"),
        "loom_urls": feature_urls(inputs.get("loom_urls"), "loom_urls"),
        "linear_project_url": optional_feature_url(
            inputs.get("linear_project_url"), "linear_project_url"
        ),
        "slack_channel": optional_slack_channel(inputs.get("slack_channel")),
        "slack_thread_urls": slack_thread_urls(inputs.get("slack_thread_urls")),
        "repos": feature_repos(inputs.get("repos")),
        "viewport": feature_viewport(inputs.get("viewport", "both")),
        "notion_doc": feature_flag(inputs.get("notion_doc"), "notion_doc", True),
        "notion_doc_parent_url": optional_feature_url(
            inputs.get("notion_doc_parent_url"), "notion_doc_parent_url"
        ),
    }
    return {field: value for field, value in feature.items() if value is not None}


def split_feature_inputs(fields: dict[str, Any]) -> dict[str, Any]:
    """Remove the feature inputs from the --set fields and return them as one mapping."""
    inputs: dict[str, Any] = {}
    nested = fields.pop("feature", None)
    if nested is not None:
        if not isinstance(nested, dict):
            raise ValueError("--set feature needs a JSON object")
        inputs.update(nested)
    for name in FEATURE_INPUTS:
        if name in fields:
            inputs[name] = fields.pop(name)
    return inputs


def check_fields(fields: Mapping[str, Any], origin: str) -> None:
    reserved = [key for key in fields if key in RESERVED_FIELDS]
    if reserved:
        raise ValueError(f"{origin} cannot set {', '.join(reserved)}")


def fill(value: Any, replacements: Mapping[str, str]) -> Any:
    if isinstance(value, str):
        for placeholder, text in replacements.items():
            value = value.replace(placeholder, text)
        return value
    if isinstance(value, list):
        return [fill(item, replacements) for item in value]
    if isinstance(value, dict):
        return {key: fill(item, replacements) for key, item in value.items()}
    return value


def normalize_repository(repository: str) -> tuple[str, str]:
    repo = repository.removeprefix("Faire/")
    if not REPO_NAME.fullmatch(repo):
        raise ValueError(f"invalid repository: {repository!r}")
    return f"Faire/{repo}", repo


def validate_branch(branch: str) -> None:
    invalid_parts = ("..", "//", "@{")
    if (
        not BRANCH_PATTERN.fullmatch(branch)
        or any(part in branch for part in invalid_parts)
        or branch.endswith(("/", ".", ".lock"))
    ):
        raise ValueError(f"invalid source branch: {branch!r}")


def load_pull(path: Path) -> dict:
    try:
        pull = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError) as error:
        raise ValueError(f"cannot read {path}: {error}") from error
    if not isinstance(pull, dict):
        raise ValueError(f"{path} must hold the pull request as a JSON object")
    return pull


def resolve_source_context(
    repository: str,
    pr: str | None,
    source_branch: str | None,
    source_sha: str | None,
    pull: Mapping[str, Any] | None = None,
) -> dict[str, str]:
    full_repository, _ = normalize_repository(repository)
    if source_sha and not SHA_PATTERN.fullmatch(source_sha):
        raise ValueError("source_sha must be 40 lowercase hex characters")
    if pr:
        if not PR_PATTERN.fullmatch(pr):
            raise ValueError(f"PR must be digits, got {pr!r}")
        if pull is None:
            raise ValueError(
                f"a PR run needs {PULL_FILE}, the pull request from GitHub"
            )
        head = pull.get("head") if isinstance(pull.get("head"), dict) else {}
        resolved_pr = str(pull.get("number", ""))
        branch = head.get("ref")
        sha = head.get("sha")
        if resolved_pr != pr or not isinstance(branch, str):
            raise ValueError("GitHub returned an invalid pull request source context")
        validate_branch(branch)
        if not isinstance(sha, str) or not SHA_PATTERN.fullmatch(sha):
            raise ValueError("GitHub returned an invalid pull request head SHA")
        if source_branch and source_branch != branch:
            raise ValueError(
                f"pull request head branch is {branch!r}, not {source_branch!r}"
            )
        if source_sha and source_sha != sha:
            raise ValueError(
                f"pull request head moved: expected {source_sha}, resolved {sha}"
            )
        return {
            "repository": full_repository,
            "source_branch": branch,
            "source_sha": sha,
            "PR": pr,
            "PR_HEAD_SHA": sha,
        }

    branch = source_branch or "main"
    validate_branch(branch)
    if not source_sha:
        raise ValueError("a branch run needs --source-sha, the branch head from GitHub")
    return {
        "repository": full_repository,
        "source_branch": branch,
        "source_sha": source_sha,
    }


def build_run_context(
    env: Mapping[str, str],
    repo: str,
    source: Mapping[str, str],
    run_dir: Path,
    run_prefix: str | None = None,
    plan_uri: str | None = None,
    set_fields: Sequence[str] = (),
    defaults: Mapping[str, Any] | None = None,
) -> dict:
    repository, normalized_repo = normalize_repository(repo)
    if source.get("repository") != repository:
        raise ValueError("resolved repository does not match the requested repository")
    branch = source.get("source_branch", "")
    sha = source.get("source_sha", "")
    if not isinstance(branch, str) or not isinstance(sha, str):
        raise ValueError("resolved source branch and SHA must be strings")
    validate_branch(branch)
    if not SHA_PATTERN.fullmatch(sha):
        raise ValueError("source_sha must be 40 lowercase hex characters")
    pr = source.get("PR")
    if pr is not None and not isinstance(pr, str):
        raise ValueError("resolved PR must be a string")
    if pr and not PR_PATTERN.fullmatch(pr):
        raise ValueError(f"PR must be digits, got {pr!r}")
    if pr and source.get("PR_HEAD_SHA") != sha:
        raise ValueError("resolved PR_HEAD_SHA does not match source_sha")
    defaults = dict(defaults or {})
    check_fields(defaults, "platform setup")
    chosen: dict[str, Any] = {**defaults}
    if run_prefix:
        chosen["run_prefix"] = run_prefix
    if plan_uri:
        chosen["plan_uri"] = plan_uri
    chosen_set = dict(parse_field(text) for text in set_fields)
    feature_inputs = split_feature_inputs(chosen_set)
    check_fields(chosen_set, "--set")
    chosen.update(chosen_set)
    if "timeouts_minutes" in chosen:
        check_timeouts(chosen["timeouts_minutes"], "Setup")
    chosen.setdefault("critique_apply", False)
    check_critique_apply(chosen["critique_apply"], "Setup")
    if pr and feature_inputs:
        raise ValueError("feature inputs apply to feature runs, not PR runs")
    feature = build_feature(feature_inputs) if feature_inputs else None
    if not chosen.get("run_prefix"):
        raise ValueError(
            "no run prefix: pass --run-prefix or give the platform an S3 run prefix"
        )

    run_id = resolve_run_id(env)
    base = {
        "<repo>": normalized_repo,
        "<PR>": pr or "",
        "<run_id>": run_id,
        "<RUN_ID>": run_id,
    }
    subject = pr or (
        f"{FEATURE_PREFIX}{feature['slug']}"
        if feature
        else f"{BRANCH_PREFIX}{slugify(branch)}"
    )
    base["<subject>"] = subject
    prefix = fill(chosen.pop("run_prefix"), base).rstrip("/")
    filled = fill(chosen, {**base, "<run_prefix>": prefix})
    context = {
        "run_id": run_id,
        "repository": repository,
        "source_branch": branch,
        "source_sha": sha,
        "subject": subject,
        "commits": [{"repository": repository, "sha": sha}],
        "run_prefix": prefix,
        "run_context_uri": f"{prefix}/run.json",
        "resources_prefix": f"{prefix}/resources",
        "plan_dir": str(run_dir / (f"PR_{pr}" if pr else "plan")),
        **{
            "plan_uri": f"{prefix}/test_plan.json",
            "workspace_root": resolve_workspace_root(env),
            **filled,
        },
    }
    if pr:
        context["PR"] = pr
        context["PR_HEAD_SHA"] = sha
    context["run_type"] = "feature" if feature else "PR"
    if feature:
        context["feature"] = feature
    return context


def table_value(text: str, field: str) -> str | None:
    row = re.search(
        rf"^\|\s*{re.escape(field)}\s*\|\s*`([^`]+)`\s*\|", text, re.MULTILINE
    )
    return row.group(1) if row else None


def has_feature_inputs(set_fields: Sequence[str]) -> bool:
    return bool(split_feature_inputs(dict(parse_field(text) for text in set_fields)))


def load_platform(
    repo: str,
    platforms_dir: Path = PLATFORMS_DIR,
    pr_run: bool = True,
    feature_run: bool = False,
) -> dict:
    if not REPO_NAME.fullmatch(repo):
        raise ValueError(f"invalid repo name: {repo!r}")
    file_name = FEATURE_SETUP_FILE if feature_run else PR_SETUP_FILE
    defaults = read_setup(platforms_dir, file_name)
    defaults.pop("environment", None)
    check_timeouts(defaults.get("timeouts_minutes"), file_name)
    if "critique_apply" in defaults:
        check_critique_apply(defaults["critique_apply"], file_name)
    for values_file in sorted(platforms_dir.glob("*.md")):
        text = values_file.read_text()
        if table_value(text, "Repository") != f"Faire/{repo}":
            continue
        prefix = table_value(text, "S3 run prefix")
        if pr_run and prefix:
            defaults["run_prefix"] = prefix
    return defaults


def write_run_context(context: dict, run_dir: Path) -> None:
    path = run_dir / "run.json"
    text = json.dumps(context, indent=2) + "\n"
    if path.exists():
        if path.read_text() == text:
            return
        raise ValueError(f"{path} already exists; the run context is written once")
    run_dir.mkdir(parents=True, exist_ok=True)
    path.write_text(text)


def load_handoff():
    spec = importlib.util.spec_from_file_location("handoff", HANDOFF)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def call_handoff(action: str, what: str, *args: Any) -> None:
    try:
        getattr(load_handoff(), action)(*args)
    except SystemExit as error:
        raise ValueError(f"{what} failed: {error}") from error


def upload_run_context(context: dict, run_dir: Path) -> None:
    call_handoff(
        "upload",
        "uploading run.json",
        context["run_prefix"],
        "run.json",
        str(run_dir / "run.json"),
    )


def warn(message: str) -> None:
    print(f"setup_run: {message}", file=sys.stderr)


def run_started_command(
    faire: str, context: Mapping[str, Any], repo: str, run_dir: Path
) -> list[str]:
    return [
        faire, "metrics", "lifecycle",
        "--event", "started",
        "--metric", f"{METRICS_NAMESPACE}.run",
        "--instance-id", "pipeline",
        "--state-dir", str(run_dir / "metrics"),
        "--tag", f"repo={repo}",
        "--tag", "agent_version=unified",
        "--tag", f"run_type={context['run_type']}",
        "--tag", f"run_id={context['run_id']}",
        "--tag", f"pr_number={context.get('PR', 'N/A')}",
        "--attribute", f"commit_sha={context['source_sha']}",
    ]  # fmt: skip


def emit_run_started(context: Mapping[str, Any], repo: str, run_dir: Path) -> None:
    """Emit run.started once per run; metrics must never fail Setup."""
    marker = run_dir / RUN_STARTED_MARKER
    if marker.exists():
        return
    faire = shutil.which("faire")
    if not faire:
        warn("faire is not on PATH; run metrics are skipped")
        return
    try:
        result = subprocess.run(  # nosec B603 - fixed faire argv, no shell
            run_started_command(faire, context, repo, run_dir),
            capture_output=True,
            text=True,
            timeout=FAIRE_TIMEOUT_SECONDS,
        )
    except (OSError, subprocess.SubprocessError) as error:
        warn(f"faire metrics lifecycle did not run: {error}")
        return
    if result.returncode:
        detail = (result.stderr or result.stdout).strip().splitlines()
        warn(
            f"faire metrics lifecycle exited {result.returncode}: "
            f"{detail[-1] if detail else 'no output'}"
        )
        return
    marker.write_text(result.stdout.strip() + "\n")


def run_init(args: argparse.Namespace) -> int:
    run_dir = (
        Path(args.run_dir)
        if args.run_dir
        else default_run_dir(resolve_run_id(os.environ))
    )
    repository, repo = normalize_repository(args.repository)
    source = resolve_source_context(
        repository,
        args.pr,
        args.source_branch,
        args.source_sha,
        load_pull(run_dir / PULL_FILE) if args.pr else None,
    )
    context = build_run_context(
        os.environ,
        repo,
        source,
        run_dir,
        args.run_prefix,
        args.plan_uri,
        args.set,
        load_platform(
            repo, pr_run=bool(args.pr), feature_run=has_feature_inputs(args.set)
        ),
    )
    context["github_access"] = args.github_access
    if context["repository"] != BACKEND_REPOSITORY:
        backend = backend_commit(context["workspace_root"])
        if backend:
            context["commits"].append(backend)
        else:
            warn("no Faire/backend main head; no stage will read backend code")
    write_run_context(context, run_dir)
    if not args.no_upload:
        upload_run_context(context, run_dir)
        emit_run_started(context, repo, run_dir)
    print(json.dumps(context, indent=2))
    return 0


def run_prefix_for(repo: str, pr: str, run_id: str) -> str:
    if not PR_PATTERN.fullmatch(pr):
        raise ValueError(f"PR must be digits, got {pr!r}")
    if not RUN_ID_PATTERN.fullmatch(run_id):
        raise ValueError(f"not a valid run id: {run_id!r}")
    template = load_platform(repo)["run_prefix"]
    base = {"<repo>": repo, "<PR>": pr, "<run_id>": run_id, "<RUN_ID>": run_id}
    return fill(template, base).rstrip("/")


RUN_JSON = "run.json"


def run_id_from(env: Mapping[str, str]) -> str:
    name = environment()["run_id"][0]
    run_id = env.get(name, "").strip()
    if not RUN_ID_PATTERN.fullmatch(run_id):
        raise ValueError(f"{name} is missing or invalid: {run_id!r}")
    return run_id


def check_name(name: str) -> None:
    if name.startswith("/") or ".." in name.split("/"):
        raise ValueError(f"{name!r} must be relative and stay under the run prefix")


def download(uri: str, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    call_handoff("download", f"downloading {uri}", uri, str(path), None)


def validate_fetched_context(context: Any, locator: str, run_id: str) -> dict:
    if not isinstance(context, dict):
        raise ValueError("run.json must hold a JSON object")
    required = {
        "run_id": RUN_ID_PATTERN,
        "repository": re.compile(r"Faire/[a-z][a-z0-9-]*"),
        "source_branch": BRANCH_PATTERN,
        "source_sha": SHA_PATTERN,
        "run_context_uri": re.compile(r"s3://.+/run\.json"),
        "run_prefix": re.compile(r"s3://.+"),
    }
    for field, pattern in required.items():
        value = context.get(field)
        if not isinstance(value, str) or not pattern.fullmatch(value):
            raise ValueError(f"run.json has invalid {field}")
    if context["run_id"] != run_id:
        raise ValueError(
            f"run.json belongs to run {context['run_id']!r}, not {run_id!r}"
        )
    if context["run_context_uri"] != locator:
        raise ValueError("run.json locator does not match the supplied locator")
    if context["run_prefix"].rstrip("/") + f"/{RUN_JSON}" != locator:
        raise ValueError("run.json prefix does not match its locator")
    validate_run_type(context)
    validate_subject_and_commits(context)
    if context.get("github_access", "gh") not in ("gh", "mcp"):
        raise ValueError("run.json github_access must be gh or mcp")
    return context


def validate_run_type(context: Mapping[str, Any]) -> None:
    """A PR run tests a PR or a commit/branch; a feature run needs its feature inputs."""
    run_type = context.get("run_type")
    if run_type == "PR":
        if "feature" in context:
            raise ValueError("PR run.json must not have a feature object")
        if "PR" in context or "PR_HEAD_SHA" in context:
            pr = context.get("PR")
            if not isinstance(pr, str) or not PR_PATTERN.fullmatch(pr):
                raise ValueError("run.json has invalid PR")
            if context.get("PR_HEAD_SHA") != context["source_sha"]:
                raise ValueError("run.json PR_HEAD_SHA does not match source_sha")
        elif "subject" not in context:
            raise ValueError("PR run.json needs a PR number or a branch subject")
    elif run_type == "feature":
        if "PR" in context or "PR_HEAD_SHA" in context:
            raise ValueError("feature run.json must not have PR compatibility fields")
        # An older Setup wrote branch runs as run_type feature with no subject and no feature.
        if "feature" in context:
            validate_feature(context["feature"])
        elif "subject" in context:
            raise ValueError("feature run.json needs a feature object")
    else:
        raise ValueError("run.json has invalid run_type")


def validate_feature(feature: Any) -> None:
    if not isinstance(feature, dict):
        raise ValueError("run.json has an invalid feature object")
    inputs = {field: value for field, value in feature.items() if field != "slug"}
    try:
        rebuilt = build_feature(inputs)
    except ValueError as error:
        raise ValueError(f"run.json feature object: {error}") from error
    if rebuilt != feature:
        raise ValueError("run.json feature object does not match what Setup writes")


def validate_subject_and_commits(context: Mapping[str, Any]) -> None:
    """Check the subject, commits, feature, timeouts, and critique_apply fields.

    A run.json older than a field has none.
    """
    if "timeouts_minutes" in context:
        check_timeouts(context["timeouts_minutes"], "run.json")
    if "critique_apply" in context:
        check_critique_apply(context["critique_apply"], "run.json")
    if "subject" in context and context["subject"] != expected_subject(context):
        raise ValueError("run.json subject does not match its run")
    commits = context.get("commits")
    if commits is not None:
        if not (
            isinstance(commits, list)
            and commits
            and all(
                isinstance(commit, dict)
                and isinstance(commit.get("sha"), str)
                and SHA_PATTERN.fullmatch(commit["sha"])
                for commit in commits
            )
        ):
            raise ValueError("run.json has invalid commits")
        if commits[0]["sha"] != context["source_sha"]:
            raise ValueError("run.json first commit does not match source_sha")


def expected_subject(context: Mapping[str, Any]) -> str:
    if context["run_type"] == "feature":
        return f"{FEATURE_PREFIX}{context['feature']['slug']}"
    if "PR" in context:
        return context["PR"]
    return f"{BRANCH_PREFIX}{slugify(context['source_branch'])}"


def fetch(env: Mapping[str, str], locator: str, names: Sequence[str]) -> list[Path]:
    run_id = run_id_from(env)
    if not locator.startswith("s3://") or not locator.endswith(f"/{RUN_JSON}"):
        raise ValueError("--locator must be an s3:// URI ending in /run.json")
    for name in names:
        check_name(name)
    run_dir = default_run_dir(run_id)
    run_json = run_dir / RUN_JSON
    if not run_json.exists():
        download(locator, run_json)
    try:
        context = validate_fetched_context(
            json.loads(run_json.read_text()), locator, run_id
        )
    except (OSError, json.JSONDecodeError) as error:
        raise ValueError(f"cannot read downloaded run.json: {error}") from error
    repo = context["repository"].split("/", 1)[1]
    root = host_workspace_root(env, list(dict.fromkeys((repo, "shared-eng"))))
    if context.get("workspace_root") != root:
        # This host's copy: the coordinator's root can be another host's path.
        context["workspace_root"] = root
        run_json.write_text(json.dumps(context, indent=2) + "\n")
    prefix = context["run_prefix"]
    paths = [run_json]
    for name in names:
        path = run_dir / name
        if not path.exists():
            download(f"{prefix}/{name}", path)
        paths.append(path)
    return paths


def run_fetch(args: argparse.Namespace) -> int:
    locator = args.locator
    if not locator:
        if not args.repo or not args.pr:
            raise ValueError("fetch needs --locator")
        locator = (
            f"{run_prefix_for(args.repo, args.pr, run_id_from(os.environ))}/run.json"
        )
    paths = fetch(os.environ, locator, args.names)
    print("\n".join(str(path) for path in paths))
    return 0


def run_env(_args: argparse.Namespace) -> int:
    sys.stdout.write(render_exports(os.environ))
    return 0


def parser() -> argparse.ArgumentParser:
    root = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    commands = root.add_subparsers(dest="command", required=True)
    init = commands.add_parser("init")
    init.add_argument("--repository", "--repo", dest="repository", required=True)
    init.add_argument("--pr")
    init.add_argument("--source-branch")
    init.add_argument("--source-sha", "--sha", dest="source_sha")
    init.add_argument("--run-prefix")
    init.add_argument("--plan-uri")
    init.add_argument("--run-dir")
    init.add_argument("--set", action="append", default=[])
    init.add_argument("--no-upload", action="store_true")
    init.add_argument("--github-access", choices=("gh", "mcp"), required=True)
    init.set_defaults(handler=run_init)
    commands.add_parser("env").set_defaults(handler=run_env)
    fetch_parser = commands.add_parser("fetch")
    fetch_parser.add_argument("--locator")
    fetch_parser.add_argument("--repo")
    fetch_parser.add_argument("--pr")
    fetch_parser.add_argument("names", nargs="*")
    fetch_parser.set_defaults(handler=run_fetch)
    return root


def main(argv: Sequence[str] | None = None) -> int:
    args = parser().parse_args(argv)
    try:
        return args.handler(args)
    except ValueError as error:
        print(f"setup_run: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
