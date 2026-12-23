#!/usr/bin/env python3
"""Tests for assemble_evidence.py."""
from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import assemble_evidence  # noqa: E402

PLAN = {
    "skill_id": "s",
    "repo": "backend",
    "prs": [{"repo": "Faire/backend", "pr_number": 1}],
    "assertions": [
        {"id": "a1", "source": "https://x/pull/1#discussion_r1", "concern": "c1"},
        {"id": "a2", "source": "https://x/pull/1#discussion_r2", "concern": "c2"},
    ],
}
DIAGNOSIS = {"diagnosis": "d", "lever": "l"}


class AssembleTests(unittest.TestCase):
    def test_outcome_follows_the_patch_and_the_blocked_reason(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            patch_path = Path(tmp) / "skill.patch"
            patch_path.write_text("diff\n")
            self.assertEqual(
                assemble_evidence.assemble(PLAN, DIAGNOSIS, patch_path)["outcome"],
                "edited",
            )
            self.assertEqual(
                assemble_evidence.assemble(PLAN, DIAGNOSIS, None)["outcome"], "gave_up"
            )
            self.assertEqual(
                assemble_evidence.assemble(
                    PLAN, {"blocked_reason": "stage prompt"}, patch_path
                )["outcome"],
                "blocked",
            )

    def test_every_comment_is_listed_with_whether_the_edit_answers_it(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            patch_path = Path(tmp) / "skill.patch"
            patch_path.write_text("diff\n")
            evidence = assemble_evidence.assemble(
                PLAN,
                {**DIAGNOSIS, "not_addressed": {"a2": "needs a stage prompt"}},
                patch_path,
            )
        self.assertEqual(
            evidence["comment_urls"], [a["source"] for a in PLAN["assertions"]]
        )
        self.assertEqual([c["addressed"] for c in evidence["comments"]], [True, False])
        self.assertEqual(evidence["comments"][1]["why_not"], "needs a stage prompt")
        self.assertEqual(evidence["prs"], PLAN["prs"])

    def test_trimmed_reaches_the_evidence(self) -> None:
        evidence = assemble_evidence.assemble(
            PLAN, {**DIAGNOSIS, "trimmed": "It rewords one rule."}, None
        )
        self.assertEqual(evidence["trimmed"], "It rewords one rule.")

    def test_rejected_comments_reach_the_evidence(self) -> None:
        self.assertEqual(
            assemble_evidence.assemble(PLAN, DIAGNOSIS, None)["rejected_comments"], []
        )
        self.assertEqual(
            assemble_evidence.assemble({**PLAN, "rejected": ["u"]}, DIAGNOSIS, None)[
                "rejected_comments"
            ],
            ["u"],
        )

    def test_summaries_reach_the_comments(self) -> None:
        evidence = assemble_evidence.assemble(
            PLAN, {**DIAGNOSIS, "summaries": {"a1": "Claimed x."}}, None
        )
        self.assertEqual(
            [c.get("summary") for c in evidence["comments"]], ["Claimed x.", None]
        )


class MainTests(unittest.TestCase):
    def _run(self, diagnosis: object, with_patch: bool = True) -> tuple[int, dict]:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "plan.json").write_text(json.dumps(PLAN))
            (root / "diagnosis.json").write_text(json.dumps(diagnosis))
            (root / "skill.patch").write_text("diff\n")
            argv = [
                "--plan",
                str(root / "plan.json"),
                "--diagnosis",
                str(root / "diagnosis.json"),
                "--out",
                str(root / "evidence.json"),
            ]
            argv += ["--patch", str(root / "skill.patch") if with_patch else ""]
            with patch("sys.stdout"):
                rc = assemble_evidence.main(argv)
            return rc, json.loads((root / "evidence.json").read_text())

    def test_writes_evidence(self) -> None:
        rc, evidence = self._run(DIAGNOSIS)
        self.assertEqual((rc, evidence["outcome"]), (0, "edited"))
        self.assertEqual(
            self._run(DIAGNOSIS, with_patch=False)[1]["outcome"], "gave_up"
        )

    def test_no_edit_addresses_no_comment(self) -> None:
        evidence = assemble_evidence.assemble(
            PLAN, {"blocked_reason": "stage prompt"}, None
        )
        self.assertEqual([c["addressed"] for c in evidence["comments"]], [False, False])

    def test_incomplete_or_non_object_diagnosis_fails_closed(self) -> None:
        for bad in (
            {},
            {"diagnosis": "d"},
            None,
            [],
            "text",
            {**DIAGNOSIS, "not_addressed": ["a1"]},
            {**DIAGNOSIS, "not_addressed": {"2": "keyed by number, not by id"}},
            {**DIAGNOSIS, "summaries": ["Claimed x."]},
        ):
            with self.assertRaises(SystemExit):
                self._run(bad)


if __name__ == "__main__":
    unittest.main()
