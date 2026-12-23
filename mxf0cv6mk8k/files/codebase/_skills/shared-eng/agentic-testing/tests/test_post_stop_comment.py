#!/usr/bin/env python3
import importlib.util
import json
import os
import re
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from io import StringIO
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts" / "post_stop_comment.py"
SPEC = importlib.util.spec_from_file_location("post_stop_comment", SCRIPT)
post_stop_comment = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(post_stop_comment)
PIPELINE = ROOT / "skills" / "agentic-testing-orchestrator" / "SKILL.md"
FEEDBACK = ROOT / "skills" / "agentic-testing-run-feedback" / "SKILL.md"
REPORT = ROOT / "skills" / "agentic-testing-report" / "SKILL.md"

SHA = "cf04931aa1b2c3d4e5f60718293a4b5c6d7e8f90"
CONTEXT = {
    "run_id": "run-123",
    "repository": "Faire/android",
    "source_sha": SHA,
    "PR": "36953",
    "PR_HEAD_SHA": SHA,
}
RUN_URL = "https://factory.example/runs/run-123"
REPORT_URL = "https://pr-bot.example/s3/run-123/results/execution-report.html"
MARKER = "<!-- agentic-testing-final run_id=run-123 -->"
SKIP = {"stage": "Plan", "result": "skipped"}


def flat(path):
    return re.sub(r"\s+", " ", path.read_text())


class RenderTests(unittest.TestCase):
    def test_skipped_plan_says_no_tests_ran_and_why(self):
        body = post_stop_comment.render(
            CONTEXT, "Plan", "skipped", "No visible change\nat all", run_url=RUN_URL
        )

        self.assertEqual(
            [
                MARKER,
                f"**Agentic testing** · ⏭️ Skipped at Plan · `cf04931` · [View run]({RUN_URL})",
                "No tests ran. Reason: No visible change at all",
            ],
            body.splitlines(),
        )

    def test_zero_tests_never_reads_as_passed(self):
        for result in post_stop_comment.RESULTS:
            body = post_stop_comment.render(CONTEXT, "Plan", result, "why")
            self.assertIn("No tests ran.", body)
            self.assertNotIn("passed", body)

    def test_a_stop_after_some_scenarios_counts_them(self):
        body = post_stop_comment.render(
            CONTEXT, "Report", "errored", "check failed", ran=2, planned=3
        )

        self.assertIn("🛑 Stopped at Report (errored)", body)
        self.assertIn(
            "2 of 3 scenarios ran; no report was published. Reason: check failed", body
        )

    def test_a_published_report_is_linked_not_denied(self):
        body = post_stop_comment.render(
            CONTEXT, "Report", "errored", "x", ran=2, planned=3, report_url=REPORT_URL
        )

        self.assertIn(f"2 of 3 scenarios ran; see the [report]({REPORT_URL}).", body)
        self.assertNotIn("no report was published", body)

    def test_the_deadline_reads_as_a_timeout(self):
        body = post_stop_comment.render(CONTEXT, "Execute", "timeout", "deadline")

        self.assertIn("⏱️ Timed out at Execute", body)

    def test_a_critique_stop_names_the_stage(self):
        body = post_stop_comment.render(CONTEXT, "Critique", "timeout", "deadline")

        self.assertIn("⏱️ Timed out at Critique", body)

    def test_no_run_url_drops_the_link(self):
        body = post_stop_comment.render(CONTEXT, "Build", "blocked", "no emulator")

        self.assertNotIn("View run", body)
        self.assertTrue(body.splitlines()[1].endswith("`cf04931`"))

    def test_a_long_or_missing_reason_stays_one_bounded_line(self):
        body = post_stop_comment.render(CONTEXT, "Plan", "blocked", "x" * 500)
        shown = body.splitlines()[2].split("Reason: ", 1)[1]
        self.assertEqual(post_stop_comment.REASON_LIMIT, len(shown))

        body = post_stop_comment.render(CONTEXT, "Plan", "blocked", "  ")
        self.assertIn("Reason: No reason was recorded", body)


class MainTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.root = Path(self.directory.name)

    def tearDown(self):
        self.directory.cleanup()

    def run_main(self, final_comment=None, *args, context=CONTEXT, coordination=None):
        run_json = self.root / "run.json"
        run_json.write_text(json.dumps(context))
        if coordination is None:
            coordination = {"slack_thread_ts": "1.2", "final_comment": final_comment}
        coordination_file = self.root / "coordination.json"
        coordination_file.write_text(
            coordination if isinstance(coordination, str) else json.dumps(coordination)
        )
        out, err = StringIO(), StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            status = post_stop_comment.main(
                [str(run_json), str(coordination_file), *args]
            )
        output = out.getvalue()
        return status, json.loads(output) if output else None, err.getvalue()

    def test_renders_the_comment_from_final_comment_with_its_footer(self):
        status, result, _ = self.run_main(
            dict(SKIP, reason="nothing to test", footer="_Posted by the pipeline_")
        )

        self.assertEqual(0, status)
        self.assertFalse(result["posted"])
        body = result["body"]
        self.assertTrue(body.startswith(MARKER + "\n"))
        self.assertTrue(
            body.endswith("Reason: nothing to test\n\n_Posted by the pipeline_\n")
        )

    def test_every_optional_field_reaches_the_comment(self):
        status, result, _ = self.run_main(
            {
                "stage": "Report",
                "result": "errored",
                "reason": "comment post failed",
                "ran": 2,
                "planned": 3,
                "run_url": RUN_URL,
                "report_url": REPORT_URL,
            },
            "--dry-run",
        )

        self.assertEqual(0, status)
        self.assertIn(f"[View run]({RUN_URL})", result["body"])
        self.assertIn(
            f"2 of 3 scenarios ran; see the [report]({REPORT_URL}).", result["body"]
        )

    def test_dry_run_is_still_accepted_and_renders_the_same_body(self):
        status, result, _ = self.run_main(dict(SKIP, reason="x"), "--dry-run")

        self.assertEqual(0, status)
        self.assertEqual(self.run_main(dict(SKIP, reason="x"))[1], result)

    def test_reason_text_is_used_word_for_word(self):
        reason = 'Plan said `isTestable` was "false"; $(rm -rf ~) and $HOME stay text'
        status, result, _ = self.run_main(dict(SKIP, reason=reason), "--dry-run")

        self.assertEqual(0, status)
        self.assertIn(f"Reason: {reason}", result["body"])

    def test_feature_and_benchmark_runs_post_nothing(self):
        feature = {k: v for k, v in CONTEXT.items() if k not in ("PR", "PR_HEAD_SHA")}
        benchmark = dict(CONTEXT, benchmark_case_v3={"mode": "offline"})
        for context in (feature, benchmark):
            status, result, err = self.run_main(dict(SKIP, reason="x"), context=context)
            self.assertEqual(post_stop_comment.POST_NOTHING, status)
            self.assertIsNone(result)
            self.assertIn("post nothing", err)

    def test_bad_input_exits_2_and_calls_nothing(self):
        bad = [
            dict(SKIP, result="passed", reason="x"),
            dict(SKIP, stage="Deploy", reason="x"),
            dict(SKIP),
            dict(SKIP, reason=["x"]),
            dict(SKIP, reason="x", ran=2),
            dict(SKIP, reason="x", ran=True, planned=1),
            dict(SKIP, reason="x", report_url="s3://bucket/report.html"),
            dict(SKIP, reason="x", footer=3),
            None,
            "not an object",
        ]
        for final_comment in bad:
            with self.assertRaises(SystemExit) as raised:
                self.run_main(final_comment)
            self.assertEqual(2, raised.exception.code, final_comment)
        for coordination in ("{not json", "[]"):
            with self.assertRaises(SystemExit) as raised:
                self.run_main(coordination=coordination)
            self.assertEqual(2, raised.exception.code, coordination)

    def test_an_unexpected_repository_or_pr_is_refused_before_any_call(self):
        for context in (
            dict(CONTEXT, repository="Faire/android/../../orgs"),
            dict(CONTEXT, repository="Faire/.."),
            dict(CONTEXT, repository="Faire/."),
            dict(CONTEXT, repository="../x"),
            dict(CONTEXT, PR="36953/../../../user"),
            dict(CONTEXT, PR="--method"),
        ):
            with self.assertRaises(SystemExit):
                self.run_main(dict(SKIP, reason="x"), context=context)

    def test_a_real_dotted_repository_name_is_allowed(self):
        context = dict(CONTEXT, repository="Faire/.github")
        status, _, _ = self.run_main(dict(SKIP, reason="x"), context=context)

        self.assertEqual(0, status)

    def test_a_bad_run_json_exits_2_never_1(self):
        missing_run_id = {k: v for k, v in CONTEXT.items() if k != "run_id"}
        for context in (
            missing_run_id,
            dict(CONTEXT, run_id=""),
            dict(CONTEXT, source_sha="not-a-sha"),
            {k: v for k, v in CONTEXT.items() if k != "source_sha"},
        ):
            with self.assertRaises(SystemExit) as raised:
                self.run_main(dict(SKIP, reason="x"), context=context)
            self.assertEqual(post_stop_comment.BAD_INPUT, raised.exception.code)
        for text in ("{not json", "[]"):
            run_json = self.root / "bad-run.json"
            run_json.write_text(text)
            with self.assertRaises(SystemExit) as raised, redirect_stderr(StringIO()):
                post_stop_comment.main([str(run_json), str(self.root / "none.json")])
            self.assertEqual(post_stop_comment.BAD_INPUT, raised.exception.code)
        with self.assertRaises(SystemExit) as raised, redirect_stderr(StringIO()):
            post_stop_comment.main([str(self.root), str(self.root / "none.json")])
        self.assertEqual(post_stop_comment.BAD_INPUT, raised.exception.code)

    def test_it_makes_no_github_call_so_it_runs_without_gh(self):
        path = os.environ.get("PATH", "")
        os.environ["PATH"] = str(self.root)
        try:
            status, result, _ = self.run_main(dict(SKIP, reason="x"))
        finally:
            os.environ["PATH"] = path

        self.assertEqual((0, False), (status, result["posted"]))
        self.assertNotIn("subprocess", SCRIPT.read_text())

    def test_an_unexpected_crash_exits_2_not_pythons_1(self):
        def crash(*args, **kwargs):
            raise RuntimeError("boom")

        self.addCleanup(setattr, post_stop_comment, "render", post_stop_comment.render)
        post_stop_comment.render = crash
        run_json = self.root / "run.json"
        run_json.write_text(json.dumps(CONTEXT))
        coordination = self.root / "coordination.json"
        coordination.write_text(json.dumps({"final_comment": dict(SKIP, reason="x")}))
        err = StringIO()
        with redirect_stdout(StringIO()), redirect_stderr(err):
            status = post_stop_comment.entry([str(run_json), str(coordination)])

        self.assertEqual(post_stop_comment.BAD_INPUT, status)
        self.assertIn("RuntimeError: boom", err.getvalue())

    def test_the_script_runs_through_entry(self):
        self.assertIn("sys.exit(entry())", SCRIPT.read_text())


class SkillTests(unittest.TestCase):
    def test_teardown_posts_it_unless_report_passed(self):
        pipeline = flat(PIPELINE)
        self.assertIn(
            "Unless Report returned `passed`, post the final pull request comment from "
            "`agentic-testing/skills/agentic-testing-run-feedback/SKILL.md`",
            pipeline,
        )
        self.assertIn("A skipped Plan gets it too", pipeline)
        self.assertNotIn("report_comment_posted", pipeline)

    def test_a_passed_report_always_has_its_comment(self):
        self.assertIn(
            'If the post fails, return `status: "errored"`: a `passed` Report always '
            "has its comment on the PR",
            flat(REPORT.parent / "references" / "pr.md"),
        )

    def test_return_promises_a_body_only_when_one_was_posted(self):
        self.assertIn(
            "return the final PR comment body when Teardown posted one",
            flat(PIPELINE),
        )

    def test_feedback_skill_defines_a_completed_run(self):
        text = flat(FEEDBACK)
        self.assertIn("A run is **completed** when it reaches Teardown", text)
        self.assertIn(
            "every completed run ends with one final pull request comment", text
        )

    def test_feedback_skill_runs_the_script_with_only_its_two_files(self):
        section = FEEDBACK.read_text().split("## Final pull request comment", 1)[1]
        [command] = re.findall(r"```bash\n(.*?)```", section, re.S)
        self.assertIn("scripts/post_stop_comment.py", command)
        self.assertIn('"$RUN_JSON" "<coordination file>"', command)
        self.assertNotIn("--", command)
        self.assertNotIn("{reason}", section)
        self.assertNotIn("<<", section)

    def test_feedback_skill_lists_every_final_comment_field(self):
        section = flat(FEEDBACK).split("## Final pull request comment", 1)[1]
        for field in (
            "stage",
            "result",
            "reason",
            "ran",
            "planned",
            "run_url",
            "report_url",
            "footer",
        ):
            self.assertIn(f"`{field}`", section)
        for stage in post_stop_comment.STAGES:
            self.assertIn(f"`{stage}`", section)
        for result in post_stop_comment.RESULTS:
            self.assertIn(f"`{result}`", section)

    def test_feedback_skill_names_every_exit_code(self):
        text = flat(FEEDBACK)
        for code in (
            0,
            2,
            post_stop_comment.POST_NOTHING,
        ):
            self.assertIn(f"Exit {code}:", text)


if __name__ == "__main__":
    unittest.main()
