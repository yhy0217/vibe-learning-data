#!/usr/bin/env python3
"""Tests for post_to_open_pr.py."""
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
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import post_to_open_pr  # noqa: E402

U1 = "https://github.com/Faire/a/pull/1#discussion_r12"
U2 = "https://github.com/Faire/a/pull/1#discussion_r123"
PLAN = {"skills": [{"skill_id": "s", "comments": [{"url": U1}, {"url": U2}]}]}


class PostToOpenPrTests(unittest.TestCase):
    def _main(
        self, carried: list[str], already_posted: str = "", signal: str | None = None
    ) -> tuple[dict, list]:
        calls: list = []

        def fake_run(args, **kwargs):
            if args[:3] == ["gh", "pr", "view"]:
                return subprocess.CompletedProcess(args, 0, already_posted, "")
            calls.append(args)
            return subprocess.CompletedProcess(args, 0, "", "")

        with tempfile.TemporaryDirectory() as tmp:
            plan = Path(tmp) / "plan.json"
            plan.write_text(
                json.dumps({**PLAN, **({"signal": signal} if signal else {})})
            )
            out = io.StringIO()
            argv = [
                "--plan",
                str(plan),
                "--skill-id",
                "s",
                "--pr-url",
                "https://x/pull/5",
            ]
            argv += [f"--carried={c}" for c in carried]
            with patch.object(
                post_to_open_pr.subprocess, "run", side_effect=fake_run
            ), contextlib.redirect_stdout(out):
                post_to_open_pr.main(argv)
        return json.loads(out.getvalue()), calls

    def test_posts_only_comments_the_pr_does_not_cover(self) -> None:
        result, calls = self._main([U1])
        self.assertEqual(result, {"posted": True, "new_comments": 1})
        body = calls[0][calls[0].index("--body") + 1]
        self.assertIn(f"- {U2}", body)
        self.assertNotIn(f"- {U1}\n", body)

    def test_wording_follows_the_signal(self) -> None:
        _result, calls = self._main([])
        self.assertIn("thumbs-down sweep", calls[0][calls[0].index("--body") + 1])
        self.assertIn("downvoted", calls[0][calls[0].index("--body") + 1])
        _result, calls = self._main([], signal="rejected")
        body = calls[0][calls[0].index("--body") + 1]
        self.assertIn("low-acceptance sweep", body)
        self.assertIn("not addressed in the same PR, so they count as rejected", body)

    def test_a_url_an_earlier_run_posted_is_not_posted_again(self) -> None:
        result, calls = self._main([], already_posted=f"found 1 more\n- {U2}\n")
        self.assertEqual(result, {"posted": True, "new_comments": 1})
        self.assertIn(f"- {U1}\n", calls[0][calls[0].index("--body") + 1])

    def test_a_posted_url_does_not_hide_a_longer_one(self) -> None:
        result, _calls = self._main([], already_posted=f"- {U1}\n")
        self.assertEqual(result, {"posted": True, "new_comments": 1})

    def test_nothing_new_posts_nothing(self) -> None:
        result, calls = self._main([U1, U2])
        self.assertEqual((result["posted"], calls), (False, []))


if __name__ == "__main__":
    unittest.main()
