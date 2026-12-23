#!/usr/bin/env python3
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = (
    Path(__file__).resolve().parents[1]
    / "skills"
    / "agentic-testing-test-case-generator"
    / "scripts"
    / "write_test_plan.py"
)


def step(text, expected, **extra):
    return {
        "step": text,
        "expected_result": expected,
        "step_evidence": "orders/List.tsx:30 renders the scrollable list",
        "expected_result_evidence": "orders/List.tsx:42 renders the payout",
        **extra,
    }


def scenario(**extra):
    return {
        "id": "orders_list_shows_payout",
        "category": "happy_path",
        "title": "The payout column is shown",
        "mutates": False,
        "data": ["A brand account that can sign into the app"],
        "setting_overrides": {},
        "entry_state": "Signed in on the orders list",
        "steps": [
            step(
                "Scroll to the right edge of the list",
                "A payout amount is shown on every order row",
            )
        ],
        **extra,
    }


# The outcomes an analysis of the brand Orders "Customer" filter records, one per
# observable outcome, as references/pr.md asks.
ORDERS_FILTER_CHANGES = (
    "Choosing a customer in the Customer filter lists only orders from that customer's retailer",
    "Choosing a customer empties the orders search box",
    "Choosing a customer keeps the other filters already applied",
    "Clear in the Customer filter lists every customer's orders again",
    "A search typed within 450 ms before choosing a customer is cancelled",
    "Clearing the customer within 450 ms of typing a search runs that search",
    "The Customer menu finds a customer by contact name",
)


def orders_filter_context():
    return {
        "timestamp": "2026-11-14T10:00:00Z",
        "pr_analysis": {
            "is_testable": True,
            "test_worthy_changes": [
                {"category": "business_logic", "description": change, "evidence": "x:1"}
                for change in ORDERS_FILTER_CHANGES
            ],
        },
    }


TIMING_BLOCK = (
    "Needs a search typed then a customer chosen within 450 ms; the platform's "
    "Timing does not establish that two actions can land that close"
)


def orders_coverage():
    timed = {"scenarios": ["search_race"]}
    return [
        {"change": ORDERS_FILTER_CHANGES[0], "scenarios": ["select_and_clear"]},
        {"change": ORDERS_FILTER_CHANGES[1], "scenarios": ["select_and_clear"]},
        {"change": ORDERS_FILTER_CHANGES[2], "scenarios": ["keeps_other_filters"]},
        {"change": ORDERS_FILTER_CHANGES[3], "scenarios": ["select_and_clear"]},
        {"change": ORDERS_FILTER_CHANGES[4], **timed},
        {"change": ORDERS_FILTER_CHANGES[5], **timed},
        {"change": ORDERS_FILTER_CHANGES[6], "scenarios": ["menu_contact_search"]},
    ]


def orders_scenarios():
    return (
        scenario(id="select_and_clear"),
        scenario(id="keeps_other_filters"),
        scenario(id="menu_contact_search", priority="P1"),
        scenario(id="search_race", blocked_reason=TIMING_BLOCK),
    )


def plan(*scenarios, **extra):
    return {
        "schema_version": 1,
        "pr_number": "123",
        "app": "brand-portal",
        "plan_summary": "summary",
        "discrepancies": [],
        "scenarios": list(scenarios),
        **extra,
    }


class PlanWriterTestCase(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "test_plan.json"

    def write(self, value):
        return subprocess.run(
            [sys.executable, str(SCRIPT), str(self.path)],
            input=json.dumps(value),
            capture_output=True,
            text=True,
        )


class WriteTestPlanTests(PlanWriterTestCase):
    def test_a_plan_without_the_optional_fields_is_written_and_stamped(self):
        result = self.write(plan(scenario()))

        self.assertEqual(0, result.returncode, result.stderr)
        written = json.loads(self.path.read_text())
        self.assertIn("generated_at", written)

    def test_a_web_scenario_may_carry_every_optional_field(self):
        result = self.write(
            plan(
                scenario(
                    app="retailer",
                    viewport="mobile",
                    viewport_dimensions="390x844",
                    locale="pl_PL",
                    country="MEX",
                    priority="P0",
                    entry_route="/brand/orders",
                )
            )
        )

        self.assertEqual(0, result.returncode, result.stderr)

    def test_the_apps_a_scenario_needs_are_written(self):
        result = self.write(
            plan(
                scenario(required_apps=["brand-portal", "visitor"]),
                scenario(
                    id="signup",
                    app="retailer",
                    required_apps=["visitor", "signup", "retailer"],
                ),
            )
        )

        self.assertEqual(0, result.returncode, result.stderr)
        written = json.loads(self.path.read_text())
        self.assertEqual(
            ["visitor", "signup", "retailer"], written["scenarios"][1]["required_apps"]
        )

    def test_required_apps_must_include_the_scenarios_own_app(self):
        result = self.write(
            plan(scenario(app="retailer", required_apps=["brand-portal"]))
        )

        self.assertNotEqual(0, result.returncode)
        self.assertIn("own app 'retailer'", result.stderr)
        self.assertFalse(self.path.exists())

    def test_a_scenario_may_list_the_test_spec_rows_it_covers(self):
        result = self.write(plan(scenario(spec_case_ids=["B1", "m2-test-spec:R14"])))

        self.assertEqual(0, result.returncode, result.stderr)

    def test_spec_case_ids_must_be_a_list_of_ids(self):
        for bad in ("B1", [], [""], [1], None):
            with self.subTest(bad=bad):
                result = self.write(plan(scenario(spec_case_ids=bad)))

                self.assertNotEqual(0, result.returncode)
                self.assertIn("spec_case_ids", result.stderr)

    def test_the_example_scenario_in_the_plan_skill_is_a_valid_plan(self):
        skill = SCRIPT.parents[1] / "SKILL.md"
        text = skill.read_text()
        block = text.split("Example scenario.", 1)[1].split("```json\n", 1)[1]
        example = json.loads(block.split("\n```", 1)[0])

        result = self.write(plan(example))

        self.assertEqual(0, result.returncode, result.stderr)
        written = json.loads(self.path.read_text())["scenarios"][0]
        self.assertEqual(3, len(written["steps"]))
        self.assertTrue(all(step["expected_result"] for step in written["steps"]))
        self.assertNotIn("checks", written)

    def test_each_step_holds_its_expected_result(self):
        steps = [
            step("Choose Export", "The overlay shows 'Downloaded!'"),
            step("Read the file", "Wholesale price is 250"),
        ]

        result = self.write(plan(scenario(steps=steps)))

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            steps, json.loads(self.path.read_text())["scenarios"][0]["steps"]
        )

    def test_steps_must_be_objects_with_a_step_and_an_expected_result(self):
        good = step("Open", "The list shows")
        for bad in (
            ["Open the list"],
            [good, "Read the price"],
            [],
            None,
            "Open the list",
            [{"step": "Open"}],
            [{"step": "Open", "expected_result": ""}],
            [{"step": "Open", "expected_result": "x"}],
            [step("Open", "x", extra="y")],
            [step("Open", "x", step_evidence="")],
            [step("Open", "x", expected_result_evidence=" ")],
            [step("Open", "x", step_evidence=None)],
            [{"step": 5, "expected_result": "x"}],
            [{"step": "Open", "result": "The list shows"}],
        ):
            with self.subTest(bad=bad):
                result = self.write(plan(scenario(steps=bad)))

                self.assertNotEqual(0, result.returncode)
                self.assertIn("{step, expected_result, step_evidence", result.stderr)
                self.assertNotIn("Traceback", result.stderr)
                self.assertFalse(self.path.exists())

    def test_a_scenario_without_steps_is_refused(self):
        bare = scenario()
        bare.pop("steps")

        result = self.write(plan(bare))

        self.assertNotEqual(0, result.returncode)
        self.assertIn("{step, expected_result, step_evidence", result.stderr)

    def test_a_blocked_scenario_may_have_no_steps(self):
        bare = scenario(blocked_reason="Needs a person: a second device")
        bare.pop("steps")

        result = self.write(plan(bare, scenario(id="other", steps=[])))

        self.assertNotEqual(0, result.returncode)
        self.assertNotIn(f"{bare['id']}:", result.stderr)
        self.assertIn("other: give every step", result.stderr)

    def test_checks_and_step_results_are_refused(self):
        for field, value in (
            ("checks", ["A payout amount is shown"]),
            ("step_results", [{"step": 1, "result": "The list opens"}]),
            ("checks", []),
        ):
            with self.subTest(field=field, value=value):
                result = self.write(plan(scenario(**{field: value})))

                self.assertNotEqual(0, result.returncode)
                self.assertIn(f"{field} is not a plan field", result.stderr)
                self.assertFalse(self.path.exists())

    def test_a_feature_plan_may_carry_a_subject_and_no_pr_number(self):
        feature = plan(scenario())
        feature.pop("pr_number", None)
        feature["subject"] = "feature-bulk-order-discounts"

        result = self.write(feature)

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertNotIn(
            "generation_duration_seconds", json.loads(self.path.read_text())
        )

    def test_bad_optional_values_are_refused_and_nothing_is_written(self):
        bad_values = (
            {"viewport": "phone"},
            {"viewport_dimensions": "390 by 844"},
            {"locale": "polish"},
            {"country": "Mexico"},
            {"country": "MX"},
            {"priority": "high"},
            {"app": None},
            {"required_apps": "retailer"},
            {"required_apps": []},
            {"required_apps": [None]},
            {"required_apps": [""]},
            {"required_apps": ["brand-portal", "brand-portal"]},
            {"required_apps": ["Brand Portal"]},
            {"required_apps": ["brand-portal; rm -rf ~"]},
            {"required_apps": ["brand-portal", "$(whoami)"]},
            {"required_apps": ["a,b"]},
            {"entry_route": "faire://www.faire.com/brand/orders"},
            {"entry_route": "/brand-order/:brandOrderToken/duties-refund"},
            {"entry_route": "/brand-order/<ORDER_TOKEN_1>"},
            {"entry_route": "brand/orders"},
            {"entry_route": '/x"; rm -rf ~ #'},
            {"entry_route": "/$(whoami)"},
            {"entry_route": "/`id`"},
            {"entry_route": "/a;b"},
            {"entry_route": "/a|b"},
            {"entry_route": "/orders?page=2"},
            {"entry_route": "/a?b=1&redirect=true"},
            {"entry_route": "//evil.example.com"},
            {"entry_route": "/../.."},
            {"entry_route": "/a/../b"},
            {"entry_route": "/a/./b"},
            {"entry_route": "/a//b"},
            {"entry_route": "/%2e%2e/x"},
            {"entry_route": "/.%2E/x"},
            {"entry_route": "/a/%2e%2e"},
            {"entry_route": "/a%2Fb"},
        )

        for extra in bad_values:
            with self.subTest(extra=extra):
                result = self.write(plan(scenario(**extra)))
                self.assertNotEqual(0, result.returncode)
                self.assertIn(next(iter(extra)), result.stderr)
                self.assertFalse(self.path.exists())


class StepEvidenceTests(PlanWriterTestCase):
    def test_a_step_missing_either_evidence_is_refused(self):
        for key in ("step_evidence", "expected_result_evidence"):
            for blocked in (False, True):
                with self.subTest(key=key, blocked=blocked):
                    bare = step("Open", "The list shows")
                    del bare[key]
                    extra = {"blocked_reason": TIMING_BLOCK} if blocked else {}
                    result = self.write(plan(scenario(steps=[bare], **extra)))
                    self.assertNotEqual(0, result.returncode)
                    self.assertIn("step_evidence", result.stderr)
                    self.assertFalse(self.path.exists())

    def test_any_source_format_is_accepted(self):
        for source in (
            "orders/List.tsx:42",
            "OrdersList.renderPayout",
            "research.md:18 says the payout column is new",
            "PR description: show the payout per order",
            "https://github.com/Faire/frontend/pull/1#issuecomment-2",
            "https://www.figma.com/design/abc/Orders?node-id=1-2",
            "https://faire.slack.com/archives/C1/p2",
            "https://www.notion.so/Orders-spec-3",
        ):
            with self.subTest(source=source):
                self.path.unlink(missing_ok=True)
                steps = [
                    step(
                        "Open",
                        "The list shows",
                        step_evidence=source,
                        expected_result_evidence=source,
                    )
                ]
                result = self.write(plan(scenario(steps=steps)))
                self.assertEqual(0, result.returncode, result.stderr)

    def test_a_scenario_level_check_evidence_is_refused(self):
        result = self.write(plan(scenario(check_evidence=["orders/List.tsx:42"])))

        self.assertNotEqual(0, result.returncode)
        self.assertIn("check_evidence is not a plan field", result.stderr)
        self.assertFalse(self.path.exists())


class CoverageTests(PlanWriterTestCase):
    def setUp(self):
        super().setUp()
        self.path.with_name("pr_context.json").write_text(
            json.dumps(orders_filter_context())
        )

    def assert_refused(self, value, *needles):
        result = self.write(value)
        self.assertNotEqual(0, result.returncode)
        for needle in needles:
            self.assertIn(needle, result.stderr)
        self.assertFalse(self.path.exists())

    def test_a_plan_that_accounts_for_every_outcome_is_written(self):
        result = self.write(plan(*orders_scenarios(), coverage=orders_coverage()))

        self.assertEqual(0, result.returncode, result.stderr)
        written = json.loads(self.path.read_text())
        self.assertEqual(7, len(written["coverage"]))
        self.assertIn("generation_duration_seconds", written)

    def test_a_plan_of_only_blocked_scenarios_is_written(self):
        blocked = scenario(id="all_blocked", blocked_reason=TIMING_BLOCK)
        coverage = [
            {"change": change, "scenarios": ["all_blocked"]}
            for change in ORDERS_FILTER_CHANGES
        ]

        result = self.write(plan(blocked, coverage=coverage))

        self.assertEqual(0, result.returncode, result.stderr)
        written = json.loads(self.path.read_text())
        self.assertEqual(TIMING_BLOCK, written["scenarios"][0]["blocked_reason"])

    def test_a_scenario_whose_data_block_is_removed_still_writes(self):
        data_block = (
            "Needs a retailer with an overdue invoice the seeder may not create"
        )
        coverage = [
            {"change": change, "scenarios": ["overdue_banner"]}
            for change in ORDERS_FILTER_CHANGES
        ]
        blocked = scenario(id="overdue_banner", blocked_reason=data_block)
        self.assertEqual(0, self.write(plan(blocked, coverage=coverage)).returncode)

        unblocked = {k: v for k, v in blocked.items() if k != "blocked_reason"}
        result = self.write(plan(unblocked, coverage=coverage))

        self.assertEqual(0, result.returncode, result.stderr)
        written = json.loads(self.path.read_text())
        self.assertNotIn("blocked_reason", written["scenarios"][0])
        self.assertEqual(
            {"overdue_banner"},
            {name for entry in written["coverage"] for name in entry["scenarios"]},
        )

    def test_a_deferred_list_or_deferred_coverage_is_refused(self):
        self.assert_refused(
            plan(
                *orders_scenarios(),
                coverage=orders_coverage(),
                deferred_scenarios=[TIMING_BLOCK],
            ),
            "deferred_scenarios is not a state",
        )
        coverage = orders_coverage()
        coverage[4] = {"change": ORDERS_FILTER_CHANGES[4], "deferred": TIMING_BLOCK}
        self.assert_refused(
            plan(*orders_scenarios(), coverage=coverage),
            "deferred is not a state",
        )

    def test_a_blank_blocked_reason_is_refused(self):
        scenarios = list(orders_scenarios())
        scenarios[3] = scenario(id="search_race", blocked_reason=" ")

        self.assert_refused(
            plan(*scenarios, coverage=orders_coverage()),
            "search_race: blocked_reason must say why",
        )

    def test_a_change_copied_with_other_line_breaks_still_matches(self):
        coverage = orders_coverage()
        coverage[0]["change"] = coverage[0]["change"].replace(" only ", "\n  only ")

        result = self.write(plan(*orders_scenarios(), coverage=coverage))

        self.assertEqual(0, result.returncode, result.stderr)

    def test_a_plan_without_coverage_is_refused_when_the_analysis_lists_changes(self):
        self.assert_refused(plan(*orders_scenarios()), "coverage must list")

    def test_an_outcome_left_out_is_refused_by_name(self):
        coverage = [
            entry
            for entry in orders_coverage()
            if entry["change"] != ORDERS_FILTER_CHANGES[4]
        ]

        self.assert_refused(
            plan(*orders_scenarios(), coverage=coverage),
            "no entry for test_worthy_changes",
            "450 ms before choosing",
        )

    def test_a_scenario_that_covers_no_change_is_refused_as_padding(self):
        crm_flow = scenario(
            id="customers_page_lists_linked_retailers",
            entry_state="Signed in on the Customers page",
        )

        self.assert_refused(
            plan(*orders_scenarios(), crm_flow, coverage=orders_coverage()),
            "customers_page_lists_linked_retailers: covers no change",
        )

    def test_a_scenario_without_an_id_is_refused(self):
        nameless = scenario()
        del nameless["id"]

        self.assert_refused(
            plan(*orders_scenarios(), nameless, coverage=orders_coverage()),
            "must have a non-empty string id",
        )

    def test_two_scenarios_sharing_an_id_are_refused(self):
        twin = scenario(id="select_and_clear", title="A second scenario")

        self.assert_refused(
            plan(*orders_scenarios(), twin, coverage=orders_coverage()),
            "select_and_clear: more than one scenario has this id",
        )

    def test_a_change_the_analysis_did_not_record_is_refused(self):
        coverage = orders_coverage() + [
            {
                "change": "The Customer pill shows the retailer's logo",
                "scenarios": ["select_and_clear"],
            }
        ]

        self.assert_refused(
            plan(*orders_scenarios(), coverage=coverage),
            "is not a test_worthy_changes description",
        )

    def test_bad_entries_are_refused(self):
        cases = (
            ({}, "scenarios must list scenario ids"),
            ({"scenarios": []}, "scenarios must list scenario ids"),
            (
                {"scenarios": ["no_such_scenario"]},
                "'no_such_scenario' is not in the plan",
            ),
        )
        for fields, needle in cases:
            with self.subTest(fields=fields):
                coverage = orders_coverage()
                coverage[6] = {"change": ORDERS_FILTER_CHANGES[6], **fields}
                self.assert_refused(
                    plan(*orders_scenarios(), coverage=coverage), needle
                )

    def test_a_change_listed_twice_is_refused(self):
        coverage = orders_coverage() + [orders_coverage()[0]]

        self.assert_refused(
            plan(*orders_scenarios(), coverage=coverage), "more than one entry"
        )


class ScenarioPatchTests(PlanWriterTestCase):
    def test_usage_names_the_critique_verdict_flow(self):
        text = SCRIPT.read_text()
        self.assertIn("--scenario-patch <dir>/revised_scenario.json", text)
        self.assertIn("critique/<id>_<mode>_critique_verdict.json", text)
        self.assertNotIn("plan_v2", text)

    def setUp(self):
        super().setUp()
        self.path = self.path.with_name("revised_scenario.json")
        self.path.with_name("test_plan.json").write_text(
            json.dumps({"app": "brand-portal"})
        )

    def patch(self, value, *flags):
        return subprocess.run(
            [sys.executable, str(SCRIPT), "--scenario-patch", str(self.path), *flags],
            input=json.dumps(value),
            capture_output=True,
            text=True,
        )

    def test_a_valid_patch_is_written_bare_without_coverage(self):
        result = self.patch({"scenario": scenario()})

        self.assertEqual(0, result.returncode, result.stderr)
        written = json.loads(self.path.read_text())
        self.assertEqual("orders_list_shows_payout", written["id"])
        self.assertNotIn("generated_at", written)
        self.assertEqual(0o644, self.path.stat().st_mode & 0o777)

    def test_a_bare_scenario_object_is_accepted(self):
        self.assertEqual(0, self.patch(scenario()).returncode)

    def test_invalid_scenario_fields_are_refused(self):
        cases = (
            ({"required_apps": ["brand-portal; id"]}, "required_apps"),
            ({"app": "retailer", "required_apps": ["visitor"]}, "own app"),
            ({"blocked_reason": " "}, "blocked_reason must say why"),
            ({"check_evidence": ["a"]}, "check_evidence is not a plan field"),
            (
                {"steps": [step("Open", "The list shows", step_evidence="")]},
                "step_evidence",
            ),
            ({"priority": "high"}, "priority"),
        )
        for extra, needle in cases:
            with self.subTest(extra=extra):
                result = self.patch(scenario(**extra))
                self.assertNotEqual(0, result.returncode)
                self.assertIn(needle, result.stderr)
                self.assertFalse(self.path.exists())

    def test_a_patch_without_an_id_is_refused(self):
        nameless = scenario()
        del nameless["id"]

        result = self.patch(nameless)

        self.assertNotEqual(0, result.returncode)
        self.assertIn("non-empty string id", result.stderr)

    def test_the_plan_app_comes_from_the_sibling_test_plan(self):
        self.path.with_name("test_plan.json").write_text(
            json.dumps({"app": "retailer"})
        )

        result = self.patch(scenario(required_apps=["brand-portal"]))

        self.assertNotEqual(0, result.returncode)
        self.assertIn("own app 'retailer'", result.stderr)

    def test_the_draft_plan_gives_the_app_when_the_final_plan_is_missing(self):
        folder = self.path.parent
        (folder / "test_plan.json").unlink()
        (folder / "draft_test_plan.json").write_text(json.dumps({"app": "retailer"}))

        result = self.patch(scenario(required_apps=["brand-portal"]))

        self.assertNotEqual(0, result.returncode)
        self.assertIn("own app 'retailer'", result.stderr)

    def test_an_unknown_plan_app_is_refused_unless_the_scenario_names_its_app(self):
        folder = self.path.parent
        (folder / "test_plan.json").write_text("not json")

        result = self.patch(scenario(required_apps=["brand-portal"]))
        self.assertNotEqual(0, result.returncode)
        self.assertIn("cannot tell the scenario's app", result.stderr)
        self.assertFalse(self.path.exists())

        own = self.patch(scenario(app="brand-portal", required_apps=["brand-portal"]))
        self.assertEqual(0, own.returncode, own.stderr)

    def test_seeded_steps_take_seeds_shape(self):
        steps = [
            {"step": "Log in as brand@faire.com with password pw"},
            {"step": "Open the orders list", "expected_result": "The list shows"},
        ]

        result = self.patch(scenario(steps=steps), "--seeded-steps")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(steps, json.loads(self.path.read_text())["steps"])

    def test_seeded_steps_refuse_evidence_keys_and_blank_fields(self):
        for bad in (
            [step("Open", "The list shows")],
            [{"step": "Open", "step_evidence": "List.tsx:1"}],
            [{"step": ""}],
            [{"expected_result": "The list shows"}],
            [{"step": "Open", "expected_result": " "}],
            ["Open"],
        ):
            with self.subTest(bad=bad):
                result = self.patch(scenario(steps=bad), "--seeded-steps")
                self.assertNotEqual(0, result.returncode)
                self.assertIn("seeded step", result.stderr)
                self.assertFalse(self.path.exists())

    def test_a_patch_without_the_flag_needs_the_evidence_keys(self):
        result = self.patch(scenario(steps=[{"step": "Open", "expected_result": "x"}]))

        self.assertNotEqual(0, result.returncode)
        self.assertIn("step_evidence", result.stderr)

    def test_malformed_scenario_patch_invocations_are_refused(self):
        folder = self.path.parent
        cases = (
            ["--scenario-patch"],
            ["--scenario-patch", str(self.path), "extra"],
            [str(self.path), "--scenario-patch"],
            ["--scenario-patch", "--scenario-patch"],
            ["--seeded-steps", "--scenario-patch", str(self.path)],
            ["--scenario-patch", str(self.path), "--seeded-steps", "--seeded-steps"],
        )
        for args in cases:
            with self.subTest(args=args):
                result = subprocess.run(
                    [sys.executable, str(SCRIPT), *args],
                    input=json.dumps(scenario()),
                    capture_output=True,
                    text=True,
                    cwd=folder,
                )
                self.assertNotEqual(0, result.returncode)
                self.assertIn("usage:", result.stderr)
                self.assertEqual(
                    ["test_plan.json"], sorted(p.name for p in folder.iterdir())
                )


class OutOfScopeTests(PlanWriterTestCase):
    def setUp(self):
        super().setUp()
        self.path.with_name("pr_context.json").write_text(
            json.dumps(orders_filter_context())
        )

    def assert_refused(self, value, *needles):
        result = self.write(value)
        self.assertNotEqual(0, result.returncode)
        for needle in needles:
            self.assertIn(needle, result.stderr)
        self.assertFalse(self.path.exists())

    def untested(
        self,
        *changes,
        kind="not_in_diff",
        reason="Only touches files outside the PR diff",
    ):
        return [
            {"change": change, "kind": kind, "reason": reason} for change in changes
        ]

    def test_dropping_one_untested_change_keeps_the_rest_covered(self):
        scenarios = [s for s in orders_scenarios() if s["id"] != "menu_contact_search"]
        coverage = [
            e for e in orders_coverage() if e["change"] != ORDERS_FILTER_CHANGES[6]
        ]

        result = self.write(
            plan(
                *scenarios,
                coverage=coverage,
                untested_changes=self.untested(ORDERS_FILTER_CHANGES[6]),
            )
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertNotIn("PLAN_SKIPPED", result.stdout)

    def test_every_change_untested_with_no_scenarios_signals_skipped(self):
        result = self.write(
            plan(untested_changes=self.untested(*ORDERS_FILTER_CHANGES))
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("PLAN_SKIPPED no testable changes", result.stdout)
        self.assertEqual([], json.loads(self.path.read_text())["scenarios"])

    def test_no_scenarios_is_refused_unless_every_change_is_removed(self):
        self.assert_refused(
            plan(untested_changes=self.untested(*ORDERS_FILTER_CHANGES[:6])),
            "scenarios may be empty only when",
        )
        self.assert_refused(plan(), "scenarios may be empty only when")

    def test_no_scenarios_is_refused_without_analysed_changes(self):
        context = self.path.with_name("pr_context.json")
        entries = self.untested("A change nobody analysed")
        for text in (None, json.dumps({"pr_analysis": {"test_worthy_changes": []}})):
            with self.subTest(context=text):
                if text is None:
                    context.unlink(missing_ok=True)
                else:
                    context.write_text(text)
                result = self.write(plan(untested_changes=entries))
                self.assertNotEqual(0, result.returncode)
                self.assertIn("scenarios may be empty only when", result.stderr)
                self.assertNotIn("PLAN_SKIPPED", result.stdout)
                self.assertFalse(self.path.exists())

    def test_each_kind_is_accepted_and_any_other_kind_is_refused(self):
        for kind in ("not_in_diff", "not_observable"):
            with self.subTest(kind=kind):
                self.path.unlink(missing_ok=True)
                entries = self.untested(*ORDERS_FILTER_CHANGES, kind=kind)
                result = self.write(plan(untested_changes=entries))
                self.assertEqual(0, result.returncode, result.stderr)
        for kind in (None, "out_of_scope", "unit_or_api"):
            with self.subTest(kind=kind):
                self.path.unlink(missing_ok=True)
                entries = self.untested(*ORDERS_FILTER_CHANGES, kind=kind)
                self.assert_refused(
                    plan(untested_changes=entries),
                    "kind must be one of not_in_diff, not_observable",
                )

    def test_a_non_list_value_is_refused_without_a_traceback(self):
        for value in (5, True, "x"):
            with self.subTest(value=value):
                result = self.write(plan(untested_changes=value))
                self.assertNotEqual(0, result.returncode)
                self.assertIn("must be a list", result.stderr)
                self.assertNotIn("Traceback", result.stderr)

    def test_an_empty_or_missing_reason_is_refused(self):
        for reason in ("", "  ", None):
            with self.subTest(reason=reason):
                entries = self.untested(*ORDERS_FILTER_CHANGES, reason=reason)
                self.assert_refused(
                    plan(untested_changes=entries), "reason must say why"
                )

    def test_a_change_in_both_coverage_and_untested_changes_is_refused(self):
        self.assert_refused(
            plan(
                *orders_scenarios(),
                coverage=orders_coverage(),
                untested_changes=self.untested(ORDERS_FILTER_CHANGES[6]),
            ),
            "also in untested_changes",
        )

    def test_duplicate_or_unknown_untested_changes_are_refused(self):
        self.assert_refused(
            plan(untested_changes=self.untested(*ORDERS_FILTER_CHANGES) * 2),
            "more than one entry",
        )
        self.assert_refused(
            plan(untested_changes=self.untested("Not an analysed change")),
            "is not a test_worthy_changes description",
        )


if __name__ == "__main__":
    unittest.main()
