#!/usr/bin/env python3
import importlib.util
import json
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from io import StringIO
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "emit_critique_checks.py"
SPEC = importlib.util.spec_from_file_location("emit_critique_checks", SCRIPT)
emit_critique_checks = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(emit_critique_checks)

RUN = {
    "run_type": "pr",
    "run_id": "run-1",
    "PR": "123",
    "subject": "123",
    "source_sha": "0123abc",
}
VERDICT = {
    "schema_version": 2,
    "mode": "execute",
    "scenario_id": "orders",
    "decision": "patch_plan",
    "category": "defect",
    "rationale": "Check 1 is a defect; check 2 was miswritten.",
    "check_verdicts": [
        {
            "check_id": 1,
            "category": "defect",
            "action": "keep",
            "rationale": "The changed total is wrong.",
        },
        {
            "check_id": 2,
            "category": "test_plan_mistake",
            "action": "patch",
            "rationale": "The check names the wrong label.",
        },
    ],
}


def tags_of(argv):
    pairs = [argv[i + 1] for i, item in enumerate(argv) if item == "--tag"]
    return dict(pair.split("=", 1) for pair in pairs)


def option(argv, name):
    return argv[argv.index(name) + 1] if name in argv else None


def commands(verdict=VERDICT):
    return {
        option(argv, "--instance-id"): argv
        for argv in (
            emit_critique_checks.command(
                "faire", verdict, entry, RUN, "android", "/tmp/state"
            )
            for entry in emit_critique_checks.entries(verdict)
        )
    }


def write_inputs(root, verdict=VERDICT, run=RUN):
    (root / "verdict.json").write_text(json.dumps(verdict))
    (root / "run.json").write_text(json.dumps(run))


class EmitCritiqueChecksTests(unittest.TestCase):
    def run_main(self, root, *flags):
        output = StringIO()
        with redirect_stdout(output), redirect_stderr(StringIO()):
            status = emit_critique_checks.main(
                [str(root / "verdict.json"), "--run-json", str(root / "run.json"),
                 "--repo", "android", "--state-dir", str(root / "metrics"), *flags]
            )  # fmt: skip
        return status, output.getvalue()

    def test_every_execute_check_verdict_is_one_event(self):
        self.assertEqual(
            {"critique_check:execute:orders:1", "critique_check:execute:orders:2"},
            set(commands()),
        )

    def test_each_event_carries_the_entry_category_and_action_and_no_decision(self):
        found = commands()
        first = tags_of(found["critique_check:execute:orders:1"])
        second = tags_of(found["critique_check:execute:orders:2"])
        self.assertEqual(("defect", "keep"), (first["category"], first["action"]))
        self.assertEqual(
            ("test_plan_mistake", "patch"), (second["category"], second["action"])
        )
        self.assertNotIn("decision", first)
        self.assertNotIn("decision", second)
        self.assertEqual(("execute", "orders", "2"), (
            second["mode"], second["scenario_id"], second["check_id"]
        ))  # fmt: skip

    def test_every_event_carries_the_run_tags(self):
        for argv in commands().values():
            tags = tags_of(argv)
            self.assertEqual("agentic_testing.critique_check", option(argv, "--metric"))
            self.assertEqual("completed", option(argv, "--event"))
            self.assertEqual("execute", option(argv, "--scope-id"))
            self.assertEqual(
                ["android", "unified", "pr", "run-1", "123", "123"],
                [tags[name] for name in ("repo", "agent_version", "run_type",
                                         "run_id", "pr_number", "subject")],
            )  # fmt: skip
            self.assertEqual("commit_sha=0123abc", option(argv, "--attribute"))

    def test_a_run_without_a_pr_tags_n_a(self):
        run = {"run_type": "feature", "run_id": "run-2"}
        entry = VERDICT["check_verdicts"][0]
        argv = emit_critique_checks.command(
            "faire", VERDICT, entry, run, "web", "/tmp/state"
        )
        tags = tags_of(argv)
        self.assertEqual(("N/A", "N/A"), (tags["pr_number"], tags["subject"]))
        self.assertIsNone(option(argv, "--attribute"))

    def test_plan_and_seed_verdicts_send_nothing(self):
        for mode, sid in (("plan", None), ("seed", "orders")):
            verdict = {**VERDICT, "mode": mode, "scenario_id": sid}
            self.assertEqual({}, commands(verdict))

    def test_an_execute_verdict_without_check_verdicts_sends_nothing(self):
        self.assertEqual({}, commands({**VERDICT, "check_verdicts": []}))
        verdict = {key: value for key, value in VERDICT.items()}
        del verdict["check_verdicts"]
        self.assertEqual({}, commands(verdict))

    def test_an_entry_without_a_positive_integer_check_id_is_skipped(self):
        entries = [{"check_id": bad, "category": "defect", "action": "keep"}
                   for bad in (None, 0, "1", True)]  # fmt: skip
        verdict = {**VERDICT, "check_verdicts": [*entries, "not an entry"]}
        with redirect_stderr(StringIO()) as warnings:
            self.assertEqual({}, commands(verdict))
        self.assertIn("skipped a check_verdicts entry", warnings.getvalue())

    def test_dry_run_prints_one_command_per_check(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_inputs(root)

            status, output = self.run_main(root, "--dry-run")

        self.assertEqual(0, status)
        self.assertEqual(2, len(json.loads(output)))

    def test_a_missing_or_unreadable_verdict_is_a_warning_not_a_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_inputs(root)
            (root / "verdict.json").unlink()
            self.assertEqual((0, ""), self.run_main(root, "--dry-run"))
            (root / "verdict.json").write_text("not json")
            self.assertEqual((0, ""), self.run_main(root, "--dry-run"))
            (root / "verdict.json").write_text("[]")
            self.assertEqual((0, ""), self.run_main(root, "--dry-run"))

    def test_a_missing_faire_is_a_warning_not_a_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_inputs(root)

            with mock.patch.object(
                emit_critique_checks.shutil, "which", return_value=None
            ):
                status, _ = self.run_main(root)

        self.assertEqual(0, status)

    def test_each_metrics_json_is_uploaded_under_its_key(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_inputs(root, run={**RUN, "resources_prefix": "s3://bucket/run"})
            done = mock.Mock(
                returncode=0,
                stdout="METRICS_COMPLETED_OK /tmp/state/abc/metrics.json",
                stderr="",
            )

            with mock.patch.object(
                emit_critique_checks.shutil, "which", return_value="faire"
            ):
                with mock.patch.object(
                    emit_critique_checks.emit_results.subprocess,
                    "run",
                    return_value=done,
                ) as call:
                    status, _ = self.run_main(root)

        self.assertEqual(0, status)
        self.assertEqual(4, call.call_count)
        upload = call.call_args_list[1].args[0]
        self.assertEqual(
            ["upload", "s3://bucket/run", "metrics/abc/metrics.json"], upload[2:5]
        )


if __name__ == "__main__":
    unittest.main()
