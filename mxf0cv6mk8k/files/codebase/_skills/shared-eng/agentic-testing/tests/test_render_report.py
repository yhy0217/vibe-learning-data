#!/usr/bin/env python3
import importlib.util
import json
import re
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "render_report.py"
SPEC = importlib.util.spec_from_file_location("render_report", SCRIPT)
render_report = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(render_report)

STEPS = ["Open Orders", "Tap the Customer pill", "Choose Retailer A"]


def rows(card):
    return re.findall(r"<tr[^>]*>(.*?)</tr>", card.split("<tbody>", 1)[1])


class StepTableTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.report = self.root / "report"
        self.report.mkdir()

    def card(self, checks, status="passed", entry_state=None):
        plan = {"id": "s", "title": "Scenario", "steps": STEPS}
        if entry_state:
            plan["entry_state"] = entry_state
        return render_report.render_scenario(
            self.root,
            self.report,
            plan,
            {"id": "s", "status": status, "checks": checks},
            1,
        )

    def test_each_check_sits_on_the_step_it_was_judged_after(self):
        card = self.card(
            [
                {"check": "The pill is on the bar", "step": 1, "verdict": "pass"},
                {"check": "Only Retailer A is listed", "step": 3, "verdict": "fail"},
            ],
            status="failed",
        )

        table = rows(card)
        self.assertEqual(3, len(table))
        self.assertIn("Open Orders", table[0])
        self.assertIn("The pill is on the bar", table[0])
        self.assertIn("Passed", table[0])
        self.assertIn("—", table[1])
        self.assertIn("Only Retailer A is listed", table[2])
        self.assertIn("Failed", table[2])

    def test_a_check_without_a_valid_step_sits_on_the_last_step(self):
        card = self.card(
            [
                {"check": "No step", "verdict": "pass"},
                {"check": "Out of range", "step": 9, "verdict": "pass"},
                {"check": "A bool", "step": True, "verdict": "pass"},
            ]
        )

        table = rows(card)
        self.assertEqual(5, len(table))
        self.assertIn('rowspan="3"', table[2])
        for text in ("No step", "Out of range", "A bool"):
            self.assertIn(text, "".join(table[2:]))

    def test_step_zero_lands_on_the_starting_point(self):
        card = self.card(
            [{"check": "The link opens Orders", "step": 0, "verdict": "pass"}],
            entry_state="Signed in, on Home",
        )

        table = rows(card)
        self.assertIn("Start", table[0])
        self.assertIn("Signed in, on Home", table[0])
        self.assertIn("The link opens Orders", table[0])

    def test_only_a_passing_scenario_starts_collapsed(self):
        passed = self.card([{"check": "c", "verdict": "pass"}])
        failed = self.card([{"check": "c", "verdict": "fail"}], status="failed")

        self.assertIn('<details class="steps">', passed)
        self.assertIn('<details class="steps" open>', failed)
        self.assertIn("1 of 1 checks passed", passed)

    def test_screenshots_stay_under_their_check(self):
        run_dir = self.root / "run" / "s"
        run_dir.mkdir(parents=True)
        (run_dir / "03_after.png").write_bytes(b"png")

        card = self.card(
            [
                {
                    "check": "Only Retailer A is listed",
                    "step": 3,
                    "verdict": "pass",
                    "artifacts": ["03_after.png"],
                },
                {"check": "The pill is on the bar", "step": 2, "verdict": "pass"},
            ]
        )

        page = render_report.render_html(
            self.root,
            self.report,
            {},
            {"scenarios": [{"id": "s", "steps": STEPS}]},
            {"scenarios": []},
        )
        self.assertIn('id="lightbox"', page)
        self.assertIn('class="shot-link"', card)

        table = rows(card)
        self.assertIn("Screenshots (1)", table[2])
        self.assertIn("screenshots/s/03_after.png", table[2])
        self.assertIn("No screenshot was captured for this check.", table[1])
        self.assertTrue((self.report / "screenshots" / "s" / "03_after.png").is_file())

    def test_only_a_frame_name_is_looked_up_in_the_critique_folder(self):
        frames = self.root / "critique" / "s"
        frames.mkdir(parents=True)
        (frames / "notes.png").write_bytes(b"png")

        self.assertIsNone(render_report.resolve_artifact(self.root, "s", "notes.png"))
        self.assertIsNone(
            render_report.resolve_artifact(self.root, "s", "../s/notes.png")
        )

    def test_the_recording_sits_under_a_toggle_below_the_steps(self):
        run_dir = self.root / "run" / "s"
        run_dir.mkdir(parents=True)
        (run_dir / "s.mp4").write_bytes(b"mp4")

        card = render_report.render_scenario(
            self.root,
            self.report,
            {"id": "s", "steps": STEPS},
            {"id": "s", "status": "passed", "video": "s.mp4", "checks": []},
            1,
        )

        self.assertIn('<details class="recording"><summary>Recording</summary>', card)
        self.assertIn('<a href="screenshots/s/s.mp4" download>Download video</a>', card)
        self.assertLess(card.index('class="steps"'), card.index("recording"))

    def test_a_contradiction_names_the_check_it_contradicts(self):
        checks = [
            {"check": "The pill reads Customer", "verdict": "pass"},
            {
                "check": "The pill reads Retailer A",
                "verdict": "invalid_check",
                "unsound_proof": {"kind": "contradicts_passed_check", "check_index": 0},
            },
        ]

        card = self.card(checks, status="inconclusive")

        self.assertIn("Contradicts “The pill reads Customer”, which passed.", card)


SEARCH_RACE = "Needs two actions within 450 ms; Timing does not establish that"
OFFLINE_RELOAD = "Network: the platform cannot fail one request"


def blocked_row(sid, reason):
    return {
        "id": sid,
        "status": "blocked",
        "blocked_reason": reason,
        "checks": [{"check": "c", "verdict": "blocked", "evidence": reason}],
    }


class PlanBlockedTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.report = self.root / "report"
        self.report.mkdir()

    def page(self, plan_scenarios, run_scenarios):
        return render_report.render_html(
            self.root,
            self.report,
            {},
            {"scenarios": plan_scenarios},
            {"scenarios": run_scenarios},
        )

    def test_a_mixed_plan_counts_and_explains_its_blocked_scenario(self):
        page = self.page(
            [
                {"id": "select", "title": "Select", "checks": ["c"]},
                {
                    "id": "race",
                    "title": "Race",
                    "checks": ["c"],
                    "blocked_reason": SEARCH_RACE,
                },
            ],
            [
                {"id": "select", "status": "passed", "checks": []},
                blocked_row("race", SEARCH_RACE),
            ],
        )

        self.assertIn('<span class="n">1</span>Passed', page)
        self.assertIn('<span class="n">1</span>Blocked', page)
        self.assertIn("#2 Blocked before the run", page)
        self.assertIn("Blocked before the run</div><div>" + SEARCH_RACE, page)
        self.assertNotIn("Not run", page)

    def test_an_all_blocked_plan_shows_every_reason(self):
        page = self.page(
            [
                {"id": "race", "checks": ["c"], "blocked_reason": SEARCH_RACE},
                {"id": "offline", "checks": ["c"], "blocked_reason": OFFLINE_RELOAD},
            ],
            [blocked_row("race", SEARCH_RACE), blocked_row("offline", OFFLINE_RELOAD)],
        )

        self.assertIn('<span class="n">2</span>Blocked', page)
        self.assertIn(SEARCH_RACE, page)
        self.assertIn(OFFLINE_RELOAD, page)

    def test_a_plan_blocked_card_without_a_run_row_uses_the_plan_reason(self):
        card = render_report.render_scenario(
            self.root,
            self.report,
            {"id": "race", "checks": ["c"], "blocked_reason": SEARCH_RACE},
            {},
            1,
        )

        self.assertIn("Blocked before the run", card)
        self.assertIn(SEARCH_RACE, card)


class CritiqueNotesTests(unittest.TestCase):
    NOTE = {
        "mode": "execute",
        "target_skill": "agentic-testing-test-case-generator",
        "rule": "Observable",
        "suggestion": "Check what covers an element before planning a tap on it.",
    }

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.report = self.root / "report"
        self.report.mkdir()

    def page(self, plan, run):
        return render_report.render_html(self.root, self.report, {}, plan, run)

    def test_a_scenario_card_shows_its_skill_notes_collapsed(self):
        no_rule = {"target_skill": "agentic-testing-seed", "suggestion": "Retry."}
        card = render_report.render_scenario(
            self.root,
            self.report,
            {"id": "s", "title": "Scenario", "steps": STEPS},
            {"id": "s", "status": "passed", "skill_notes": [self.NOTE, no_rule]},
            1,
        )
        notes = card.split('<details class="skill-notes">', 1)[1]
        self.assertTrue(notes.startswith("<summary>Skill notes</summary>"))
        self.assertIn(
            "<li><strong>agentic-testing-test-case-generator</strong> · Observable: "
            "Check what covers an element before planning a tap on it.</li>",
            notes,
        )
        self.assertNotIn("agentic-testing-seed", notes)

    def test_a_card_without_notes_has_no_section(self):
        card = render_report.render_scenario(
            self.root,
            self.report,
            {"id": "s", "title": "Scenario", "steps": STEPS},
            {"id": "s", "status": "passed"},
            1,
        )
        self.assertNotIn("skill-notes", card)

    def test_plan_notes_sit_under_the_header(self):
        page = self.page(
            {"scenarios": [{"id": "s", "title": "S", "steps": STEPS}]},
            {
                "scenarios": [{"id": "s", "status": "passed"}],
                "skill_notes": [dict(self.NOTE, mode="plan")],
            },
        )
        header, cards = page.split("<article", 1)
        self.assertIn("<summary>Skill notes</summary>", header)
        self.assertNotIn("skill-notes", cards)

    def test_an_execute_discrepancy_shows_under_description_vs_code(self):
        page = self.page(
            {
                "scenarios": [{"id": "s", "title": "S", "steps": STEPS}],
                "discrepancies": [
                    {
                        "claim": "Tapping the backdrop closes the menu.",
                        "code_does": "A sheet covers it (MenuSheet.tsx:30).",
                        "consequence": None,
                    }
                ],
            },
            {"scenarios": [{"id": "s", "status": "passed"}]},
        )
        section = page.split("Description vs. code", 1)[1]
        self.assertIn("Tapping the backdrop closes the menu.", section)
        self.assertIn("A sheet covers it (MenuSheet.tsx:30).", section)


TOKEN_WARNING = "Brand token unavailable: no read-only lookup resolves it"
NO_BARCODE = "The shared brand has a product with no barcode"
FOLLOW_UP = "not filed — the intake reported no capability follow-up for the read-back"
TICKET = "https://linear.app/faire/issue/DS-1"


class SeedingNotesTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.report = self.root / "report"
        self.report.mkdir()

    def card(self, seeding_status, run_row):
        plan = {
            "id": "s",
            "steps": STEPS,
            "checks": ["c"],
            "seeded_data_status": seeding_status,
        }
        return render_report.render_scenario(self.root, self.report, plan, run_row, 1)

    def test_a_created_seed_leaves_its_warnings_off_the_card(self):
        card = self.card(
            {
                "status": "created",
                "requester_status": "ready_with_warnings",
                "requirements": [
                    {"requirement": NO_BARCODE, "status": "deferred_to_execution"}
                ],
                "warnings": [TOKEN_WARNING],
                "capability_follow_up": FOLLOW_UP,
            },
            blocked_row("s", "The product already had barcode 123123"),
        )

        self.assertIn("The product already had barcode 123123", card)
        self.assertNotIn("Seeding warnings", card)
        self.assertNotIn(TOKEN_WARNING, card)
        self.assertNotIn("Left to the run to confirm", card)
        self.assertNotIn("Capability follow-up", card)

    def test_a_blocked_seed_keeps_its_warnings_in_the_block(self):
        card = self.card(
            {
                "status": "blocked",
                "reason": "ERROR: Failed to seed data",
                "requirements": [
                    {"requirement": NO_BARCODE, "status": "deferred_to_execution"}
                ],
                "warnings": [TOKEN_WARNING],
            },
            {},
        )

        self.assertIn("Blocked while seeding data", card)
        self.assertIn(TOKEN_WARNING, card)
        self.assertIn("Left to the run to confirm", card)

    def test_a_blocked_seed_links_its_capability_ticket(self):
        card = self.card(
            {
                "status": "blocked",
                "reason": "ERROR: Failed to seed data",
                "capability_follow_up": TICKET,
            },
            {},
        )

        self.assertIn("Blocked while seeding data", card)
        self.assertIn(f'<a href="{TICKET}"', card)
        self.assertNotIn("Seeding warnings", card)

    def test_a_clean_seed_adds_no_warnings(self):
        card = self.card(
            {
                "status": "created",
                "requirements": [{"requirement": NO_BARCODE, "status": "satisfied"}],
                "warnings": [],
                "capability_follow_up": None,
            },
            {"id": "s", "status": "passed", "checks": []},
        )

        self.assertNotIn("Seeding warnings", card)


def failed_row(*reviews, verdicts=("fail", "pass")):
    return {
        "id": "s",
        "status": "failed",
        "checks": [
            {"check": f"Check {n}", "verdict": v, "artifacts": []}
            for n, v in enumerate(verdicts, start=1)
        ],
        "failure_reviews": [
            {"check_id": check_id, "classification": kind, "reason": f"{kind} reason"}
            for check_id, kind in reviews
        ],
    }


class InvalidTestTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.report = self.root / "report"
        self.report.mkdir()

    def card(self, row):
        plan = {"id": "s", "title": "Brand page drawer", "steps": ["Open it"]}
        return render_report.render_scenario(self.root, self.report, plan, row, 1)

    def test_only_invalid_check_reviews_make_an_invalid_test(self):
        row = failed_row((1, "invalid_check"))
        self.assertEqual("invalid_test", render_report.report_status(row))
        self.assertEqual("failed", row["status"])
        card = self.card(row)
        self.assertIn(">Invalid test<", card)
        self.assertIn(render_report.INVALID_TEST_NOTE, card)
        self.assertIn("invalid_check reason", card)
        self.assertIn(">Failed<", card)  # the check keeps its raw verdict

    def test_anything_short_of_that_stays_failed(self):
        cases = {
            "no review": failed_row(),
            "real defect beside it": failed_row(
                (1, "invalid_check"), (2, "confirmed_defect"), verdicts=("fail", "fail")
            ),
            "a failed check without a review": failed_row(
                (1, "invalid_check"), verdicts=("fail", "fail")
            ),
            "unmapped check id": failed_row(("c1", "invalid_check")),
            "unknown classification": failed_row((1, "maybe_invalid")),
            "unconfirmed": failed_row((1, "unconfirmed")),
        }
        for name, row in cases.items():
            with self.subTest(name):
                self.assertEqual("failed", render_report.report_status(row))

    def test_a_mixed_row_shows_both_reviews_and_stays_failed(self):
        row = failed_row(
            (1, "invalid_check"), (2, "confirmed_defect"), verdicts=("fail", "fail")
        )
        card = self.card(row)
        self.assertNotIn(">Invalid test<", card)
        self.assertIn("Invalid check:</strong> invalid_check reason", card)
        self.assertIn("Confirmed defect:</strong> confirmed_defect reason", card)

    def test_other_statuses_pass_through(self):
        for status in ("passed", "inconclusive", "blocked"):
            self.assertEqual(status, render_report.report_status({"status": status}))
        self.assertEqual("blocked", render_report.report_status({}))

    def test_totals_count_an_invalid_test_apart_from_failures(self):
        totals = render_report.report_totals(
            [
                failed_row((1, "invalid_check")),
                failed_row((1, "confirmed_defect")),
                {"status": "passed"},
            ]
        )
        self.assertEqual(
            {
                "passed": 1,
                "failed": 1,
                "invalid_test": 1,
                "inconclusive": 0,
                "blocked": 0,
            },
            totals,
        )


class ExpectedResultTableTests(unittest.TestCase):
    STEPS = [
        {"step": "Open Orders", "expected_result": "The Orders list shows"},
        {"step": "Choose Retailer A", "expected_result": "Only Retailer A is listed"},
    ]

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.report = self.root / "report"
        self.report.mkdir()

    def card(self, run, steps=None, **plan):
        plan = {"id": "s", "title": "Scenario", "steps": steps or self.STEPS, **plan}
        return render_report.render_scenario(
            self.root, self.report, plan, {"id": "s", **run}, 1
        )

    def test_a_critique_frame_shows_under_its_check_with_no_label(self):
        frames = self.root / "critique" / "s"
        frames.mkdir(parents=True)
        (frames / "04_toast.frame.png").write_bytes(b"png")
        frame = "s3://b/r/resources/critique/s/04_toast.frame.png"

        card = self.card(
            {
                "status": "passed",
                "steps": [
                    {
                        "step_number": 1,
                        "expected_result": "The Orders list shows",
                        "verdict": "pass",
                    },
                    {
                        "step_number": 2,
                        "expected_result": "Only Retailer A is listed",
                        "verdict": "pass",
                        "artifacts": [frame],
                        "source": "critique",
                    },
                ],
            }
        )

        table = rows(card)
        self.assertIn("Screenshots (1)", table[1])
        self.assertIn("screenshots/s/04_toast.frame.png", table[1])
        self.assertNotIn("Proven by", card)
        self.assertTrue(
            (self.report / "screenshots" / "s" / "04_toast.frame.png").is_file()
        )

    def test_a_result_sits_on_its_step_with_a_verdict_and_no_evidence_text(self):
        card = self.card(
            {
                "status": "failed",
                "steps": [
                    {
                        "step_number": 1,
                        "expected_result": "The Orders list shows",
                        "verdict": "pass",
                        "evidence": "The tree lists three rows",
                    },
                    {
                        "step_number": 2,
                        "expected_result": "Only Retailer A is listed",
                        "verdict": "fail",
                    },
                ],
            }
        )

        table = rows(card)
        self.assertEqual(2, len(table))
        self.assertIn("Open Orders", table[0])
        self.assertIn("The Orders list shows", table[0])
        self.assertIn("Passed", table[0])
        self.assertIn("Failed", table[1])
        for label in ("#", "Step", "Expected result", "Verdict"):
            self.assertIn(f">{label}</th>", card)
        self.assertNotIn(">Action</th>", card)
        self.assertNotIn("Expected behavior", card)
        self.assertNotIn("How this was verified", card)
        self.assertNotIn("The tree lists three rows", card)
        self.assertIn("1 of 2 steps passed", card)

    def test_the_card_uses_the_steps_seed_rewrote(self):
        seeded = self.root / "seeded"
        seeded.mkdir()
        (seeded / "s_seeded_scenario.json").write_text(
            json.dumps(
                {
                    "scenario": {
                        "steps": [
                            {"step": "Sign in as the seeded brand"},
                            {
                                "step": "Open Orders",
                                "expected_result": "The Orders list shows",
                            },
                        ]
                    }
                }
            )
        )

        card = self.card(
            {
                "status": "passed",
                "steps": [
                    {
                        "step_number": 2,
                        "expected_result": "The Orders list shows",
                        "verdict": "pass",
                    }
                ],
            }
        )

        table = rows(card)
        self.assertEqual(2, len(table))
        self.assertIn("Sign in as the seeded brand", table[0])
        self.assertIn("—", table[0])
        self.assertIn("Open Orders", table[1])
        self.assertIn("Passed", table[1])
        self.assertNotIn("Choose Retailer A", card)

    def write_seeded(self, document):
        seeded = self.root / "seeded"
        seeded.mkdir(exist_ok=True)
        (seeded / "s_seeded_scenario.json").write_text(json.dumps(document))

    def test_a_seeded_file_with_a_bad_scenario_falls_back_to_the_plan_steps(self):
        for scenario in ("x", ["Open Orders"], None):
            with self.subTest(scenario=scenario):
                self.write_seeded({"scenario": scenario})

                card = self.card({"status": "passed", "steps": []})

                self.assertIn("Open Orders", card)

    def test_a_seeded_step_object_without_step_text_does_not_stop_the_render(self):
        self.write_seeded(
            {"scenario": {"steps": [{"expected_result": "Something shows"}]}}
        )

        card = self.card({"status": "passed", "steps": []})

        self.assertIn("Something shows", card)

    def test_a_run_row_with_old_checks_keeps_its_verdicts_on_object_steps(self):
        card = self.card(
            {
                "status": "failed",
                "checks": [
                    {"check": "The Orders list shows", "step": 1, "verdict": "pass"},
                    {"check": "Only Retailer A", "step": 2, "verdict": "fail"},
                ],
            }
        )

        table = rows(card)
        self.assertIn("Passed", table[0])
        self.assertIn("Failed", table[1])
        self.assertNotIn("Could not judge", card)

    def test_a_result_is_placed_by_step_number_and_never_by_step_text(self):
        card = self.card(
            {
                "status": "passed",
                "steps": [
                    {
                        "step_number": 1,
                        "expected_result": "By number",
                        "verdict": "pass",
                    },
                    {
                        "step": "Choose Retailer A",
                        "expected_result": "By text",
                        "verdict": "pass",
                    },
                ],
            }
        )

        table = rows(card)
        self.assertIn("By number", table[0])
        self.assertIn("By text", table[1])

    def test_a_run_with_no_results_shows_the_plan_results_as_not_judged(self):
        card = self.card({"status": "blocked"})

        self.assertIn("The Orders list shows", card)
        self.assertEqual(2, card.count("Could not judge"))

    def test_the_data_section_is_called_prerequisites(self):
        card = self.card(
            {"status": "passed", "steps": []}, data=["A brand with two orders"]
        )

        self.assertIn("<summary>Prerequisites</summary>", card)
        self.assertNotIn("Data used for this test", card)

    def test_the_starting_point_is_a_prerequisite_and_not_a_step(self):
        card = self.card(
            {"status": "passed", "steps": []},
            entry_state="Signed in on Bulk upload & export",
        )

        prerequisites, table = card.split('<details class="steps"', 1)
        self.assertIn("<summary>Prerequisites</summary>", prerequisites)
        self.assertIn(
            "Starting point: Signed in on Bulk upload &amp; export", prerequisites
        )
        self.assertNotIn("Bulk upload", table)
        self.assertNotIn(">Start<", table)
        self.assertIn("Open Orders", rows(card)[0])

    def test_a_plan_with_string_steps_keeps_its_table(self):
        card = render_report.render_scenario(
            self.root,
            self.report,
            {"id": "s", "title": "Scenario", "steps": ["Open Orders"], "data": ["A"]},
            {
                "id": "s",
                "status": "passed",
                "checks": [
                    {
                        "check": "Orders show",
                        "step": 1,
                        "verdict": "pass",
                        "evidence": "Three rows",
                    }
                ],
            },
            1,
        )

        self.assertIn("Expected behavior", card)
        self.assertIn("How this was verified", card)
        self.assertIn("1 of 1 checks passed", card)
        self.assertIn("Data used for this test", card)

    def test_a_plan_with_string_steps_keeps_its_start_row(self):
        card = render_report.render_scenario(
            self.root,
            self.report,
            {
                "id": "s",
                "title": "Scenario",
                "steps": ["Open Orders"],
                "data": ["A"],
                "entry_state": "Signed in, on Home",
            },
            {"id": "s", "status": "passed", "checks": []},
            1,
        )

        self.assertIn("Start", rows(card)[0])
        self.assertNotIn("Starting point:", card)


if __name__ == "__main__":
    unittest.main()
