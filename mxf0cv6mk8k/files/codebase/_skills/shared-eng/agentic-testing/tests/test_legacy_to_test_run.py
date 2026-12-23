#!/usr/bin/env python3
import importlib.util
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path

SCRIPTS = (
    Path(__file__).resolve().parents[1]
    / "skills"
    / "agentic-testing-group-failures"
    / "scripts"
)


def load(name):
    spec = importlib.util.spec_from_file_location(name, SCRIPTS / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


legacy = load("legacy_to_test_run")
failure_groups = load("failure_groups")

RESULTS = {
    "test-001": {"status": "PASSED"},
    "test-002": {
        "status": "FAILED",
        "error": "Limit not kept",
        "observations": {"notes": "Same as test-003."},
    },
    "test-003": {"status": "PARTIAL", "error": "Limit reverted"},
    "test-004": {"status": "BLOCKED", "error": "Seed/environment issue: no address"},
    "test-005": {"status": "TIMEOUT", "error": "Per-test 7-minute budget exceeded"},
    "test-006": {"status": "TEST_SETUP_TEARDOWN_FAILED"},
}


class LegacyToTestRunTests(unittest.TestCase):
    def write_run(self, root):
        cases = [{"test_id": f"test-00{n}"} for n in range(1, 8)]
        (root / "testCases.json").write_text(json.dumps({"test_cases": cases}))
        for test_id, result in RESULTS.items():
            (root / "results" / test_id).mkdir(parents=True)
            (root / "results" / test_id / "result.json").write_text(json.dumps(result))

    def converted(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_run(root)
            with redirect_stdout(StringIO()) as output:
                legacy.main(
                    [
                        str(root / "results"),
                        str(root / "testCases.json"),
                        str(root / "out"),
                    ]
                )
            run = json.loads((root / "out" / "test_run.json").read_text())
            self.assertEqual(
                ["test_run.json"], [p.name for p in (root / "out").iterdir()]
            )
        return run, json.loads(output.getvalue())

    def test_each_legacy_status_maps_to_one_row(self):
        run, counts = self.converted()
        rows = {row["id"]: row for row in run["scenarios"]}
        self.assertEqual({"passed": 1, "failed": 2, "blocked": 4}, counts)
        self.assertEqual(
            {"verdict": "fail", "evidence": "Limit not kept Same as test-003."},
            rows["test-002"]["checks"][0],
        )
        self.assertEqual("failed", rows["test-003"]["status"])
        self.assertEqual(
            "Seed/environment issue: no address", rows["test-004"]["message"]
        )
        self.assertEqual(
            "Legacy status TEST_SETUP_TEARDOWN_FAILED",
            rows["test-006"]["message"],
        )
        self.assertEqual(legacy.MISSING, rows["test-007"]["message"])
        self.assertEqual("timeout", rows["test-005"]["reason"])
        self.assertNotEqual("timeout", rows["test-004"].get("reason"))

    def test_converted_run_partitions_and_links(self):
        run, _ = self.converted()
        work = failure_groups.partition(run, "legacy")
        pairs = {
            (group["blocked_by"], group["reason"]): group["count"]
            for group in work["setup_groups"]
        }
        self.assertEqual(
            {(None, None): 1, ("infra", "setup"): 2, (None, "timeout"): 1}, pairs
        )
        work = failure_groups.link(work)
        self.assertEqual(
            ["test-002", "test-003"],
            sorted(m["scenario_id"] for m in work["product_groups"][0]["members"]),
        )

    def test_unreadable_results_and_non_string_notes_do_not_stop_the_run(self):
        with tempfile.TemporaryDirectory() as directory:
            results = Path(directory)
            for test_id, text in (
                ("test-001", "{"),
                ("test-002", "[1, 2]"),
                ("test-004", "null"),
                (
                    "test-003",
                    json.dumps(
                        {
                            "status": "FAILED",
                            "error": "Limit kept",
                            "observations": {"notes": ["a", "b"]},
                        }
                    ),
                ),
            ):
                (results / test_id).mkdir()
                (results / test_id / "result.json").write_text(text)
            cases = {"test_cases": [{"test_id": f"test-00{n}"} for n in (1, 2, 3, 4)]}
            run = legacy.convert(results, cases)
        rows = {row["id"]: row for row in run["scenarios"]}
        self.assertEqual(legacy.UNREADABLE, rows["test-001"]["message"])
        self.assertEqual(legacy.UNREADABLE, rows["test-002"]["message"])
        self.assertEqual(legacy.UNREADABLE, rows["test-004"]["message"])
        self.assertEqual("Limit kept", rows["test-003"]["checks"][0]["evidence"])

    def test_seed_blockers_and_time_budget_stops_get_their_tags(self):
        rows = {
            "test-001": {
                "status": "BLOCKED",
                "error": "Data precondition not met: no candles pill",
                "blocker": "Missing seeded data",
            },
            "test-002": {
                "status": "BLOCKED",
                "error": "Not started before the run budget ran out",
                "blocker_code": "NOT_ATTEMPTED_TIME_BUDGET",
            },
            "test-003": {
                "status": "BLOCKED",
                "error": "Server unreachable",
                "blocker_code": "PERSISTENT_ENVIRONMENT",
            },
        }
        with tempfile.TemporaryDirectory() as directory:
            results = Path(directory)
            for test_id, result in rows.items():
                (results / test_id).mkdir()
                (results / test_id / "result.json").write_text(json.dumps(result))
            cases = {"test_cases": [{"test_id": test_id} for test_id in rows]}
            run = legacy.convert(results, cases)
        self.assertEqual(
            "fixture_seed_data: Data precondition not met: no candles pill",
            run["scenarios"][0]["message"],
        )
        work = failure_groups.partition(run, "legacy")
        pairs = {
            (group["blocked_by"], group["reason"]): group["count"]
            for group in work["setup_groups"]
        }
        expected = {("data_seeder", "data_incorrect"): 1, (None, "timeout"): 1}
        self.assertEqual({**expected, (None, None): 1}, pairs)


if __name__ == "__main__":
    unittest.main()
