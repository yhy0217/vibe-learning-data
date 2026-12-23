#!/usr/bin/env python3
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SKILL = ROOT / "skills" / "agentic-testing-run-feedback" / "SKILL.md"
PIPELINE = ROOT / "skills" / "agentic-testing-orchestrator" / "SKILL.md"


def channels():
    section = SKILL.read_text().split("\n## Channels\n", 1)[1].split("\n## ", 1)[0]
    rows = re.findall(r"^\| `([^`]+)`\s*\| `([^`]+)`\s*\|$", section, re.MULTILINE)
    return dict(rows)


class RunFeedbackSkillTests(unittest.TestCase):
    def test_every_platform_repository_has_a_channel(self):
        table = channels()
        repositories = {
            re.search(r"^\| Repository\s*\| `([^`]+)`", path.read_text(), re.M).group(1)
            for path in (ROOT / "platforms").glob("*.md")
        }
        self.assertEqual(repositories, set(table))
        for channel in table.values():
            self.assertRegex(channel, r"^C[A-Z0-9]{8,}$")

    def test_the_feature_row_is_not_a_repository_row(self):
        section = SKILL.read_text().split("\n## Channels\n", 1)[1].split("\n## ", 1)[0]
        self.assertIn(
            "| Feature runs (any repository) | `C0CBWQ5KN8Y`",
            re.sub(r" +", " ", section),
        )
        self.assertNotIn("C0CBWQ5KN8Y", channels().values())

    def test_channel_ids_live_only_in_the_feedback_skill(self):
        for channel in [*channels().values(), "C0CBWQ5KN8Y"]:
            holders = [
                path.relative_to(ROOT).as_posix()
                for path in ROOT.rglob("*")
                if path.is_file()
                and path.suffix in (".md", ".py", ".json")
                and path.parent.name != "tests"
                and channel in path.read_text()
            ]
            self.assertEqual(["skills/agentic-testing-run-feedback/SKILL.md"], holders)

    def test_every_stage_has_a_message_with_no_pull_request_text(self):
        text = SKILL.read_text()
        self.assertIn("benchmark_case_v3", text)
        stages = re.findall(
            r"^\d\. Stage: (\w+)|^- Stage: (\w+)", PIPELINE.read_text(), re.M
        )
        names = [a or b for a, b in stages]
        self.assertEqual(
            [
                "Setup",
                "Research",
                "Plan",
                "Build",
                "Seed",
                "Execute",
                "Report",
                "Group",
                "Teardown",
            ],
            names,
        )
        for stage in names:
            self.assertIn(f"**{stage}**", text)
        self.assertNotIn("{title}", text)
        self.assertNotRegex(text, r"(?i)\b(warp|cursor|oz)\b")

    def test_pipeline_posts_once_per_completed_stage(self):
        text = re.sub(r"\s+", " ", PIPELINE.read_text())
        self.assertIn(
            "When each stage completes, post that stage's update from "
            "`agentic-testing/skills/agentic-testing-run-feedback/SKILL.md` once",
            text,
        )
        self.assertIn("When a post fails, skip it and go on", text)
        self.assertNotIn("post Stop", text)

    def test_a_feature_run_opens_its_thread_after_research_and_tags_owners(self):
        text = re.sub(r"\s+", " ", SKILL.read_text())
        self.assertIn(
            "A `feature` run that has a `feature` object in `run.json` posts no Setup message",
            text,
        )
        opening = text.split("**Research**, for a `feature` run", 1)[1].split(
            "**Plan**", 1
        )[0]
        self.assertIn("Agentic testing started for {subject}.", opening)
        self.assertIn("Research done: {sources} sources read.", opening)
        self.assertIn("cc {owner_mentions}", opening)
        self.assertIn("`research/research.json`", opening)
        self.assertIn("`owners`", opening)
        self.assertIn("DRI first, then each author not already listed", opening)
        self.assertIn("at most three", opening)
        self.assertIn("exactly one person", opening)
        self.assertIn("save its `ts` as `slack_thread_ts`", opening)

    def test_the_orchestrator_stays_generic_about_the_opening_message(self):
        text = PIPELINE.read_text()
        self.assertNotIn("owner_mentions", text)
        self.assertNotIn("slack_user_id", text)

    def test_seed_and_tests_done_are_held_until_critique_and_reruns_finish(self):
        text = re.sub(r"\s+", " ", SKILL.read_text())
        self.assertIn(
            "when the last Seed returns, held until every `seed` Critique and the "
            "`Seed (rerun)` each one launched have finished",
            text,
        )
        self.assertIn(
            "when every scenario is done, held until every `execute` Critique and "
            "any rerun have finished",
            text,
        )


if __name__ == "__main__":
    unittest.main()
