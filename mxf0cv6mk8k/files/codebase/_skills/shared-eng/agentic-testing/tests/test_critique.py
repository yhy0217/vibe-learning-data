#!/usr/bin/env python3
import contextlib
import importlib.util
import io
import json
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

AT_ROOT = Path(__file__).resolve().parents[1]
SKILL_DIR = AT_ROOT / "skills" / "agentic-testing-critique"
SEED_SKILL = AT_ROOT / "skills" / "agentic-testing-seed" / "SKILL.md"
BACKEND_SHA = "c" * 40
SCRIPT = SKILL_DIR / "scripts" / "critique_helpers.py"

spec = importlib.util.spec_from_file_location("critique_helpers", SCRIPT)
helpers = importlib.util.module_from_spec(spec)
spec.loader.exec_module(helpers)


def critique(**extra):
    doc = {
        "schema_version": 2,
        "mode": "execute",
        "scenario_id": "orders_list",
        "decision": "accept",
        "category": "valid_outcome",
        "rationale": "Frames show the payout column on every row.",
        "needs_reseed": False,
        "revised_plan": None,
        "revised_scenario": None,
        "revised_result": None,
        "suggested_skill_fix": None,
    }
    doc.update(extra)
    doc.setdefault("prior_last_attempt", 2 if doc["mode"] == "execute" else None)
    if doc["mode"] == "execute":
        doc.setdefault(
            "check_verdicts",
            [verdict(1, doc["category"], ACTIONS.get(doc["decision"], "keep"))],
        )
    return doc


ACTIONS = {
    "accept": "keep",
    "relabel": "relabel",
    "reseed": "reseed",
    "patch_plan": "patch",
}


def verdict(check_id, category, action):
    return {
        "check_id": check_id,
        "category": category,
        "action": action,
        "rationale": "The frame at check 1 shows it.",
    }


def patched(**fields):
    return {
        "id": "orders_list",
        "mutates": False,
        "steps": [{"step": "Open orders", "expected_result": "The orders list shows"}],
        **fields,
    }


def patch(**extra):
    fields = {
        "decision": "patch_plan",
        "category": "test_plan_mistake",
        "revised_scenario": patched(),
    }
    return critique(**{**fields, **extra})


FRAME_PASS = {
    "verdict": "pass",
    "evidence": "Toast visible in the cut frame at t=3.5s",
    "artifacts": ["s3://b/r/resources/critique/orders_list/04_toast.frame.png"],
    "source": "critique",
}


def relabel(**result):
    base = {
        "status": "inconclusive",
        "reason": "inconclusive",
        "blocked_by": None,
        "message": "The frame was captured behind a spinner.",
        "steps": [{"verdict": "inconclusive"}],
    }
    base.update(result)
    return critique(
        decision="relabel", category="timing_or_capture", revised_result=base
    )


class ValidateCritiqueTest(unittest.TestCase):
    def test_a_plain_accept_is_valid_in_every_mode(self):
        for mode, sid in (("plan", None), ("seed", "a"), ("execute", "a")):
            with self.subTest(mode=mode):
                self.assertEqual(
                    helpers.validate_critique(critique(mode=mode, scenario_id=sid)),
                    [],
                )

    def test_decisions_are_limited_per_mode(self):
        allowed = {
            "plan": {"accept", "patch_plan"},
            "seed": {"accept", "reseed", "patch_plan"},
            "execute": {"accept", "relabel", "patch_plan", "reseed"},
        }
        every = {"accept", "relabel", "patch_plan", "reseed"}
        for mode, ok in allowed.items():
            for decision in every - ok:
                with self.subTest(mode=mode, decision=decision):
                    doc = critique(
                        mode=mode,
                        scenario_id=None if mode == "plan" else "a",
                        decision=decision,
                    )
                    self.assertTrue(
                        any("not allowed" in p for p in helpers.validate_critique(doc))
                    )

    def test_plan_mode_has_no_scenario_and_others_need_one(self):
        self.assertTrue(
            helpers.validate_critique(critique(mode="plan", scenario_id="a"))
        )
        self.assertTrue(
            helpers.validate_critique(critique(mode="seed", scenario_id=None))
        )

    def test_rationale_category_and_schema_version_are_required(self):
        for field, value in (
            ("rationale", "  "),
            ("category", "vibes"),
            ("schema_version", 1),
            ("needs_reseed", "no"),
        ):
            with self.subTest(field=field):
                self.assertTrue(helpers.validate_critique(critique(**{field: value})))

    def test_patch_plan_embeds_its_revision_and_others_must_not(self):
        scenario = {"id": "orders_list", "mutates": False}
        self.assertEqual(helpers.validate_critique(patch(), scenario), [])
        self.assertIn(
            "a execute patch_plan needs revised_scenario, one scenario",
            helpers.validate_critique(patch(revised_scenario=None), scenario),
        )
        self.assertIn(
            "revised_scenario must be null unless decision is patch_plan",
            helpers.validate_critique(critique(revised_scenario=patched())),
        )
        self.assertIn(
            "revised_plan must be null in execute mode",
            helpers.validate_critique(patch(revised_plan={"scenarios": []}), scenario),
        )

    def test_a_revised_scenario_must_be_the_reviewed_scenario(self):
        scenario = {"id": "orders_list", "mutates": False}
        for revision, problem in (
            (patched(id="other"), "revised_scenario id does not match"),
            (patched(mutates="no"), "revised_scenario needs a boolean mutates"),
            ("not a scenario", "needs revised_scenario, one scenario"),
        ):
            with self.subTest(problem=problem):
                found = helpers.validate_critique(
                    patch(revised_scenario=revision), scenario
                )
                self.assertTrue(any(problem in p for p in found), found)

    def test_a_plan_patch_embeds_the_whole_revised_plan(self):
        plan_patch = critique(
            mode="plan",
            scenario_id=None,
            decision="patch_plan",
            category="test_plan_mistake",
        )
        self.assertIn(
            "a plan patch_plan needs revised_plan, the whole revised plan",
            helpers.validate_critique(plan_patch),
        )
        plan_patch["revised_plan"] = {"scenarios": [patched()]}
        self.assertEqual(helpers.validate_critique(plan_patch), [])
        plan_patch["revised_scenario"] = patched()
        self.assertIn(
            "revised_scenario must be null in plan mode",
            helpers.validate_critique(plan_patch),
        )

    def test_relabel_to_passed_needs_an_inconclusive_original_result(self):
        doc = relabel(
            status="passed",
            reason=None,
            message="A cut frame shows the toast.",
            steps=[FRAME_PASS],
        )
        self.assertIn(
            "a relabel needs --original-result", helpers.validate_critique(doc)
        )
        for status in ("failed", "blocked", "passed"):
            with self.subTest(status=status):
                found = helpers.validate_critique(
                    doc, original={"status": status, "steps": [{"verdict": "fail"}]}
                )
                self.assertIn(
                    "relabel to passed is allowed only from an inconclusive result",
                    found,
                )

    def test_relabel_to_passed_with_a_cut_frame_is_accepted(self):
        doc = relabel(
            status="passed",
            reason=None,
            message="A cut frame shows the toast.",
            steps=[{"verdict": "pass"}, FRAME_PASS],
        )
        original = {
            "status": "inconclusive",
            "steps": [{"verdict": "pass"}, {"verdict": "inconclusive"}],
        }
        doc["check_verdicts"] = [verdict(2, "timing_or_capture", "relabel")]
        self.assertEqual(helpers.validate_critique(doc, original=original), [])

    def test_a_check_becomes_pass_only_from_inconclusive_with_a_frame(self):
        original = {
            "status": "inconclusive",
            "steps": [{"verdict": "inconclusive"}, {"verdict": "fail"}],
        }
        for rows, needle in (
            (
                [
                    {"verdict": "pass", "evidence": "t=3.5s", "artifacts": ["a.png"]},
                    {"verdict": "inconclusive"},
                ],
                "becomes pass without a cited .frame.png",
            ),
            (
                [
                    {
                        "verdict": "pass",
                        "evidence": "seen",
                        "artifacts": ["a.frame.png"],
                    },
                    {"verdict": "inconclusive"},
                ],
                "becomes pass without a cited .frame.png",
            ),
            ([{"verdict": "inconclusive"}, FRAME_PASS], "only from inconclusive"),
            ([FRAME_PASS], "one row per original steps row"),
            (
                [{**FRAME_PASS, "source": None}, {"verdict": "inconclusive"}],
                "becomes pass from a frame without source critique",
            ),
        ):
            with self.subTest(needle=needle, rows=rows):
                doc = relabel(steps=rows)
                found = " | ".join(helpers.validate_critique(doc, original=original))
                self.assertIn(needle, found)

    def test_a_frame_never_turns_a_check_into_fail(self):
        original = {
            "status": "inconclusive",
            "steps": [{"verdict": "inconclusive"}, {"verdict": "pass"}],
        }
        frame_fail = {
            "verdict": "fail",
            "evidence": "No toast in the cut frame at t=3.5s",
            "artifacts": ["s3://b/r/resources/critique/orders_list/04_toast.frame.png"],
        }
        doc = relabel(
            status="failed",
            reason="criteria_not_met",
            message="The toast never appeared.",
            steps=[frame_fail, {"verdict": "pass"}],
        )
        self.assertIn(
            "revised_result.steps[0] may not become fail from a cut video frame",
            helpers.validate_critique(doc, original=original),
        )
        doc["revised_result"]["steps"][0]["artifacts"] = ["04_after.png"]
        self.assertIn(
            "revised_result.steps[0] may not become fail from a cut video frame",
            helpers.validate_critique(doc, original=original),
        )
        doc["revised_result"]["steps"][0]["evidence"] = "04_after.png has no toast"
        self.assertEqual(helpers.validate_critique(doc, original=original), [])

    def test_validate_cli_reads_the_original_result(self):
        with tempfile.TemporaryDirectory() as tmp:
            doc = Path(tmp) / "critique.json"
            result = Path(tmp) / "result.json"
            doc.write_text(
                json.dumps(
                    relabel(
                        status="passed",
                        reason=None,
                        message="A cut frame shows it.",
                        steps=[FRAME_PASS],
                    )
                )
            )
            result.write_text(
                json.dumps(
                    {"status": "inconclusive", "steps": [{"verdict": "inconclusive"}]}
                )
            )
            self.assertEqual(
                0,
                helpers.main(["validate", str(doc), "--original-result", str(result)]),
            )
            self.assertEqual(1, helpers.main(["validate", str(doc)]))

    def test_validate_cli_needs_the_original_result_for_every_execute_critique(self):
        with tempfile.TemporaryDirectory() as tmp:
            doc = Path(tmp) / "critique.json"
            result = Path(tmp) / "result.json"
            doc.write_text(json.dumps(critique()))
            result.write_text(
                json.dumps({"status": "failed", "steps": [{"verdict": "fail"}]})
            )
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(1, helpers.main(["validate", str(doc)]))
            self.assertIn(
                "an execute critique needs --original-result",
                json.loads(out.getvalue())["problems"],
            )
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(
                    1,
                    helpers.main(
                        ["validate", str(doc), "--original-result", str(result)]
                    ),
                )
            self.assertIn(
                "check_id 1 keeps a fail, which only category defect may do",
                json.loads(out.getvalue())["problems"],
            )
            result.write_text(
                json.dumps({"status": "passed", "steps": [{"verdict": "pass"}]})
            )
            with contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(
                    0,
                    helpers.main(
                        ["validate", str(doc), "--original-result", str(result)]
                    ),
                )
            doc.write_text(json.dumps(critique(mode="seed", scenario_id="a")))
            with contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(0, helpers.main(["validate", str(doc)]))

    def test_every_relabel_needs_the_original_result(self):
        for status in ("failed", "inconclusive", "blocked"):
            with self.subTest(status=status):
                doc = relabel()
                doc["revised_result"]["status"] = status
                self.assertIn(
                    "a relabel needs --original-result", helpers.validate_critique(doc)
                )
        flipped = relabel(steps=[{"verdict": "pass"}])
        found = helpers.validate_critique(
            flipped, original={"status": "failed", "steps": [{"verdict": "fail"}]}
        )
        self.assertIn(
            "revised_result.steps[0] may become pass only from inconclusive", found
        )

    def test_relabel_accepts_each_allowed_status(self):
        def unchanged(doc):
            rows = doc["revised_result"]["steps"]
            return {"status": "failed", "steps": [dict(c) for c in rows]}

        failed = relabel(
            status="failed",
            reason="criteria_not_met",
            message="The payout column is missing.",
            steps=[{"verdict": "fail"}],
        )
        blocked = relabel(
            status="blocked",
            reason="seed_failed",
            blocked_by="data_seeder",
            steps=[{"verdict": "blocked"}],
        )
        for doc in (relabel(), failed, blocked):
            with self.subTest(status=doc["revised_result"]["status"]):
                self.assertEqual(
                    [], helpers.validate_critique(doc, original=unchanged(doc))
                )

    def test_an_unclear_cause_relabel_of_one_check_is_accepted(self):
        unclear = {"verdict": "inconclusive", "evidence": "Cause not traced."}
        only = relabel(
            message="The traced code path does not show the fail's cause.",
            steps=[unclear],
        )
        mixed = relabel(
            status="failed",
            reason="criteria_not_met",
            message="The payout column is missing.",
            steps=[unclear, {"verdict": "fail", "artifacts": ["01_orders.png"]}],
        )
        originals = (
            {"status": "failed", "steps": [{"verdict": "fail"}]},
            {"status": "failed", "steps": [{"verdict": "fail"}, {"verdict": "fail"}]},
        )
        self.assertIn("unclear_cause", helpers.CATEGORIES)
        only.update(
            category="unclear_cause",
            check_verdicts=[verdict(1, "unclear_cause", "relabel")],
        )
        mixed.update(
            category="defect",
            check_verdicts=[
                verdict(1, "unclear_cause", "relabel"),
                verdict(2, "defect", "keep"),
            ],
        )
        for name, doc, original in (
            ("only check", only, originals[0]),
            ("another check stays fail", mixed, originals[1]),
        ):
            with self.subTest(case=name):
                self.assertEqual([], helpers.validate_critique(doc, original=original))

    def test_unclear_cause_needs_an_execute_relabel_of_a_fail_check(self):
        scenario_problem = (
            "category unclear_cause needs an execute relabel that turns a fail "
            "check inconclusive"
        )
        check_problem = (
            "check_id 1: category unclear_cause turns a fail check inconclusive"
        )
        action_problem = (
            "check_verdicts[0]: category unclear_cause needs action relabel"
        )
        blocked = relabel(
            status="blocked",
            reason="seed_failed",
            blocked_by="data_seeder",
            steps=[{"verdict": "blocked"}],
        )
        failed = relabel(
            status="failed",
            reason="criteria_not_met",
            message="The payout column is missing.",
            steps=[{"verdict": "fail"}],
        )
        kept = relabel(
            status="failed",
            reason="criteria_not_met",
            message="The payout column is missing.",
            steps=[{"verdict": "inconclusive"}, {"verdict": "fail"}],
        )
        was_inconclusive = {
            "status": "failed",
            "steps": [{"verdict": "inconclusive"}, {"verdict": "fail"}],
        }
        failed_one = {"status": "failed", "steps": [{"verdict": "fail"}]}
        for doc in (blocked, failed):
            doc.update(
                category="unclear_cause",
                check_verdicts=[verdict(1, "unclear_cause", "relabel")],
            )
        kept.update(
            category="defect",
            check_verdicts=[
                verdict(1, "unclear_cause", "relabel"),
                verdict(2, "defect", "keep"),
            ],
        )
        cases = {
            "seed mode": (
                critique(
                    mode="seed",
                    scenario_id="a",
                    decision="reseed",
                    category="unclear_cause",
                    needs_reseed=True,
                    prior_last_attempt=None,
                ),
                None,
                scenario_problem,
            ),
            "execute accept": (
                critique(category="unclear_cause"),
                None,
                action_problem,
            ),
            "execute reseed": (
                critique(
                    decision="reseed", category="unclear_cause", needs_reseed=True
                ),
                None,
                action_problem,
            ),
            "relabel to blocked": (blocked, failed_one, check_problem),
            "no check relabelled": (failed, failed_one, check_problem),
            "inconclusive check was not a fail": (
                kept,
                was_inconclusive,
                check_problem,
            ),
        }
        for name, (doc, original, problem) in cases.items():
            with self.subTest(case=name):
                self.assertIn(
                    problem, helpers.validate_critique(doc, original=original)
                )

    def test_a_cause_category_relabel_turns_only_a_fail_inconclusive(self):
        failed_one = {"status": "failed", "steps": [{"verdict": "fail"}]}
        inconclusive_one = {
            "status": "inconclusive",
            "steps": [{"verdict": "inconclusive"}],
        }
        for category in ("test_plan_mistake", "seed_mismatch"):
            with self.subTest(category=category):
                doc = relabel(steps=[{"verdict": "inconclusive"}])
                doc.update(
                    category=category,
                    check_verdicts=[verdict(1, category, "relabel")],
                )
                self.assertEqual(
                    [], helpers.validate_critique(doc, original=failed_one)
                )
                blocked = relabel(
                    status="blocked",
                    reason="seed_failed",
                    blocked_by="data_seeder",
                    steps=[{"verdict": "blocked"}],
                )
                blocked.update(
                    category=category,
                    check_verdicts=[verdict(1, category, "relabel")],
                )
                for wrong, original in (
                    (blocked, failed_one),
                    (doc, inconclusive_one),
                ):
                    self.assertIn(
                        f"check_id 1: category {category} turns a fail check "
                        f"inconclusive",
                        helpers.validate_critique(wrong, original=original),
                    )
        problem = "check_id 1: category {} turns a fail check inconclusive"
        scenario = {"id": "orders_list", "mutates": False}
        for category in helpers.CAUSE_RELABEL_CATEGORIES:
            with self.subTest(category=category, decision="reseed"):
                doc = critique(
                    decision="reseed",
                    category="seed_mismatch",
                    needs_reseed=True,
                    check_verdicts=[
                        verdict(1, category, "relabel"),
                        verdict(2, "seed_mismatch", "reseed"),
                    ],
                )
                for verdicts, expected in (
                    (("pass", "fail"), True),
                    (("inconclusive", "fail"), True),
                    (("fail", "fail"), False),
                ):
                    original = {
                        "status": "failed",
                        "steps": [{"verdict": v} for v in verdicts],
                    }
                    found = helpers.validate_critique(doc, scenario, original)
                    self.assertEqual(expected, problem.format(category) in found, found)

    def test_the_scenario_decision_and_category_derive_from_its_checks(self):
        cases = (
            ([], ("accept", None)),
            (
                [verdict(1, "timing_or_capture", "keep")],
                ("accept", "timing_or_capture"),
            ),
            (
                [
                    verdict(1, "invalid_check", "relabel"),
                    verdict(2, "genuine_block", "relabel"),
                ],
                ("relabel", "genuine_block"),
            ),
            (
                [
                    verdict(1, "unclear_cause", "relabel"),
                    verdict(2, "seed_mismatch", "reseed"),
                ],
                ("reseed", "unclear_cause"),
            ),
            (
                [
                    verdict(1, "seed_mismatch", "reseed"),
                    verdict(2, "test_plan_mistake", "drop"),
                ],
                ("patch_plan", "seed_mismatch"),
            ),
            (
                [
                    verdict(1, "defect", "keep"),
                    verdict(2, "genuine_block", "relabel"),
                ],
                ("relabel", "defect"),
            ),
        )
        self.assertEqual(set(helpers.SEVERITY), set(helpers.CATEGORIES))
        self.assertEqual("defect", helpers.SEVERITY[0])
        for entries, expected in cases:
            with self.subTest(entries=entries):
                self.assertEqual(expected, helpers.scenario_verdict(entries))

    def test_check_verdicts_must_match_the_scenario_decision(self):
        def problems(**extra):
            return helpers.validate_critique(critique(**extra))

        self.assertIn(
            "check_verdicts must be a list in execute mode",
            problems(check_verdicts=None),
        )
        self.assertIn(
            "decision must be accept for these check_verdicts",
            problems(
                decision="relabel", check_verdicts=[verdict(1, "valid_outcome", "keep")]
            ),
        )
        self.assertIn(
            "category must be genuine_block, the most severe in check_verdicts",
            problems(
                check_verdicts=[
                    verdict(1, "timing_or_capture", "keep"),
                    verdict(2, "genuine_block", "keep"),
                ]
            ),
        )
        self.assertIn(
            "with no check_verdicts the category must be one of "
            "('valid_outcome', 'genuine_block')",
            problems(category="defect", check_verdicts=[]),
        )
        self.assertEqual([], problems(category="genuine_block", check_verdicts=[]))
        bad = problems(
            check_verdicts=[
                {"check_id": 0, "category": "vibes", "action": "fix", "rationale": " "},
                verdict(2, "valid_outcome", "keep"),
                verdict(2, "valid_outcome", "keep"),
            ]
        )
        for needle in (
            "check_verdicts[0].check_id must be an integer >= 1",
            "check_verdicts[0].category must be one of",
            "check_verdicts[0].action must be one of",
            "check_verdicts[0].rationale must be non-empty",
            "check_verdicts[2].check_id 2 is listed twice",
        ):
            with self.subTest(needle=needle):
                self.assertTrue(any(needle in p for p in bad), bad)
        for category in (["defect"], {"a": 1}):
            with self.subTest(category=category):
                entry = dict(verdict(1, "defect", "keep"), category=category)
                self.assertIn(
                    f"check_verdicts[0].category must be one of {helpers.CATEGORIES}",
                    problems(check_verdicts=[entry]),
                )
        self.assertEqual(
            [],
            helpers.validate_critique(
                critique(mode="seed", scenario_id="a", check_verdicts=None)
            ),
        )

    def test_every_fail_or_inconclusive_check_gets_its_own_verdict(self):
        original = {
            "status": "failed",
            "steps": [
                {"verdict": "fail"},
                {"verdict": "pass"},
                {"verdict": "inconclusive"},
            ],
        }
        doc = critique(category="defect", check_verdicts=[verdict(1, "defect", "keep")])
        self.assertIn(
            "check_verdicts needs an entry for check_id 3, a inconclusive check",
            helpers.validate_critique(doc, original=original),
        )
        doc["check_verdicts"].append(verdict(3, "timing_or_capture", "keep"))
        self.assertEqual([], helpers.validate_critique(doc, original=original))
        doc["check_verdicts"].append(verdict(4, "valid_outcome", "keep"))
        self.assertIn(
            "check_verdicts check_id 4 is not a steps row in the result",
            helpers.validate_critique(doc, original=original),
        )

    def test_only_a_defect_keeps_a_fail(self):
        original = {"status": "failed", "steps": [{"verdict": "fail"}]}
        self.assertIn(
            "check_id 1 keeps a fail, which only category defect may do",
            helpers.validate_critique(critique(), original=original),
        )
        self.assertEqual(
            [],
            helpers.validate_critique(critique(category="defect"), original=original),
        )

    def test_a_relabelled_verdict_needs_a_relabel_entry(self):
        doc = relabel(steps=[{"verdict": "inconclusive"}, {"verdict": "inconclusive"}])
        doc.update(
            category="defect",
            check_verdicts=[
                verdict(1, "timing_or_capture", "relabel"),
                verdict(2, "defect", "keep"),
            ],
        )
        original = {
            "status": "failed",
            "steps": [{"verdict": "fail"}, {"verdict": "fail"}],
        }
        found = helpers.validate_critique(doc, original=original)
        self.assertIn("check_id 2 changes its verdict without a relabel entry", found)
        fixed = relabel(
            status="failed",
            reason="criteria_not_met",
            message="The payout column is missing.",
            steps=[{"verdict": "inconclusive"}, {"verdict": "fail"}],
        )
        fixed.update(category="defect", check_verdicts=doc["check_verdicts"])
        self.assertEqual([], helpers.validate_critique(fixed, original=original))

    def test_a_defect_with_other_fixable_checks_reruns_them_all_and_keeps_the_defect(
        self,
    ):
        payout, header, count = (
            "The payout column shows $90.00",
            "The header reads Orders",
            "The list shows 12 orders",
        )
        scenario = {
            "id": "orders_list",
            "mutates": False,
            "steps": [
                {"step": "Log in as brand@faire.com with password pw"},
                {"step": "Open orders", "expected_result": payout},
                {"step": "Read the header", "expected_result": header},
                {"step": "Count the orders", "expected_result": count},
            ],
        }
        original = {
            "status": "failed",
            "steps": [
                {"step_number": 2, "expected_result": payout, "verdict": "fail"},
                {"step_number": 3, "expected_result": header, "verdict": "fail"},
                {"step_number": 4, "expected_result": count, "verdict": "fail"},
                {
                    "step_number": 4,
                    "expected_result": "The list is sorted",
                    "verdict": "pass",
                },
            ],
        }
        revised = dict(
            scenario,
            steps=[
                {"step": "Log in as brand@faire.com with password pw"},
                {"step": "Open orders", "expected_result": payout},
                {
                    "step": "Read the header",
                    "expected_result": "The header reads All orders",
                },
            ],
        )
        entries = [
            verdict(1, "defect", "keep"),
            verdict(2, "test_plan_mistake", "patch"),
            verdict(3, "test_plan_mistake", "drop"),
        ]
        patched = critique(
            decision="patch_plan",
            category="defect",
            revised_scenario=revised,
            check_verdicts=entries,
        )
        self.assertEqual([], helpers.validate_critique(patched, scenario, original))
        reseeded = critique(
            decision="reseed",
            category="defect",
            needs_reseed=True,
            check_verdicts=[
                verdict(1, "defect", "keep"),
                verdict(2, "seed_mismatch", "reseed"),
            ],
        )
        self.assertEqual([], helpers.validate_critique(reseeded))
        both = dict(
            patched, check_verdicts=entries + [verdict(4, "seed_mismatch", "reseed")]
        )
        self.assertIn(
            "needs_reseed must be true for execute patch_plan",
            helpers.validate_critique(both, scenario, original),
        )
        self.assertEqual(
            [],
            helpers.validate_critique(
                dict(both, needs_reseed=True), scenario, original
            ),
        )
        rewritten = dict(
            patched,
            revised_scenario=dict(
                revised,
                steps=[
                    {
                        "step": "Open orders",
                        "expected_result": "The payout column shows $100.00",
                    }
                ],
            ),
        )
        self.assertIn(
            "check_id 1 is a defect check; the patch must keep its expected_result word for word",
            helpers.validate_critique(rewritten, scenario, original),
        )
        self.assertIn(
            "check_verdicts[0]: category defect needs action keep",
            helpers.validate_critique(
                dict(patched, check_verdicts=[verdict(1, "defect", "patch")]),
                scenario,
            ),
        )

    def test_relabel_rejects_a_bad_blocked_by_or_reason(self):
        for blocked_by, reason in (
            ("nobody", "seed_failed"),
            ("infra", "seed_failed"),
            ("data_seeder", "timeout"),
            (None, "seed_failed"),
            ("scenario", "missing_localization_build"),
        ):
            with self.subTest(blocked_by=blocked_by, reason=reason):
                doc = relabel(
                    status="blocked",
                    reason=reason,
                    blocked_by=blocked_by,
                    steps=[{"verdict": "blocked"}],
                )
                self.assertTrue(helpers.validate_critique(doc))

    def test_relabel_message_and_checks_follow_verdict_semantics(self):
        self.assertTrue(helpers.validate_critique(relabel(message="")))
        self.assertTrue(helpers.validate_critique(relabel(message="x" * 121)))
        self.assertTrue(helpers.validate_critique(relabel(message="a\nb")))
        self.assertTrue(helpers.validate_critique(relabel(steps=[])))
        self.assertTrue(helpers.validate_critique(relabel(steps=[{"verdict": "fail"}])))
        self.assertTrue(
            helpers.validate_critique(
                relabel(
                    status="blocked",
                    reason="seed_failed",
                    blocked_by="data_seeder",
                    steps=[{"verdict": "pass"}],
                )
            )
        )
        self.assertTrue(helpers.validate_critique(relabel(reason="criteria_not_met")))

    def test_revised_result_only_with_relabel(self):
        doc = critique(revised_result={"status": "failed"})
        self.assertTrue(helpers.validate_critique(doc))

    def test_execute_reruns_of_a_mutating_or_mismatched_seed_need_a_reseed(self):
        self.assertTrue(
            helpers.validate_critique(
                critique(decision="reseed", category="seed_mismatch")
            )
        )
        patch_doc = patch()
        self.assertTrue(helpers.validate_critique(patch_doc))
        self.assertEqual(
            helpers.validate_critique(
                patch_doc, {"id": "orders_list", "mutates": False}
            ),
            [],
        )
        self.assertTrue(
            helpers.validate_critique(patch_doc, {"id": "orders_list", "mutates": True})
        )
        patch_doc["needs_reseed"] = True
        self.assertEqual(
            helpers.validate_critique(
                patch_doc, {"id": "orders_list", "mutates": True}
            ),
            [],
        )
        mismatch = patch(category="seed_mismatch")
        self.assertTrue(
            helpers.validate_critique(mismatch, {"id": "orders_list", "mutates": False})
        )

    def test_prior_last_attempt_is_set_only_in_execute_mode(self):
        self.assertEqual([], helpers.validate_critique(critique(prior_last_attempt=1)))
        for bad in (None, 0, True, "2"):
            with self.subTest(prior_last_attempt=bad):
                self.assertIn(
                    "prior_last_attempt must be an integer >= 1 in execute mode",
                    helpers.validate_critique(critique(prior_last_attempt=bad)),
                )
        seed = critique(mode="seed", prior_last_attempt=2)
        self.assertIn(
            "prior_last_attempt must be null outside execute mode",
            helpers.validate_critique(seed),
        )

    def test_needs_reseed_follows_the_decision_in_every_mode(self):
        cases = (
            ("plan", None, "accept", "valid_outcome", True, False),
            ("plan", None, "accept", "valid_outcome", False, True),
            ("plan", None, "patch_plan", "test_plan_mistake", True, False),
            ("seed", "a", "reseed", "transient_seed_error", False, False),
            ("seed", "a", "reseed", "transient_seed_error", True, True),
            ("seed", "a", "accept", "genuine_block", True, False),
            ("seed", "a", "accept", "genuine_block", False, True),
            ("execute", "a", "accept", "valid_outcome", True, False),
            ("execute", "a", "reseed", "seed_mismatch", False, False),
        )
        for mode, sid, decision, category, needs, valid in cases:
            with self.subTest(mode=mode, decision=decision, needs_reseed=needs):
                doc = critique(
                    mode=mode,
                    scenario_id=sid,
                    decision=decision,
                    category=category,
                    needs_reseed=needs,
                    revised_plan=(
                        {"scenarios": []} if decision == "patch_plan" else None
                    ),
                )
                self.assertEqual(not helpers.validate_critique(doc), valid)

    def test_a_scenario_of_the_wrong_shape_or_id_is_reported(self):
        doc = patch()
        for scenario in (
            {"scenarios": [{"id": "orders_list", "mutates": True}]},
            {"id": "orders_list"},
            {"id": "orders_list", "mutates": "yes"},
            {"id": "other", "mutates": True},
        ):
            with self.subTest(scenario=scenario):
                self.assertTrue(helpers.validate_critique(doc, scenario))

    def test_an_execute_patch_plan_cannot_skip_the_scenario(self):
        doc = patch()
        self.assertTrue(any("--scenario" in p for p in helpers.validate_critique(doc)))

    def test_suggested_skill_fix_is_a_list_of_notes(self):
        note = {
            "target_skill": "agentic-testing-test-case-generator",
            "rule": "Observable",
            "suggestion": "Check what covers an element before planning a tap on it.",
        }
        for fix in (None, [], [note], [note, dict(note, rule="Steps trace")]):
            with self.subTest(fix=fix):
                self.assertEqual(
                    helpers.validate_critique(critique(suggested_skill_fix=fix)), []
                )
        for field in ("target_skill", "rule", "suggestion"):
            with self.subTest(missing=field):
                broken = {k: v for k, v in note.items() if k != field}
                self.assertIn(
                    f"suggested_skill_fix[0] needs non-empty {field}",
                    helpers.validate_critique(critique(suggested_skill_fix=[broken])),
                )
        single = {"target_skill": "agentic-testing-seed", "suggestion": "Retry once."}
        for fix in (single, dict(note), "Retry once.", ["Retry once."], 3):
            with self.subTest(fix=fix):
                self.assertTrue(
                    helpers.validate_critique(critique(suggested_skill_fix=fix))
                )

    def test_skill_note_names_a_skill_its_mode_reviews(self):
        note = {"rule": "Observable", "suggestion": "Check what covers the element."}
        for mode, skills in helpers.NOTE_SKILLS.items():
            for skill in skills:
                with self.subTest(mode=mode, skill=skill):
                    fix = [dict(note, target_skill=skill)]
                    self.assertEqual(helpers.skill_note_problems(fix, mode), [])
        for mode, skill in (
            ("plan", "agentic-testing-seed"),
            ("seed", "agentic-testing-test-case-generator"),
            ("execute", "agentic-testing-build-web"),
            ("plan", "agentic-testing-research"),
        ):
            with self.subTest(mode=mode, skill=skill):
                fix = [dict(note, target_skill=skill)]
                self.assertIn(
                    "is not allowed in",
                    " ".join(helpers.skill_note_problems(fix, mode)),
                )
        for skill in ("test-case-generator", "agentic-testing-execute-ios"):
            with self.subTest(skill=skill):
                fix = [dict(note, target_skill=skill)]
                self.assertIn(
                    f"suggested_skill_fix[0] target_skill {skill!r} is not a skill",
                    helpers.skill_note_problems(fix, "execute"),
                )

    def test_every_note_skill_is_a_skill_folder(self):
        for skill in {s for skills in helpers.NOTE_SKILLS.values() for s in skills}:
            with self.subTest(skill=skill):
                self.assertTrue((AT_ROOT / "skills" / skill / "SKILL.md").is_file())

    def test_execute_discrepancies_use_the_plan_shape(self):
        entry = {
            "claim": "Tapping the dimmed page closes search.",
            "code_does": "A panel covers the page (Panel.tsx:12).",
            "consequence": None,
        }
        doc = patch(discrepancies=[entry])
        found = helpers.validate_critique(doc, patched())
        self.assertFalse([p for p in found if "discrepanc" in p], found)
        self.assertEqual(
            helpers.discrepancy_problems("execute", "patch_plan", [entry]), []
        )
        for broken, problem in (
            ({"claim": "x"}, "discrepancies[0] needs non-empty code_does"),
            ({"code_does": "x"}, "discrepancies[0] needs non-empty claim"),
            (
                dict(entry, consequence=""),
                "discrepancies[0] consequence must be text or null",
            ),
            ("x", "discrepancies[0] must be an object"),
        ):
            with self.subTest(broken=broken):
                self.assertIn(
                    problem,
                    helpers.discrepancy_problems("execute", "patch_plan", [broken]),
                )
        self.assertTrue(helpers.discrepancy_problems("execute", "accept", [entry]))
        self.assertTrue(helpers.discrepancy_problems("plan", "patch_plan", [entry]))
        self.assertEqual(helpers.discrepancy_problems("plan", "accept", None), [])
        self.assertEqual(helpers.validate_critique(critique(discrepancies=[])), [])

    def test_a_non_object_is_rejected(self):
        self.assertTrue(helpers.validate_critique([]))


class BackendAndMutatesTest(unittest.TestCase):
    def test_a_backend_citation_needs_a_matching_backend_sha(self):
        cite = "Renderer adds the parent last (Faire/backend@ccccccc:a/B.kt:72)."
        self.assertEqual(
            helpers.validate_critique(
                critique(rationale=cite, backend_sha=BACKEND_SHA)
            ),
            [],
        )
        for extra, problem in (
            ({}, "needs backend_sha"),
            ({"backend_sha": "d" * 40}, "do not match backend_sha"),
            ({"backend_sha": "c" * 7}, "backend_sha must be null"),
        ):
            with self.subTest(extra=extra):
                found = helpers.validate_critique(critique(rationale=cite, **extra))
                self.assertTrue(any(problem in item for item in found), found)

    def test_a_short_backend_citation_is_rejected(self):
        found = helpers.validate_critique(
            critique(
                rationale="See Faire/backend@ccc:a/B.kt:1.", backend_sha=BACKEND_SHA
            )
        )
        self.assertTrue(any("do not match" in item for item in found), found)

    def test_no_backend_citation_needs_no_backend_sha(self):
        self.assertEqual(helpers.validate_critique(critique(backend_sha=None)), [])

    def test_a_patch_that_sets_mutates_needs_a_reseed(self):
        scenario = {"id": "orders_list", "mutates": False}
        self.assertEqual(helpers.validate_critique(patch(), scenario), [])
        doc = patch(revised_scenario=patched(mutates=True))
        found = helpers.validate_critique(doc, scenario)
        self.assertIn("needs_reseed must be true for execute patch_plan", found)
        doc["needs_reseed"] = True
        self.assertEqual(helpers.validate_critique(doc, scenario), [])

    def test_cli_reads_mutates_from_the_embedded_revised_scenario(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            doc = patch(revised_scenario=patched(mutates=True))
            (root / "c.json").write_text(json.dumps(doc))
            (root / "s.json").write_text(
                json.dumps({"id": "orders_list", "mutates": False})
            )
            result = subprocess.run(
                [
                    sys.executable, str(SCRIPT), "validate", str(root / "c.json"),
                    "--scenario", str(root / "s.json"),
                ],
                capture_output=True,
                text=True,
            )  # fmt: skip
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("needs_reseed must be true", result.stdout)


class SeededDataChangeTest(unittest.TestCase):
    """A patch that changes `data` or `setting_overrides` must reseed, and only then."""

    SID = "refined_enrolment_switches_to_payment_plan_tab"
    DATA = [
        "A retailer owner account that can sign into the app",
        "the retailer has at least one unpaid invoice that is overdue",
    ]
    NOT_YET_DUE = "the retailer also has one more unpaid invoice that is not yet due"
    SETTINGS = {"MOBILE_INVOICES_BRAND_REFINEMENT_XP1_261120": True}

    def scenario(self, **fields):
        return {
            "id": self.SID,
            "mutates": False,
            "data": list(self.DATA),
            "setting_overrides": dict(self.SETTINGS),
            "steps": [
                {
                    "step": "Tap Make weekly payments on the overdue banner",
                    "expected_result": "The weekly payments page opens",
                }
            ],
            **fields,
        }

    def doc(self, mode="execute", **revised):
        return critique(
            mode=mode,
            scenario_id=self.SID,
            decision="patch_plan",
            category="test_plan_mistake",
            revised_scenario=self.scenario(**revised),
        )

    def problems(self, doc, needs_reseed, original=None):
        doc["needs_reseed"] = needs_reseed
        return helpers.validate_critique(doc, original or self.scenario())

    def test_a_data_line_added_needs_a_reseed(self):
        doc = self.doc(data=self.DATA + [self.NOT_YET_DUE])
        self.assertIn(
            "needs_reseed must be true for execute patch_plan: "
            "revised_scenario changes data or setting_overrides",
            self.problems(doc, False),
        )
        self.assertEqual(self.problems(doc, True), [])

    def test_changed_setting_overrides_need_a_reseed(self):
        for overrides in (
            {**self.SETTINGS, "ANDROID_RETAILER_NAV3_261117": False},
            {"MOBILE_INVOICES_BRAND_REFINEMENT_XP1_261120": False},
            {},
        ):
            with self.subTest(setting_overrides=overrides):
                doc = self.doc(setting_overrides=overrides)
                self.assertTrue(self.problems(doc, False))
                self.assertEqual(self.problems(doc, True), [])

    def test_a_patch_that_keeps_data_and_settings_must_not_reseed(self):
        doc = self.doc(
            steps=[
                {"step": "Tap Make weekly payments"},
                {
                    "step": "Leave the web page",
                    "expected_result": "The weekly payments page opens",
                },
            ]
        )
        self.assertIn(
            "needs_reseed must be false for execute patch_plan: "
            "revised_scenario changes neither data nor setting_overrides",
            self.problems(doc, True),
        )
        self.assertEqual(self.problems(doc, False), [])

    def test_a_missing_field_equals_an_empty_one(self):
        original = self.scenario(data=[], setting_overrides={})
        doc = self.doc(data=None)
        del doc["revised_scenario"]["setting_overrides"]
        self.assertEqual(self.problems(doc, False, original), [])
        self.assertTrue(self.problems(doc, True, original))

    def test_a_mutating_or_mismatched_execute_patch_still_reseeds_unchanged_data(self):
        self.assertTrue(self.problems(self.doc(mutates=True), False))
        self.assertEqual(self.problems(self.doc(mutates=True), True), [])
        mismatch = self.doc()
        mismatch["category"] = "seed_mismatch"
        mismatch["check_verdicts"][0]["category"] = "seed_mismatch"
        self.assertEqual(self.problems(mismatch, True), [])

    def test_seed_mode_patches_follow_the_same_rule(self):
        changed = self.doc(mode="seed", data=self.DATA + [self.NOT_YET_DUE])
        self.assertIn(
            "needs_reseed must be true for seed patch_plan: "
            "revised_scenario changes data or setting_overrides",
            self.problems(changed, False),
        )
        self.assertEqual(self.problems(changed, True), [])
        same = self.doc(mode="seed", mutates=True)
        self.assertTrue(self.problems(same, True))
        self.assertEqual(self.problems(same, False), [])
        self.assertIn(
            "a seed patch_plan needs --scenario to check needs_reseed",
            helpers.validate_critique(same),
        )

    def test_the_execute_reference_states_the_same_rule(self):
        text = re.sub(
            r"\s+",
            " ",
            (SKILL_DIR / "references" / "execute.md").read_text(),
        )
        self.assertIn(
            "Is it a `patch_plan` whose `revised_scenario` changes the scenario's "
            "`data` or `setting_overrides`, whose scenario or patch is "
            "`mutates: true`, whose category is `seed_mismatch`, or whose "
            "`check_verdicts` `reseed` a check? If yes, set it `true`;",
            text,
        )
        self.assertIn("Otherwise set it `false`.", text)

    def test_a_plan_patch_problem_names_no_revised_scenario(self):
        doc = critique(
            mode="plan",
            scenario_id=None,
            decision="patch_plan",
            category="test_plan_mistake",
            needs_reseed=True,
            revised_plan={"scenarios": []},
            prior_last_attempt=None,
        )
        found = helpers.validate_critique(doc)
        self.assertIn("needs_reseed must be false for plan patch_plan", found)
        self.assertFalse(any("revised_scenario" in item for item in found), found)

    def test_cli_compares_the_scenario_with_the_embedded_patch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            doc = self.doc(data=self.DATA + [self.NOT_YET_DUE])
            (root / "c.json").write_text(json.dumps(doc))
            (root / "s.json").write_text(json.dumps(self.scenario()))
            result = subprocess.run(
                [
                    sys.executable, str(SCRIPT), "validate", str(root / "c.json"),
                    "--scenario", str(root / "s.json"),
                ],
                capture_output=True,
                text=True,
            )  # fmt: skip
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("changes data or setting_overrides", result.stdout)


class ExecutionMistakeTest(unittest.TestCase):
    """Execute missed a step the plan got right: patch that step, nothing else."""

    SCENARIO = {
        "id": "orders_list",
        "mutates": False,
        "data": ["A retailer with 12 orders"],
        "steps": [
            {"step": "Open orders"},
            {
                "step": "Check the last order",
                "expected_result": "The last order shows its payout",
            },
        ],
    }

    def doc(self, mode="execute", decision="patch_plan", **revised):
        fields = {
            "mode": mode,
            "decision": decision,
            "category": "execution_mistake",
        }
        if decision == "patch_plan":
            fields["revised_scenario"] = {
                **self.SCENARIO,
                "steps": [
                    {"step": "Open orders"},
                    {
                        "step": "Scroll the orders list to its end",
                        "expected_result": "The last order shows its payout",
                    },
                ],
                **revised,
            }
        return critique(**fields)

    def test_an_execute_patch_plan_that_rewrites_a_step_passes(self):
        self.assertEqual(helpers.validate_critique(self.doc(), self.SCENARIO), [])

    def test_it_needs_an_execute_patch_plan(self):
        for mode, decision in (
            ("plan", "patch_plan"),
            ("seed", "patch_plan"),
            ("execute", "relabel"),
            ("execute", "reseed"),
            ("execute", "accept"),
        ):
            with self.subTest(mode=mode, decision=decision):
                doc = self.doc(mode=mode, decision=decision)
                if mode == "plan":
                    doc.update(scenario_id=None, revised_scenario=None)
                    doc["revised_plan"] = {"scenarios": []}
                self.assertIn(
                    (
                        "check_verdicts[0]: category execution_mistake needs action patch"
                        if mode == "execute"
                        else "category execution_mistake needs an execute patch_plan"
                    ),
                    helpers.validate_critique(doc, self.SCENARIO),
                )

    def test_needs_reseed_stays_false_unless_the_scenario_mutates(self):
        doc = self.doc()
        doc["needs_reseed"] = True
        self.assertIn(
            "needs_reseed must be false for execute patch_plan: "
            "revised_scenario changes neither data nor setting_overrides",
            helpers.validate_critique(doc, self.SCENARIO),
        )
        mutating = {**self.SCENARIO, "mutates": True}
        doc = self.doc(mutates=True)
        self.assertTrue(helpers.validate_critique(doc, mutating))
        doc["needs_reseed"] = True
        self.assertEqual(helpers.validate_critique(doc, mutating), [])

    def test_it_keeps_expected_results_data_and_setting_overrides(self):
        for revised in (
            {
                "steps": [
                    {"step": "Open orders"},
                    {
                        "step": "Scroll the orders list to its end",
                        "expected_result": "Any order shows a payout",
                    },
                ]
            },
            {"data": ["A retailer with 2 orders"]},
            {"setting_overrides": {"ORDERS_PAYOUT_COLUMN": True}},
        ):
            with self.subTest(revised=revised):
                self.assertIn(
                    "an execution_mistake patch rewrites step text only; it keeps "
                    "every expected_result, data, and setting_overrides",
                    helpers.validate_critique(self.doc(**revised), self.SCENARIO),
                )

    def test_every_category_list_names_the_same_categories(self):
        pattern = re.compile(r'"category": "([a-z_|]+)"')
        for path in (
            SKILL_DIR / "SKILL.md",
            AT_ROOT / "references" / "handoff.md",
        ):
            with self.subTest(path=path.name):
                found = [
                    m.split("|")
                    for m in pattern.findall(path.read_text())
                    if "valid_outcome" in m
                ]
                self.assertEqual(found, [list(helpers.CATEGORIES)])


class SkillContractTest(unittest.TestCase):
    def text(self, *parts):
        return re.sub(r"\s+", " ", SKILL_DIR.joinpath(*parts).read_text())

    def test_frontmatter(self):
        head = (SKILL_DIR / "SKILL.md").read_text().split("---")[1]
        self.assertIn("name: agentic-testing-critique", head)
        self.assertIn("user-invocable: false", head)
        self.assertIn("product_area: AI_TOOLS", head)
        self.assertIn("version: 1", head)
        self.assertRegex(
            head, r"id: [0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
        )

    def test_the_router_states_the_goal_first(self):
        raw = (SKILL_DIR / "SKILL.md").read_text()
        goal = (
            "Get every check to a pass you can trust, or a fail that is a real "
            "defect, in this run: in plan and Execute mode, review the checks; in "
            "Seed mode, get the data in place so they can run. Pick the fix the "
            "rerun can test. A problem in "
            "another skill is a note; never count on it being fixed."
        )
        body = raw.split("# Agentic Testing Critique", 1)[1]
        self.assertTrue(body.lstrip().startswith("## Goal"))
        self.assertIn(goal, " ".join(body.split("## Gate", 1)[0].split()))
        self.assertIn(
            'description: "Gets every check to a pass you can trust, or a fail that '
            "is a real defect, in the same run: in plan and Execute mode it reviews "
            "the checks, and in Seed mode it gets the data in place so they can run. "
            "Reviews one stage",
            raw,
        )
        text = self.text("SKILL.md")
        for needle in (
            "A skill note never changes `decision`, `category` or any check "
            "verdict, and a decision never counts on the skill being fixed.",
            '"suggested_skill_fix": ["<null, or skill notes, see handoff.md>"]',
            '"discrepancies": ["<optional, execute only: PR claims the code '
            'contradicts>"]',
        ):
            self.assertIn(needle, text)
        handoff = " ".join((AT_ROOT / "references" / "handoff.md").read_text().split())
        for needle in (
            "`discrepancies` is optional, `execute` only, and needs a `patch_plan`",
            "`suggested_skill_fix` is `null` or a list of skill notes, each "
            "`{target_skill, rule, suggestion}`; a single object is not valid.",
            '"rule": "<the section or rule that stage broke>"',
        ):
            self.assertIn(needle, handoff)
        rows = {
            m.group(1): re.findall(r"`([a-z-]+)`", m.group(2))
            for m in re.finditer(
                r"^\| `(plan|seed|execute)` +\|(.*)\|$",
                (AT_ROOT / "references" / "handoff.md").read_text(),
                re.M,
            )
        }
        self.assertEqual(
            rows, {mode: list(skills) for mode, skills in helpers.NOTE_SKILLS.items()}
        )

    def test_unclear_spot_rules(self):
        execute = " ".join(self.text("references", "execute.md").split())
        plan = " ".join(self.text("references", "plan.md").split())
        for needle in (
            "Is the result not `blocked`, with a `resolved_uri` that is `null` or "
            "does not download? If yes, the scenario Execute ran is a missing "
            "required input: return `blocked`",
            "Does the part you patch or drop rest on a PR claim the code contradicts?",
            "the patch removes the step, and add the claim's `discrepancies` entry.",
            "With no such patch, ask: could the diff break what the check shows? "
            "Yes: keep it as a regression check",
        ):
            self.assertIn(needle, execute)
        for needle in (
            "When the step rests on a PR claim the code contradicts, never rewrite "
            "it toward the code: drop it as above",
            "given this `data`, entry point, `entry_state`, and steps?",
        ):
            self.assertIn(needle, plan)

    def test_execute_accepts_last_and_drops_what_has_no_rewrite(self):
        execute = self.text("references", "execute.md")
        decision = execute.split("## Scenario decision", 1)[1].split("| Checks need")[0]
        self.assertIn("**Accept last.**", decision)
        soundness = execute.split("- **Check soundness.**", 1)[1].split(
            "- **Timing and capture.**"
        )[0]
        self.assertIn("the answer is no: go on to the next question.", soundness)
        self.assertIn("when another check forces a rerun, `patch` or `drop`", soundness)
        drop_branch = execute.split("- **Plan expects behavior", 1)[1].split(
            "- **Drop what"
        )[0]
        self.assertIn("add a `discrepancies` entry", drop_branch)
        self.assertIn(
            "Is the contradicted claim a step the tester cannot do as written? If "
            "yes, no clause of a check that needs that step is left: `drop` each "
            "such check, the patch removes the step, and add the claim's "
            "`discrepancies` entry.",
            drop_branch,
        )
        self.assertIn(
            "Does the part you patch or drop rest on a PR claim the code contradicts? If "
            "yes, also add a `discrepancies` entry, as Output says.",
            soundness,
        )
        output = execute.split("## Output", 1)[1]
        self.assertIn(
            "- **`discrepancies`.** Did a patch or a drop remove or rewrite a "
            "clause, a check, or a step because the code contradicts the PR "
            "description? If yes, write one entry per claim in the plan's shape:",
            output,
        )

    def test_the_router_names_its_inputs_and_stays_thin(self):
        text = self.text("SKILL.md")
        for needle in (
            "run_id",
            "run_context_uri",
            "mode",
            "platform_file",
            "checkout",
            "draft_plan_uri",
            "plan_uri",
            "research_uri",
            "pr_context_uri",
            "scenario_id",
            "seeded_uri",
            "sibling_seeded_uris",
            "execute_result_uri",
            "execute_attempt_prefix",
            "references/<mode>.md",
            "handoff.py",
            "write_test_plan.py",
            "critique/plan_critique_verdict.json",
            "critique/<scenario_id>_<mode>_critique_verdict.json",
            '"revised_plan": null',
            '"revised_scenario": null',
            "nothing else is uploaded",
            "never relabels a `failed` scenario to `passed`",
            "Faire/backend",
            "<workspace_root>/backend",
            "backend unavailable",
            "When the entry is missing, or the clone or the fetch fails",
            'git clone --quiet --depth 1 --no-checkout https://github.com/Faire/backend "$B"',
            'fetch --quiet $DEPTH origin "$BACKEND_SHA"',
            "never makes the critique `blocked`",
            "`Faire/backend@<sha7>:<path>:<line>`",
            "backend_sha",
            '"carried_passes"',
        ):
            self.assertIn(needle, text)
        for gone in ("patch_uri", "plan_v2", "--patched-scenario"):
            self.assertNotIn(gone, text)
        self.assertLess(len((SKILL_DIR / "SKILL.md").read_text().splitlines()), 160)

    def test_execute_mode_reads_the_scenario_from_resolved_json(self):
        text = self.text("SKILL.md")
        self.assertIn(
            "| `execute` | `scenario_id`, `research_uri`, `execute_result_uri`, "
            "`execute_attempt_prefix`, optional `sibling_seeded_uris` |",
            " ".join(text.split()),
        )
        self.assertIn(
            "in `execute` mode `resolved.json`'s `scenario`", " ".join(text.split())
        )
        self.assertIn("the patch carries resolved.json's `app` instead", text)

    def test_each_mode_has_a_checklist_with_its_rules(self):
        needles = {
            "plan": (
                "step_evidence",
                "expected_result_evidence",
                "untested_changes",
                "`patch_plan`",
                "falsifiable",
                "**Quoted text must match the code.** When a check quotes text the "
                "user sees, ask: does that exact text appear in the code or "
                "translations file that shows it? Yes: keep the check. No: rewrite "
                "the check to use the text the code actually shows.",
                "gate chain",
                "**Observable.**",
                "**Steps trace.**",
                "not_observable",
                "`blocked_reason`",
                "**Same data, two descriptions.**",
                "Faire/backend",
                "No: drop the check and record the PR's claim in `discrepancies`. "
                "Never rewrite the check toward what the backend produces.",
            ),
            "seed": (
                "missing_capability",
                "capability_follow_up",
                "transient",
                "sibling",
            ),
            "execute": (
                "Never relabel `failed` to `passed`",
                "revised_result",
                "needs_reseed",
                "mutates: true",
                "falsifiable",
                "verdict-semantics.md",
                "`invalid_check`",
                "Off screen is not absent",
                "ask in this order and stop at the first yes",
                "**Out of PR scope.**",
                "with category `invalid_check` and the message `Out of PR scope`; that relabel uses no rerun",
                "**Evidence and video frame.**",
                "**Fixable on the rerun.**",
                "**Weak evidence.**",
                "**Unexplained fail.**",
                "**Execution mistake.**",
                "while that step works at `source_sha`",
                "**Unobservable check.**",
                "used up mutating data",
                "set `revised_scenario` to what it wrote",
                "Faire/backend",
                "web accessibility snapshots",
                "`evaluate` values",
                "the run video named by `result.json` `video`",
                "never a `fail` or `blocked`",
                "## Video frames",
                "ffmpeg",
                "If there is no video or ffmpeg fails, skip this step.",
                "critique/<scenario_id>/NN_label.frame.png",
                "with its `t=<seconds>s` timestamp in `evidence`",
                "never supports a timing claim",
                "--original-result",
                "the `resolved.json` its `resolved_uri` names",
                "take its `scenario`, `seeded_data`,",
                "never download `test_plan.json` or merge files",
                "decide `accept` with",
                "category `genuine_block`",
                "## Carried passes",
                "**Frame proof.**",
                "**No reseed.**",
                "**Same check.**",
                "**Same path.**",
                "**`carried_passes`.**",
                "set the check's `source` to `critique`",
            ),
        }
        for mode, words in needles.items():
            text = self.text("references", f"{mode}.md")
            for word in words:
                with self.subTest(mode=mode, word=word):
                    self.assertIn(word, text)
        self.assertNotIn("**Same data.**", self.text("references", "execute.md"))

    def test_verdict_semantics_defines_the_critique_source(self):
        text = re.sub(
            r"\s+", " ", (AT_ROOT / "references" / "verdict-semantics.md").read_text()
        )
        self.assertIn("**A `source` of `critique`**", text)
        self.assertIn("The field is data only: no report or comment shows it.", text)

    def test_a_clause_is_dropped_only_when_a_broken_change_still_fails(self):
        question = (
            "Ask: would a broken change still fail, and would a working change "
            "still pass? Both yes:"
        )
        for mode in ("execute", "seed"):
            with self.subTest(mode=mode):
                text = self.text("references", f"{mode}.md")
                self.assertIn(question, text)
                self.assertNotIn("Never loosen a check", text)
                self.assertNotIn("Never weaken a check", text)
        self.assertIn(
            "- **Drop what the change doesn't need.** Does the check or data ask for "
            "more than the change needs? For each check clause and data "
            "requirement, imagine the scenario without it. Ask: would a broken "
            "change still fail, and would a working change still pass? Both yes: "
            "`patch` to loosen it or `drop` it, with category `test_plan_mistake`. "
            "Otherwise: keep it. Decide all drops together, so two parts that cover "
            "each other are never both dropped.",
            self.text("references", "execute.md"),
        )
        plan = self.text("references", "plan.md")
        for needle in (
            "**Clauses outside the change.** Ask: does a check have a clause the "
            "diff does not touch that could fail for another reason? Yes: drop "
            "that clause. Never drop one only because it looks hard to seed or to "
            "see.",
            "Drop a check clause only as item 2 or 3 says.",
            "A change moved to `untested_changes` leaves `coverage`, along with any "
            "scenario id that no longer exists.",
        ):
            self.assertIn(needle, plan)
        for gone in ("**Drop what the change doesn't need.**", "loosen"):
            with self.subTest(gone=gone):
                self.assertNotIn(gone, plan)
        self.assertIn(
            "**Drop what the change doesn't need.** Imagine the scenario without "
            "the blocking requirement. Ask: would a broken change still fail, and "
            "would a working change still pass? Both yes: `patch_plan` that drops "
            "it or loosens it.",
            self.text("references", "seed.md"),
        )
        self.assertIn(
            "after Seed returned `blocked`; the orchestrator runs Seed Critique on "
            "no other result.",
            self.text("references", "seed.md"),
        )

    def test_reachable_traces_flags_from_any_platforms_entry_point(self):
        plan = self.text("references", "plan.md")
        self.assertIn(
            "**Flags on the path.** The entry point is the route, deep link, or "
            "screen the scenario starts on. Ask: is each `setting_overrides` key "
            "on the code's gate chain from there to the element the checks name? "
            "Yes: keep it. No: remove it. Then add each key on that chain the "
            "scenario is missing.",
            plan,
        )
        self.assertNotIn("entry route", plan)
        self.assertNotIn("`entry_route`", plan)
        self.assertNotIn("`viewport`", plan)

    def test_seed_critique_tries_one_alternative_in_a_fixed_order(self):
        seed = self.text("references", "seed.md")
        order = [
            "**Sibling recipe.**",
            "**Existing template.**",
            "**Drop what the change doesn't need.**",
            "**Impossible data.**",
            "With no yes, `accept` the block.",
        ]
        self.assertEqual(sorted(order, key=seed.index), order)
        for needle in (
            "ask in this order and stop at the first yes",
            "with a `satisfied` requirement whose `evidence` has a `request:` "
            "and a `read-back:`? `reseed` with that `request:`.",
            "An empty `sibling_seeded_uris` is a no.",
            "For a `reseed` from question 1 or 2, the rationale names the sibling "
            "scenario or the template case, and quotes the sibling's `request:` and "
            "`read-back:` or the template's **Set** as the hint Seed reads.",
            "For a transient reseed, the rationale names the error, and Seed gets "
            "no hint.",
            "plugins/data-seeder/skills/data-seeding/references/request-rewrite-cache.md",
            "`reseed` with that template's **Set**.",
            "With no yes, `accept` the block.",
            "at most one alternative attempt",
        ):
            self.assertIn(needle, seed)
        self.assertTrue(
            (
                AT_ROOT.parent
                / "plugins/data-seeder/skills/data-seeding/references/request-rewrite-cache.md"
            ).is_file()
        )

    def test_execute_critique_reseeds_wrong_or_unconfirmed_data(self):
        execute = self.text("references", "execute.md")
        for needle in (
            "Does a `fail` or a block rest on data that is wrong, or on a requirement "
            "Seed left `deferred_to_execution`? If yes, `reseed` with category "
            "`seed_mismatch`, never `keep` it as `defect`.",
            "Download the seeded file its `seeded_uri` names only to read each "
            "requirement's `status` in `seeded_data_status.requirements`",
            "the files in `sibling_seeded_uris` only for a recipe that met the same need",
            "the rationale quotes that sibling's `request:` and `read-back:` as the "
            "hint Seed reads.",
        ):
            self.assertIn(needle, execute)
        request = next(
            line
            for line in (SKILL_DIR / "SKILL.md").read_text().splitlines()
            if line.startswith("| `execute` |")
        )
        self.assertIn("optional `sibling_seeded_uris`", request)
        self.assertEqual(
            helpers.validate_critique(
                critique(decision="reseed", category="seed_mismatch", needs_reseed=True)
            ),
            [],
        )

    def test_execute_critique_keeps_a_defect_and_never_accepts_an_unexplained_fail(
        self,
    ):
        execute = self.text("references", "execute.md")
        steps = execute.split("## For each check", 1)[1].split(
            "## Scenario decision", 1
        )[0]
        order = [
            "1. **Defect.**",
            "2. **Out of PR scope.**",
            "3. **Evidence and video frame.**",
            "4. **Fixable on the rerun.**",
            "5. **Weak evidence.**",
            "6. **Unexplained fail.**",
        ]
        self.assertEqual(sorted(order, key=steps.index), order)
        fixable = steps.split("4. **Fixable", 1)[1].split("5. **Weak", 1)[0]
        subs = [
            "- **Seed match.**",
            "- **Data cannot show the difference.**",
            "- **Check soundness.**",
            "- **Timing and capture.**",
            "- **Plan expects behavior the app does not have.**",
            "- **Drop what the change doesn't need.**",
            "- **Unobservable check.**",
            "- **Overrides.**",
            "- **Execution mistake.**",
        ]
        self.assertEqual(sorted(subs, key=fixable.index), subs)
        for gone in (
            "## Checklist",
            "## Decide",
            "Otherwise, `accept`.",
            "rerun yet",
            "A checklist item that names a decision",
            "| Finding for one check",
            "a real, evidenced defect",
            "there is no separate hint field",
            "payout or tax setup",
            "a region the run does not serve",
            "dev-server remount",
            "- **Reseed hint.**",
        ):
            with self.subTest(gone=gone):
                self.assertNotIn(gone, execute)
        step_1 = steps.split("1. **Defect.**", 1)[1].split("2. **Out of", 1)[0]
        for needle in (
            "If yes, `keep` it with category `defect`. Never patch or drop it, "
            "so a rerun tests it again.",
            "This category means a defect in the PR's change, a subset of the "
            "defect verdict-semantics.md defines.",
            "Is it unclear whether the `fail` comes from the change or from the "
            "plan? If yes, go on to step 2, and no later step, step 2 included, may "
            "drop the check.",
        ):
            with self.subTest(needle=needle[:40]):
                self.assertIn(needle, step_1)
        self.assertNotIn("unclear_cause", step_1)
        for needle in (
            "For each check, ask in this order and stop at the first yes. Write the "
            "answer as that check's `check_verdicts` entry, as handoff.md defines it.",
            "4. **Fixable on the rerun.** Can a `patch` or a `reseed` make the "
            "check decidable? Ask these in order and take the first yes:",
            "## Scenario decision **Accept last.** Is the result `failed`, "
            "`inconclusive` or `blocked` with a check that is not `defect`? If yes, "
            "`accept` only when step 4 found no patch or reseed and steps 5-6 found "
            "no relabel. `rationale` names each step 4 question you ruled out and "
            "why. A `blocked` result with no scenario still decides `accept`, as "
            "above. Ask these rows in order and stop at the first that holds:",
            "| Any `patch` or `drop` | `patch_plan` | `true` if any check needs "
            "`reseed`, else as Output says |",
            "| Otherwise, any `reseed` | `reseed` | `true` |",
            "| Otherwise, any `relabel` | `relabel` | `false` |",
            "| Otherwise | `accept` | `false` |",
            "A `patch_plan` or a `reseed` is one rerun that carries every change "
            "and tests every check again, so no relabel is applied,",
            "a `defect` row's `expected_result` stays word for word in "
            "`revised_scenario`.",
            "The scenario `category` is the first entry category in this order: "
            "`defect`, `genuine_block`, `unclear_cause`, `seed_mismatch`, "
            "`transient_seed_error`, `execution_mistake`, `test_plan_mistake`, "
            "`invalid_check`, `timing_or_capture`, `valid_outcome`.",
            "If yes, never `keep` it: `relabel` it to `inconclusive` with the "
            "category step 4 names for the cause: `test_plan_mistake` for a plan "
            "that expects behavior the app does not have by design or that "
            "unchanged code controls, or for data that cannot show the difference, "
            "and `seed_mismatch` when `data` already asks for the right state. A "
            "`relabel` with either category only turns a `fail` `inconclusive`. "
            "Did tracing the code path at "
            "`source_sha` find no cause? If yes, the category is `unclear_cause`. "
            "If it is not a `fail`, `keep` it as it is with category "
            "`valid_outcome`.",
            "a run that could not reach the screen or data,",
            "a translation the build did not load, or a device or runner fault?",
            "`relabel` it to `blocked` with category `genuine_block`",
            "`missing_localization` for a translation",
            "attempt or Execute's own error used up mutating data, or when a "
            "prerequisite account setup the flow needs is missing.",
            "or data that cannot reach the state the check compares?",
            "a response the backend does not send for this data, a screen that "
            "does not run the diff, an environment or timing condition the run "
            "cannot meet, a state shorter than the gap between frames,",
            "mid-transition, behind a spinner, or off screen",
            "an element already there before the change",
            "never `keep` it as `defect`",
            "- **Plan expects behavior the app does not have.** Does the check "
            "expect behavior the app or its backend does not have by design, or "
            "behavior that code the PR does not change controls,",
            "This question never covers the PR's changed code giving the wrong "
            "result; step 1 keeps that check as `defect`.",
            "When the PR's code never runs on the path, or the value comes from "
            "code the PR does not change, and that contradicts the PR description, "
            "`patch` the check to drop the clause that rests on it instead, or "
            "`drop` the check when no clause is left, and add a `discrepancies` "
            "entry with the PR's claim and the file and line that contradict it, "
            "as Output says.",
            "With no falsifiable rewrite and no `invalid_check` proof from "
            "verdict-semantics.md, the answer is no: go on to the next question. "
            "Inside a `patch_plan` a relabel is not applied, so when another check "
            "forces a rerun, `patch` or `drop` this one.",
            "- **Falsifiable patch.** Does a `patch_plan` fix a wrong step or a "
            "wrong check? If yes, each patched or loosened check still tests the "
            "change it named, on a screen that runs the diff, and still fails when "
            "that change is broken; the rationale says why. A patch never drops or "
            "loosens the clause a broken change fails, and never touches a "
            "`defect` row.",
        ):
            with self.subTest(needle=needle[:40]):
                self.assertIn(needle, execute)
        layout = execute.split("## For each check", 1)[1]
        for before, after in (
            ("6. **Unexplained fail.**", "## Scenario decision"),
            ("## Scenario decision", "| Checks need"),
            ("| Checks need", "## Video frames"),
            ("## Video frames", "## Guardrails"),
            ("## Guardrails", "## Output"),
        ):
            with self.subTest(before=before):
                self.assertLess(layout.index(before), layout.index(after))
        raw = SKILL_DIR.joinpath("references", "execute.md").read_text()
        guardrails, output = raw.split("## Guardrails", 1)[1].split("## Output", 1)
        self.assertNotIn("(", steps + layout.split("## Video frames", 1)[0])
        self.assertNotIn("(", guardrails + output)
        self.assertEqual(
            re.findall(r"^- \*\*(.+?)\*\*", guardrails, re.M),
            ["Never relabel `failed` to `passed`.", "Falsifiable patch.", "`mutates`."],
        )
        self.assertEqual(
            re.findall(r"^- \*\*(.+?)\*\*", output, re.M),
            [
                "`revised_result`.",
                "`revised_scenario`.",
                "`needs_reseed`.",
                "`carried_passes`.",
                "`discrepancies`.",
                "`prior_last_attempt`.",
            ],
        )
        self.assertTrue(
            output.rstrip().endswith(
                "Validate every critique with\n"
                "`critique_helpers.py validate critique.json --scenario scenario.json "
                "--original-result result.json`.\n"
                "It checks the `mutates` rule against both the scenario and "
                "`revised_scenario`,\nand compares their `data` and "
                "`setting_overrides`. It also rejects a frame pass\nwithout "
                "`source` `critique`, and a `carried_passes` entry that Carried "
                "passes\ndoes not allow."
            )
        )
        for restated in ("criteria_not_met", "120 characters", "four-field"):
            with self.subTest(restated=restated):
                self.assertNotIn(restated, output)
        for needle in (
            "- **Unobservable check.** Does the run's own evidence prove the check "
            "cannot be seen,",
            "A short-lived state a cut video frame shows counts as seen.",
            "- **Overrides.** Does `override_proof` show an override was not "
            "applied, or does no code at `source_sha` read it? If yes, `patch` to "
            "remove it with every check that rests on it,",
            "Does the screen need an override to render? If yes, the patch adds it.",
            "- **`mutates`.** Do a patch's steps now save, send, delete, or submit? "
            "If yes, it sets `mutates: true`, and that needs a reseed.",
        ):
            with self.subTest(needle=needle[:40]):
                self.assertIn(needle, execute)
        intro = steps.split("1. **Defect.**", 1)[0]
        for repeated in ("1-based", "`check_id`", "one-sentence `rationale`"):
            with self.subTest(repeated=repeated):
                self.assertNotIn(repeated, intro)
        self.assertEqual(
            list(helpers.SEVERITY),
            re.findall(
                r"`(\w+)`",
                execute.split("first entry category in this order:", 1)[1].split(
                    ".", 1
                )[0],
            ),
        )
        handoff = re.sub(
            r"\s+", " ", (AT_ROOT / "references" / "handoff.md").read_text()
        )
        for needle in (
            "Category `unclear_cause` is allowed only on an `execute` `relabel` "
            "entry that turns a `fail` check `inconclusive`.",
            "A `relabel` entry with category `test_plan_mistake` or `seed_mismatch` "
            "also turns a `fail` check `inconclusive`.",
            "A `defect` entry is always `keep`, and only a `defect` entry "
            "keeps a `fail`.",
            "Category `defect` is a defect in the PR's change, a subset of the "
            "defect `agentic-testing/references/verdict-semantics.md` defines.",
            "`check_verdicts` is in `execute` mode only",
        ):
            with self.subTest(needle=needle[:40]):
                self.assertIn(needle, handoff)
        skill = self.text("SKILL.md")
        self.assertIn(
            '"check_verdicts": ["<execute only: per-check verdicts, see handoff.md>"]',
            skill,
        )

    def test_plan_critique_does_not_rerun_generator_checks(self):
        plan = self.text("references", "plan.md")
        self.assertIn(
            "Challenge the plan against the code: can the client and the backend "
            "at these commits produce each scenario as written? Check only what "
            "the list below covers.",
            plan,
        )
        for gone in (
            "test-case generator",
            "5,000+",
            "**In scope.**",
            "**Falsifiable.**",
            "**Entry fields the platform allows.**",
            "**Mutation flag.**",
            "**Coverage.**",
            "**Discrepancies.**",
            "only two cases",
            "is the cause data, and not a platform or harness limit?",
            "no scenario asks for more data than its steps and checks use",
            "shorter than the platform's **Timing**",
        ):
            with self.subTest(gone=gone):
                self.assertNotIn(gone, plan)
        raw = (SKILL_DIR / "references" / "plan.md").read_text()
        numbered = re.findall(r"^(\d+)\. \*\*", raw, re.M)
        self.assertEqual(numbered, [str(n) for n in range(1, 9)])
        self.assertIn("All eight hold", plan)

    def test_plan_critique_rewrites_or_drops_a_check_the_code_cannot_produce(self):
        plan = self.text("references", "plan.md")
        for needle in (
            "7. **Steps trace.** Follow the client and backend code from "
            "`entry_state` to each check, citing file and line as SKILL.md says. "
            "Ask: does each step work, and can the code produce each check? Yes: "
            "keep it. No: patch the step, and rewrite the check to an outcome the "
            "code produces, adding its `data`, or drop it and list the change in "
            "`untested_changes` with `kind` `not_observable`. Never add a "
            "`blocked_reason` for this.",
        ):
            self.assertIn(needle, plan)
        for gone in (
            "or that the code cannot produce",
            "**Checks the code can produce.**",
            "unprovable",
        ):
            with self.subTest(gone=gone):
                self.assertNotIn(gone, plan)

    def test_plan_critique_decide_is_one_table(self):
        plan = self.text("references", "plan.md")
        for needle in (
            "| Finding | Decision | Category | Change left with no check |",
            "| All eight hold | `accept` | `valid_outcome` | none |",
            "| Source does not support the step or the check, or a step the code "
            "does not allow; item 1, 2, or 7 | `patch_plan` that rewrites it | "
            "`test_plan_mistake` or `invalid_check` | none |",
            "| Code contradicts the spec source or PR claim, or the backend does "
            "not produce the quoted value; item 2 or 5 | `patch_plan` that drops "
            "what rests on it and adds a `discrepancies` entry | `test_plan_mistake` | "
            "as Untested kind says |",
            "| Not observable, or the code cannot produce it; item 6 or 7 | "
            "`patch_plan` that rewrites it with its `data`, or drops it | "
            "`test_plan_mistake` | `not_observable` |",
            "| Clause outside the change, data that cannot fail, same data in two "
            "descriptions; item 3, Data that cannot fail, or item 8 | `patch_plan` | "
            "`test_plan_mistake` | "
            "none |",
            "- When the code or backend contradicts the PR or spec, never rewrite the "
            "check to match it; drop what rests on it, as item 2 or 5 says, and "
            "record a discrepancy.",
            "- **Accept last.** `accept` only when no item above finds a rewrite or "
            "a drop; the rationale names each item you ruled out and why.",
            "- Each rewritten check still tests the change it named, on a screen "
            "that runs the diff, and still fails when that change is broken. A "
            "rewrite never drops the clause a broken change fails.",
            "- Never add a `blocked_reason` for a check the code cannot produce.",
            "- A scenario with a `blocked_reason` whose changed logic can be "
            "reached another way the platform supports: `patch_plan` that "
            "rewrites it to that variant, citing the diff line the variant still "
            "reaches.",
            "- For a rewrite, the rationale names each edited check and why it "
            "stays falsifiable.",
            "- A merge of the same data keeps every check and step unchanged.",
        ):
            with self.subTest(needle=needle[:40]):
                self.assertIn(needle, plan)
        decide = plan.split("## Decide", 1)[1].split("Write the full revised plan")[0]
        self.assertNotIn("(", decide)
        self.assertNotIn("6b", decide)
        self.assertNotIn("toward what the app shows", plan)

    def test_plan_critique_drops_a_check_whose_spec_the_code_contradicts(self):
        plan = self.text("references", "plan.md")
        for needle in (
            "**Spec and code disagree.** When a check rests on a spec source or a "
            "PR claim, ask: does the code do what that source says? Yes: keep the "
            "check. No: drop only the clauses that rest on that source. Drop the "
            "whole check only when no clause is left. Add a `discrepancies` entry "
            "whose `claim` is what the source says and whose `code_does` is what "
            "the code does. If its change is left with no check, list it in "
            "`untested_changes` with the kind **Untested kind** gives. Never "
            "rewrite the check "
            "toward the code. Quoted text a spec source gives follows this rule, "
            "not **Quoted text must match the code**.",
        ):
            self.assertIn(needle, plan)
        self.assertNotIn("patch the step or check to what the code does", plan)

    def test_plan_critique_checks_each_steps_two_evidences_on_their_own(self):
        plan = self.text("references", "plan.md")
        for needle in (
            "Items 1 and 2 test each on its own, so a step that works never "
            "vouches for its expected result.",
            "1. **Step evidence.** For each step, open its `step_evidence`. Ask: "
            "does that file and line, symbol, or spec source show the tester can "
            "do this step, with the control, route, or flow it names present at "
            "these commits? Yes: keep the step. No: rewrite the step",
            "2. **Expected result evidence.** For each step, open its "
            "`expected_result_evidence`. Ask: does that file and line, symbol, or "
            "spec source show what the check states? Yes: keep the check. No: "
            "patch the check to what the source shows",
            "Every step you rewrite or add cites its `step_evidence` and "
            "`expected_result_evidence` for what it now says.",
        ):
            self.assertIn(needle, plan)
        self.assertNotIn("check_evidence", plan)

    def test_plan_critique_observable_is_a_yes_no_question(self):
        plan = self.text("references", "plan.md")
        for needle in (
            "6. **Observable.** Ask: can a screenshot, element tree, a value "
            "Execute reads, or a video frame show this outcome as written? A frame "
            "only shows that something appeared. Yes: keep it. No: rewrite it to "
            "a state that stays on screen and that the diff decides, or drop it "
            "and list the change in `untested_changes` with `kind` "
            "`not_observable`.",
        ):
            self.assertIn(needle, plan)
        self.assertNotIn("durable", plan)

    def test_plan_critique_patches_data_that_cannot_fail(self):
        plan = self.text("references", "plan.md")
        for needle in (
            "**Data that cannot fail.** From the trace in item 7, ask: would the "
            "check look the same with or without the change, given this `data`, "
            "entry point, `entry_state`, and steps? Yes: patch whichever of them lets the check "
            "fail when the change is broken. With no such patch, ask: could the "
            "diff break what the check shows? Yes: keep it as a regression check, "
            "and the rationale says it does not test the change. No: drop it, and "
            "list a change left with no check in `untested_changes` with `kind` "
            "`not_observable`.",
            "**Untested kind.** A change left with no check needs one `kind`. Ask: "
            "does the diff change code for it? Yes, but no step or screen reaches "
            "it or shows it: `not_observable`. No: `not_in_diff`. Items 1 and 2 "
            "both use this rule, so a change both drop gets one kind.",
            "result and every check that needs the step, and if its change is left "
            "with no check, list it in `untested_changes` with the kind **Untested "
            "kind** gives. When the step rests on a PR claim the code contradicts, "
            "never rewrite it toward the code: drop it as above, and add a "
            "`discrepancies` entry, as item 2 says.",
        ):
            self.assertIn(needle, plan)

    def test_plan_critique_gives_the_same_data_one_description(self):
        plan = self.text("references", "plan.md")
        for needle in (
            "**Same data, two descriptions.** Ask: do two read-only scenarios "
            "describe the same data in different words? Yes: give them one "
            "description.",
        ):
            self.assertIn(needle, plan)

    def test_plan_critique_leaves_country_and_locale_to_the_generator(self):
        plan = self.text("references", "plan.md")
        for gone in (
            "`country`",
            "`locale`",
            "**Missing translations.**",
            "**Shared fixtures.**",
        ):
            with self.subTest(gone=gone):
                self.assertNotIn(gone, plan)

    def test_a_patch_is_validated_after_it_is_embedded(self):
        text = " ".join(self.text("SKILL.md").split())
        self.assertIn("Rerun step 4's `validate` with the revision embedded", text)
        self.assertIn(
            "In `execute` mode always add `--original-result`; a `relabel` fails "
            "without it.",
            text,
        )

    def test_seed_reads_the_field_critique_writes(self):
        self.assertIn('"rationale":', self.text("SKILL.md"))
        seed = re.sub(r"\s+", " ", SEED_SKILL.read_text())
        self.assertIn("`hint`, the verdict's `rationale`", seed)
        finder = (AT_ROOT / "scripts" / "resolve_seed.py").read_text()
        self.assertIn('"rationale"', finder)
        self.assertNotIn("`reasons`", seed)

    def test_docs_never_use_the_banned_word(self):
        docs = [
            *(AT_ROOT / "skills" / "agentic-testing-critique").rglob("*.md"),
            *(
                AT_ROOT / path
                for path in (
                    "references/handoff.md",
                    "skills/agentic-testing-execute-mobile/SKILL.md",
                    "skills/agentic-testing-execute-web/SKILL.md",
                    "skills/agentic-testing-run-feedback/SKILL.md",
                    "skills/agentic-testing-seed/SKILL.md",
                    "skills/agentic-testing-test-case-generator/SKILL.md",
                )
            ),
        ]
        self.assertGreaterEqual(len(docs), 10)
        for path in docs:
            with self.subTest(doc=str(path.relative_to(AT_ROOT))):
                self.assertNotRegex(
                    path.read_text(), r"(?i)\bdefer(?!red_to_execution)"
                )


TOAST = "A Saved toast appears after Save"
TITLE = "The order title reads Spring order"
FRAME = "s3://b/r/resources/critique/orders_list/04_toast.frame.png"
SAVE = {"step": "Tap Save", "expected_result": TOAST}
STEPS = [
    {"step": "Open orders"},
    SAVE,
    {"step": "Open the order", "expected_result": TITLE},
]
LATER = [
    {"step": "Open orders"},
    SAVE,
    {"step": "Open the first order", "expected_result": TITLE},
]


def carry(**extra):
    return {
        "expected_result": TOAST,
        "frame_uri": FRAME,
        "evidence": "Toast at t=3.5s",
        **extra,
    }


class CarriedPassesTest(unittest.TestCase):
    SCENARIO = {
        "id": "orders_list",
        "mutates": False,
        "data": ["A brand account"],
        "entry_state": "Signed in, on Orders",
        "steps": STEPS,
    }
    ORIGINAL = {
        "status": "failed",
        "steps": [
            {"expected_result": TOAST, "step_number": 2, "verdict": "inconclusive"},
            {"expected_result": TITLE, "step_number": 3, "verdict": "fail"},
        ],
    }

    def patch_doc(self, carried=None, **fields):
        revised = {
            **self.SCENARIO,
            "app": "brand-portal",
            "steps": [
                {"step": "Open orders"},
                SAVE,
                {
                    "step": "Open the order",
                    "expected_result": "The order title reads Spring",
                },
            ],
            **fields,
        }
        return patch(
            revised_scenario=revised,
            check_verdicts=[
                verdict(1, "timing_or_capture", "relabel"),
                verdict(2, "test_plan_mistake", "patch"),
            ],
            carried_passes=[carry()] if carried is None else carried,
        )

    def problems(self, doc, scenario=None, original=None):
        return helpers.validate_critique(
            doc, scenario or self.SCENARIO, original or self.ORIGINAL
        )

    def test_a_patch_carries_a_frame_proven_inconclusive_check(self):
        self.assertEqual(self.problems(self.patch_doc()), [])

    def test_a_patch_may_change_the_steps_after_the_carried_row(self):
        doc = self.patch_doc(steps=LATER)
        self.assertEqual(self.problems(doc), [])

    def test_only_a_patch_without_a_reseed_may_carry(self):
        reseed = critique(
            decision="reseed",
            category="seed_mismatch",
            needs_reseed=True,
            check_verdicts=[
                verdict(1, "timing_or_capture", "relabel"),
                verdict(2, "seed_mismatch", "reseed"),
            ],
            carried_passes=[carry()],
        )
        reseeding_patch = self.patch_doc(mutates=True)
        reseeding_patch["needs_reseed"] = True
        for doc in (
            critique(carried_passes=[carry()]),
            {**relabel(), "carried_passes": [carry()]},
            critique(mode="seed", scenario_id="orders_list", carried_passes=[carry()]),
            reseed,
            reseeding_patch,
        ):
            with self.subTest(decision=doc["decision"], mode=doc["mode"]):
                self.assertIn(
                    "carried_passes must be [] unless an execute patch_plan has "
                    "needs_reseed false",
                    self.problems(doc),
                )

    def test_an_entry_cites_a_critique_frame_and_its_timestamp(self):
        for entry, needle in (
            (carry(frame_uri="s3://b/r/resources/execute/a/01.png"), "frame_uri"),
            (carry(frame_uri="s3://b/r/critique/other/04.frame.png"), "frame_uri"),
            (carry(evidence="The toast is visible"), "t=<seconds>s"),
            ({"frame_uri": FRAME}, "the row's expected_result"),
        ):
            with self.subTest(needle=needle, entry=entry):
                found = " | ".join(self.problems(self.patch_doc(carried=[entry])))
                self.assertIn(needle, found)

    def test_only_an_inconclusive_check_with_a_timing_relabel_carries(self):
        original = {
            "status": "failed",
            "steps": [
                {"expected_result": TOAST, "step_number": 2, "verdict": "pass"},
                {"expected_result": TITLE, "step_number": 3, "verdict": "fail"},
            ],
        }
        found = " | ".join(self.problems(self.patch_doc(), original=original))
        self.assertIn("only an inconclusive row may carry a pass", found)
        doc = self.patch_doc()
        doc["check_verdicts"][0] = verdict(1, "test_plan_mistake", "patch")
        found = " | ".join(self.problems(doc))
        self.assertIn("needs a relabel entry with category timing_or_capture", found)

    def test_the_patch_keeps_the_expected_result_word_for_word_once(self):
        for steps in (
            [
                STEPS[0],
                {
                    "step": "Tap Save",
                    "expected_result": "A Saved toast shows after Save",
                },
                STEPS[2],
            ],
            [STEPS[0], SAVE, {"step": "Open the order", "expected_result": TOAST}],
        ):
            with self.subTest(steps=steps):
                found = " | ".join(self.problems(self.patch_doc(steps=steps)))
                self.assertIn(
                    "must keep this expected_result word for word, once", found
                )

    def test_any_other_change_carries_nothing(self):
        for field, value in (
            ("steps", [STEPS[0], {**SAVE, "step": "Tap Save now"}, STEPS[2]]),
            ("steps", [{"step": "Open the orders"}, SAVE, STEPS[2]]),
            ("steps", [{**STEPS[0], "expected_result": "Orders show"}, SAVE, STEPS[2]]),
            ("entry_state", "Signed in, on Home"),
            ("entry_route", "/brand-portal/orders"),
            ("viewport", "mobile"),
            ("viewport_dimensions", "390x844"),
            ("locale", "de_DE"),
            ("country", "MEX"),
            ("app", "retailer-web"),
            ("data", ["A retailer account"]),
            ("setting_overrides", {"orders_v2": True}),
        ):
            with self.subTest(field=field):
                doc = self.patch_doc(**{field: value})
                doc["needs_reseed"] = False
                scenario = {**self.SCENARIO, "app": "brand-portal"}
                found = " | ".join(
                    p
                    for p in self.problems(doc, scenario)
                    if p.startswith("carried_passes[0]")
                )
                name = "steps 1 to 2" if field == "steps" else field
                self.assertIn(f"the patch changes {name};", found)

    def test_a_scenario_without_app_counts_as_the_patch_app(self):
        self.assertNotIn("app", self.SCENARIO)
        self.assertEqual(self.problems(self.patch_doc()), [])

    def test_a_row_without_a_step_number_rests_on_every_step(self):
        original = {
            "status": "failed",
            "steps": [
                {"expected_result": TOAST, "verdict": "inconclusive"},
                {"expected_result": TITLE, "step_number": 3, "verdict": "fail"},
            ],
        }
        found = " | ".join(
            self.problems(self.patch_doc(steps=LATER), original=original)
        )
        self.assertIn("the patch changes steps;", found)

    def test_carried_passes_needs_the_scenario_and_the_original_result(self):
        doc = self.patch_doc()
        self.assertIn(
            "carried_passes needs --scenario",
            helpers.validate_critique(doc, None, self.ORIGINAL),
        )
        self.assertIn(
            "carried_passes needs --original-result",
            helpers.validate_critique(doc, self.SCENARIO, None),
        )

    def test_a_missing_or_empty_list_carries_nothing(self):
        doc = self.patch_doc(carried=[])
        self.assertEqual(self.problems(doc), [])
        del doc["carried_passes"]
        self.assertEqual(self.problems(doc), [])


if __name__ == "__main__":
    unittest.main()
