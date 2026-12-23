#!/usr/bin/env python3
"""Checks that script and policy references in the data-seeder plugin resolve inside the plugin."""

import os
import re
import unittest
from pathlib import Path

SKILLS = Path(__file__).resolve().parents[2]
SCRIPT_REFERENCE = re.compile(
    r"\[([a-z0-9-]+) skill folder\]/(scripts/[A-Za-z0-9._-]+)"
)


class SkillReferencesTest(unittest.TestCase):
    def test_skill_folder_script_references_resolve_to_executables(self) -> None:
        references = {
            (doc.relative_to(SKILLS), skill, script)
            for doc in SKILLS.rglob("*.md")
            for skill, script in SCRIPT_REFERENCE.findall(doc.read_text())
        }

        self.assertTrue(references, "no skill-folder script references found")
        for doc, skill, script in sorted(references):
            with self.subTest(doc=str(doc), script=f"{skill}/{script}"):
                target = SKILLS / skill / script
                self.assertTrue(target.is_file(), f"{target} does not exist")
                self.assertTrue(
                    os.access(target, os.X_OK), f"{target} is not executable"
                )

    def test_execution_policy_is_reachable_from_data_seeding(self) -> None:
        self.assertIn(
            "`references/run-script.md`",
            (SKILLS / "data-seeding" / "SKILL.md").read_text(),
        )
        policy = (SKILLS / "data-seeding" / "references" / "run-script.md").read_text()
        self.assertIn("agent_shell_unresponsive", policy)


if __name__ == "__main__":
    unittest.main()
