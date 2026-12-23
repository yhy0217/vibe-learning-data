#!/usr/bin/env python3
import hashlib
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "handoff.py"
RESOLVE_SEED = SCRIPT.with_name("resolve_seed.py")
PREFIX = (
    "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/android-PR_123/run1/resources"
)
PLATFORM_PREFIXES = (
    PREFIX,
    "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/ios-PR_123/run1/resources",
    "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/frontend/run1/resources",
)

AWS_STUB = """#!{python}
import os, shutil, sys
from pathlib import Path

root = Path(os.environ["FAKE_S3"])
args = sys.argv[1:]
with (root / "calls.log").open("a") as log:
    log.write(" ".join(args) + "\\n")

if args[:2] == ["sts", "get-caller-identity"]:
    sys.exit("no credentials" if os.environ.get("FAKE_NO_IDENTITY") else 0)

if args[:2] == ["s3", "ls"]:
    listed = root / "objects" / args[2].removeprefix("s3://")
    if listed.is_dir() and any(listed.iterdir()):
        print("PRE " + listed.name + "/")
        sys.exit(0)
    sys.exit(1)

source, destination = args[2], args[3]
recursive = "--recursive" in args
remote = source if source.startswith("s3://") else destination
stored = root / "objects" / remote.removeprefix("s3://")
if destination.startswith("s3://"):
    if recursive:
        shutil.copytree(source, stored, dirs_exist_ok=True)
    else:
        stored.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source, stored)
else:
    if not stored.exists():
        sys.exit("no such object")
    if recursive:
        shutil.copytree(stored, destination, dirs_exist_ok=True)
    else:
        Path(destination).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(stored, destination)
"""

INSTALL_SCRIPT = """#!/bin/sh
BIN=""
DIR="$(cd "$(dirname "$0")" && pwd)"
while [ $# -gt 0 ]; do
  case "$1" in
    --bin-dir) BIN="$2"; shift 2 ;;
    --install-dir) shift 2 ;;
    --update) shift ;;
    *) shift ;;
  esac
done
if [ -z "$BIN" ]; then
  echo "missing --bin-dir" >&2
  exit 1
fi
mkdir -p "$BIN"
cp "$DIR/dist/aws" "$BIN/aws"
chmod +x "$BIN/aws"
"""


def load_handoff():
    spec = importlib.util.spec_from_file_location("handoff", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def write_zip(path: Path, entries: dict[str, bytes]) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w") as bundle:
        for name, content in entries.items():
            bundle.writestr(name, content)
    return path


class HandoffTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.home = self.root / "home"
        self.home.mkdir()
        stub_directory = self.root / "bin"
        stub_directory.mkdir()
        self.stub = stub_directory / "aws"
        self.stub.write_text(AWS_STUB.format(python=sys.executable))
        self.stub.chmod(0o755)
        (self.root / "fake-s3").mkdir()
        self.env = {
            "PATH": f"{stub_directory}{os.pathsep}/usr/bin{os.pathsep}/bin",
            "HOME": str(self.home),
            "FAKE_S3": str(self.root / "fake-s3"),
        }
        self.handoff = load_handoff()

    def run_handoff(self, *args, env=None):
        return subprocess.run(
            [sys.executable, str(SCRIPT), *args],
            capture_output=True,
            text=True,
            env=env or self.env,
        )

    def write(self, name, content=b"payload"):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(content)
        return path

    def install_stub_under_home_local_bin(self):
        local_bin = self.home / ".local" / "bin"
        local_bin.mkdir(parents=True, exist_ok=True)
        shutil.copy(self.stub, local_bin / "aws")
        (local_bin / "aws").chmod(0o755)
        return local_bin / "aws"

    def fake_cli_zip(self, install_body=INSTALL_SCRIPT):
        return write_zip(
            self.root / "awscliv2.zip",
            {
                "aws/install": install_body.encode(),
                "aws/dist/aws": self.stub.read_bytes(),
            },
        )

    def fake_download(self, archive):
        def download(_url, destination):
            shutil.copyfile(archive, destination)

        return download

    def install_aws_cli_from(self, archive):
        with mock.patch.object(
            self.handoff, "download_file", side_effect=self.fake_download(archive)
        ), mock.patch.object(
            self.handoff.os, "uname", return_value=mock.Mock(machine="x86_64")
        ):
            self.handoff.install_aws_cli(
                {"HOME": str(self.home), "PATH": "/nonexistent"}
            )

    def test_upload_file_prints_uri_hash_and_size_and_sets_the_acl(self):
        apk = self.write("app.apk", b"apk-bytes")

        result = self.run_handoff("upload", PREFIX, "build/retailer.apk", str(apk))

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            {
                "uri": f"{PREFIX}/build/retailer.apk",
                "sha256": hashlib.sha256(b"apk-bytes").hexdigest(),
                "size_bytes": 9,
            },
            json.loads(result.stdout),
        )
        calls = (self.root / "fake-s3" / "calls.log").read_text()
        self.assertIn("--acl bucket-owner-full-control", calls)

    def test_upload_and_download_work_under_every_platform_prefix(self):
        artifact = self.write("artifact.bin", b"artifact-bytes")
        expected = hashlib.sha256(b"artifact-bytes").hexdigest()

        for prefix in PLATFORM_PREFIXES:
            with self.subTest(prefix=prefix):
                uploaded = self.run_handoff(
                    "upload", prefix, "build/artifact.bin", str(artifact)
                )
                downloaded = self.run_handoff(
                    "download",
                    f"{prefix}/build/artifact.bin",
                    str(self.root / "out" / prefix.split("/")[4] / "artifact.bin"),
                    "--sha256",
                    expected,
                )

                self.assertEqual(0, uploaded.returncode, uploaded.stderr)
                self.assertEqual(0, downloaded.returncode, downloaded.stderr)
                self.assertEqual(expected, json.loads(downloaded.stdout)["sha256"])

    def test_upload_rejects_a_parent_directory_in_a_run_prefix(self):
        apk = self.write("app.apk")

        result = self.run_handoff(
            "upload", f"{PREFIX}/../../x", "build/a.apk", str(apk)
        )

        self.assertNotEqual(0, result.returncode)
        self.assertIn("is not a run prefix", result.stderr)
        self.assertFalse((self.root / "fake-s3" / "calls.log").exists())

    def test_download_rejects_a_foreign_uri(self):
        result = self.run_handoff(
            "download", "s3://other-bucket/x/build/a.apk", str(self.root / "a.apk")
        )

        self.assertNotEqual(0, result.returncode)
        self.assertIn("is not under a run prefix", result.stderr)

    def test_upload_directory_copies_recursively(self):
        self.write("run/01.png", b"one")

        result = self.run_handoff(
            "upload", PREFIX, "execute/s1/attempt-1", str(self.root / "run")
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            {"uri": f"{PREFIX}/execute/s1/attempt-1/"}, json.loads(result.stdout)
        )
        calls = (self.root / "fake-s3" / "calls.log").read_text()
        self.assertIn("--recursive", calls)

    def seed_input(self, seeded_name, verdict=None, prefix=PREFIX, **fields):
        doc = {
            "seeded_uri": f"{prefix}/{seeded_name}",
            "critique_verdict_uri": verdict,
            "scenario": {"id": "orders"},
            **fields,
        }
        path = (
            self.root / f"seed_input_{len(list(self.root.glob('seed_input_*')))}.json"
        )
        path.write_text(json.dumps(doc))
        return str(path)

    def recipe(self):
        self.write("seed_recipe/data_template.json", b"{}")
        self.write("seed_recipe/templates/brand/brand.json", b"{}")
        return str(self.root / "seed_recipe")

    def recipe_copies(self):
        calls = (self.root / "fake-s3" / "calls.log").read_text().splitlines()
        return [call for call in calls if call.startswith("s3 cp")]

    def test_upload_seed_recipe_names_a_first_seed_recipe_folder(self):
        result = self.run_handoff(
            "upload-seed-recipe",
            self.seed_input("orders_seeded_scenario.json"),
            self.recipe(),
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            {"uri": f"{PREFIX}/orders_seed_recipe/"}, json.loads(result.stdout)
        )
        stored = (
            self.root / "fake-s3" / "objects" / PREFIX.removeprefix("s3://")
        ) / "orders_seed_recipe"
        self.assertTrue((stored / "data_template.json").is_file())
        self.assertTrue((stored / "templates" / "brand" / "brand.json").is_file())

    def test_upload_seed_recipe_names_a_reseed_recipe_folder_per_mode(self):
        recipe = self.recipe()
        first = self.run_handoff(
            "upload-seed-recipe", self.seed_input("orders_seeded_scenario.json"), recipe
        )
        self.assertEqual(0, first.returncode, first.stderr)
        for mode in ("seed", "execute"):
            with self.subTest(mode=mode):
                reseed = self.run_handoff(
                    "upload-seed-recipe",
                    self.seed_input(
                        f"orders_seeded_scenario_critique_reseed_{mode}.json",
                        f"{PREFIX}/critique/orders_{mode}_critique_verdict.json",
                        critique_mode=mode,
                    ),
                    recipe,
                )
                self.assertEqual(0, reseed.returncode, reseed.stderr)
                self.assertEqual(
                    {"uri": f"{PREFIX}/orders_seed_recipe_reseed_{mode}/"},
                    json.loads(reseed.stdout),
                )

    def test_upload_seed_recipe_refuses_a_verdict_without_a_reseed_mode(self):
        verdict = f"{PREFIX}/critique/orders_seed_critique_verdict.json"
        for mode in (None, "plan", ""):
            with self.subTest(critique_mode=mode):
                result = self.run_handoff(
                    "upload-seed-recipe",
                    self.seed_input(
                        "orders_seeded_scenario_critique_reseed_seed.json",
                        verdict,
                        critique_mode=mode,
                    ),
                    self.recipe(),
                )
                self.assertNotEqual(0, result.returncode)
                self.assertIn("critique_mode", result.stdout + result.stderr)
                log = self.root / "fake-s3" / "calls.log"
                self.assertFalse(log.exists() and "s3 cp" in log.read_text())

    def test_upload_seed_recipe_reads_the_reseed_signal_not_the_file_name(self):
        verdict = f"{PREFIX}/critique/orders_seed_critique_verdict.json"
        cases = (
            ("renamed.json", verdict, "seed", "orders_seed_recipe_reseed_seed"),
            (
                "orders_seeded_scenario_critique_reseed_execute.json",
                None,
                None,
                "orders_seed_recipe",
            ),
        )
        for seeded_name, signal, mode, folder in cases:
            with self.subTest(seeded_name=seeded_name, verdict=signal):
                prefix = f"{PREFIX}/{folder}-case"
                result = self.run_handoff(
                    "upload-seed-recipe",
                    self.seed_input(
                        seeded_name, signal, prefix=prefix, critique_mode=mode
                    ),
                    self.recipe(),
                )

                self.assertEqual(0, result.returncode, result.stderr)
                self.assertEqual(
                    {"uri": f"{prefix}/{folder}/"}, json.loads(result.stdout)
                )

    def test_upload_seed_recipe_treats_a_missing_signal_as_a_first_seed(self):
        path = self.root / "seed_input_missing.json"
        path.write_text(
            json.dumps(
                {
                    "seeded_uri": f"{PREFIX}/orders_seeded_scenario.json",
                    "scenario": {"id": "orders"},
                }
            )
        )

        result = self.run_handoff("upload-seed-recipe", str(path), self.recipe())

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            {"uri": f"{PREFIX}/orders_seed_recipe/"}, json.loads(result.stdout)
        )

    def test_an_empty_critique_verdict_uri_gives_a_first_seed_recipe_folder(self):
        spec = importlib.util.spec_from_file_location("resolve_seed", RESOLVE_SEED)
        resolve_seed = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(resolve_seed)
        work = self.root / "seed"
        work.mkdir()
        run_json = self.write(
            "run.json",
            json.dumps(
                {"run_prefix": PREFIX, "plan_uri": f"{PREFIX}/test_plan.json"}
            ).encode(),
        )
        setup_run = mock.Mock()
        setup_run.run_id_from.return_value = "run1"
        setup_run.fetch.return_value = [run_json]
        setup_run.download.side_effect = lambda uri, path: path.write_text(
            json.dumps(
                {
                    "scenarios": [
                        {
                            "id": "orders",
                            "steps": [
                                {"step": "Open", "expected_result": "Orders show"}
                            ],
                        }
                    ]
                }
            )
        )
        with (
            mock.patch.object(
                resolve_seed.rs, "load_setup_run", return_value=setup_run
            ),
            mock.patch("sys.stdout"),
        ):
            resolve_seed.main(
                [
                    "--run-context-uri", f"{PREFIX}/run.json",
                    "--scenario-id", "orders",
                    "--critique-verdict-uri", "",
                    "--work-dir", str(work),
                ]
            )  # fmt: skip
        seed_input = work / "seed_input.json"

        self.assertIsNone(json.loads(seed_input.read_text())["critique_verdict_uri"])
        result = self.run_handoff("upload-seed-recipe", str(seed_input), self.recipe())
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            {"uri": f"{PREFIX}/orders_seed_recipe/"}, json.loads(result.stdout)
        )

    def test_upload_seed_recipe_refuses_a_folder_that_already_exists(self):
        seed_input = self.seed_input("orders_seeded_scenario.json")
        recipe = self.recipe()
        first = self.run_handoff("upload-seed-recipe", seed_input, recipe)
        again = self.run_handoff("upload-seed-recipe", seed_input, recipe)

        self.assertEqual(0, first.returncode, first.stderr)
        self.assertNotEqual(0, again.returncode)
        self.assertIn("orders_seed_recipe/ already exists", again.stderr)
        self.assertEqual(1, len(self.recipe_copies()))

    def test_upload_seed_recipe_rejects_a_bad_prefix(self):
        for prefix in ("s3://other-bucket/x", f"{PREFIX}/../../x"):
            with self.subTest(prefix=prefix):
                result = self.run_handoff(
                    "upload-seed-recipe",
                    self.seed_input("orders_seeded_scenario.json", prefix=prefix),
                    self.recipe(),
                )

                self.assertNotEqual(0, result.returncode)
                self.assertIn("is not a run prefix", result.stderr)
        self.assertFalse((self.root / "fake-s3" / "calls.log").exists())

    def test_upload_seed_recipe_rejects_a_bad_scenario_id_or_signal(self):
        cases = {
            "no scenario": ({"scenario": None}, "has no scenario id"),
            "slash in id": ({"scenario": {"id": "a/b"}}, "has no scenario id"),
            "empty signal": ({"critique_verdict_uri": ""}, "must be a URI or null"),
        }
        for case, (fields, message) in cases.items():
            with self.subTest(case=case):
                result = self.run_handoff(
                    "upload-seed-recipe",
                    self.seed_input("orders_seeded_scenario.json", **fields),
                    self.recipe(),
                )

                self.assertNotEqual(0, result.returncode)
                self.assertIn(message, result.stderr)
        self.assertFalse((self.root / "fake-s3" / "calls.log").exists())

    def test_upload_rejects_a_foreign_prefix_and_a_parent_path(self):
        apk = self.write("app.apk")

        foreign = self.run_handoff(
            "upload", "s3://other-bucket/x/resources", "a.apk", str(apk)
        )
        parent = self.run_handoff("upload", PREFIX, "../escape.apk", str(apk))

        self.assertNotEqual(0, foreign.returncode)
        self.assertNotEqual(0, parent.returncode)
        self.assertFalse((self.root / "fake-s3" / "calls.log").exists())

    def test_upload_accepts_the_report_prefix_the_web_pipeline_uses(self):
        report = self.root / "report"
        report.mkdir()
        (report / "execution-report.html").write_text("<html></html>")
        prefix = "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/123/run1"

        accepted = self.run_handoff("upload", prefix, "results", str(report))
        rejected = self.run_handoff(
            "upload",
            "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/unknown/run1",
            "results",
            str(report),
        )
        traversal = self.run_handoff(
            "upload", f"{prefix}/../../x", "results", str(report)
        )
        other_path = self.run_handoff(
            "upload", prefix, "build/retailer.apk", str(report)
        )

        self.assertEqual(0, accepted.returncode, accepted.stderr)
        self.assertEqual({"uri": f"{prefix}/results/"}, json.loads(accepted.stdout))
        self.assertNotEqual(0, rejected.returncode)
        self.assertNotEqual(0, traversal.returncode)
        self.assertNotEqual(0, other_path.returncode)

    def test_upload_accepts_the_report_prefix_a_feature_run_uses(self):
        report = self.root / "report"
        report.mkdir()
        (report / "execution-report.html").write_text("<html></html>")
        base = "s3://faire-us-east-1-tools2-e2e-data/test-artifacts"
        prefix = f"{base}/feature-bulk-order-discounts/run1"

        accepted = self.run_handoff("upload", prefix, "results", str(report))

        self.assertEqual(0, accepted.returncode, accepted.stderr)
        self.assertEqual({"uri": f"{prefix}/results/"}, json.loads(accepted.stdout))
        for bad in (
            f"{base}/feature-/run1",
            f"{base}/feature--x/run1",
            f"{base}/Feature-x/run1",
            f"{base}/feature-x_y/run1",
            f"{base}/feature-x/run1/../../x",
            f"{base}/feature/run1",
        ):
            with self.subTest(prefix=bad):
                rejected = self.run_handoff("upload", bad, "results", str(report))
                self.assertNotEqual(0, rejected.returncode)

    def test_download_verifies_the_sha256_and_leaves_no_file_on_mismatch(self):
        apk = self.write("app.apk", b"apk-bytes")
        self.run_handoff("upload", PREFIX, "build/retailer.apk", str(apk))
        uri = f"{PREFIX}/build/retailer.apk"
        expected = hashlib.sha256(b"apk-bytes").hexdigest()

        good = self.run_handoff(
            "download", uri, str(self.root / "out" / "a.apk"), "--sha256", expected
        )
        bad = self.run_handoff(
            "download", uri, str(self.root / "out" / "b.apk"), "--sha256", "0" * 64
        )

        self.assertEqual(0, good.returncode, good.stderr)
        self.assertNotEqual(0, bad.returncode)
        self.assertIn("sha256 mismatch", bad.stderr)
        self.assertEqual(
            ["a.apk"], sorted(p.name for p in (self.root / "out").iterdir())
        )

    def test_download_directory_fetches_every_object_under_the_prefix(self):
        self.write("run/01.png", b"one")
        self.write("run/nested/02.png", b"two")
        self.run_handoff(
            "upload", PREFIX, "execute/s1/attempt-1", str(self.root / "run")
        )

        result = self.run_handoff(
            "download", f"{PREFIX}/execute/s1/attempt-1/", str(self.root / "fetched")
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(b"one", (self.root / "fetched" / "01.png").read_bytes())
        self.assertEqual(
            b"two", (self.root / "fetched" / "nested" / "02.png").read_bytes()
        )

    def test_download_directory_rejects_a_sha256(self):
        result = self.run_handoff(
            "download",
            f"{PREFIX}/execute/s1/",
            str(self.root / "fetched"),
            "--sha256",
            "0" * 64,
        )

        self.assertNotEqual(0, result.returncode)
        self.assertIn("only supported for single-file downloads", result.stderr)
        self.assertFalse((self.root / "fake-s3" / "calls.log").exists())

    def test_a_name_that_only_contains_two_dots_is_not_a_parent_directory(self):
        apk = self.write("app.apk")
        prefix = "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/android-PR_123/run..1/resources"

        result = self.run_handoff("upload", prefix, "build/a..b.apk", str(apk))

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(f"{prefix}/build/a..b.apk", json.loads(result.stdout)["uri"])

    def test_check_succeeds_with_an_aws_identity(self):
        result = self.run_handoff("check")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual({"ok": True}, json.loads(result.stdout))

    def test_check_fails_without_an_aws_identity(self):
        result = self.run_handoff("check", env={**self.env, "FAKE_NO_IDENTITY": "1"})

        self.assertNotEqual(0, result.returncode)
        self.assertIn("no usable AWS credentials", result.stderr)

    def test_unexecutable_aws_is_a_plain_failure(self):
        apk = self.write("app.apk")
        self.stub.write_bytes(b"")
        self.stub.chmod(0o755)

        result = self.run_handoff("upload", PREFIX, "build/a.apk", str(apk))

        self.assertNotEqual(0, result.returncode)
        self.assertIn("cannot run aws", result.stderr)
        self.assertNotIn("Traceback", result.stderr)

    def test_check_uses_aws_already_installed_under_home_local_bin(self):
        self.install_stub_under_home_local_bin()

        result = self.run_handoff("check", env={**self.env, "PATH": "/nonexistent"})

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual({"ok": True}, json.loads(result.stdout))

    def test_ensure_skips_install_when_aws_is_on_path(self):
        with mock.patch.object(self.handoff, "install_aws_cli") as install:
            env = self.handoff.ensure_aws_cli(self.env)

        install.assert_not_called()
        self.assertIsNotNone(shutil.which("aws", path=env["PATH"]))

    def test_ensure_skips_install_when_aws_is_under_home_local_bin(self):
        installed = self.install_stub_under_home_local_bin()
        with mock.patch.object(self.handoff, "install_aws_cli") as install:
            env = self.handoff.ensure_aws_cli(
                {"PATH": "/nonexistent", "HOME": str(self.home)}
            )

        install.assert_not_called()
        self.assertEqual(str(installed), shutil.which("aws", path=env["PATH"]))

    def test_ensure_does_not_install_on_mac(self):
        with mock.patch.object(
            self.handoff, "on_mac", return_value=True
        ), mock.patch.object(self.handoff, "install_aws_cli") as install:
            with self.assertRaises(SystemExit) as raised:
                self.handoff.ensure_aws_cli(
                    {"PATH": "/nonexistent", "HOME": str(self.home)}
                )

        install.assert_not_called()
        self.assertIn("on a Mac", str(raised.exception))

    def test_ensure_installs_when_aws_is_missing(self):
        with mock.patch.object(
            self.handoff, "on_mac", return_value=False
        ), mock.patch.object(
            self.handoff,
            "install_aws_cli",
            side_effect=lambda env: self.install_stub_under_home_local_bin(),
        ) as install:
            env = self.handoff.ensure_aws_cli(
                {"PATH": "/nonexistent", "HOME": str(self.home)}
            )

        install.assert_called_once()
        self.assertIsNotNone(shutil.which("aws", path=env["PATH"]))

    def test_ensure_fails_when_install_does_not_produce_aws(self):
        with mock.patch.object(
            self.handoff, "on_mac", return_value=False
        ), mock.patch.object(self.handoff, "install_aws_cli"):
            with self.assertRaises(SystemExit) as raised:
                self.handoff.ensure_aws_cli(
                    {"PATH": "/nonexistent", "HOME": str(self.home)}
                )

        self.assertIn("not on PATH after install", str(raised.exception))

    def test_install_writes_aws_into_home_local_bin(self):
        self.install_aws_cli_from(self.fake_cli_zip())

        installed = self.home / ".local" / "bin" / "aws"
        self.assertTrue(installed.is_file())
        self.assertTrue(os.access(installed, os.X_OK))

    def test_install_fails_on_an_unknown_machine(self):
        with mock.patch.object(
            self.handoff.os, "uname", return_value=mock.Mock(machine="mips")
        ):
            with self.assertRaises(SystemExit) as raised:
                self.handoff.install_aws_cli({"HOME": str(self.home)})

        self.assertIn("cannot install aws CLI", str(raised.exception))
        self.assertIn("mips", str(raised.exception))

    def test_install_fails_when_download_fails(self):
        with mock.patch.object(
            self.handoff.os, "uname", return_value=mock.Mock(machine="x86_64")
        ), mock.patch.object(
            self.handoff.urllib.request, "urlopen", side_effect=OSError("down")
        ):
            with self.assertRaises(SystemExit) as raised:
                self.handoff.install_aws_cli({"HOME": str(self.home)})

        self.assertIn("cannot download aws CLI", str(raised.exception))
        self.assertIn("down", str(raised.exception))

    def test_install_fails_when_the_archive_is_not_a_zip(self):
        with self.assertRaises(SystemExit) as raised:
            self.install_aws_cli_from(self.write("awscliv2.zip", b"not-a-zip"))

        self.assertIn("cannot extract aws CLI", str(raised.exception))

    def test_install_fails_when_the_archive_is_missing_install(self):
        with self.assertRaises(SystemExit) as raised:
            self.install_aws_cli_from(
                write_zip(self.root / "awscliv2.zip", {"aws/README": b"nope"})
            )

        self.assertIn("missing install", str(raised.exception))

    def test_install_fails_when_the_installer_exits_nonzero(self):
        with self.assertRaises(SystemExit) as raised:
            self.install_aws_cli_from(
                self.fake_cli_zip(install_body="#!/bin/sh\necho boom >&2\nexit 7\n")
            )

        self.assertIn("aws CLI install failed", str(raised.exception))
        self.assertIn("boom", str(raised.exception))

    def test_install_rejects_an_unsafe_archive_path(self):
        archive = write_zip(
            self.root / "awscliv2.zip", {"../evil": b"x", "aws/install": b"#!/bin/sh\n"}
        )

        with self.assertRaises(SystemExit) as raised:
            self.install_aws_cli_from(archive)

        self.assertIn("unsafe path", str(raised.exception))
        self.assertFalse((self.root / "evil").exists())


if __name__ == "__main__":
    unittest.main()
