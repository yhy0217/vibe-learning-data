#!/usr/bin/env python3
import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "carry_passes.py"
SPEC = importlib.util.spec_from_file_location("carry_passes", SCRIPT)
carry_passes = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(carry_passes)

PREFIX = "s3://b/r/resources/execute/orders_list/attempt-3"
RESULT_URI = f"{PREFIX}/result.json"
RESOLVED_URI = f"{PREFIX}/resolved.json"
VERDICT_URI = "s3://b/r/resources/critique/orders_list_execute_critique_verdict.json"
FRAME = "s3://b/r/resources/critique/orders_list/04_toast.frame.png"
TOAST = "A Saved toast appears after Save"
TITLE = "The order title reads Spring"


def entry(**extra):
    return {
        "expected_result": TOAST,
        "frame_uri": FRAME,
        "evidence": "Toast at t=3.5s",
        **extra,
    }


def rerun(toast="inconclusive", title="pass", status="inconclusive"):
    return {
        "stage": "execute",
        "scenario_id": "orders_list",
        "status": status,
        "reason": {"inconclusive": "inconclusive", "failed": "criteria_not_met"}.get(
            status
        ),
        "blocked_by": None,
        "message": "The toast closed before a frame caught it; 1 of 2 checks judged",
        "resolved_uri": RESOLVED_URI,
        "steps": [
            {
                "step_number": 2,
                "expected_result": TOAST,
                "verdict": toast,
                "evidence": "Not seen in a screenshot",
                "artifacts": [],
            },
            {
                "step_number": 3,
                "expected_result": TITLE,
                "verdict": title,
                "evidence": "Title reads Spring",
                "artifacts": ["05.png"],
            },
        ],
    }


def verdict(**extra):
    return {
        "mode": "execute",
        "scenario_id": "orders_list",
        "decision": "patch_plan",
        "needs_reseed": False,
        "carried_passes": [entry()],
        **extra,
    }


class MergeTests(unittest.TestCase):
    def test_an_inconclusive_rerun_check_takes_the_carried_pass(self):
        merged, applied = carry_passes.merge(rerun(), [entry()])

        self.assertEqual([TOAST], applied)
        row = merged["steps"][0]
        self.assertEqual("pass", row["verdict"])
        self.assertEqual([FRAME], row["artifacts"])
        self.assertEqual("critique", row["source"])
        self.assertIn("t=3.5s", row["evidence"])
        self.assertIn("Not seen in a screenshot", row["evidence"])
        self.assertEqual(
            ("passed", None, None, None),
            (
                merged["status"],
                merged["reason"],
                merged["blocked_by"],
                merged["message"],
            ),
        )

    def test_a_rerun_pass_or_fail_wins(self):
        for verdict_ in ("pass", "fail"):
            with self.subTest(verdict=verdict_):
                status = "failed" if verdict_ == "fail" else "passed"
                result = rerun(toast=verdict_, status=status)
                merged, applied = carry_passes.merge(result, [entry()])
                self.assertEqual([], applied)
                self.assertIs(result, merged)

    def test_a_blocked_rerun_carries_nothing(self):
        result = rerun(status="blocked")
        self.assertEqual([], carry_passes.merge(result, [entry()])[1])

    def test_a_failed_rerun_stays_failed_with_the_carried_row(self):
        merged, applied = carry_passes.merge(
            rerun(title="fail", status="failed"), [entry()]
        )
        self.assertEqual([TOAST], applied)
        self.assertEqual(
            ("failed", "criteria_not_met"), (merged["status"], merged["reason"])
        )

    def test_a_failed_rerun_with_a_carried_row_keeps_its_message(self):
        result = rerun(title="fail", status="failed")
        merged, applied = carry_passes.merge(result, [entry()])
        self.assertEqual([TOAST], applied)
        self.assertEqual(
            result["message"] + "; update: check 1 passed", merged["message"]
        )

    def test_another_inconclusive_check_keeps_the_message_and_adds_an_update(self):
        merged, _ = carry_passes.merge(rerun(title="inconclusive"), [entry()])
        self.assertEqual("inconclusive", merged["status"])
        self.assertEqual(
            rerun()["message"] + "; update: check 1 passed", merged["message"]
        )

    def test_a_long_message_shortens_execute_s_part_so_the_update_fits(self):
        result = rerun(title="inconclusive")
        result["message"] = "The toast closed before a frame caught it " * 3
        merged, _ = carry_passes.merge(result, [entry()])
        message = merged["message"]
        self.assertEqual(120, len(message))
        self.assertTrue(message.endswith("…; update: check 1 passed"))
        self.assertTrue(message.startswith("The toast closed before a frame caught it"))

    def test_several_carried_rows_share_one_update(self):
        message = carry_passes.updated_message("Two checks unjudged", [1, 3])
        self.assertEqual("Two checks unjudged; update: checks 1, 3 passed", message)

    def test_six_carried_rows_stay_within_the_limit(self):
        message = carry_passes.updated_message(
            "The toast closed before a frame caught it " * 3, [1, 2, 3, 4, 5, 6]
        )
        self.assertLessEqual(len(message), carry_passes.MESSAGE_LIMIT)
        self.assertTrue(message.endswith("; update: checks 1, 2, 3, 4, 5, 6 passed"))
        long_ids = carry_passes.updated_message("", list(range(1, 60)))
        self.assertLessEqual(len(long_ids), carry_passes.MESSAGE_LIMIT)

    def test_rows_match_by_expected_result_never_by_position(self):
        result = rerun()
        result["steps"].reverse()
        merged, applied = carry_passes.merge(result, [entry()])
        self.assertEqual([TOAST], applied)
        self.assertEqual("pass", merged["steps"][1]["verdict"])
        for bad in (
            entry(expected_result="A Saved toast shows after Save"),
            entry(frame_uri="s3://b/r/resources/execute/a/01.png"),
            entry(evidence="The toast is visible"),
        ):
            with self.subTest(entry=bad):
                self.assertEqual([], carry_passes.merge(rerun(), [bad])[1])

    def test_a_check_text_listed_twice_in_the_rerun_carries_nothing(self):
        result = rerun()
        result["steps"][1]["expected_result"] = TOAST
        result["steps"][1]["verdict"] = "inconclusive"
        self.assertEqual([], carry_passes.merge(result, [entry()])[1])


class CarryTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.work = Path(directory.name)
        self.objects = {
            RESULT_URI: rerun(),
            VERDICT_URI: verdict(),
            RESOLVED_URI: {"critique_verdict_uri": VERDICT_URI},
        }
        self.uploads = []

    def download(self, uri, path):
        if uri not in self.objects:
            raise SystemExit(f"handoff: no {uri}")
        path.write_text(json.dumps(self.objects[uri]))

    def upload(self, prefix, path, local):
        self.uploads.append((f"{prefix}/{path}", json.loads(Path(local).read_text())))

    def carry(self):
        return carry_passes.carry(
            VERDICT_URI, RESULT_URI, self.work, self.download, self.upload
        )

    def test_it_keeps_execute_s_file_then_writes_the_merged_result_in_place(self):
        out = self.carry()

        self.assertEqual(
            [f"{PREFIX}/result.execute.json", RESULT_URI],
            [uri for uri, _ in self.uploads],
        )
        self.assertEqual(rerun(), self.uploads[0][1])
        self.assertEqual("passed", self.uploads[1][1]["status"])
        self.assertEqual(
            {"changed": True, "carried": [TOAST], "status": "passed", "reason": None},
            {key: out[key] for key in ("changed", "carried", "status", "reason")},
        )

    def test_nothing_to_carry_uploads_nothing(self):
        base = dict(self.objects)
        for objects in (
            {VERDICT_URI: verdict(carried_passes=[])},
            {VERDICT_URI: verdict(decision="relabel")},
            {VERDICT_URI: verdict(decision="reseed", needs_reseed=True)},
            {VERDICT_URI: verdict(needs_reseed=True)},
            {RESULT_URI: rerun(toast="pass", status="passed")},
        ):
            with self.subTest(objects=objects):
                self.objects = {**base, **objects}
                out = self.carry()
                self.assertFalse(out["changed"])
                self.assertEqual([], self.uploads)

    def test_a_rerun_another_verdict_drove_is_refused(self):
        self.objects[RESOLVED_URI] = {"critique_verdict_uri": "s3://b/r/other.json"}
        with self.assertRaises(carry_passes.CannotCarry):
            self.carry()
        self.assertEqual([], self.uploads)

    def test_a_missing_file_is_refused_and_uploads_nothing(self):
        del self.objects[VERDICT_URI]
        with self.assertRaises(carry_passes.CannotCarry):
            self.carry()
        self.assertEqual([], self.uploads)


if __name__ == "__main__":
    unittest.main()
