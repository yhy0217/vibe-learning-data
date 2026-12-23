#!/usr/bin/env python3
"""Tests for check_open_pr.py, capture_skill_patch.py and snapshot_tree.py."""
from __future__ import annotations

import contextlib
import io
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
for extra in (SCRIPTS, SCRIPTS / "tests"):
    if str(extra) not in sys.path:
        sys.path.insert(0, str(extra))

import capture_skill_patch  # noqa: E402
import check_open_pr  # noqa: E402
import snapshot_tree  # noqa: E402
from test_resolve_comment import _git, _init_repo  # noqa: E402


class CheckOpenPrTests(unittest.TestCase):
    def _run(self, rc: int, report: dict) -> dict:
        def fake_main(argv):
            self.assertIn("--check-only", argv)
            print(json.dumps(report))
            raise SystemExit(rc)

        out = io.StringIO()
        with patch.object(
            check_open_pr.open_skill_pr, "main", side_effect=fake_main
        ), contextlib.redirect_stdout(out):
            self.assertEqual(
                check_open_pr.main(["--skill-id", "x", "--repo", "backend"]), 0
            )
        return json.loads(out.getvalue())

    def test_weekly_runs_skip_always_review_skills(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            skill = root / "SKILL.md"
            skill.write_text("---\nname: broad\nalways_review: true\n---\nbody\n")
            weekly = root / "weekly.json"
            weekly.write_text(json.dumps({"signal": "rejected", "skills": []}))
            nightly = root / "nightly.json"
            nightly.write_text(json.dumps({"skills": []}))
            self.assertIn(
                "always_review", check_open_pr.weekly_skip_reason(weekly, skill)
            )
            self.assertIsNone(check_open_pr.weekly_skip_reason(nightly, skill))
            skill.write_text(
                "---\nname: block\nmetadata:\n  subject-reviewer:\n"
                "    always_review: true\n---\nbody\n"
            )
            self.assertIn(
                "always_review", check_open_pr.weekly_skip_reason(weekly, skill)
            )
            skill.write_text("---\nname: narrow\n---\nbody\n")
            self.assertIsNone(check_open_pr.weekly_skip_reason(weekly, skill))
            self.assertIsNone(check_open_pr.weekly_skip_reason(None, skill))

    def test_open_pr_is_reported_not_raised(self) -> None:
        report = {
            "outcome": "already_open",
            "pr_url": "u",
            "owner": "/o",
            "skill_dir": "s",
        }
        result = self._run(3, {**report, "carried": ["c1"], "updatable": True})
        self.assertEqual(
            result,
            {
                "already_open": True,
                "skip": False,
                "skip_reason": None,
                "pr_url": "u",
                "owner": "/o",
                "skill_dir": "s",
                "carried": ["c1"],
                "carried_rejected": [],
                "updatable": True,
            },
        )

    def test_clear(self) -> None:
        result = self._run(
            0, {"outcome": "clear", "pr_url": None, "owner": "/o", "skill_dir": "s"}
        )
        self.assertFalse(result["already_open"])

    def test_other_failures_propagate(self) -> None:
        with self.assertRaises(SystemExit):
            self._run(1, {})

    def test_string_exit_message_is_surfaced(self) -> None:
        with patch.object(
            check_open_pr.open_skill_pr,
            "main",
            side_effect=SystemExit("--skills-root is required"),
        ), self.assertRaises(SystemExit) as ctx:
            check_open_pr.main(["--skill-id", "x"])
        self.assertIn("failed (1)", str(ctx.exception.code))
        self.assertIn("--skills-root is required", str(ctx.exception.code))


class CaptureSkillPatchTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.owner = Path(self.tmp.name) / "owner"
        subprocess.run(["git", "init", "-q", "-b", "main", str(self.owner)], check=True)
        _init_repo(self.owner)
        (self.owner / ".agents/skills/s").mkdir(parents=True)
        (self.owner / ".agents/skills/s/SKILL.md").write_text(
            "---\nname: s\nmetadata:\n  version: 1\n---\nold\n"
        )
        (self.owner / "README.md").write_text("hi\n")
        _git(self.owner, "add", "-A")
        _git(self.owner, "commit", "-q", "-m", "seed")
        self.out = Path(self.tmp.name) / "skill.patch"

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _main(self, *extra: str) -> tuple[int, dict]:
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            rc = capture_skill_patch.main(
                [
                    "--owner",
                    str(self.owner),
                    "--skill-dir",
                    ".agents/skills/s",
                    "--out",
                    str(self.out),
                    *extra,
                ]
            )
        return rc, json.loads(out.getvalue())

    def test_captures_edit_and_restores_tree(self) -> None:
        (self.owner / ".agents/skills/s/SKILL.md").write_text(
            "---\nname: s\nmetadata:\n  version: 2\n---\nnew\n"
        )
        (self.owner / ".agents/skills/s/references").mkdir()
        (self.owner / ".agents/skills/s/references/notes.md").write_text("note\n")
        rc, result = self._main()
        self.assertEqual(rc, 0)
        self.assertEqual(
            sorted(result["files"]),
            [".agents/skills/s/SKILL.md", ".agents/skills/s/references/notes.md"],
        )
        patch_text = self.out.read_text()
        self.assertIn(
            "diff --git a/.agents/skills/s/SKILL.md b/.agents/skills/s/SKILL.md",
            patch_text,
        )
        self.assertIn("+++ b/.agents/skills/s/references/notes.md", patch_text)
        self.assertEqual(_git(self.owner, "status", "--porcelain"), "")
        self.assertEqual(_git(self.owner, "apply", "--check", str(self.out)), "")

    def test_captures_staged_edits(self) -> None:
        (self.owner / ".agents/skills/s/SKILL.md").write_text("staged\n")
        (self.owner / ".agents/skills/s/new.md").write_text("added\n")
        _git(self.owner, "add", "--", ".agents/skills/s")
        rc, result = self._main()
        self.assertEqual(rc, 0)
        self.assertGreater(result["lines_changed"], 0)
        patch_text = self.out.read_text()
        self.assertIn("+staged", patch_text)
        self.assertIn("+added", patch_text)
        self.assertEqual(_git(self.owner, "status", "--porcelain"), "")
        self.assertEqual(_git(self.owner, "apply", "--check", str(self.out)), "")

    def test_refuses_edits_outside_the_skill(self) -> None:
        (self.owner / ".agents/skills/s/SKILL.md").write_text("changed\n")
        (self.owner / "README.md").write_text("tampered\n")
        with self.assertRaises(SystemExit) as ctx:
            self._main()
        self.assertIn("README.md", str(ctx.exception))

    def test_no_change_reports_a_null_patch_without_failing(self) -> None:
        rc, result = self._main()
        self.assertEqual((rc, result["patch"], result["files"]), (0, None, []))
        self.assertFalse(self.out.exists())

    def _seed_run_files(self) -> Path:
        shared = Path(self.tmp.name) / "shared-eng/skills/other"
        shared.mkdir(parents=True)
        (self.owner / ".agents/skills/other").symlink_to(shared)
        (self.owner / ".stored_answers").mkdir()
        (self.owner / ".stored_answers/operations.json").write_text("{}\n")
        baseline = self._snapshot()
        self.assertEqual(len(json.loads(baseline.read_text())), 2)
        return baseline

    def test_baseline_ignores_files_the_run_created(self) -> None:
        baseline = self._seed_run_files()
        (self.owner / ".agents/skills/s/SKILL.md").write_text("changed\n")
        rc, result = self._main("--baseline", str(baseline))
        self.assertEqual((rc, result["files"]), (0, [".agents/skills/s/SKILL.md"]))
        self.assertIn("+changed", self.out.read_text())
        self.assertEqual(
            sorted(_git(self.owner, "status", "--porcelain").splitlines()),
            ["?? .agents/skills/other", "?? .stored_answers/"],
        )

    def test_baseline_refuses_a_changed_run_file(self) -> None:
        baseline = self._seed_run_files()
        (self.owner / ".stored_answers/operations.json").write_text("tampered\n")
        with self.assertRaises(SystemExit) as ctx:
            self._main("--baseline", str(baseline))
        self.assertIn(".stored_answers/operations.json", str(ctx.exception))

    def test_baseline_refuses_a_removed_run_file(self) -> None:
        baseline = self._seed_run_files()
        (self.owner / ".agents/skills/other").unlink()
        with self.assertRaises(SystemExit) as ctx:
            self._main("--baseline", str(baseline))
        self.assertIn(".agents/skills/other", str(ctx.exception))

    def test_baseline_still_refuses_new_edits_outside_the_skill(self) -> None:
        baseline = self._seed_run_files()
        (self.owner / "README.md").write_text("tampered\n")
        with self.assertRaises(SystemExit) as ctx:
            self._main("--baseline", str(baseline))
        self.assertIn("README.md", str(ctx.exception))
        self.assertNotIn(".stored_answers", str(ctx.exception))

    def _snapshot_args(self, baseline: Path) -> list[str]:
        return [
            "--owner",
            str(self.owner),
            "--skill-dir",
            ".agents/skills/s",
            "--out",
            str(baseline),
        ]

    def _snapshot(self) -> Path:
        baseline = Path(self.tmp.name) / "tree_baseline.json"
        with contextlib.redirect_stdout(io.StringIO()):
            snapshot_tree.main(self._snapshot_args(baseline))
        return baseline

    def test_baseline_refuses_an_edited_file_with_a_quoted_name(self) -> None:
        (self.owner / "notes dir").mkdir()
        (self.owner / "notes dir/a b.txt").write_text("before\n")
        baseline = self._snapshot()
        self.assertIn("notes dir/a b.txt", json.loads(baseline.read_text()).keys())
        (self.owner / "notes dir/a b.txt").write_text("after\n")
        with self.assertRaises(SystemExit) as ctx:
            self._main("--baseline", str(baseline))
        self.assertIn("notes dir/a b.txt", str(ctx.exception))

    def test_baseline_refuses_an_edit_inside_a_nested_checkout(self) -> None:
        nested = self.owner / "nested"
        subprocess.run(["git", "init", "-q", str(nested)], check=True)
        (nested / "file.txt").write_text("before\n")
        baseline = self._snapshot()
        (nested / "file.txt").write_text("after\n")
        with self.assertRaises(SystemExit) as ctx:
            self._main("--baseline", str(baseline))
        self.assertIn("nested", str(ctx.exception))

    def test_snapshot_refuses_a_dirty_skill_dir(self) -> None:
        (self.owner / ".agents/skills/s/draft.md").write_text("pre-existing\n")
        with self.assertRaises(SystemExit) as ctx:
            self._snapshot()
        self.assertIn(".agents/skills/s/draft.md", str(ctx.exception))

    def test_captures_a_rename_inside_the_skill_and_restores_it(self) -> None:
        _git(
            self.owner, "mv", ".agents/skills/s/SKILL.md", ".agents/skills/s/RENAMED.md"
        )
        rc, result = self._main()
        self.assertEqual(
            (rc, result["files"]),
            (0, [".agents/skills/s/RENAMED.md", ".agents/skills/s/SKILL.md"]),
        )
        self.assertEqual(_git(self.owner, "status", "--porcelain"), "")

    def test_captures_an_intent_to_add_rename_inside_the_skill(self) -> None:
        (self.owner / ".agents/skills/s/SKILL.md").rename(
            self.owner / ".agents/skills/s/RENAMED.md"
        )
        _git(self.owner, "add", "-N", ".agents/skills/s/RENAMED.md")
        rc, result = self._main()
        self.assertEqual(
            (rc, result["files"]),
            (0, [".agents/skills/s/RENAMED.md", ".agents/skills/s/SKILL.md"]),
        )
        self.assertEqual(_git(self.owner, "status", "--porcelain"), "")

    def test_refuses_a_rename_out_of_the_skill(self) -> None:
        _git(self.owner, "mv", ".agents/skills/s/SKILL.md", "MOVED.md")
        with self.assertRaises(SystemExit) as ctx:
            self._main()
        self.assertIn("MOVED.md", str(ctx.exception))

    def test_captures_a_deleted_skill_file(self) -> None:
        (self.owner / ".agents/skills/s/SKILL.md").unlink()
        rc, result = self._main()
        self.assertEqual((rc, result["files"]), (0, [".agents/skills/s/SKILL.md"]))
        self.assertIn("deleted file mode", self.out.read_text())
        self.assertEqual(_git(self.owner, "status", "--porcelain"), "")


if __name__ == "__main__":
    unittest.main()
