#!/usr/bin/env python3
import importlib.util
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "emit_results.py"
SPEC = importlib.util.spec_from_file_location("emit_results", SCRIPT)
emit_results = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(emit_results)

RUN = {"run_type": "pr", "run_id": "run-1", "PR": "123", "source_sha": "0123abc"}


def tags_of(argv):
    pairs = [argv[i + 1] for i, item in enumerate(argv) if item == "--tag"]
    return dict(pair.split("=", 1) for pair in pairs)


def option(argv, name):
    return argv[argv.index(name) + 1]


def write_run(root, rows, planned=()):
    (root / "test_run.json").write_text(json.dumps({"scenarios": rows}))
    (root / "test_plan.json").write_text(
        json.dumps({"scenarios": [{"id": sid} for sid in planned]})
    )
    (root / "run.json").write_text(json.dumps(RUN))


class EmitResultsTests(unittest.TestCase):
    def command(self, row):
        return emit_results.command("faire", row, RUN, "android", "/tmp/state")

    def test_each_stage_sends_its_applied_critique_decision_as_a_tag(self):
        cases = (
            ({"seed": "none", "execute": "none"}, "none", "none"),
            ({"seed": "accept", "execute": "none"}, "accept", "none"),
            ({"seed": "reseed", "execute": "relabel"}, "reseed", "relabel"),
            ({"seed": "none", "execute": "patch_plan"}, "none", "patch_plan"),
            ({"seed": "patch_plan", "execute": "reseed"}, "patch_plan", "reseed"),
            ({"seed": "bogus", "execute": ""}, "none", "none"),
            (None, "none", "none"),
        )
        for decisions, seed, execute in cases:
            with self.subTest(decisions=decisions):
                row = {"id": "s", "status": "failed", "retried": True}
                if decisions is not None:
                    row["critique_decisions"] = decisions
                tags = tags_of(self.command(row))
                self.assertEqual(seed, tags["critique_seed"])
                self.assertEqual(execute, tags["critique_execute"])

    def test_old_critique_fields_send_nothing(self):
        argv = self.command(
            {
                "id": "s",
                "status": "passed",
                "retried": True,
                "critique_decision": "relabel",
            }
        )
        tags = tags_of(argv)
        for gone in ("retried", "rerun_stages", "critique_decision"):
            self.assertNotIn(gone, tags)
        self.assertEqual("none", tags["critique_execute"])
        self.assertEqual(
            ["commit_sha=0123abc"],
            [argv[i + 1] for i, x in enumerate(argv) if x == "--attribute"],
        )

    def test_unreachable_reaches_the_stage_that_blocked_it(self):
        self.assertEqual("plan", emit_results.reached("unreachable", True))
        self.assertEqual("execute", emit_results.reached("unreachable", False))

    def test_unreachable_reached_follows_the_plan_blocked_reason(self):
        row = {
            "status": "blocked",
            "blocked_by": "scenario",
            "reason": "unreachable",
            "message": "m",
        }
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "test_run.json").write_text(
                json.dumps(
                    {
                        "scenarios": [
                            {"id": "plan-blocked", **row},
                            {"id": "entry", **row},
                        ]
                    }
                )
            )
            (root / "test_plan.json").write_text(
                json.dumps(
                    {
                        "scenarios": [
                            {
                                "id": "plan-blocked",
                                "blocked_reason": "Needs a person: x",
                            },
                            {"id": "entry"},
                        ]
                    }
                )
            )
            (root / "run.json").write_text(json.dumps(RUN))
            commands = [
                emit_results.command(
                    "faire",
                    r,
                    RUN,
                    "android",
                    "/s",
                    emit_results.plan_blocked_ids(root),
                )
                for r in emit_results.scenario_rows(root)
            ]

        self.assertEqual(["plan", "execute"], [tags_of(c)["reached"] for c in commands])
        for c in commands:
            self.assertEqual("unreachable", option(c, "--reason"))
            self.assertEqual("scenario", tags_of(c)["blocked_by"])

    def test_a_scenario_stops_at_the_stage_its_reason_names(self):
        for reason, expected in (
            ("setup", "plan"),
            ("build_failed", "plan"),
            ("missing_localization", "plan"),
            ("missing_capability", "seed"),
            ("seed_failed", "seed"),
            ("data_incorrect", "execute"),
            ("startup", "execute"),
            ("unreachable", "execute"),
            ("criteria_not_met", "execute"),
            ("timeout", "execute"),
            (None, "execute"),
        ):
            with self.subTest(reason=reason):
                self.assertEqual(expected, emit_results.reached(reason))

    def test_a_blocked_scenario_carries_cause_reason_and_stage(self):
        argv = self.command(
            {
                "id": "scenario-a",
                "status": "blocked",
                "blocked_by": "data_seeder",
                "reason": "seed_failed",
                "message": "Seed could not create the invoice",
            }
        )

        self.assertEqual(
            {
                "repo": "android",
                "agent_version": "unified",
                "run_type": "pr",
                "run_id": "run-1",
                "pr_number": "123",
                "scenario_id": "scenario-a",
                "status": "blocked",
                "reached": "seed",
                "blocked_by": "data_seeder",
                "critique_seed": "none",
                "critique_execute": "none",
            },
            tags_of(argv),
        )
        self.assertEqual("seed_failed", option(argv, "--reason"))
        self.assertEqual("agentic_testing.scenario", option(argv, "--metric"))
        self.assertEqual("completed", option(argv, "--event"))
        self.assertEqual("scenario:scenario-a", option(argv, "--instance-id"))
        self.assertEqual("commit_sha=0123abc", option(argv, "--attribute"))

    def test_free_text_is_a_message_never_a_tag(self):
        argv = self.command(
            {
                "id": "s",
                "status": "inconclusive",
                "message": "The banner never rendered",
            }
        )

        self.assertNotIn("The banner never rendered", tags_of(argv).values())
        self.assertEqual("The banner never rendered", option(argv, "--message"))

    def test_failed_and_passed_scenarios_have_no_blocked_by(self):
        failed = self.command({"id": "s", "status": "failed"})
        passed = self.command({"id": "s", "status": "passed"})

        self.assertEqual("criteria_not_met", option(failed, "--reason"))
        self.assertNotIn("blocked_by", tags_of(failed))
        self.assertNotIn("--reason", passed)

    def test_a_timeout_row_is_emitted_as_timed_out_with_no_blocked_by(self):
        argv = self.command(
            {"id": "s", "status": "blocked", "blocked_by": "infra", "reason": "timeout"}
        )

        self.assertEqual("timed_out", tags_of(argv)["status"])
        self.assertEqual("timeout", option(argv, "--reason"))
        self.assertNotIn("blocked_by", tags_of(argv))

    def test_a_blocked_row_without_a_valid_pair_stays_blocked_with_no_reason(self):
        for pair in ({}, {"blocked_by": "infra"}, {"blocked_by": "x", "reason": "y"}):
            with self.subTest(pair=pair):
                argv = self.command({"id": "s", "status": "blocked", **pair})
                self.assertEqual("blocked", tags_of(argv)["status"])
                self.assertNotIn("--reason", argv)

    def test_a_missing_pr_is_na(self):
        run = {k: v for k, v in RUN.items() if k != "PR"}

        argv = emit_results.command(
            "faire", {"id": "s", "status": "passed"}, run, "x", "/s"
        )

        self.assertEqual("N/A", tags_of(argv)["pr_number"])

    def test_a_planned_scenario_without_a_row_is_an_infra_block(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_run(root, [{"id": "a", "status": "passed"}], planned=["a", "b"])

            rows = emit_results.scenario_rows(root)

        self.assertEqual(["a", "b"], [row["id"] for row in rows])
        argv = self.command(rows[1])
        self.assertEqual("infra", tags_of(argv)["blocked_by"])
        self.assertEqual("setup", option(argv, "--reason"))

    def test_a_run_stopped_before_report_still_reports_every_planned_scenario(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "test_plan.json").write_text(
                json.dumps({"scenarios": [{"id": "a"}]})
            )

            rows = emit_results.scenario_rows(root)

        self.assertEqual(["a"], [row["id"] for row in rows])

    def test_a_scenario_without_a_row_reads_its_execute_result_json(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_run(root, [], planned=["a", "b"])
            (root / "run" / "a").mkdir(parents=True)
            (root / "run" / "a" / "result.json").write_text(
                json.dumps(
                    {
                        "status": "failed",
                        "reason": None,
                        "blocked_by": None,
                        "message": None,
                        "steps": [{"step_number": 1, "verdict": "fail"}],
                    }
                )
            )
            (root / "run" / "b").mkdir(parents=True)
            (root / "run" / "b" / "result.json").write_text("not json")

            rows = emit_results.scenario_rows(root)

        self.assertEqual(
            {"id": "a", "status": "failed", "reason": None, "blocked_by": None,
             "message": None},
            rows[0],
        )  # fmt: skip
        self.assertEqual("failed", tags_of(self.command(rows[0]))["status"])
        self.assertEqual({**emit_results.NO_RESULT, "id": "b"}, rows[1])

    def run_main(self, root, *flags):
        output = StringIO()
        with redirect_stdout(output):
            status = emit_results.main(
                [str(root), "--run-json", str(root / "run.json"), "--repo", "android",
                 "--state-dir", str(root / "metrics"), *flags]
            )  # fmt: skip
        return status, output.getvalue()

    def test_dry_run_prints_one_command_per_scenario(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_run(root, [{"id": "a", "status": "passed"}], planned=["a", "b"])

            status, output = self.run_main(root, "--dry-run")

        self.assertEqual(0, status)
        self.assertEqual(
            ["a", "b"], [option(c, "--scope-id") for c in json.loads(output)]
        )

    def test_unreadable_input_is_a_warning_not_a_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "run.json").write_text("not json")

            status, _ = self.run_main(root, "--dry-run")

        self.assertEqual(0, status)

    def test_a_missing_faire_is_a_warning_not_a_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_run(root, [])

            with mock.patch.object(emit_results.shutil, "which", return_value=None):
                status, _ = self.run_main(root)

        self.assertEqual(0, status)

    def test_each_metrics_json_is_uploaded_under_its_key(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_run(root, [{"id": "a", "status": "passed"}])
            run = {**RUN, "resources_prefix": "s3://bucket/run"}
            (root / "run.json").write_text(json.dumps(run))
            done = mock.Mock(
                returncode=0,
                stdout="METRICS_COMPLETED_OK /tmp/state/abc/metrics.json",
                stderr="",
            )

            with mock.patch.object(emit_results.shutil, "which", return_value="faire"):
                with mock.patch.object(
                    emit_results.subprocess, "run", return_value=done
                ) as call:
                    status, _ = self.run_main(root)

        self.assertEqual(0, status)
        upload = call.call_args_list[1].args[0]
        self.assertEqual(
            ["upload", "s3://bucket/run", "metrics/abc/metrics.json"], upload[2:5]
        )
        self.assertEqual("/tmp/state/abc/metrics.json", upload[5])

    def test_a_failing_faire_call_is_a_warning_and_is_not_uploaded(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_run(root, [{"id": "a", "status": "passed"}])
            run = {**RUN, "resources_prefix": "s3://bucket/run"}
            (root / "run.json").write_text(json.dumps(run))
            failed = mock.Mock(returncode=1, stdout="", stderr="boom")

            with mock.patch.object(emit_results.shutil, "which", return_value="faire"):
                with mock.patch.object(
                    emit_results.subprocess, "run", return_value=failed
                ) as call:
                    status, _ = self.run_main(root)

        self.assertEqual(0, status)
        self.assertEqual(1, call.call_count)


if __name__ == "__main__":
    unittest.main()
