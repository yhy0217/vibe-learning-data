#!/usr/bin/env python3
import importlib.util
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "emit_groups.py"
SPEC = importlib.util.spec_from_file_location("emit_groups", SCRIPT)
emit_groups = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(emit_groups)

RUN = {
    "run_type": "pr",
    "run_id": "run-1",
    "PR": "123",
    "subject": "123",
    "source_sha": "0123abc",
}
TEST_RUN = {
    "scenarios": [
        {
            "id": "test-1",
            "status": "failed",
            "checks": [{"verdict": "pass"}, {"verdict": "fail"}],
            "failure_reviews": [
                {"check_id": 2, "attempt": 1, "classification": "unconfirmed"},
                {"check_id": 2, "attempt": 2, "classification": "confirmed_defect"},
            ],
        },
        {"id": "test-2", "status": "failed", "checks": [{"verdict": "fail"}]},
        {
            "id": "test-3",
            "status": "failed",
            "checks": [{"verdict": "fail"}],
            "failure_reviews": [{"check_id": 1, "classification": "invalid_check"}],
        },
        {
            "id": "test-4",
            "status": "blocked",
            "blocked_by": "data_seeder",
            "reason": "data_incorrect",
        },
        {"id": "test-5", "status": "blocked", "reason": "timeout"},
    ]
}
GROUPS = {
    "version": 1,
    "run_id": "run-1",
    "product_groups": [
        {
            "id": "g1",
            "defect": "Saved customizations revert after reload",
            "tier": "signature",
            "count": 2,
            "members": [
                {"scenario_id": "test-1", "check_id": 2},
                {"scenario_id": "test-2", "check_id": 1},
            ],
        }
    ],
    "setup_groups": [
        {
            "id": "s1",
            "blocked_by": "data_seeder",
            "reason": "data_incorrect",
            "count": 1,
            "members": [{"scenario_id": "test-4", "check_id": None}],
        },
        {
            "id": "s2",
            "blocked_by": None,
            "reason": "timeout",
            "count": 1,
            "members": [{"scenario_id": "test-5", "check_id": None}],
        },
    ],
    "excluded": [
        {"scenario_id": "test-3", "check_id": 1, "classification": "invalid_check"}
    ],
}


def tags_of(argv):
    pairs = [argv[i + 1] for i, item in enumerate(argv) if item == "--tag"]
    return dict(pair.split("=", 1) for pair in pairs)


def option(argv, name):
    return argv[argv.index(name) + 1] if name in argv else None


def commands():
    classes = emit_groups.classifications(TEST_RUN)
    return {
        option(argv, "--instance-id"): argv
        for argv in (
            emit_groups.command("faire", *placed, RUN, "android", "/tmp/state")
            for placed in emit_groups.members(GROUPS, classes)
        )
    }


def write_inputs(root, groups=GROUPS, run=RUN):
    (root / "failure-groups.json").write_text(json.dumps(groups))
    (root / "test_run.json").write_text(json.dumps(TEST_RUN))
    (root / "run.json").write_text(json.dumps(run))


class EmitGroupsTests(unittest.TestCase):
    def run_main(self, root, *flags):
        output = StringIO()
        with redirect_stdout(output):
            status = emit_groups.main(
                [str(root / "failure-groups.json"),
                 "--test-run", str(root / "test_run.json"),
                 "--run-json", str(root / "run.json"), "--repo", "android",
                 "--state-dir", str(root / "metrics"), *flags]
            )  # fmt: skip
        return status, output.getvalue()

    def test_every_placed_failure_is_one_event(self):
        self.assertEqual(
            {
                "failure:test-1:2",
                "failure:test-2:1",
                "failure:test-4:blocked",
                "failure:test-5:blocked",
                "failure:test-3:1",
            },
            set(commands()),
        )

    def test_only_the_first_member_of_each_group_is_its_lead(self):
        leads = [key for key, argv in commands().items() if tags_of(argv).get("lead")]
        self.assertEqual(
            ["failure:test-1:2", "failure:test-4:blocked", "failure:test-5:blocked"],
            leads,
        )

    def test_a_product_member_carries_its_group_tier_and_latest_classification(self):
        found = commands()
        first = tags_of(found["failure:test-1:2"])
        self.assertEqual("product", first["group_kind"])
        self.assertEqual("g1", first["group_id"])
        self.assertEqual("signature", first["tier"])
        self.assertEqual("confirmed_defect", first["classification"])
        self.assertEqual(
            "unconfirmed", tags_of(found["failure:test-2:1"])["classification"]
        )
        self.assertEqual(
            "Saved customizations revert after reload",
            option(found["failure:test-1:2"], "--message"),
        )

    def test_every_member_of_a_group_with_a_confirmed_defect_is_confirmed(self):
        found = commands()
        self.assertEqual("true", tags_of(found["failure:test-1:2"])["confirmed"])
        self.assertEqual("true", tags_of(found["failure:test-2:1"])["confirmed"])
        for key in ("failure:test-3:1", "failure:test-4:blocked"):
            self.assertNotIn("confirmed", tags_of(found[key]))

    def test_a_group_with_no_confirmed_defect_is_not_confirmed(self):
        group = {**GROUPS["product_groups"][0]}
        group["members"] = group["members"][1:]
        classes = emit_groups.classifications(TEST_RUN)
        (placed,) = emit_groups.members({"product_groups": [group]}, classes)
        argv = emit_groups.command("faire", *placed, RUN, "android", "/tmp/state")
        self.assertNotIn("confirmed", tags_of(argv))

    def test_a_setup_member_carries_its_cause_and_a_timeout_has_no_blocked_by(self):
        found = commands()
        seeded = found["failure:test-4:blocked"]
        self.assertEqual("data_seeder", tags_of(seeded)["blocked_by"])
        self.assertEqual("data_incorrect", option(seeded, "--reason"))
        timeout = found["failure:test-5:blocked"]
        self.assertNotIn("blocked_by", tags_of(timeout))
        self.assertEqual("timeout", option(timeout, "--reason"))

    def test_an_excluded_check_carries_its_classification_and_no_group(self):
        tags = tags_of(commands()["failure:test-3:1"])
        self.assertEqual("excluded", tags["group_kind"])
        self.assertEqual("invalid_check", tags["classification"])
        self.assertNotIn("group_id", tags)
        self.assertNotIn("lead", tags)

    def test_every_event_carries_the_run_tags(self):
        for argv in commands().values():
            tags = tags_of(argv)
            self.assertEqual("agentic_testing.failure", option(argv, "--metric"))
            self.assertEqual(tags["group_kind"], option(argv, "--scope-id"))
            self.assertEqual(
                ["android", "unified", "pr", "run-1", "123", "123"],
                [tags[name] for name in ("repo", "agent_version", "run_type",
                                         "run_id", "pr_number", "subject")],
            )  # fmt: skip
            self.assertEqual("commit_sha=0123abc", option(argv, "--attribute"))

    def test_dry_run_prints_one_command_per_member(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_inputs(root)

            status, output = self.run_main(root, "--dry-run")

        self.assertEqual(0, status)
        self.assertEqual(5, len(json.loads(output)))

    def test_a_missing_groups_file_is_a_warning_not_a_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_inputs(root)
            (root / "failure-groups.json").unlink()

            status, output = self.run_main(root, "--dry-run")

        self.assertEqual(0, status)
        self.assertEqual("", output)

    def test_a_missing_faire_is_a_warning_not_a_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_inputs(root)

            with mock.patch.object(emit_groups.shutil, "which", return_value=None):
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

            with mock.patch.object(emit_groups.shutil, "which", return_value="faire"):
                with mock.patch.object(
                    emit_groups.emit_results.subprocess, "run", return_value=done
                ) as call:
                    status, _ = self.run_main(root)

        self.assertEqual(0, status)
        self.assertEqual(10, call.call_count)
        upload = call.call_args_list[1].args[0]
        self.assertEqual(
            ["upload", "s3://bucket/run", "metrics/abc/metrics.json"], upload[2:5]
        )


if __name__ == "__main__":
    unittest.main()
