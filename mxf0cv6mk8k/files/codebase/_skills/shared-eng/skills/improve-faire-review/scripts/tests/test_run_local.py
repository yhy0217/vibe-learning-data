#!/usr/bin/env python3
"""Tests for run_local.py — CLI, Slack/GitHub input parsing, dry-run, prereqs."""
from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest
import urllib.parse
from pathlib import Path
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import run_local  # noqa: E402


class HelpAndParseTests(unittest.TestCase):
    def test_help_lists_dry_run_and_concern(self) -> None:
        proc = subprocess.run(
            [sys.executable, str(SCRIPTS / "run_local.py"), "--help"],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertIn("--dry-run", proc.stdout)
        self.assertIn("--concern", proc.stdout)
        self.assertIn("--passes", proc.stdout)
        self.assertIn("Slack", proc.stdout)
        self.assertIn("merged-PR recovery", proc.stdout)

    def test_extract_github_comment_urls_from_free_text(self) -> None:
        text = (
            "see https://github.com/Faire/backend/pull/299636#discussion_r4048153284 "
            "and also (https://github.com/Faire/backend/pull/1#discussion_r2)."
        )
        urls = run_local.extract_github_comment_urls(text)
        self.assertEqual(
            urls[0],
            "https://github.com/Faire/backend/pull/299636#discussion_r4048153284",
        )
        self.assertEqual(
            urls[1], "https://github.com/Faire/backend/pull/1#discussion_r2"
        )

    def test_extract_files_tab_and_query_string_urls(self) -> None:
        text = (
            "https://github.com/Faire/backend/pull/123/files#discussion_r456 "
            "https://github.com/Faire/backend/pull/123/files#r789 "
            "https://github.com/Faire/backend/pull/123/files?w=1#discussion_r111"
        )
        urls = run_local.extract_github_comment_urls(text)
        self.assertEqual(
            urls,
            [
                "https://github.com/Faire/backend/pull/123/files#discussion_r456",
                "https://github.com/Faire/backend/pull/123/files#r789",
                "https://github.com/Faire/backend/pull/123/files?w=1#discussion_r111",
            ],
        )

    def test_extract_ignores_issuecomment_and_pullrequestreview(self) -> None:
        text = (
            "https://github.com/Faire/backend/pull/1#issuecomment-9 "
            "https://github.com/Faire/backend/pull/1#pullrequestreview-8 "
            "https://github.com/Faire/backend/pull/1#discussion_r7"
        )
        urls = run_local.extract_github_comment_urls(text)
        self.assertEqual(
            urls, ["https://github.com/Faire/backend/pull/1#discussion_r7"]
        )

    def test_issuecomment_only_is_rejected(self) -> None:
        with self.assertRaises(SystemExit) as ctx:
            run_local.resolve_github_urls_from_inputs(
                ["https://github.com/Faire/backend/pull/1#issuecomment-9"],
                None,
            )
        self.assertIn("issuecomment", str(ctx.exception).lower())

    def test_parse_slack_permalink(self) -> None:
        channel, ts, thread = run_local.parse_slack_permalink(
            "https://faire.slack.com/archives/C0123ABCDE/p1787241178235999"
            "?thread_ts=1787241178.235999"
        )
        self.assertEqual(channel, "C0123ABCDE")
        self.assertEqual(ts, "1787241178.235999")
        self.assertEqual(thread, "1787241178.235999")

    def test_classify_files_tab_url_as_github_comment(self) -> None:
        gh, slack, leftover = run_local.classify_inputs(
            ["https://github.com/Faire/backend/pull/123/files#discussion_r456"]
        )
        self.assertEqual(len(gh), 1)
        self.assertEqual(slack, [])
        self.assertEqual(leftover, [])

    def test_classify_mixed_inputs(self) -> None:
        gh, slack, leftover = run_local.classify_inputs(
            [
                "https://github.com/Faire/backend/pull/1#discussion_r2",
                "https://faire.slack.com/archives/C1/p1787241178235999",
                "please stop flagging this",
            ]
        )
        self.assertEqual(len(gh), 1)
        self.assertEqual(len(slack), 1)
        self.assertEqual(leftover, ["please stop flagging this"])

    def test_slack_without_token_or_github_url_exits(self) -> None:
        with patch.dict(os.environ, {}, clear=False):
            for name in run_local._SLACK_TOKEN_VARS:
                os.environ.pop(name, None)
            with self.assertRaises(SystemExit) as ctx:
                run_local.resolve_github_urls_from_inputs(
                    ["https://faire.slack.com/archives/C1/p1787241178235999"],
                    None,
                )
        self.assertIn("SLACK_BOT_TOKEN", str(ctx.exception))

    def test_mixed_github_url_and_slack_without_token_keeps_github_url(self) -> None:
        with patch.dict(os.environ, {}, clear=False):
            for name in run_local._SLACK_TOKEN_VARS:
                os.environ.pop(name, None)
            urls = run_local.resolve_github_urls_from_inputs(
                [
                    "https://github.com/Faire/backend/pull/1#discussion_r2",
                    "https://faire.slack.com/archives/C1/p1787241178235999",
                ],
                None,
            )
        self.assertEqual(
            urls, ["https://github.com/Faire/backend/pull/1#discussion_r2"]
        )

    def test_slack_text_with_embedded_github_url(self) -> None:
        text = (
            "https://faire.slack.com/archives/C1/p1787241178235999 "
            "https://github.com/Faire/backend/pull/9#discussion_r8"
        )
        urls = run_local.resolve_github_urls_from_inputs([], text)
        self.assertEqual(
            urls,
            ["https://github.com/Faire/backend/pull/9#discussion_r8"],
        )

    def test_slack_replies_follow_has_more_cursor(self) -> None:
        pages = [
            {
                "ok": True,
                "has_more": True,
                "response_metadata": {"next_cursor": "page2"},
                "messages": [{"text": "no link on page 1"}],
            },
            {
                "ok": True,
                "has_more": False,
                "messages": [
                    {
                        "text": "see https://github.com/Faire/backend/pull/1#discussion_r99"
                    }
                ],
            },
        ]
        seen: list[str] = []

        def fake_get(url: str, token: str) -> dict:
            seen.append(url)
            return pages[len(seen) - 1]

        with patch.object(run_local, "_slack_get_json", side_effect=fake_get):
            text = run_local.fetch_slack_thread_text(
                "https://faire.slack.com/archives/C1/p1787241178235999",
                "tok",
            )
        self.assertEqual(len(seen), 2)
        self.assertIn("cursor=page2", seen[1])
        self.assertIn("discussion_r99", text)

    def test_slack_reply_ts_refetches_parent_thread(self) -> None:
        reply_ts = "1787241178.235999"
        parent_ts = "1787241000.111111"
        permalink = (
            "https://faire.slack.com/archives/C1/" f"p{reply_ts.replace('.', '')}"
        )
        by_ts = {
            reply_ts: {
                "ok": True,
                "has_more": False,
                "messages": [
                    {
                        "ts": reply_ts,
                        "thread_ts": parent_ts,
                        "text": "this reply has no github url",
                    }
                ],
            },
            parent_ts: {
                "ok": True,
                "has_more": False,
                "messages": [
                    {
                        "ts": parent_ts,
                        "thread_ts": parent_ts,
                        "text": "parent",
                    },
                    {
                        "ts": reply_ts,
                        "thread_ts": parent_ts,
                        "text": (
                            "see https://github.com/Faire/backend/pull/1"
                            "#discussion_r99"
                        ),
                    },
                ],
            },
        }
        seen: list[str] = []

        def fake_get(url: str, token: str) -> dict:
            seen.append(url)
            qs = urllib.parse.parse_qs(urllib.parse.urlparse(url).query)
            return by_ts[qs["ts"][0]]

        with patch.object(run_local, "_slack_get_json", side_effect=fake_get):
            text = run_local.fetch_slack_thread_text(permalink, "tok")
        self.assertEqual(len(seen), 2)
        self.assertIn(f"ts={reply_ts}", seen[0])
        self.assertIn(f"ts={parent_ts}", seen[1])
        self.assertIn("discussion_r99", text)


class DryRunTests(unittest.TestCase):
    def test_dry_run_writes_plan_without_anthropic_key(self) -> None:
        env = os.environ.copy()
        env.pop("ANTHROPIC_API_KEY", None)
        with tempfile.TemporaryDirectory() as tmp:
            log_dir = Path(tmp) / "logs"
            plan = {
                "repo": "backend",
                "commit_sha": "d" * 40,
                "base_sha": "a" * 40,
                "assertions": [
                    {
                        "id": "a1",
                        "polarity": "suppress",
                        "file_path": "foo.sql",
                        "line_hint": [2, 2],
                        "concern": "false join claim",
                        "source": "https://github.com/Faire/backend/pull/1#discussion_r2",
                    }
                ],
            }
            plan_in = Path(tmp) / "in.json"
            plan_in.write_text(json.dumps(plan))
            proc = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPTS / "run_local.py"),
                    "--plan",
                    str(plan_in),
                    "--dry-run",
                    "--log-dir",
                    str(log_dir),
                    "--slug",
                    "unit-dry-run",
                    "--repo-dir",
                    str(Path(tmp) / "missing-checkout"),
                    "--shared-eng",
                    str(SCRIPTS.parent.parent.parent),
                ],
                capture_output=True,
                text=True,
                check=False,
                env=env,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            written = json.loads(proc.stdout)
            self.assertEqual(written["assertions"][0]["concern"], "false join claim")
            self.assertIn("ANTHROPIC_API_KEY", proc.stderr)
            self.assertIn("unset", proc.stderr)
            log = log_dir / "unit-dry-run.md"
            self.assertTrue(log.is_file(), proc.stderr)
            self.assertIn("false join claim", log.read_text())

    def test_plan_concern_override_replaces_frozen_concern(self) -> None:
        env = os.environ.copy()
        env.pop("ANTHROPIC_API_KEY", None)
        with tempfile.TemporaryDirectory() as tmp:
            log_dir = Path(tmp) / "logs"
            plan = {
                "repo": "backend",
                "commit_sha": "d" * 40,
                "base_sha": "a" * 40,
                "assertions": [
                    {
                        "id": "a1",
                        "polarity": "suppress",
                        "file_path": "foo.sql",
                        "line_hint": [2, 2],
                        "concern": "full comment body that is too broad",
                        "source": "https://github.com/Faire/backend/pull/1#discussion_r2",
                    }
                ],
            }
            plan_in = Path(tmp) / "in.json"
            plan_in.write_text(json.dumps(plan))
            proc = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPTS / "run_local.py"),
                    "--plan",
                    str(plan_in),
                    "--concern",
                    "narrow disputed mechanism",
                    "--dry-run",
                    "--log-dir",
                    str(log_dir),
                    "--slug",
                    "unit-plan-concern",
                    "--repo-dir",
                    str(Path(tmp) / "missing-checkout"),
                    "--shared-eng",
                    str(SCRIPTS.parent.parent.parent),
                ],
                capture_output=True,
                text=True,
                check=False,
                env=env,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            written = json.loads(proc.stdout)
            self.assertEqual(
                written["assertions"][0]["concern"], "narrow disputed mechanism"
            )
            self.assertIn("--concern replaced", proc.stderr)
            self.assertIn(
                "narrow disputed mechanism",
                (log_dir / "unit-plan-concern.md").read_text(),
            )

    def test_eval_without_key_fails(self) -> None:
        env = os.environ.copy()
        env.pop("ANTHROPIC_API_KEY", None)
        with tempfile.TemporaryDirectory() as tmp:
            plan = {
                "repo": "backend",
                "commit_sha": "d" * 40,
                "base_sha": "a" * 40,
                "assertions": [
                    {
                        "id": "a1",
                        "polarity": "suppress",
                        "file_path": "foo.sql",
                        "line_hint": [2, 2],
                        "concern": "x",
                        "source": "https://github.com/Faire/backend/pull/1#discussion_r2",
                    }
                ],
            }
            plan_in = Path(tmp) / "in.json"
            plan_in.write_text(json.dumps(plan))
            proc = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPTS / "run_local.py"),
                    "--plan",
                    str(plan_in),
                    "--passes",
                    "1",
                    "--log-dir",
                    str(Path(tmp) / "logs"),
                    "--repo-dir",
                    tmp,
                    "--shared-eng",
                    str(SCRIPTS.parent.parent.parent),
                ],
                capture_output=True,
                text=True,
                check=False,
                env=env,
            )
        self.assertNotEqual(proc.returncode, 0)
        self.assertIn("ANTHROPIC_API_KEY", proc.stderr)
        self.assertIn("prerequisites failed", proc.stderr)

    def test_slug_from_comment_url(self) -> None:
        plan = {
            "repo": "backend",
            "commit_sha": "d" * 40,
            "assertions": [
                {
                    "source": "https://github.com/Faire/backend/pull/299636#discussion_r4048153284"
                }
            ],
        }
        self.assertEqual(run_local.slug_for_plan(plan), "backend-299636-r4048153284")

    def test_explicit_sha_mode_requires_concern(self) -> None:
        proc = subprocess.run(
            [
                sys.executable,
                str(SCRIPTS / "run_local.py"),
                "--dry-run",
                "--repo",
                "backend",
                "--commit-sha",
                "d" * 40,
                "--base-sha",
                "a" * 40,
            ],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertNotEqual(proc.returncode, 0)
        self.assertIn("--concern", proc.stderr)


class RunOrchestratorPassTests(unittest.TestCase):
    def _run(self, returncode: int, stdout: str):
        proc = subprocess.CompletedProcess(
            args=[], returncode=returncode, stdout=stdout, stderr=""
        )
        with patch.object(run_local.subprocess, "run", return_value=proc):
            return run_local.run_orchestrator_pass(
                repo="backend",
                commit_sha="a" * 40,
                base_sha="b" * 40,
                shared_eng=Path("/se"),
                target_dir=Path("/t"),
                skill_patch=None,
            )

    def test_failure_after_the_artifact_dir_is_known_carries_it(self) -> None:
        with self.assertRaises(run_local.OrchestratorPassFailed) as ctx:
            self._run(1, "noise\n/t/.stored_answers/x\n")
        self.assertEqual(
            (ctx.exception.returncode, ctx.exception.artifact_dir),
            (1, "/t/.stored_answers/x"),
        )

    def test_failure_without_an_artifact_dir_exits(self) -> None:
        with self.assertRaises(SystemExit):
            self._run(1, "")

    def test_success_returns_the_last_stdout_line(self) -> None:
        self.assertEqual(
            self._run(0, "log line\n/t/.stored_answers/x\n"), "/t/.stored_answers/x"
        )


if __name__ == "__main__":
    unittest.main()
