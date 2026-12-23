#!/usr/bin/env python3
"""Tests for clear_work_dir.py."""
from __future__ import annotations

import contextlib
import io
import json
import os
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import clear_work_dir  # noqa: E402


class ClearWorkDirTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name).resolve()
        self.work = self.root / "work"
        previous = os.getcwd()
        os.chdir(self.root)
        self.addCleanup(os.chdir, previous)
        self.addCleanup(self.tmp.cleanup)

    def _main(self, work_dir: Path, skill_id: str) -> dict:
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            rc = clear_work_dir.main(
                ["--work-dir", str(work_dir), "--skill-id", skill_id]
            )
        self.assertEqual(rc, 0)
        return json.loads(out.getvalue())

    def test_removes_stale_artifacts_and_recreates_the_directory(self) -> None:
        stale = self.work / "s/verdicts"
        stale.mkdir(parents=True)
        (stale / "run3.json").write_text('{"passed": true}')
        result = self._main(self.work, "s")
        self.assertEqual(result, {"dir": str(self.work / "s"), "removed": True})
        self.assertTrue((self.work / "s").is_dir())
        self.assertEqual(list((self.work / "s").iterdir()), [])

    def test_missing_directory_is_created(self) -> None:
        result = self._main(self.work, "s")
        self.assertFalse(result["removed"])
        self.assertTrue((self.work / "s").is_dir())

    def test_refuses_the_working_directory_and_its_ancestors(self) -> None:
        for work_dir, skill_id in (
            (self.root.parent, self.root.name),
            (self.root, "."),
        ):
            with self.assertRaises(SystemExit):
                clear_work_dir.target_dir(work_dir, skill_id)

    def test_refuses_nested_or_git_targets(self) -> None:
        (self.work / "repo/.git").mkdir(parents=True)
        with self.assertRaises(SystemExit):
            clear_work_dir.target_dir(self.work, "repo")
        with self.assertRaises(SystemExit):
            clear_work_dir.target_dir(self.work, "a/b")


if __name__ == "__main__":
    unittest.main()
