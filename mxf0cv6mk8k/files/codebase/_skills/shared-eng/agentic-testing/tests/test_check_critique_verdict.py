#!/usr/bin/env python3
import contextlib
import importlib.util
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "check_critique_verdict.py"
SPEC = importlib.util.spec_from_file_location("check_critique_verdict", SCRIPT)
ccv = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(ccv)

RUN = "s3://b/test-artifacts/android-PR_1/run"
SID = "orders_list"
ATTEMPT = f"{RUN}/resources/execute/{SID}/attempt-1"
RESULT_URI = f"{ATTEMPT}/result.json"
RESOLVED_URI = f"{ATTEMPT}/resolved.json"
EXECUTE_VERDICT = f"{RUN}/resources/critique/{SID}_execute_critique_verdict.json"
SEED_VERDICT = f"{RUN}/resources/critique/{SID}_seed_critique_verdict.json"
PLAN_VERDICT = f"{RUN}/resources/critique/plan_critique_verdict.json"
PLAN_URI = f"{RUN}/test_plan.json"
SCENARIO = {
    "id": SID,
    "mutates": False,
    "steps": [{"step": "Open orders", "expected_result": "The orders list shows"}],
}
NOTE = {
    "target_skill": "agentic-testing-execute-mobile",
    "rule": "Ready to test first",
    "suggestion": "Wait for the list before judging it.",
}


def verdict(mode="execute", scenario_id=SID, **extra):
    doc = {
        "schema_version": 2,
        "mode": mode,
        "scenario_id": scenario_id,
        "decision": "accept",
        "category": "valid_outcome",
        "rationale": "Frames show the orders list on every row.",
        "needs_reseed": False,
        "prior_last_attempt": 1 if mode == "execute" else None,
        "revised_plan": None,
        "revised_scenario": None,
        "revised_result": None,
        "suggested_skill_fix": None,
    }
    if mode == "execute":
        doc["check_verdicts"] = [
            {
                "check_id": 1,
                "category": "valid_outcome",
                "action": "keep",
                "rationale": "The frame at check 1 shows it.",
            }
        ]
    doc.update(extra)
    return doc


def relabel(**result):
    revised = {
        "status": "inconclusive",
        "reason": "inconclusive",
        "blocked_by": None,
        "message": "The frame was captured behind a spinner.",
        "steps": [{"verdict": "inconclusive"}],
        **result,
    }
    return verdict(
        decision="relabel",
        category="timing_or_capture",
        revised_result=revised,
        check_verdicts=[
            {
                "check_id": 1,
                "category": "timing_or_capture",
                "action": "relabel",
                "rationale": "The frame at check 1 is behind a spinner.",
            }
        ],
        suggested_skill_fix=[NOTE],
    )


def execute_result(**extra):
    return {
        "stage": "execute",
        "scenario_id": SID,
        "status": "failed",
        "reason": "criteria_not_met",
        "blocked_by": None,
        "message": "The orders list did not show",
        "resolved_uri": RESOLVED_URI,
        "result_uri": RESULT_URI,
        "steps": [{"verdict": "inconclusive"}],
        **extra,
    }


class Case(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.objects = {
            RESULT_URI: execute_result(),
            RESOLVED_URI: {"scenario": SCENARIO},
            PLAN_URI: {"scenarios": [SCENARIO]},
        }
        self.downloaded = []
        self.run_json(critique_apply=False)

    def run_json(self, **fields):
        self.run_path = self.root / "run.json"
        self.run_path.write_text(json.dumps({"plan_uri": PLAN_URI, **fields}))

    def download(self, uri, path):
        self.downloaded.append(uri)
        if uri not in self.objects:
            raise SystemExit(f"handoff: {uri} not found")
        Path(path).write_text(json.dumps(self.objects[uri]))

    def check(self, *argv):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = ccv.main(
                [
                    *argv,
                    "--run-json",
                    str(self.run_path),
                    "--work-dir",
                    str(self.root / "critique"),
                ],
                download=self.download,
            )
        self.assertEqual(0, code)
        return json.loads(out.getvalue())

    def execute(self, doc, *extra):
        self.objects[EXECUTE_VERDICT] = doc
        return self.check(
            "--mode", "execute", "--scenario-id", SID,
            "--verdict-uri", EXECUTE_VERDICT, "--execute-result-uri", RESULT_URI,
            *extra,
        )  # fmt: skip


class ExecuteTests(Case):
    def test_a_relabel_is_valid_because_the_script_fetches_the_original_result(self):
        doc = relabel()
        self.assertIn(
            "a relabel needs --original-result",
            ccv.critique_helpers.validate_critique(doc),
        )
        out = self.execute(doc)
        self.assertTrue(out["valid"], out["problems"])
        self.assertEqual([], out["problems"])
        self.assertEqual([EXECUTE_VERDICT, RESULT_URI, RESOLVED_URI], self.downloaded)
        self.assertEqual("relabel", out["decision"])
        self.assertEqual("timing_or_capture", out["category"])
        self.assertTrue(out["emit_critique_checks"])
        self.assertEqual(doc, json.loads(Path(out["verdict_path"]).read_text()))

    def test_shadow_mode_applies_accept_and_reports_the_proposal(self):
        out = self.execute(relabel())
        self.assertEqual("accept", out["applied_decision"])
        self.assertFalse(out["critique_apply"])
        stage = out["stage"]
        self.assertEqual("passed", stage["outcome"])
        self.assertEqual("timing_or_capture", stage["reason"])
        self.assertEqual(
            {"mode": "execute", "scenario_id": SID, "decision": "relabel"},
            stage["tags"],
        )
        self.assertEqual(
            "Execute critique recommended relabel "
            "(timing_or_capture; not applied: critique_apply=false)",
            stage["message"],
        )
        self.assertEqual(
            {
                "skill_note_1": "agentic-testing-execute-mobile · Ready to test "
                "first: Wait for the list before judging it."
            },
            stage["attributes"],
        )

    def test_critique_apply_true_applies_the_decision(self):
        self.run_json(critique_apply=True)
        out = self.execute(relabel())
        self.assertEqual("relabel", out["applied_decision"])
        self.assertIn("relabel (timing_or_capture; applied)", out["stage"]["message"])

    def test_only_a_literal_true_applies(self):
        for value in ("true", 1, None):
            with self.subTest(value=value):
                self.run_json(critique_apply=value)
                self.assertEqual("accept", self.execute(relabel())["applied_decision"])

    def test_a_validation_failure_is_execution_error_and_fails_open(self):
        self.run_json(critique_apply=True)
        out = self.execute(relabel(status="passed"))
        self.assertFalse(out["valid"])
        self.assertIn(
            "relabel to passed is allowed only from an inconclusive result",
            out["problems"],
        )
        self.assertIsNone(out["decision"])
        self.assertEqual("accept", out["applied_decision"])
        self.assertFalse(out["emit_critique_checks"])
        stage = out["stage"]
        self.assertEqual("failed", stage["outcome"])
        self.assertEqual("execution_error", stage["reason"])
        self.assertEqual("accept", stage["tags"]["decision"])
        self.assertEqual({}, stage["attributes"])
        self.assertTrue(
            stage["message"].startswith("Critique verdict failed validation: ")
        )
        self.assertTrue(stage["message"].endswith("(fail open as accept)"))

    def test_a_verdict_for_another_scenario_fails_validation(self):
        out = self.execute(relabel() | {"scenario_id": "other"})
        self.assertFalse(out["valid"])
        self.assertIn(
            "the verdict's scenario_id is 'other', not 'orders_list'", out["problems"]
        )
        self.assertEqual("execution_error", out["stage"]["reason"])

    def test_a_patch_plan_is_checked_against_the_resolved_scenario(self):
        doc = verdict(
            decision="patch_plan",
            category="test_plan_mistake",
            revised_scenario=dict(SCENARIO),
            check_verdicts=[
                {
                    "check_id": 1,
                    "category": "test_plan_mistake",
                    "action": "patch",
                    "rationale": "The expected text is wrong.",
                }
            ],
        )
        self.assertTrue(self.execute(doc)["valid"])
        self.assertIn(RESOLVED_URI, self.downloaded)

    def test_resolved_json_beside_the_result_is_used_when_the_result_names_none(self):
        self.objects[RESULT_URI] = execute_result(resolved_uri=None)
        self.assertTrue(self.execute(relabel())["valid"])
        self.assertEqual(RESOLVED_URI, self.downloaded[-1])

    def test_a_missing_execute_result_fails_open(self):
        del self.objects[RESULT_URI]
        out = self.execute(relabel())
        self.assertFalse(out["valid"])
        self.assertEqual("accept", out["applied_decision"])
        self.assertEqual("execution_error", out["stage"]["reason"])
        self.assertIn(f"cannot read {RESULT_URI}", out["stage"]["message"])
        self.assertEqual(
            str(self.root / "critique" / f"{SID}_execute_critique_verdict.json"),
            out["verdict_path"],
        )


class FailOpenTests(Case):
    def test_no_verdict_uri_is_output_missing(self):
        out = self.check("--mode", "execute", "--scenario-id", SID)
        self.assertFalse(out["valid"])
        self.assertIsNone(out["verdict_path"])
        self.assertEqual("output_missing", out["stage"]["reason"])
        self.assertEqual(
            "Critique wrote no verdict (fail open as accept)", out["stage"]["message"]
        )

    def test_a_verdict_that_does_not_download_is_execution_error(self):
        out = self.check(
            "--mode", "seed", "--scenario-id", SID, "--verdict-uri", SEED_VERDICT
        )
        self.assertEqual("execution_error", out["stage"]["reason"])
        self.assertEqual("accept", out["applied_decision"])
        self.assertIsNone(out["verdict_path"])

    def test_an_unexpected_error_fails_open_with_a_clear_message(self):
        self.objects[EXECUTE_VERDICT] = relabel()
        with mock.patch.object(
            ccv.critique_helpers, "validate_critique", side_effect=KeyError("steps")
        ):
            out = self.execute(relabel())
        self.assertFalse(out["valid"])
        self.assertEqual("accept", out["applied_decision"])
        self.assertEqual("execution_error", out["stage"]["reason"])
        self.assertEqual(
            "check_critique_verdict could not check the verdict: KeyError('steps') "
            "(fail open as accept)",
            out["stage"]["message"],
        )

    def test_an_unreadable_run_json_fails_open(self):
        self.run_path.write_text("{not json")
        out = self.execute(relabel())
        self.assertFalse(out["valid"])
        self.assertFalse(out["critique_apply"])
        self.assertEqual("accept", out["applied_decision"])

    def test_a_run_json_that_is_not_an_object_fails_open(self):
        self.run_path.write_text("[]")
        out = self.execute(relabel())
        self.assertFalse(out["valid"])
        self.assertEqual("accept", out["applied_decision"])
        self.assertEqual("execution_error", out["stage"]["reason"])
        self.assertIn("run.json is not a JSON object", out["stage"]["message"])

    def test_a_verdict_that_is_not_an_object_fails_open(self):
        out = self.execute([])
        self.assertFalse(out["valid"])
        self.assertEqual("accept", out["applied_decision"])
        self.assertIsNone(out["decision"])
        self.assertEqual("execution_error", out["stage"]["reason"])

    def test_a_long_or_multiline_message_is_one_bounded_line(self):
        self.objects[EXECUTE_VERDICT] = {"mode": "execute", "scenario_id": SID}
        out = self.execute({"mode": "execute", "scenario_id": SID, "x": "a\nb" * 400})
        message = out["stage"]["message"]
        self.assertNotIn("\n", message)
        self.assertLessEqual(len(message), ccv.MESSAGE_LIMIT)


class OtherModeTests(Case):
    def test_a_seed_verdict_is_checked_against_its_plan_entry(self):
        self.objects[SEED_VERDICT] = verdict(mode="seed")
        out = self.check(
            "--mode", "seed", "--scenario-id", SID, "--verdict-uri", SEED_VERDICT
        )
        self.assertTrue(out["valid"], out["problems"])
        self.assertEqual([SEED_VERDICT, PLAN_URI], self.downloaded)
        self.assertFalse(out["emit_critique_checks"])
        self.assertEqual("critique:seed:orders_list", out["stage"]["instance_id"])

    def test_a_seed_scenario_missing_from_the_plan_fails_open(self):
        self.objects[PLAN_URI] = {"scenarios": []}
        self.objects[SEED_VERDICT] = verdict(mode="seed")
        out = self.check(
            "--mode", "seed", "--scenario-id", SID, "--verdict-uri", SEED_VERDICT
        )
        self.assertFalse(out["valid"])
        self.assertIn("the plan has no scenario orders_list", out["problems"])

    def test_a_plan_verdict_emits_lifecycle_args_without_a_scenario(self):
        self.objects[PLAN_VERDICT] = verdict(mode="plan", scenario_id=None)
        out = self.check("--mode", "plan", "--verdict-uri", PLAN_VERDICT)
        self.assertTrue(out["valid"], out["problems"])
        self.assertEqual([PLAN_VERDICT], self.downloaded)
        self.assertIsNone(out["scenario_id"])
        self.assertEqual(
            [
                "--event",
                "completed",
                "--metric",
                "agentic_testing.stage",
                "--scope-id",
                "critique",
                "--instance-id",
                "critique:plan",
                "--outcome",
                "passed",
                "--reason",
                "valid_outcome",
                "--message",
                "Plan critique recommended accept (valid_outcome; applied)",
                "--tag",
                "mode=plan",
                "--tag",
                "decision=accept",
            ],  # fmt: skip
            out["lifecycle_args"],
        )

    def test_seed_and_execute_need_a_scenario_id(self):
        out = self.check("--mode", "execute", "--verdict-uri", EXECUTE_VERDICT)
        self.assertFalse(out["valid"])
        self.assertIn("--mode execute needs --scenario-id", out["problems"])


if __name__ == "__main__":
    unittest.main()
