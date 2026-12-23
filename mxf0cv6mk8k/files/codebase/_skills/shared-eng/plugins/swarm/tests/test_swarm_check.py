import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(
    0,
    str(Path(__file__).resolve().parents[1] / "scripts"),
)

import swarm_check  # noqa: E402

TASKS = [
    {"id": "badge", "summary": "Badge", "params": {}, "touches": []},
    {"id": "icons", "summary": "Icons", "params": {}, "touches": []},
    {"id": "button", "summary": "Button", "params": {}, "touches": []},
    {"id": "cleanup", "summary": "Cleanup", "params": {}, "touches": []},
]
BLOCKERS = {"badge": [], "icons": [], "button": ["icons"], "cleanup": ["*"]}


class ValidateTest(unittest.TestCase):
    def test_valid_store_has_no_problems(self):
        self.assertEqual(swarm_check.validate(TASKS, BLOCKERS), [])

    def test_star_outside_cleanup_is_reported(self):
        blockers = {**BLOCKERS, "button": ["*"]}
        self.assertIn(
            'button: only "cleanup" may use "*"', swarm_check.validate(TASKS, blockers)
        )

    def test_cleanup_without_star_is_reported(self):
        blockers = {**BLOCKERS, "cleanup": []}
        self.assertIn(
            '"cleanup" must be blocked by "*"', swarm_check.validate(TASKS, blockers)
        )

    def test_cycle_is_reported(self):
        blockers = {**BLOCKERS, "icons": ["button"]}
        problems = swarm_check.validate(TASKS, blockers)
        self.assertTrue(
            any(problem.startswith("cycle:") for problem in problems), problems
        )

    def test_id_mismatch_and_unknown_blocker_are_reported(self):
        blockers = {"badge": [], "icons": ["ghost"], "cleanup": ["*"]}
        problems = swarm_check.validate(TASKS, blockers)
        self.assertIn("button: in tasks.json but missing from graph.json", problems)
        self.assertIn("icons: blocked by unknown task 'ghost'", problems)

    def test_bad_id_is_reported(self):
        tasks = [{"id": "Bad_Id", "summary": "x"}]
        self.assertIn(
            "task id 'Bad_Id' is not lowercase kebab-case",
            swarm_check.validate(tasks, {"Bad_Id": []}),
        )


class BlockersTest(unittest.TestCase):
    def test_named_blocker_needs_merge(self):
        self.assertEqual(
            swarm_check.unmet_blockers("button", TASKS, BLOCKERS, set(), {"icons"}),
            ["icons"],
        )
        self.assertEqual(
            swarm_check.unmet_blockers("button", TASKS, BLOCKERS, {"icons"}, set()), []
        )

    def test_star_counts_closed_as_resolved(self):
        unmet = swarm_check.unmet_blockers(
            "cleanup", TASKS, BLOCKERS, {"badge", "icons"}, {"button"}
        )
        self.assertEqual(unmet, [])


class ReadyTest(unittest.TestCase):
    def test_only_pilot_runs_until_it_merges(self):
        status = {task["id"]: "not_started" for task in TASKS}
        self.assertEqual(
            swarm_check.ready_tasks(TASKS, BLOCKERS, status, 3, 1), ["badge"]
        )

    def test_scales_after_pilot_respecting_blockers_and_batch(self):
        status = {
            "badge": "merged",
            "icons": "not_started",
            "button": "not_started",
            "cleanup": "not_started",
        }
        self.assertEqual(
            swarm_check.ready_tasks(TASKS, BLOCKERS, status, 3, 1), ["icons"]
        )

    def test_stuck_tasks_count_toward_batch_size(self):
        status = {
            "badge": "merged",
            "icons": "stuck",
            "button": "not_started",
            "cleanup": "not_started",
        }
        self.assertEqual(swarm_check.ready_tasks(TASKS, BLOCKERS, status, 1, 1), [])

    def test_other_board_tasks_dont_count_toward_batch_size(self):
        status = {"badge": "merged", "blame-ignore-1": "running"}
        self.assertEqual(
            swarm_check.ready_tasks(TASKS, BLOCKERS, status, 1, 1), ["icons"]
        )

    def test_skipped_tasks_dont_use_a_batch_slot(self):
        tasks = TASKS[:3] + [
            {"id": "chip", "summary": "Chip", "params": {}, "touches": []},
            TASKS[3],
        ]
        blockers = {**BLOCKERS, "chip": []}
        status = {"badge": "merged"}
        self.assertEqual(
            swarm_check.ready_tasks(
                tasks, blockers, status, 1, 1, frozenset({"icons"})
            ),
            ["chip"],
        )

    def test_cli_ready_rejects_unknown_status(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = Path(tmp)
            (store / "tasks.json").write_text(json.dumps({"tasks": TASKS}))
            graph = {
                task_id: {"blocked_by": deps} for task_id, deps in BLOCKERS.items()
            }
            (store / "graph.json").write_text(json.dumps({"tasks": graph}))
            args = ["ready", str(store), "--status", '{"badge": "in review"}']
            self.assertEqual(swarm_check.main(args + ["--batch-size", "2"]), 2)

    def test_cli_ready_accepts_inline_json(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = Path(tmp)
            (store / "tasks.json").write_text(json.dumps({"tasks": TASKS}))
            graph = {
                task_id: {"blocked_by": deps} for task_id, deps in BLOCKERS.items()
            }
            (store / "graph.json").write_text(json.dumps({"tasks": graph}))
            args = ["ready", str(store), "--status", '{"badge": "merged"}']
            self.assertEqual(swarm_check.main(args + ["--batch-size", "2"]), 0)

    def test_cli_validate_and_ready(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = Path(tmp)
            (store / "tasks.json").write_text(json.dumps({"tasks": TASKS}))
            graph = {
                task_id: {"blocked_by": deps} for task_id, deps in BLOCKERS.items()
            }
            (store / "graph.json").write_text(json.dumps({"tasks": graph}))
            (store / "status.json").write_text(json.dumps({"badge": "merged"}))
            self.assertEqual(swarm_check.main(["validate", str(store)]), 0)
            self.assertEqual(swarm_check.main(["blockers", str(store), "button"]), 1)
            self.assertEqual(
                swarm_check.main(
                    [
                        "ready",
                        str(store),
                        "--status",
                        str(store / "status.json"),
                        "--batch-size",
                        "2",
                    ]
                ),
                0,
            )

    def test_cli_validate_drafts(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = Path(tmp)
            (store / "plan").mkdir()
            graph = {
                task_id: {"blocked_by": deps} for task_id, deps in BLOCKERS.items()
            }
            (store / "plan" / "tasks.draft.json").write_text(
                json.dumps({"tasks": TASKS})
            )
            (store / "plan" / "graph.draft.json").write_text(
                json.dumps({"tasks": graph})
            )
            self.assertEqual(swarm_check.main(["validate", str(store), "--drafts"]), 0)
            self.assertEqual(swarm_check.main(["validate", str(store)]), 2)


if __name__ == "__main__":
    unittest.main()
