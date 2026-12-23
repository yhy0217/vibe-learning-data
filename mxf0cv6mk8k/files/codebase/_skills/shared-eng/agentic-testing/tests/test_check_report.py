#!/usr/bin/env python3
import importlib.util
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "check_report.py"
SPEC = importlib.util.spec_from_file_location("check_report", SCRIPT)
check_report = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(check_report)
RENDER_SCRIPT = SCRIPT.parent / "render_report.py"
RENDER_SPEC = importlib.util.spec_from_file_location("render_report", RENDER_SCRIPT)
render_report = importlib.util.module_from_spec(RENDER_SPEC)
RENDER_SPEC.loader.exec_module(render_report)


class CheckReportTests(unittest.TestCase):
    def test_a_row_reads_its_steps_or_its_old_checks(self):
        results = [{"verdict": "fail"}]
        checks = [{"verdict": "pass"}]

        self.assertEqual(results, check_report.judged_rows({"steps": results}))
        self.assertEqual(checks, check_report.judged_rows({"checks": checks}))
        self.assertEqual(
            results, check_report.judged_rows({"steps": results, "checks": checks})
        )
        self.assertEqual([], check_report.judged_rows({}))

    def write_report(self, root, artifact=None):
        report = root / "report"
        report.mkdir()
        (report / "execution-report.html").write_text("<html></html>")
        check = {
            "verdict": "fail",
            "artifacts": [artifact] if artifact else [],
        }
        (root / "test_run.json").write_text(
            json.dumps(
                {
                    "scenarios": [
                        {
                            "id": "scenario-a",
                            "checks": [check],
                        }
                    ]
                }
            )
        )

    def test_missing_evidence_returns_nonzero_and_names_the_copy(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_report(root, "frame.png")
            output = StringIO()
            with redirect_stdout(output):
                status = check_report.main([str(root)])

        self.assertEqual(1, status)
        self.assertIn("MISSING scenario-a: frame.png", output.getvalue())

    def test_unrendered_report_fails_without_a_traceback(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_report(root)
            (root / "report" / "execution-report.html").unlink()
            output = StringIO()
            with redirect_stdout(output):
                status = check_report.main([str(root)])

        self.assertEqual(1, status)
        self.assertIn("missing report/execution-report.html", output.getvalue())

    def test_report_shows_the_device_model_when_the_run_records_one(self):
        info = render_report.render_run_info(
            {"device": {"model": "iPhone 17 Pro (iOS 26.5)", "app_id": "com.example"}}
        )

        self.assertIn("<td>Device</td><td><code>iPhone 17 Pro (iOS 26.5)", info)

    def test_each_card_shows_its_viewport_and_the_device_model_that_ran_it(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            card = render_report.render_scenario(
                root,
                root / "report",
                {"id": "layout-tablet", "viewport": "tablet"},
                {
                    "id": "layout-tablet",
                    "status": "passed",
                    "device": {"model": "iPad Pro 13-inch (M5)", "viewport": "tablet"},
                },
                1,
            )

        self.assertIn(
            "Viewport <code>tablet</code> · Device <code>iPad Pro 13-inch (M5)</code>",
            card,
        )

    def test_a_card_shows_the_planned_viewport_when_execute_recorded_no_device(self):
        line = render_report.render_ran_on(
            {"viewport": "mobile", "viewport_dimensions": "390x844"}, {}
        )

        self.assertEqual(
            '<p class="ran-in">Viewport <code>mobile</code> <code>390x844</code></p>',
            line,
        )

    def test_a_card_with_no_viewport_or_model_adds_no_line(self):
        self.assertEqual("", render_report.render_ran_on({}, {"device": {}}))

    def test_a_feature_report_is_headed_by_its_subject_not_a_pull_request(self):
        plan = {"subject": "feature-quick-reorder"}

        header = render_report.render_header({}, plan, {})

        self.assertIn("<h1>Feature quick-reorder</h1>", header)
        self.assertNotIn("Pull request", header)
        self.assertEqual(
            "feature quick-reorder", render_report.report_subject(plan, {})
        )

    def test_a_pr_report_keeps_its_pull_request_heading(self):
        header = render_report.render_header(
            {"pr_number": "7", "pr_url": "https://github.com/Faire/frontend/pull/7"},
            {"pr_number": "7"},
            {},
        )

        self.assertIn(">Pull request 7</a></h1>", header)
        self.assertEqual(
            "pull request 7", render_report.report_subject({"pr_number": "7"}, {})
        )

    def test_header_lists_untested_changes_under_the_heading_for_their_kind(self):
        plan = {
            "untested_changes": [
                {
                    "change": "Spinner shows for 500 ms",
                    "kind": "not_observable",
                    "reason": "A duration no saved evidence shows",
                },
                {
                    "change": "Docs typo fix",
                    "kind": "not_in_diff",
                    "reason": "Only touches README.md",
                },
                {"change": "Unknown kind", "kind": "other", "reason": "x"},
            ]
        }

        header = render_report.render_header({}, plan, {})

        not_in_diff = header.split("<strong>Not changed by this PR</strong>", 1)[1]
        untestable = header.split("<strong>Untestable from the UI</strong>", 1)[1]
        self.assertIn("<li>Docs typo fix", not_in_diff.split("</div>", 1)[0])
        self.assertIn("<li>Spinner shows for 500 ms", untestable.split("</div>", 1)[0])
        self.assertIn("Only touches README.md", header)
        self.assertNotIn("Unknown kind", header)
        empty = render_report.render_header({}, {}, {})
        self.assertNotIn("Not changed by this PR", empty)
        self.assertNotIn("Untestable from the UI", empty)

    def test_complete_report_returns_zero(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_report(root, "frame.png")
            evidence = root / "report" / "screenshots" / "scenario-a"
            evidence.mkdir(parents=True)
            (evidence / "frame.png").write_bytes(b"image")
            output = StringIO()
            with redirect_stdout(output):
                status = check_report.main([str(root)])

        self.assertEqual(0, status)
        self.assertIn("OK", output.getvalue())
        self.assertNotIn("MISSING", output.getvalue())

    def test_a_critique_frame_counts_as_copied(self):
        frame = "s3://b/r/resources/critique/scenario-a/04_toast.frame.png"
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_report(root, frame)
            frames = root / "critique" / "scenario-a"
            frames.mkdir(parents=True)
            (frames / "04_toast.frame.png").write_bytes(b"png")
            render_report.render_scenario(
                root,
                root / "report",
                {"id": "scenario-a"},
                {
                    "id": "scenario-a",
                    "status": "passed",
                    "steps": [
                        {
                            "step_number": 1,
                            "expected_result": "A Saved toast appears after Save",
                            "verdict": "pass",
                            "evidence": "The frame at t=3.5s shows the toast.",
                            "artifacts": [frame],
                            "source": "critique",
                        }
                    ],
                },
                1,
            )
            output = StringIO()
            with redirect_stdout(output):
                status = check_report.main([str(root)])

        self.assertEqual(0, status)
        self.assertNotIn("MISSING", output.getvalue())

    def write_v3(self, root, status="passed", metric_status="passed"):
        self.write_report(root)
        (root / "test_plan.json").write_text(
            json.dumps({"scenarios": [{"id": "scenario-a"}]})
        )
        row = {
            "id": "scenario-a",
            "status": status,
            "checks": [{"verdict": "pass"}],
        }
        if status == "inconclusive":
            row["checks"][0]["verdict"] = "inconclusive"
            row["message"] = "fixture: state unavailable"
        (root / "test_run.json").write_text(json.dumps({"scenarios": [row]}))
        metrics = root / "metrics"
        metrics.mkdir()
        (metrics / "metrics.json").write_text(
            json.dumps(
                {
                    "events": [
                        {
                            "metric": "agentic_testing.scenario.completed",
                            "run_id": "run-1",
                            "scenario_id": "scenario-a",
                            "status": metric_status,
                        }
                    ]
                }
            )
        )

    def test_v3_accepts_matching_rows_metrics_and_comment(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_v3(root, status="inconclusive", metric_status="failed")
            status = check_report.main(
                [
                    str(root),
                    "--run-id",
                    "run-1",
                    "--metrics-dir",
                    str(root / "metrics"),
                ]
            )
            comment = root / "comment.md"
            comment.write_text(
                "**Agentic testing** · [Report](https://example.test/results/execution-report.html) · `0123abc`\n"
                "0 passed · 0 failed · 1 inconclusive · 0 blocked\n"
                "\n"
                "- ⚠️ [Inconclusive] Scenario-a — fixture: state unavailable\n"
            )
            comment_status = check_report.main(
                [
                    str(root),
                    "--comment",
                    str(comment),
                    "--report-url",
                    "https://example.test/results/execution-report.html",
                    "--sha",
                    "0123abc",
                ]
            )

        self.assertEqual(0, status)
        self.assertEqual(0, comment_status)

    def test_v3_accepts_reconciled_rows_with_critique_fields(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_scenario(
                root,
                {
                    "status": "inconclusive",
                    "reason": "inconclusive",
                    "message": "Relabeled: capture was too late",
                    "steps": [{"step_number": 1, "verdict": "inconclusive"}],
                    "revised_result": {"status": "inconclusive"},
                    "critique_decisions": {"seed": "none", "execute": "relabel"},
                    "observations": "The cart showed one item.\n\nCritique: capture was too late",
                },
                {"run_id": "run-1", "scenario_id": "scenario-a"},
            )
            status, report = self.run_v3(root)

        self.assertEqual(0, status)
        self.assertEqual([], report.get("problems"))

    def write_scenario(self, root, row, completion):
        self.write_report(root)
        (root / "test_plan.json").write_text(
            json.dumps({"scenarios": [{"id": "scenario-a"}]})
        )
        (root / "test_run.json").write_text(
            json.dumps({"scenarios": [{"id": "scenario-a", **row}]})
        )
        metrics = root / "metrics" / "execute"
        metrics.mkdir(parents=True)
        (metrics / "metrics.json").write_text(
            json.dumps(
                {
                    "events": [
                        {"metric": "agentic_testing.scenario.completed", **completion}
                    ]
                }
            )
        )

    def run_v3(self, root):
        output = StringIO()
        with redirect_stdout(output):
            status = check_report.main(
                [str(root), "--run-id", "run-1", "--metrics-dir", str(root / "metrics")]
            )
        return status, json.loads(output.getvalue())

    @staticmethod
    def lifecycle_event(status, reason=None, message=None, blocked_by=None):
        """A completion as `faire metrics lifecycle` writes it."""
        attributes = {"commit_sha": "0123abc"}
        tags = {"run_id": "run-1", "scenario_id": "scenario-a", "status": status}
        if reason:
            attributes["reason"] = reason
            tags["reason"] = reason
        if blocked_by:
            tags["blocked_by"] = blocked_by
        if message:
            attributes["message"] = message
        return {"attributes": attributes, "tags": tags}

    def v3_warnings(self, row, completion):
        """The warnings of a clean `--run-id` check of one row and its metric."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_scenario(root, row, completion)
            status, result = self.run_v3(root)
        self.assertEqual(0, status)
        return result["warnings"]

    def test_a_metric_that_carries_its_reason_has_no_warnings(self):
        text = "Edit on Shipping details is disabled"
        for name, row, completion in (
            (
                "blocked",
                {
                    "status": "blocked",
                    "message": text,
                    "blocked_by": "scenario",
                    "reason": "missing_localization",
                    "checks": [{"verdict": "blocked"}],
                },
                self.lifecycle_event(
                    "blocked", "missing_localization", text, "scenario"
                ),
            ),
            (
                "failed",
                {"status": "failed", "checks": [{"verdict": "fail"}]},
                self.lifecycle_event("failed", "criteria_not_met", text),
            ),
            (
                "inconclusive",
                {
                    "status": "inconclusive",
                    "message": text,
                    "checks": [{"verdict": "inconclusive"}],
                },
                self.lifecycle_event("inconclusive", "inconclusive", text),
            ),
            (
                "timed out, whatever its category",
                {
                    "status": "blocked",
                    "blocked_by": "infra",
                    "reason": "timeout",
                    "message": text,
                    "checks": [],
                },
                self.lifecycle_event("timed_out", "timeout", text),
            ),
            (
                "passed",
                {"status": "passed", "checks": [{"verdict": "pass"}]},
                self.lifecycle_event("passed"),
            ),
        ):
            with self.subTest(name):
                self.assertEqual([], self.v3_warnings(row, completion))

    def test_a_timed_out_row_is_not_a_blocked_without_a_pair_warning(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_scenario(
                root,
                {
                    "status": "blocked",
                    "blocked_by": "infra",
                    "reason": "timeout",
                    "message": "Execute timed out after 20 minutes",
                    "checks": [{"verdict": "blocked"}],
                },
                self.lifecycle_event("timed_out", "timeout", "timed out"),
            )
            output = StringIO()

            with redirect_stdout(output):
                status = check_report.main([str(root), "--run-id", "run-1"])

        self.assertEqual(0, status)
        self.assertEqual([], json.loads(output.getvalue())["warnings"])

    def test_without_a_metrics_dir_there_is_no_missing_metric_warning(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_scenario(
                root,
                {"status": "passed", "checks": [{"verdict": "pass"}]},
                self.lifecycle_event("passed"),
            )
            output = StringIO()

            with redirect_stdout(output):
                status = check_report.main([str(root), "--run-id", "run-1"])

        self.assertEqual(0, status)
        self.assertEqual([], json.loads(output.getvalue())["warnings"])

    def test_a_metric_without_the_reason_is_a_warning_not_a_failure(self):
        row = {
            "status": "blocked",
            "message": "Data seeding was blocked because the API returned 500.",
            "blocked_by": "data_seeder",
            "reason": "seed_failed",
            "checks": [],
        }
        completion = {
            "run_id": "run-1",
            "scenario_id": "scenario-a",
            "status": "blocked",
        }

        self.assertEqual(
            [
                "scenario-a: scenario metric reason is not seed_failed",
                "scenario-a: scenario metric blocked_by is not data_seeder",
                "scenario-a: scenario metric has no message",
            ],
            self.v3_warnings(row, completion),
        )

    def test_a_blocked_row_without_a_valid_pair_is_a_warning(self):
        for blocked_by, cause in (
            (None, None),
            ("infra", None),
            ("infra", "environment"),
            ("infra", "seed_failed"),
            ("seeder", "seed_failed"),
            ("", ""),
        ):
            row = {
                "status": "blocked",
                "message": "Device was unusable",
                "blocked_by": blocked_by,
                "reason": cause,
                "checks": [],
            }
            with self.subTest(blocked_by=blocked_by, cause=cause):
                self.assertEqual(
                    ["scenario-a: blocked without a valid blocked_by and reason"],
                    self.v3_warnings(
                        row, self.lifecycle_event("blocked", "environment", "unusable")
                    ),
                )

    def test_each_unsuccessful_status_maps_to_a_bounded_pair(self):
        def row(blocked_by, reason):
            return {"status": "blocked", "blocked_by": blocked_by, "reason": reason}

        for scenario, expected in (
            (row("data_seeder", "data_incorrect"), ("data_seeder", "data_incorrect")),
            (
                row("data_seeder", "missing_capability"),
                ("data_seeder", "missing_capability"),
            ),
            (row("infra", "startup"), ("infra", "startup")),
            (row("scenario", "unreachable"), ("scenario", "unreachable")),
            (row("scenario", "out_of_reach"), (None, None)),
            (row("scenario", "entry_unreachable"), (None, None)),
            (row("infra", "timeout"), (None, "timeout")),
            ({"status": "blocked"}, (None, None)),
            (row("infra", "environment"), (None, None)),
            (row("data_seeder", "setup"), (None, None)),
            (row(["infra"], "setup"), (None, None)),
            (row({"infra": 1}, "setup"), (None, None)),
            ({"status": "inconclusive"}, (None, "inconclusive")),
            ({"status": "failed"}, (None, "criteria_not_met")),
            ({"status": "passed"}, (None, None)),
        ):
            with self.subTest(row=scenario):
                self.assertEqual(expected, check_report.scenario_tags(scenario))

    def test_a_timeout_row_is_a_timed_out_metric_status(self):
        timeout = {"status": "blocked", "blocked_by": "infra", "reason": "timeout"}
        blocked = {"status": "blocked", "blocked_by": "infra", "reason": "startup"}

        self.assertEqual("timed_out", check_report.metric_status(timeout))
        self.assertEqual("blocked", check_report.metric_status(blocked))
        self.assertEqual("failed", check_report.metric_status({"status": "failed"}))

    def test_every_blocked_reason_is_defined_in_the_verdict_contract(self):
        verdicts = (
            Path(__file__).resolve().parents[1] / "references" / "verdict-semantics.md"
        ).read_text()
        for blocked_by, causes in check_report.BLOCKED_REASONS.items():
            self.assertRegex(blocked_by, r"^[a-z][a-z0-9_]{0,39}$")
            self.assertIn(f"`{blocked_by}`", verdicts)
            for cause in causes:
                with self.subTest(blocked_by=blocked_by, cause=cause):
                    self.assertRegex(cause, r"^[a-z][a-z0-9_]{0,39}$")
                    self.assertIn(f"`{cause}`", verdicts)
        for reason in ("criteria_not_met", "inconclusive", "timeout"):
            with self.subTest(reason=reason):
                self.assertIn(f"`{reason}`", verdicts)

    def test_comment_names_each_scenario_status_after_its_emoji(self):
        plan = {
            "scenarios": [
                {"id": "a", "title": "Quantity field replaces the stepper"},
                {"id": "b", "title": "ATC button shows the MOQ"},
                {"id": "c", "title": "Out of stock product shows a badge"},
                {"id": "d", "title": "Draft shipment can be submitted"},
                {"id": "e_untitled_scenario"},
            ]
        }
        run = {
            "scenarios": [
                {"id": "a", "status": "passed"},
                {
                    "id": "b",
                    "status": "failed",
                    "failure_reviews": [
                        {
                            "classification": "confirmed_defect",
                            "check_id": "c1",
                            "reason": "broke",
                        }
                    ],
                },
                {
                    "id": "c",
                    "status": "inconclusive",
                    "message": "no state",
                },
                {"id": "d", "status": "blocked"},
            ]
        }

        comment = check_report.render_comment.render(
            plan, run, "https://example.test/r.html", "0123abc"
        )

        self.assertEqual(
            [
                "- ✅ [Passed] Quantity field replaces the stepper",
                "- ❌ [Failed] Add to cart button shows the minimum order quantity",
                "  - Confirmed defect, check c1: broke",
                "- ⚠️ [Inconclusive] Out of stock product shows a badge — no state",
                "- 🚫 [Blocked] Draft shipment can be submitted",
                "- 🚫 [Blocked] E untitled scenario",
            ],
            comment.splitlines()[3:],
        )

    def test_a_plan_blocked_scenario_passes_the_check_and_shows_its_reason(self):
        reason = "Needs two actions within 450 ms; Timing does not establish that"
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.write_v3(root)
            plan = {
                "scenarios": [
                    {"id": "scenario-a", "title": "Select"},
                    {"id": "race", "title": "Search race", "blocked_reason": reason},
                ]
            }
            run = json.loads((root / "test_run.json").read_text())
            run["scenarios"].append(
                {
                    "id": "race",
                    "status": "blocked",
                    "message": reason,
                    "checks": [{"verdict": "blocked"}],
                }
            )
            (root / "test_plan.json").write_text(json.dumps(plan))
            (root / "test_run.json").write_text(json.dumps(run))
            status = check_report.main(
                [str(root), "--run-id", "run-1", "--metrics-dir", str(root / "metrics")]
            )

        comment = check_report.render_comment.render(
            plan, run, "https://example.test/r.html", "0123abc"
        )
        self.assertEqual(0, status)
        self.assertIn("1 passed · 0 failed · 0 inconclusive · 1 blocked", comment)
        self.assertIn(f"- 🚫 [Blocked] Search race — {reason}", comment)

    def test_comment_ends_with_the_hidden_s3_path_of_a_published_report(self):
        plan = {"scenarios": [{"id": "a", "title": "Brand slide waits for a tap"}]}
        run = {"scenarios": [{"id": "a", "status": "passed"}]}
        url = (
            "https://pr-bot.faire.team/s3/e2e/test-artifacts/7/run-1/results/"
            "execution-report.html"
        )

        comment = check_report.render_comment.render(plan, run, url, "0123abc")

        self.assertEqual(
            [
                "- ✅ [Passed] Brand slide waits for a tap",
                "",
                "<!-- Report in S3, for readers without Faire SSO: "
                "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/7/run-1/results/"
                "execution-report.html (screenshots and recordings are in the same folder) -->",
            ],
            comment.splitlines()[3:],
        )

    def test_comment_asks_the_author_one_question_per_discrepancy(self):
        long_code = "The sheet covers the backdrop on phones. " * 10
        plan = {
            "scenarios": [{"id": "a", "title": "Menu closes"}],
            "discrepancies": [
                {
                    "claim": "Tapping the backdrop\ncloses the menu.",
                    "code_does": "MenuSheet.tsx:30 covers it.",
                },
                {"claim": "Save is disabled.", "code_does": long_code},
                {"claim": "No code_does"},
            ],
        }
        run = {
            "scenarios": [{"id": "a", "status": "passed"}],
            "skill_notes": [{"target_skill": "x", "suggestion": "Never shown."}],
        }

        comment = check_report.render_comment.render(
            plan, run, "https://example.test/r.html", "0123abc"
        )

        lines = comment.splitlines()
        self.assertEqual(
            [
                "- ✅ [Passed] Menu closes",
                "",
                "❓ Question for the author: Tapping the backdrop closes the menu. — "
                "MenuSheet.tsx:30 covers it.",
            ],
            lines[3:6],
        )
        prefix = "❓ Question for the author: Save is disabled. — "
        self.assertTrue(lines[6].startswith(prefix))
        self.assertEqual(
            check_report.render_comment.REASON_LIMIT, len(lines[6]) - len(prefix)
        )
        self.assertEqual(7, len(lines))
        self.assertNotIn("Never shown.", comment)

    def test_comment_has_no_s3_folder_for_a_report_outside_the_proxy(self):
        plan = {"scenarios": [{"id": "a", "title": "Brand slide waits for a tap"}]}
        run = {"scenarios": [{"id": "a", "status": "passed"}]}

        comment = check_report.render_comment.render(
            plan, run, "https://example.test/r.html", "0123abc"
        )

        self.assertNotIn("<!--", comment)

    def test_report_card_shows_the_inconclusive_reason(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            report = root / "report"
            report.mkdir()
            card = render_report.render_scenario(
                root,
                report,
                {"id": "scenario-a", "title": "Scenario A", "checks": []},
                {
                    "id": "scenario-a",
                    "status": "inconclusive",
                    "message": 'fixture: no "Report issue" action',
                    "checks": [],
                },
                1,
            )

        self.assertIn("Why this was inconclusive", card)
        self.assertIn("no &quot;Report issue&quot; action", card)


REPORT_URL = "https://example.test/results/execution-report.html"
FILTER_TITLE = (
    "Choosing a customer in the Customer filter shows only that customer's orders, "
    "and Clear brings back all orders"
)
UI_CHECKS = (
    "The Customer pill is on the filter bar",
    "The Customer menu lists Retailer A and Retailer B",
    "Searching the menu for Retailer A's contact name finds Retailer A",
    "The Customer pill shows Retailer A's store name after choosing it",
    "After Clear, the Customer pill no longer names a customer",
)
RESULT_CHECKS = (
    "Only Retailer A's orders are listed after choosing Retailer A",
    "After Clear, Retailer B's orders are listed again",
    "After a reload, only Retailer A's orders are still listed",
)
EMPTY_ALL_TAB = (
    "fixture: All tab showed no orders before filtering, after a reload; "
    "seeded orders for Retailer A and Retailer B never appeared"
)


def filter_plan():
    return {
        "scenarios": [
            {
                "id": "select_and_clear",
                "title": FILTER_TITLE,
                "checks": list(UI_CHECKS + RESULT_CHECKS),
            }
        ]
    }


def check(text, verdict, evidence):
    row = {"check": text, "verdict": verdict, "evidence": evidence, "artifacts": []}
    if verdict not in ("blocked", "inconclusive"):
        row["artifacts"] = ["03_after_choose.png"]
    return row


class FixtureReasonTests(unittest.TestCase):
    """Rows Execute returns for the Orders customer filter, judged by check_report."""

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        (self.root / "report").mkdir()
        (self.root / "report" / "execution-report.html").write_text("<html></html>")
        (self.root / "metrics").mkdir()
        (self.root / "test_plan.json").write_text(json.dumps(filter_plan()))

    def judge(self, row):
        (self.root / "test_run.json").write_text(json.dumps({"scenarios": [row]}))
        _, problems, _ = check_report.v3_problems(
            self.root, "run-1", self.root / "metrics"
        )
        comment = check_report.render_comment.render_plan_dir(
            self.root, REPORT_URL, "6bed8ee"
        )
        return problems, comment.splitlines()

    def test_an_empty_all_tab_blocks_with_its_fixture_reason_and_keeps_judged_ui_checks(
        self,
    ):
        row = {
            "id": "select_and_clear",
            "status": "blocked",
            "message": EMPTY_ALL_TAB,
            "checks": [
                check(text, "inconclusive", f"Judged pass before the block: {text}.")
                for text in UI_CHECKS
            ]
            + [
                check(text, "inconclusive", "Not run: the orders never showed.")
                for text in RESULT_CHECKS
            ],
        }

        problems, comment = self.judge(row)

        self.assertEqual([], problems)
        self.assertEqual("0 passed · 0 failed · 0 inconclusive · 1 blocked", comment[1])
        self.assertEqual(f"- 🚫 [Blocked] {FILTER_TITLE} — {EMPTY_ALL_TAB}", comment[3])

    def test_a_blocked_row_cannot_keep_a_passing_verdict(self):
        row = {
            "id": "select_and_clear",
            "status": "blocked",
            "message": EMPTY_ALL_TAB,
            "checks": [check(UI_CHECKS[0], "pass", "The pill is on the bar.")],
        }

        problems, _ = self.judge(row)

        self.assertIn("select_and_clear: blocked with a judged check", problems)

    def test_missing_test_data_blocks_the_checks_and_the_scenario(self):
        row = {
            "id": "select_and_clear",
            "status": "blocked",
            "message": EMPTY_ALL_TAB,
            "checks": [
                check(text, "blocked", "Not run: the orders never showed.")
                for text in RESULT_CHECKS
            ],
        }

        problems, comment = self.judge(row)

        self.assertEqual([], problems)
        self.assertEqual(f"- 🚫 [Blocked] {FILTER_TITLE} — {EMPTY_ALL_TAB}", comment[3])

    def test_a_blocked_check_does_not_roll_up_as_inconclusive(self):
        row = {
            "id": "select_and_clear",
            "status": "inconclusive",
            "message": "fixture: the orders never showed",
            "checks": [check(RESULT_CHECKS[0], "blocked", "Not run.")],
        }

        problems, _ = self.judge(row)

        self.assertIn("select_and_clear: status does not match checks", problems)

    def test_a_defect_stays_failed_next_to_a_blocked_check(self):
        row = {
            "id": "select_and_clear",
            "status": "failed",
            "checks": [
                check(UI_CHECKS[0], "fail", "The pill is missing from the bar."),
                check(RESULT_CHECKS[0], "blocked", "Not run: the orders never showed."),
            ],
        }

        problems, _ = self.judge(row)

        self.assertEqual([], problems)

    def test_an_empty_list_after_choosing_from_valid_test_data_stays_a_defect(self):
        row = {
            "id": "select_and_clear",
            "status": "failed",
            "checks": [check(text, "pass", "Seen.") for text in UI_CHECKS]
            + [
                check(
                    RESULT_CHECKS[0],
                    "fail",
                    "Entry state listed orders from both retailers; after choosing "
                    "Retailer A the list showed 'Your orders are up to date.'",
                )
            ],
            "failure_reviews": [
                {
                    "check_id": 6,
                    "classification": "confirmed_defect",
                    "reason": "Choosing Retailer A emptied a list that held its order",
                }
            ],
        }

        problems, comment = self.judge(row)

        self.assertEqual([], problems)
        self.assertEqual(f"- ❌ [Failed] {FILTER_TITLE}", comment[3])
        self.assertEqual(
            "  - Confirmed defect, check 6: "
            "Choosing Retailer A emptied a list that held its order",
            comment[4],
        )

    def test_an_intended_empty_result_passes(self):
        title = "Choosing a customer with no orders shows the empty state"
        (self.root / "test_plan.json").write_text(
            json.dumps(
                {
                    "scenarios": [
                        {
                            "id": "customer_without_orders",
                            "title": title,
                        }
                    ]
                }
            )
        )
        row = {
            "id": "customer_without_orders",
            "status": "passed",
            "checks": [
                check(
                    "After choosing Retailer C, the list shows "
                    "'No orders match your filters'",
                    "pass",
                    "Before choosing, the All tab listed Retailer B's order; after "
                    "choosing Retailer C the empty state showed under the filter bar.",
                )
            ],
        }

        problems, comment = self.judge(row)

        self.assertEqual([], problems)
        self.assertEqual("1 passed · 0 failed · 0 inconclusive · 0 blocked", comment[1])
        self.assertEqual(f"- ✅ [Passed] {title}", comment[3])

    def test_an_inconclusive_row_shows_its_own_reason_instead_of_the_fixed_note(self):
        reason = (
            "timing: the search ran 900 ms before choosing, outside the 450 ms window"
        )
        row = {
            "id": "select_and_clear",
            "status": "inconclusive",
            "message": reason,
            "checks": [check(text, "pass", "Seen.") for text in UI_CHECKS]
            + [check(RESULT_CHECKS[0], "inconclusive", "Gap was 900 ms.")],
        }

        problems, comment = self.judge(row)

        self.assertEqual([], problems)
        self.assertEqual(f"- ⚠️ [Inconclusive] {FILTER_TITLE} — {reason}", comment[3])
        self.assertNotIn(check_report.render_comment.INCONCLUSIVE_NOTE, comment[3])

    def test_a_long_multi_line_reason_is_one_line_and_cut(self):
        reason = "fixture: " + "the All tab\nstayed empty " * 30
        row = {
            "id": "select_and_clear",
            "status": "blocked",
            "message": reason,
            "checks": [],
        }

        _, comment = self.judge(row)

        shown = comment[3].split(" — ", 1)[1]
        self.assertEqual(check_report.render_comment.REASON_LIMIT, len(shown))
        self.assertTrue(shown.startswith("fixture: the All tab stayed empty"))
        self.assertTrue(shown.endswith("…"))

    def test_no_reason_is_made_up(self):
        row = {"id": "select_and_clear", "status": "inconclusive", "checks": []}

        problems, comment = self.judge(row)

        self.assertIn("select_and_clear: invalid inconclusive message", problems)
        self.assertEqual(
            f"- ⚠️ [Inconclusive] {FILTER_TITLE} — "
            + check_report.render_comment.INCONCLUSIVE_NOTE,
            comment[3],
        )

    def test_the_report_card_shows_the_fixture_reason(self):
        card = render_report.render_scenario(
            self.root,
            self.root / "report",
            filter_plan()["scenarios"][0],
            {
                "id": "select_and_clear",
                "status": "blocked",
                "message": EMPTY_ALL_TAB,
                "checks": [],
            },
            1,
        )

        self.assertIn("Blocked during the run", card)
        self.assertIn("fixture: All tab showed no orders before filtering", card)

    def test_the_report_card_labels_a_blocked_check(self):
        card = render_report.render_scenario(
            self.root,
            self.root / "report",
            filter_plan()["scenarios"][0],
            {
                "id": "select_and_clear",
                "status": "blocked",
                "message": EMPTY_ALL_TAB,
                "checks": [check(RESULT_CHECKS[0], "blocked", "Not run.")],
            },
            1,
        )

        self.assertIn(">Blocked<", card)
        self.assertNotIn("Could not judge", card)


class InvalidTestCommentTests(unittest.TestCase):
    PLAN = {
        "scenarios": [
            {"id": "gate_on", "title": "Brand page drawer shows Google"},
            {"id": "mixed", "title": "Brand page drawer keeps email"},
        ]
    }

    @staticmethod
    def row(sid, *reviews, verdicts=("fail",)):
        return {
            "id": sid,
            "status": "failed",
            "checks": [{"verdict": v} for v in verdicts],
            "failure_reviews": [
                {"check_id": c, "classification": k, "reason": f"{k} why"}
                for c, k in reviews
            ],
        }

    def render(self, rows):
        return check_report.render_comment.render(
            self.PLAN, {"scenarios": rows}, "https://example.test/r.html", "0123abc"
        ).splitlines()

    def test_an_invalid_test_is_its_own_count_and_line_and_a_defect_stays_failed(self):
        lines = self.render(
            [
                self.row("gate_on", (1, "invalid_check")),
                self.row(
                    "mixed",
                    (1, "invalid_check"),
                    (2, "confirmed_defect"),
                    verdicts=("fail", "fail"),
                ),
            ]
        )
        self.assertEqual(
            "0 passed · 1 failed · 1 invalid test · 0 inconclusive · 0 blocked",
            lines[1],
        )
        self.assertEqual(
            [
                "- 🧪 [Invalid test] Brand page drawer shows Google — "
                + render_report.INVALID_TEST_NOTE,
                "  - Invalid check, check 1: invalid_check why",
                "- ❌ [Failed] Brand page drawer keeps email",
                "  - Invalid check, check 1: invalid_check why",
                "  - Confirmed defect, check 2: confirmed_defect why",
            ],
            lines[3:],
        )

    def test_a_failure_with_no_review_is_still_failed(self):
        lines = self.render([self.row("gate_on"), self.row("mixed")])
        self.assertEqual("0 passed · 2 failed · 0 inconclusive · 0 blocked", lines[1])


class MergedRunTests(unittest.TestCase):
    """Rows merge_test_run.py writes pass the V3 check and render."""

    def test_every_merged_row_passes_the_v3_check(self):
        merge_spec = importlib.util.spec_from_file_location(
            "merge_test_run", SCRIPT.parent / "merge_test_run.py"
        )
        merge_test_run = importlib.util.module_from_spec(merge_spec)
        merge_spec.loader.exec_module(merge_test_run)
        prefix = "s3://bucket/test-artifacts/frontend/run1"
        resources = f"{prefix}/resources"
        context = {
            "run_prefix": prefix,
            "resources_prefix": resources,
            "plan_uri": f"{prefix}/test_plan.json",
        }

        def scenario(sid, **extra):
            return {
                "id": sid,
                "data": [],
                "steps": [{"step": "Open", "expected_result": "Shows"}],
                **extra,
            }

        objects = {
            context["plan_uri"]: {
                "scenarios": [
                    scenario("ran"),
                    scenario("planned_block", blocked_reason="Needs a person: x"),
                    scenario("seed_block", data=["one order"]),
                    scenario("no_evidence"),
                ]
            },
            f"{resources}/execute/ran/attempt-1/result.json": {
                "status": "passed",
                "steps": [
                    {"step_number": 1, "expected_result": "Shows", "verdict": "pass"}
                ],
                "failure_reviews": [],
            },
        }

        def download(uri, path):
            if uri.endswith("/"):
                path.mkdir(parents=True, exist_ok=True)
                for key, body in objects.items():
                    if key.startswith(uri):
                        (path / key[len(uri) :]).write_text(json.dumps(body))
                return
            if uri not in objects:
                raise ValueError(uri)
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(objects[uri]))

        attempt = {"execute_attempt_prefix": f"{resources}/execute/ran/attempt-1/"}
        none = {"execute_attempt_prefix": "none"}
        coordination = {
            "scenarios": {
                "ran": attempt,
                "planned_block": none,
                "seed_block": none,
                "no_evidence": none,
            }
        }
        with tempfile.TemporaryDirectory() as tmp:
            plan_dir = Path(tmp)
            out = merge_test_run.merge(
                context, coordination, plan_dir, download, lambda folder: []
            )
            self.assertEqual("ready", out["status"])
            _, problems, warnings = check_report.v3_problems(plan_dir, "run1", None)
            self.assertEqual([], problems)
            self.assertEqual([], warnings)
            with redirect_stdout(StringIO()):
                self.assertEqual(0, render_report.main([str(plan_dir)]))


if __name__ == "__main__":
    unittest.main()
