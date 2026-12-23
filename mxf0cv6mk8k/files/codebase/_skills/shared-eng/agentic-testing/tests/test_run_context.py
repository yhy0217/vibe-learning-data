#!/usr/bin/env python3
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
HANDOFF = ROOT / "references" / "handoff.md"
PIPELINE = ROOT / "skills" / "agentic-testing-orchestrator" / "SKILL.md"
STAGE_SKILLS = (
    "agentic-testing-orchestrator",
    "agentic-testing-test-case-generator",
    "agentic-testing-seed",
    "agentic-testing-build-android",
    "agentic-testing-build-ios",
    "agentic-testing-execute-mobile",
    "agentic-testing-execute-web",
    "agentic-testing-report",
)


def setup_stage():
    text = PIPELINE.read_text()
    return text[text.index("### 1. Setup") : text.index("2. Stage: Research")]


class RunContextTests(unittest.TestCase):
    def test_every_stage_skill_reads_the_handoff(self):
        for name in STAGE_SKILLS:
            with self.subTest(skill=name):
                text = (ROOT / "skills" / name / "SKILL.md").read_text()
                self.assertIn("handoff.md", text)

    def test_handoff_has_every_stage_read_the_run_context(self):
        text = HANDOFF.read_text()
        entry = re.search(r"- `run\.json`.*?(?=\n- `test_plan\.json`)", text, re.DOTALL)
        self.assertTrue(entry, "handoff.md does not list run.json")
        self.assertIn(
            "Every stage reads its values from it", " ".join(entry.group(0).split())
        )
        self.assertIn("failure blocks", entry.group(0))
        self.assertIn('setup_run.py" fetch --locator', text)
        self.assertIn('git rev-parse HEAD)" = "$SOURCE_SHA"', text)

    def test_every_child_stage_uses_the_context_sha(self):
        for name in (
            "agentic-testing-build-android",
            "agentic-testing-build-ios",
            "agentic-testing-build-web",
            "agentic-testing-seed",
            "agentic-testing-execute-mobile",
            "agentic-testing-execute-web",
        ):
            with self.subTest(skill=name):
                text = (ROOT / "skills" / name / "SKILL.md").read_text()
                self.assertIn("run_context_uri", text)
                self.assertIn("handoff.md", text)

    def test_child_requests_carry_a_locator_instead_of_a_duplicate_sha(self):
        text = " ".join(PIPELINE.read_text().split())
        contract = text.split(
            "Every Research, Build, Seed, Execute, and Group request", 1
        )[1]
        contract = contract.split("If the overall deadline expires", 1)[0]
        self.assertIn("`run_id`, `run_context_uri`, and stage inputs", contract)
        self.assertIn("Never copy shared context", contract)

    def test_handoff_has_no_run_environment_section(self):
        self.assertNotIn("## Run environment", HANDOFF.read_text())

    def test_setup_is_the_first_stage_and_runs_the_script_and_uploads_run_json(self):
        stage = setup_stage()
        self.assertIn("Runs as: coordinator-inline", stage)
        self.assertIn("setup_run.py", stage)
        self.assertIn('setup_run.py" init', stage)
        self.assertIn("--repository", stage)
        self.assertIn("run.json", stage)

    def test_stages_read_time_limits_from_run_json_and_never_pick_a_setup_file(self):
        for path in sorted((ROOT / "skills").glob("*/SKILL.md")):
            with self.subTest(skill=path.parent.name):
                self.assertNotRegex(path.read_text(), r"setup(-pr|-feature)?\.json")
        execute = (
            ROOT / "skills" / "agentic-testing-execute-web" / "SKILL.md"
        ).read_text()
        self.assertIn(
            "`timeout_minutes` (`run.timeouts_minutes.execute`) minutes in total",
            execute,
        )


if __name__ == "__main__":
    unittest.main()
