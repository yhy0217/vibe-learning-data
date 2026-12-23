#!/usr/bin/env python3
"""Upload or download an agentic testing handoff file through the run's S3 prefix.

Shared by every platform's agentic testing pipeline: it accepts the Android, iOS,
and web run prefixes and the report location. Prints JSON. Credentials come from the
Linux agent's ambient AWS identity. On Linux, installs AWS CLI v2 into ~/.local
when `aws` is missing. Never runs on a Mac. Standard library only.

Usage: handoff.py upload <run_prefix> <path> <local file or directory>
       handoff.py upload-seed-recipe <seed_input.json> <local directory>
       handoff.py download <s3_uri> <local> [--sha256 <hex>]
       handoff.py check

upload-seed-recipe uploads Seed's recipe folder into the folder that holds
seed_input.json's `seeded_uri`, named after its `scenario`'s `id`:
`<scenario_id>_seed_recipe_reseed_<critique_mode>` when its `critique_verdict_uri`
is set, and `<scenario_id>_seed_recipe` otherwise. It refuses a folder that already
exists, so a recipe is never overwritten.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess  # nosec B404 - fixed aws and installer argv, no shell
import sys
import tempfile
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

ROOTS = (
    "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/android-PR_",
    "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/ios-PR_",
    "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/frontend/",
)
REPORT_ROOT = re.compile(
    r"s3://faire-us-east-1-tools2-e2e-data/test-artifacts/"
    r"(?:[0-9]+|feature-[a-z0-9]+(?:-[a-z0-9]+)*)/[A-Za-z0-9][A-Za-z0-9._-]*"
)
ACL = ("--acl", "bucket-owner-full-control")
AWS_CLI_URLS = {
    "x86_64": "https://awscli.amazonaws.com/awscli-exe-linux-x86_64.zip",
    "amd64": "https://awscli.amazonaws.com/awscli-exe-linux-x86_64.zip",
    "aarch64": "https://awscli.amazonaws.com/awscli-exe-linux-aarch64.zip",
    "arm64": "https://awscli.amazonaws.com/awscli-exe-linux-aarch64.zip",
}


def fail(message: str):
    sys.exit(f"handoff: {message}")


def on_mac() -> bool:
    return sys.platform == "darwin"


def has_parent_segment(uri: str) -> bool:
    return ".." in uri.split("/")


def under_run_prefix(uri: str) -> bool:
    return uri.startswith(ROOTS) and not has_parent_segment(uri)


def home_dir(env: dict) -> Path:
    return Path(env["HOME"] if env.get("HOME") else Path.home())


def local_aws_bin(env: dict) -> Path:
    return home_dir(env) / ".local" / "bin"


def with_local_aws_path(env: dict) -> dict:
    env = dict(env)
    local_bin = str(local_aws_bin(env))
    path = env.get("PATH", os.defpath)
    if local_bin not in path.split(os.pathsep):
        env["PATH"] = f"{local_bin}{os.pathsep}{path}"
    return env


def download_file(url: str, destination: Path) -> None:
    request = urllib.request.Request(url)
    try:
        with urllib.request.urlopen(  # nosec B310 - fixed https URLs from AWS_CLI_URLS
            request, timeout=120
        ) as response, destination.open("wb") as handle:
            shutil.copyfileobj(response, handle)
    except (OSError, urllib.error.URLError) as error:
        detail = error.reason if isinstance(error, urllib.error.URLError) else error
        fail(f"cannot download aws CLI: {detail}")


def extract_aws_cli(archive: Path, destination: Path) -> Path:
    try:
        with zipfile.ZipFile(archive) as bundle:
            resolved = destination.resolve()
            for info in bundle.infolist():
                target = (destination / info.filename).resolve()
                if target != resolved and resolved not in target.parents:
                    fail(f"aws CLI archive has an unsafe path: {info.filename}")
            bundle.extractall(destination)
    except zipfile.BadZipFile as error:
        fail(f"cannot extract aws CLI: {error}")
    aws_dir = destination / "aws"
    if not (aws_dir / "install").is_file():
        fail("aws CLI archive is missing install")
    executable = stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH
    for path in aws_dir.rglob("*"):
        if not path.is_file():
            continue
        relative = path.relative_to(aws_dir)
        if path.name == "install" or (
            relative.parts[:1] == ("dist",) and path.name.startswith("aws")
        ):
            path.chmod(path.stat().st_mode | executable)
    return aws_dir


def install_aws_cli(env: dict) -> None:
    url = AWS_CLI_URLS.get(os.uname().machine)
    if not url:
        fail(f"cannot install aws CLI on {sys.platform}/{os.uname().machine}")
    install_dir = home_dir(env) / ".local" / "aws-cli"
    bin_dir = local_aws_bin(env)
    bin_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        archive = tmp_path / "awscliv2.zip"
        download_file(url, archive)
        aws_dir = extract_aws_cli(archive, tmp_path)
        result = subprocess.run(  # nosec B603 - the AWS CLI installer, no shell
            [
                str(aws_dir / "install"),
                "--install-dir",
                str(install_dir),
                "--bin-dir",
                str(bin_dir),
                "--update",
            ],
            capture_output=True,
            text=True,
            env={**os.environ, "HOME": str(home_dir(env))},
        )
        if result.returncode:
            fail(f"aws CLI install failed: {(result.stderr or result.stdout).strip()}")


def ensure_aws_cli(env: dict) -> dict:
    env = with_local_aws_path(env)
    if shutil.which("aws", path=env["PATH"]):
        return env
    if on_mac():
        fail("never run aws or handoff.py on a Mac")
    install_aws_cli(env)
    if not shutil.which("aws", path=env["PATH"]):
        fail("aws CLI is not on PATH after install")
    return env


def aws(*args: str) -> subprocess.CompletedProcess:
    env = {
        **os.environ,
        "AWS_DEFAULT_REGION": os.environ.get("AWS_DEFAULT_REGION", "us-east-1"),
    }
    env = ensure_aws_cli(env)
    executable = shutil.which("aws", path=env["PATH"]) or "aws"
    try:
        return subprocess.run(  # nosec B603 - fixed aws argv, no shell
            [executable, *args], capture_output=True, text=True, env=env
        )
    except OSError as error:
        fail(f"cannot run aws: {error.strerror or error}")


def copy(source: str, destination: str, *flags: str):
    result = aws("s3", "cp", source, destination, "--no-progress", *flags)
    if result.returncode:
        fail(result.stderr.strip())


def describe(path: Path) -> dict:
    with path.open("rb") as handle:
        return {
            "sha256": hashlib.file_digest(handle, "sha256").hexdigest(),
            "size_bytes": path.stat().st_size,
        }


def check_upload_target(prefix: str, path: str) -> None:
    report_upload = REPORT_ROOT.fullmatch(prefix) and path == "results"
    if not (under_run_prefix(prefix) or report_upload) or has_parent_segment(prefix):
        fail(f"{prefix!r} is not a run prefix or the report prefix")
    if path.startswith("/") or ".." in path.split("/"):
        fail(f"path {path!r} must be relative and stay under the prefix")


def upload(prefix: str, path: str, local: str) -> dict:
    check_upload_target(prefix, path)
    source = Path(local)
    destination = f"{prefix}/{path}"
    if source.is_dir():
        destination = destination.rstrip("/") + "/"
        copy(str(source), destination, "--recursive", *ACL)
        return {"uri": destination}
    copy(str(source), destination, *ACL)
    return {"uri": destination, **describe(source)}


def folder_exists(uri: str) -> bool:
    result = aws("s3", "ls", uri)
    if result.returncode == 0:
        return bool(result.stdout.strip())
    if result.returncode == 1 and not result.stderr.strip():
        return False
    fail(f"cannot check {uri}: {(result.stderr or result.stdout).strip()}")


def upload_seed_recipe(seed_input: str, local: str) -> dict:
    try:
        fields = json.loads(Path(seed_input).read_text())
    except (OSError, ValueError) as error:
        fail(f"cannot read {seed_input}: {error}")
    if not isinstance(fields, dict):
        fail(f"{seed_input} is not a JSON object")
    seeded_uri = fields.get("seeded_uri")
    if not isinstance(seeded_uri, str) or "/" not in seeded_uri:
        fail(f"{seed_input} has no seeded_uri")
    scenario = fields.get("scenario")
    scenario_id = scenario.get("id") if isinstance(scenario, dict) else None
    if not isinstance(scenario_id, str) or not scenario_id or "/" in scenario_id:
        fail(f"{seed_input} has no scenario id")
    verdict = fields.get("critique_verdict_uri")
    if verdict is not None and not (isinstance(verdict, str) and verdict):
        fail(f"{seed_input} critique_verdict_uri must be a URI or null")
    mode = fields.get("critique_mode")
    if verdict and mode not in ("seed", "execute"):
        fail(f"{seed_input} critique_mode must be seed or execute with a verdict")
    prefix = seeded_uri.rsplit("/", 1)[0]
    name = (
        f"{scenario_id}_seed_recipe_reseed_{mode}"
        if verdict
        else f"{scenario_id}_seed_recipe"
    )
    check_upload_target(prefix, name)
    if not Path(local).is_dir():
        fail(f"{local!r} is not a directory")
    if folder_exists(f"{prefix}/{name}/"):
        fail(f"{prefix}/{name}/ already exists; a recipe is never overwritten")
    return {"uri": upload(prefix, name, local)["uri"]}


def download(uri: str, local: str, sha256: str | None) -> dict:
    if not under_run_prefix(uri):
        fail(f"{uri!r} is not under a run prefix")
    target = Path(local)
    if uri.endswith("/"):
        if sha256:
            fail("--sha256 is only supported for single-file downloads")
        copy(uri, str(target), "--recursive")
        return {"path": str(target)}
    target.parent.mkdir(parents=True, exist_ok=True)
    handle, temporary = tempfile.mkstemp(dir=target.parent, prefix=f".{target.name}.")
    os.close(handle)
    staged = Path(temporary)
    try:
        copy(uri, str(staged))
        details = describe(staged)
        if sha256 and details["sha256"] != sha256.lower():
            fail(
                f"sha256 mismatch for {uri}: expected {sha256}, got {details['sha256']}"
            )
        staged.replace(target)
    finally:
        staged.unlink(missing_ok=True)
    return {"path": str(target), **details}


def check() -> dict:
    result = aws("sts", "get-caller-identity")
    if result.returncode:
        detail = (result.stderr or result.stdout).strip().splitlines()
        fail(f"no usable AWS credentials: {detail[-1] if detail else 'unknown error'}")
    return {"ok": True}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)

    up = commands.add_parser("upload")
    up.add_argument("prefix")
    up.add_argument("path")
    up.add_argument("local")

    recipe = commands.add_parser("upload-seed-recipe")
    recipe.add_argument("seed_input")
    recipe.add_argument("local")

    down = commands.add_parser("download")
    down.add_argument("uri")
    down.add_argument("local")
    down.add_argument("--sha256")

    commands.add_parser("check")

    args = parser.parse_args(argv)
    if args.command == "upload":
        result = upload(args.prefix, args.path, args.local)
    elif args.command == "upload-seed-recipe":
        result = upload_seed_recipe(args.seed_input, args.local)
    elif args.command == "download":
        result = download(args.uri, args.local, args.sha256)
    else:
        result = check()
    print(json.dumps(result))


if __name__ == "__main__":
    main()
