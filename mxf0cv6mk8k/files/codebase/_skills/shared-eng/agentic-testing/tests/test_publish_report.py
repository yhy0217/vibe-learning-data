#!/usr/bin/env python3
import importlib.util
import json
import os
import tempfile
import unittest
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "publish_report.py"
SPEC = importlib.util.spec_from_file_location("publish_report", SCRIPT)
publish_report = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(publish_report)


class PublishReportTests(unittest.TestCase):
    def setUp(self):
        self.saved_run_id = os.environ.pop("AGENTIC_TESTING_RUN_ID", None)
        self.directory = tempfile.TemporaryDirectory()
        root = Path(self.directory.name) / "PR_7"
        (root / "report").mkdir(parents=True)
        (root / "report" / "execution-report.html").write_text("<html></html>")
        (root / "test_run.json").write_text(
            json.dumps({"pr_number": "7", "scenarios": [{"id": "a"}]})
        )
        self.root = root

    def tearDown(self):
        self.directory.cleanup()
        os.environ.pop("AGENTIC_TESTING_RUN_ID", None)
        if self.saved_run_id is not None:
            os.environ["AGENTIC_TESTING_RUN_ID"] = self.saved_run_id

    def publish(self):
        output = StringIO()
        with patch.object(
            publish_report.handoff, "upload", return_value={}
        ) as upload, redirect_stdout(output):
            code = publish_report.main([str(self.root)])
        self.upload = upload
        return code, json.loads(output.getvalue())

    def test_run_id_from_environment_makes_key_predictable(self):
        os.environ["AGENTIC_TESTING_RUN_ID"] = "run-1"

        code, verdict = self.publish()

        self.assertEqual(0, code)
        self.assertEqual("test-artifacts/7/run-1/results", verdict["key"])
        self.assertEqual(
            "https://pr-bot.faire.team/s3/e2e/test-artifacts/7/run-1/results/execution-report.html",
            verdict["url"],
        )

    def test_verdict_names_the_s3_folder_behind_the_url(self):
        os.environ["AGENTIC_TESTING_RUN_ID"] = "run-1"

        _, verdict = self.publish()

        self.assertEqual(
            "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/7/run-1/results/",
            verdict["s3_folder"],
        )
        self.assertEqual(
            verdict["s3_folder"], publish_report.s3_folder_for(verdict["url"])
        )

    def test_s3_folder_for_ignores_urls_outside_the_proxy(self):
        self.assertIsNone(
            publish_report.s3_folder_for("https://example.test/results/report.html")
        )
        self.assertIsNone(
            publish_report.s3_folder_for("https://pr-bot.faire.team/s3/e2e/report.html")
        )

    def test_without_run_id_key_is_unique(self):
        _, first = self.publish()
        _, second = self.publish()

        self.assertNotEqual(first["key"], second["key"])

    def test_report_uploads_through_the_wrapper_under_the_results_key(self):
        os.environ["AGENTIC_TESTING_RUN_ID"] = "run-1"

        self.publish()

        self.upload.assert_called_once_with(
            "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/7/run-1",
            "results",
            str(self.root / "report"),
        )

    def test_upload_failure_keeps_the_report_local(self):
        with patch.object(
            publish_report.handoff, "upload", side_effect=SystemExit("no credentials")
        ):
            code = publish_report.main([str(self.root)])

        self.assertEqual(1, code)

    def test_rejects_run_id_with_path_characters(self):
        os.environ["AGENTIC_TESTING_RUN_ID"] = "../x"

        with self.assertRaises(SystemExit):
            publish_report.main([str(self.root)])

    def test_a_feature_run_publishes_under_its_subject(self):
        (self.root / "test_run.json").write_text(
            json.dumps({"subject": "feature-quick-reorder", "scenarios": [{"id": "a"}]})
        )
        os.environ["AGENTIC_TESTING_RUN_ID"] = "run-1"

        _, verdict = self.publish()

        self.assertEqual(
            "test-artifacts/feature-quick-reorder/run-1/results", verdict["key"]
        )
        self.upload.assert_called_once_with(
            "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/feature-quick-reorder/run-1",
            "results",
            str(self.root / "report"),
        )

    def test_a_feature_run_whose_subject_is_only_in_the_plan_publishes_under_it(self):
        (self.root / "test_run.json").write_text(
            json.dumps({"scenarios": [{"id": "a"}]})
        )
        (self.root / "test_plan.json").write_text(
            json.dumps({"subject": "feature-quick-reorder", "scenarios": [{"id": "a"}]})
        )
        os.environ["AGENTIC_TESTING_RUN_ID"] = "run-1"

        _, verdict = self.publish()

        self.assertEqual(
            "test-artifacts/feature-quick-reorder/run-1/results", verdict["key"]
        )

    def test_the_run_subject_wins_over_the_plan_subject(self):
        (self.root / "test_run.json").write_text(
            json.dumps({"subject": "feature-from-run", "scenarios": [{"id": "a"}]})
        )
        (self.root / "test_plan.json").write_text(
            json.dumps({"subject": "feature-from-plan", "scenarios": [{"id": "a"}]})
        )
        os.environ["AGENTIC_TESTING_RUN_ID"] = "run-1"

        _, verdict = self.publish()

        self.assertEqual(
            "test-artifacts/feature-from-run/run-1/results", verdict["key"]
        )

    def test_a_subject_that_is_not_a_feature_slug_is_refused(self):
        other = self.root.parent / "no-pr-number"
        (other / "report").mkdir(parents=True)
        (other / "report" / "execution-report.html").write_text("<html></html>")
        (other / "test_run.json").write_text(
            json.dumps({"subject": "../x", "scenarios": [{"id": "a"}]})
        )

        with self.assertRaises(SystemExit):
            publish_report.main([str(other)])


if __name__ == "__main__":
    unittest.main()
