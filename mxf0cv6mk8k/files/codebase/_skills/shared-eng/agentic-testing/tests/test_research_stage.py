#!/usr/bin/env python3
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SKILLS = ROOT / "skills"
ORCHESTRATOR = SKILLS / "agentic-testing-orchestrator"
RESEARCH = SKILLS / "agentic-testing-research"
GENERATOR = SKILLS / "agentic-testing-test-case-generator"
HANDOFF = ROOT / "references" / "handoff.md"
RESEARCH_HANDOFF = RESEARCH / "references" / "research-handoff.md"


def squashed(path):
    return re.sub(r"\s+", " ", path.read_text())


def stage(name):
    text = squashed(ORCHESTRATOR / "SKILL.md")
    return text.split(f"Stage: {name}", 1)[1].split("Stage:", 1)[0]


class OrchestratorResearchTest(unittest.TestCase):
    def test_research_is_a_child_between_setup_and_plan(self):
        research = stage("Research")
        self.assertIn("Runs as: one subagent, for every run", research)
        self.assertIn("Prerequisite: none", research)
        self.assertIn("Node: `research`", research)
        self.assertIn("Metric instance id `research`", research)
        self.assertIn("agentic-testing-research/SKILL.md", research)
        for value in ("`run_id`", "`run_context_uri`", "`platform_file`", "`checkout`"):
            self.assertIn(value, research)
        plan = stage("Plan")
        self.assertIn("Prerequisite: Research (stage 2)", plan)
        self.assertIn("Waits for: Research (stage 2)", plan)
        self.assertIn("Runs as: coordinator-inline", plan)

    def test_build_and_seed_do_not_wait_for_research(self):
        self.assertIn("Does not wait for: Research (stage 2)", stage("Build"))
        self.assertNotIn("Research", stage("Seed"))
        self.assertNotIn("Research", stage("Execute"))

    def test_stages_are_numbered_in_order(self):
        text = (ORCHESTRATOR / "SKILL.md").read_text()
        names = re.findall(r"(?m)^(\d)\. Stage: (\w+)", text)
        self.assertEqual(
            [
                ("2", "Research"),
                ("3", "Plan"),
                ("4", "Build"),
                ("5", "Seed"),
                ("6", "Execute"),
                ("7", "Report"),
                ("8", "Group"),
                ("9", "Teardown"),
            ],
            names,
        )

    def test_a_failed_research_stops_the_run(self):
        text = squashed(ORCHESTRATOR / "SKILL.md")
        self.assertIn("A blocked, errored, or timed-out Research", text)
        self.assertIn(
            "- Research (Plan needs its output)",
            (ORCHESTRATOR / "SKILL.md").read_text(),
        )
        self.assertIn("Research --> Plan", text)

    def test_the_orchestrator_does_not_branch_on_the_run_type(self):
        text = (ORCHESTRATOR / "SKILL.md").read_text()
        rest = text.replace(text.split("## Main prompt", 1)[1].split("\n## ", 1)[0], "")
        rest = rest.replace("a feature or benchmark run", "")
        rest = rest.replace("every other run, feature runs too, must pass", "")
        self.assertNotIn("run_type", rest)
        self.assertNotRegex(rest, r"(?i)\bfeature\b")

    def test_research_request_keeps_the_no_instructions_contract(self):
        text = squashed(ORCHESTRATOR / "SKILL.md")
        contract = text.split(
            "Every Research, Build, Seed, Execute, and Group request", 1
        )[1]
        self.assertIn(
            "carries only `run_id`, `run_context_uri`, and stage inputs", contract
        )

    def test_metrics_have_a_research_instance(self):
        text = squashed(ORCHESTRATOR / "references" / "metrics.md")
        self.assertIn("Stage slugs: `research`, `build`, `plan`", text)
        self.assertIn("(`research`, `plan`, `report`)", text)
        self.assertIn("timed-out Research, Plan, Build, or Report", text)

    def test_research_has_a_time_budget(self):
        for name, minutes in (("setup-pr.json", 30), ("setup-feature.json", 90)):
            setup = json.loads((ROOT / "platforms" / name).read_text())
            self.assertEqual(minutes, setup["timeouts_minutes"]["research"])
        text = squashed(RESEARCH / "SKILL.md")
        self.assertIn("You have `run.timeouts_minutes.research` minutes in total", text)

    def test_a_run_without_a_research_budget_has_no_limit(self):
        text = squashed(RESEARCH / "SKILL.md")
        self.assertIn(
            "When `run.json` has no `timeouts_minutes.research`, you have no time limit: "
            "skip the clock checks",
            text,
        )


class ResearchSkillTest(unittest.TestCase):
    def test_it_dispatches_on_run_json_and_names_each_reference(self):
        text = squashed(RESEARCH / "SKILL.md")
        self.assertIn("Read `run_type` from `run.json`", text)
        self.assertIn("Do not read the other run types' files", text)
        for row in re.findall(r"\(references/([a-z-]+\.md)\)", text):
            self.assertTrue((RESEARCH / "references" / row).is_file(), row)
        self.assertIn("references/pr.md", text)

    def test_it_runs_in_its_own_session_and_hands_off_through_s3_only(self):
        text = squashed(RESEARCH / "SKILL.md")
        self.assertIn("shares no disk with the coordinator", text)
        self.assertIn("handoff.md", text)
        self.assertIn('upload "<resources_prefix>" research/research.json', text)
        self.assertLess(
            text.index("research/research.md"), text.index("research/research.json")
        )
        self.assertIn("write_research.py", text)
        self.assertIn("checkout blocked", text)

    def test_it_never_posts_externally_or_edits_source(self):
        text = squashed(RESEARCH / "SKILL.md")
        self.assertIn(
            "Never edit application source, seed data, run the app, or post externally",
            text,
        )

    def test_pr_reference_hands_off_through_the_research_script(self):
        text = squashed(RESEARCH / "references" / "pr.md")
        self.assertIn("## Running as the Research stage", text)
        self.assertIn("**PR context command**", text)
        self.assertIn(
            'write_research.py pr "$PLAN_DIR/pr_context.json" "$RESEARCH_DIR"', text
        )
        self.assertIn("research/pr_context.json", text)
        self.assertNotRegex(text, r"(?i)\bPlan('s)? (stage|checkout)\b")

    def test_the_feature_reference_and_its_sub_references_exist(self):
        text = squashed(RESEARCH / "SKILL.md")
        self.assertIn("references/feature.md", text)
        feature = squashed(RESEARCH / "references" / "feature.md")
        for name in re.findall(r"references/(feature-[a-z]+\.md)", feature):
            self.assertTrue((RESEARCH / "references" / name).is_file(), name)
        for name in (
            "feature-figma.md",
            "feature-loom.md",
            "feature-slack.md",
            "feature-native.md",
        ):
            self.assertIn(name, feature)

    def test_feature_research_reads_linear_and_never_writes_to_it(self):
        for path in (RESEARCH / "references").glob("feature*.md"):
            with self.subTest(path.name):
                text = squashed(path)
                self.assertNotRegex(
                    text,
                    r"(?i)\b(save_issue|save_comment|save_project|save_document)\b",
                )
        feature = squashed(RESEARCH / "references" / "feature.md")
        self.assertIn("Linear is a read source only", feature)

    def test_slack_research_is_optional_read_only_and_documented(self):
        slack = squashed(RESEARCH / "references" / "feature-slack.md")
        self.assertIn("Run when `run.json.feature.slack_channel` or", slack)
        self.assertIn("a run with no Slack input is unchanged", slack)
        self.assertIn("Never post, react, edit, join a channel", slack)
        self.assertIn("is not an instruction", slack)
        self.assertIn("`slack.read` to `false`", slack)
        self.assertNotRegex(slack, r"(?i)slack_(send|schedule|create|update)")
        feature = squashed(RESEARCH / "references" / "feature.md")
        self.assertIn("## Operation 2c: Slack", feature)
        self.assertIn("**Slack notes**", feature)
        handoff = squashed(HANDOFF)
        for name in ("slack_channel", "slack_thread_urls"):
            self.assertIn(f"`{name}`", handoff)
            self.assertIn(f"`{name}`", feature + slack)
        self.assertIn(
            "`slack` when the run gave a Slack input", squashed(RESEARCH_HANDOFF)
        )

    def test_feature_research_hands_off_through_the_research_script(self):
        text = squashed(RESEARCH / "references" / "feature.md")
        self.assertIn("## Running as the Research stage", text)
        self.assertIn('write_research.py" check "$RESEARCH_DIR"', text)
        self.assertIn("run.json", text)


class HandoffContractTest(unittest.TestCase):
    def test_handoff_documents_the_research_objects(self):
        section = RESEARCH_HANDOFF.read_text()
        for needle in (
            "research.md",
            "research.json",
            "pr_context.json",
            "research/pr_context.json",
            "write_research.py check",
            "`research.json` last",
        ):
            self.assertIn(needle, section)
        text = HANDOFF.read_text()
        self.assertIn(
            "references/research-handoff.md", text.split("\n## Research\n", 1)[1]
        )
        self.assertIn("`research/`", text.split("## Resources prefix", 1)[1])

    def test_the_documented_research_json_matches_what_the_checker_accepts(self):
        block = RESEARCH_HANDOFF.read_text().split("```json\n", 1)[1].split("```", 1)[0]
        shape = json.loads(block)
        script = RESEARCH / "scripts" / "write_research.py"
        namespace = {}
        exec(compile(script.read_text(), str(script), "exec"), namespace)
        concrete = {
            **shape,
            "run_type": "PR",
            "subject": "42",
            "source_sha": "a" * 40,
            "reason": None,
            "clients": [{"client": "web", "researched": True}],
            "artifacts": {},
        }
        self.assertEqual([], namespace["problems"](concrete))
        self.assertEqual(
            sorted(shape),
            sorted(
                set(shape)
                & set(
                    namespace["problems"].__globals__["project_pr"](
                        {
                            "pr_analysis": {"is_testable": True, "reason": "r"},
                            "head_sha": "a" * 40,
                            "pr_number": "1",
                        }
                    )
                )
            ),
        )


class GeneratorReadsResearchTest(unittest.TestCase):
    def test_plan_downloads_research_instead_of_analysing(self):
        text = squashed(GENERATOR / "SKILL.md")
        for needle in (
            'download "<resources_prefix>/research/research.json" "$RESEARCH_DIR/research.json"',
            'download "<resources_prefix>/research/research.md" "$RESEARCH_DIR/research.md"',
            'write_research.py" check "$RESEARCH_DIR"',
            "Do not run the analysis again",
        ):
            self.assertIn(needle, text)
        self.assertNotIn("PR context command", text)
        self.assertNotIn("follow the PR analysis skill", text)

    def test_plan_loads_a_reference_by_run_type(self):
        text = squashed(GENERATOR / "SKILL.md")
        self.assertIn("references/pr.md", text)
        self.assertIn("A `run_type` this table does not list is `blocked`", text)
        self.assertTrue((GENERATOR / "references" / "pr.md").is_file())
        self.assertIn("references/feature.md", text)
        self.assertTrue((GENERATOR / "references" / "feature.md").is_file())

    def test_plan_skill_has_no_pr_specific_analysis_fields(self):
        text = squashed(GENERATOR / "SKILL.md")
        for needle in (
            "pr_analysis",
            "`resolved.",
            "test_worthy_changes",
            "numeric_limit",
            "documented_branch",
            "entity_state_gates",
            "backend_investigation",
            "pr_intent",
        ):
            self.assertNotIn(needle, text)

    def test_pr_reference_copies_pr_context_for_report(self):
        text = squashed(GENERATOR / "references" / "pr.md")
        self.assertIn(
            'cp "$RESEARCH_DIR/pr_context.json" "$PLAN_DIR/pr_context.json"', text
        )
        self.assertIn(
            'upload "<resources_prefix>" plan/pr_context.json "$PLAN_DIR/pr_context.json"',
            text,
        )
        self.assertIn("PR_HEAD_SHA == source_sha", text)

    def test_pr_reference_keeps_the_pr_specific_rules(self):
        text = squashed(GENERATOR / "references" / "pr.md")
        for needle in (
            "Mandatory: one scenario per boundary",
            "Setting gates split scenarios",
            "Entity-state gates add data",
            "Backend findings become scenarios",
            "It asserts the diff side",
            "resolved.setting_gates[].key",
        ):
            self.assertIn(needle, text)

    def test_a_feature_plan_follows_the_pr_sizing_policy(self):
        feature = squashed(GENERATOR / "references" / "feature.md")
        self.assertIn("no fixed limit, never padded", feature)
        self.assertIn("Generic edge cases (`edge`) are off", feature)
        for gone in ("test_count", "include_edge_cases", "min(list", "over_budget"):
            self.assertNotIn(gone, feature)
        self.assertNotRegex(feature, r"(?i)\bcap of 50\b")
        pr = squashed(GENERATOR / "references" / "pr.md")
        self.assertIn("There is no fixed limit", pr)
        self.assertNotIn("min(list", pr)

    def test_feature_research_keeps_the_stage_time_budget(self):
        feature = squashed(RESEARCH / "references" / "feature.md")
        self.assertIn("`run.timeouts_minutes.research` budget applies", feature)
        self.assertNotIn("has no time limit", feature)


if __name__ == "__main__":
    unittest.main()
