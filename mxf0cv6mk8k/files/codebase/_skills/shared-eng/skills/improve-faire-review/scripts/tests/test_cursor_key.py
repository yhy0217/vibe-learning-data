#!/usr/bin/env python3
"""Tests for cursor_key.py — key variable order, trimming, child env, CLI."""
from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import cursor_key  # noqa: E402

_KEY_VARS = ("FAIRE_REVIEW_CURSOR_API_KEY", "CURSOR_API_KEY", "OTHER_KEY")


class CursorKeyTests(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)
        env = patch.dict(os.environ, {}, clear=False)
        env.start()
        self.addCleanup(env.stop)
        for name in _KEY_VARS:
            os.environ.pop(name, None)

    def _profile(self, text: str) -> Path:
        path = self.tmp / "profile.yaml"
        path.write_text(text)
        return path

    def test_key_vars_reads_profile_field(self) -> None:
        profile = self._profile(
            "name: x\nclient_type: cursor\n"
            "# a comment\n"
            "cursor_api_key_env_var: FAIRE_REVIEW_CURSOR_API_KEY  # own key\n"
        )
        self.assertEqual(
            cursor_key.key_vars(profile),
            ("FAIRE_REVIEW_CURSOR_API_KEY", "CURSOR_API_KEY"),
        )

    def test_key_vars_follows_a_renamed_variable(self) -> None:
        profile = self._profile('cursor_api_key_env_var: "OTHER_KEY"\n')
        self.assertEqual(cursor_key.key_vars(profile), ("OTHER_KEY", "CURSOR_API_KEY"))

    def test_key_vars_without_field_or_profile(self) -> None:
        self.assertEqual(
            cursor_key.key_vars(self._profile("name: x\n")), ("CURSOR_API_KEY",)
        )
        self.assertEqual(
            cursor_key.key_vars(self.tmp / "missing.yaml"), ("CURSOR_API_KEY",)
        )

    def test_key_vars_ignores_nested_field(self) -> None:
        profile = self._profile("defaults:\n  cursor_api_key_env_var: OTHER_KEY\n")
        self.assertEqual(cursor_key.key_vars(profile), ("CURSOR_API_KEY",))

    def test_resolve_prefers_profile_variable(self) -> None:
        profile = self._profile("cursor_api_key_env_var: FAIRE_REVIEW_CURSOR_API_KEY\n")
        os.environ["FAIRE_REVIEW_CURSOR_API_KEY"] = "review-key"
        os.environ["CURSOR_API_KEY"] = "shared-key"
        self.assertEqual(
            cursor_key.resolve(profile), ("FAIRE_REVIEW_CURSOR_API_KEY", "review-key")
        )

    def test_resolve_trims_and_falls_back(self) -> None:
        profile = self._profile("cursor_api_key_env_var: FAIRE_REVIEW_CURSOR_API_KEY\n")
        os.environ["FAIRE_REVIEW_CURSOR_API_KEY"] = "  "
        os.environ["CURSOR_API_KEY"] = " shared-key\n"
        self.assertEqual(cursor_key.resolve(profile), ("CURSOR_API_KEY", "shared-key"))

    def test_resolve_none_when_unset(self) -> None:
        profile = self._profile("cursor_api_key_env_var: FAIRE_REVIEW_CURSOR_API_KEY\n")
        self.assertIsNone(cursor_key.resolve(profile))
        self.assertEqual(
            cursor_key.label(profile), "FAIRE_REVIEW_CURSOR_API_KEY or CURSOR_API_KEY"
        )

    def test_child_env_sets_checked_key_under_every_variable(self) -> None:
        profile = self._profile("cursor_api_key_env_var: FAIRE_REVIEW_CURSOR_API_KEY\n")
        os.environ["FAIRE_REVIEW_CURSOR_API_KEY"] = " review-key\n"
        os.environ["CURSOR_API_KEY"] = "shared-key"
        env = cursor_key.child_env(profile)
        self.assertEqual(env["FAIRE_REVIEW_CURSOR_API_KEY"], "review-key")
        self.assertEqual(env["CURSOR_API_KEY"], "review-key")

    def test_prerequisite_row(self) -> None:
        profile = self._profile("cursor_api_key_env_var: FAIRE_REVIEW_CURSOR_API_KEY\n")
        self.assertEqual(
            cursor_key.prerequisite_row(profile, "unset"),
            ("FAIRE_REVIEW_CURSOR_API_KEY or CURSOR_API_KEY", False, "unset"),
        )
        os.environ["CURSOR_API_KEY"] = "shared-key"
        with patch.object(cursor_key, "_probe", return_value=(True, "HTTP 200")):
            name, ok, detail = cursor_key.prerequisite_row(profile, "unset")
        self.assertEqual((name, ok), ("CURSOR_API_KEY", True))
        self.assertIn("HTTP 200", detail)

    def test_cli(self) -> None:
        profile = self._profile("cursor_api_key_env_var: FAIRE_REVIEW_CURSOR_API_KEY\n")
        script = str(SCRIPTS / "cursor_key.py")
        env = dict(os.environ, CURSOR_API_KEY=" shared-key ")
        key = subprocess.run(
            [sys.executable, script, "key", str(profile)],
            capture_output=True,
            text=True,
            check=False,
            env=env,
        )
        self.assertEqual((key.returncode, key.stdout), (0, "shared-key\n"))
        names = subprocess.run(
            [sys.executable, script, "vars", str(profile)],
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertEqual(
            names.stdout.split(), ["FAIRE_REVIEW_CURSOR_API_KEY", "CURSOR_API_KEY"]
        )
        unset = subprocess.run(
            [sys.executable, script, "key", str(profile)],
            capture_output=True,
            text=True,
            check=False,
            env=dict(os.environ),
        )
        self.assertEqual((unset.returncode, unset.stdout), (1, ""))


if __name__ == "__main__":
    unittest.main()
