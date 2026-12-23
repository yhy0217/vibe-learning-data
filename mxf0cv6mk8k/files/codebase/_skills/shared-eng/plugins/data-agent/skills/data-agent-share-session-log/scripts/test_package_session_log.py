#!/usr/bin/env python3
"""Tests for package_session_log.py."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import package_session_log as pkg  # noqa: E402

NONE = Path("/tmp/data-agent-share-session-log-missing")


def line(query: str, extra: str = "") -> str:
    text = f"<user_query>\n{query}\n</user_query>{extra}"
    return (
        json.dumps(
            {"role": "user", "message": {"content": [{"type": "text", "text": text}]}}
        )
        + "\n"
    )


def write(
    root: Path, session: str, text: str, parts: str = "proj/agent-transcripts"
) -> Path:
    path = root / parts / session / f"{session}.jsonl"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    return path


class RedactTests(unittest.TestCase):
    def test_removes_secrets(self) -> None:
        # Built from fragments so secret scanners do not flag this file.
        body = "FAKE" * 6
        jwt = ".".join(["eyJ" + body, "eyJ" + body, body])
        secrets = [
            "sk" + "-" + body,
            "xox" + "b-" + body,
            "gh" + "p_" + body,
            "Bear" + "er " + body,
            "AK" + "IA" + "FAKEFAKEFAKEFAKE",
            jwt,
            "api_key=" + body,
            '"access_token": "' + body + '"',
            json.dumps('{"password": "' + body + '"}'),
            "-----BEGIN "
            + "PRIVATE KEY-----\n"
            + body
            + "\n-----END "
            + "PRIVATE KEY-----",
        ]
        text, count = pkg.redact(" ".join(secrets))
        self.assertGreater(count, 0)
        self.assertNotIn("FAKE", text)

    def test_removes_connection_string_password(self) -> None:
        url = "snowflake://analyst:" + "FAKE" * 3 + "@faire.us-east-1/analytics"
        text, count = pkg.redact(f"connect with {url}")
        self.assertEqual(count, 1)
        self.assertEqual(
            text,
            "connect with snowflake://analyst:[REDACTED]@faire.us-east-1/analytics",
        )

    def test_removes_connection_string_password_with_at_or_slash(self) -> None:
        for password in ("p@ss" + "FAKE", "pa/ss" + "FAKE", "a@b/c@d" + "FAKE"):
            with self.subTest(password=password):
                text, count = pkg.redact(f"postgres://u:{password}@host/db")
                self.assertEqual(count, 1)
                self.assertEqual(text, "postgres://u:[REDACTED]@host/db")

    def test_keeps_everything_else(self) -> None:
        blob = "x" * 100_000 + " SELECT 1 FROM ads.spend"
        self.assertEqual(pkg.redact(blob), (blob, 0))


class PickTests(unittest.TestCase):
    def pick(self, root: Path, needle: str, cwd: str = "/proj") -> dict:
        chosen = pkg.pick(root, NONE, NONE, needle, cwd)
        assert chosen is not None
        return chosen

    def test_prefers_needle_over_newer_log(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            mine = write(root, "mine", line("What was ads spend last week?"))
            write(root, "newer", line("something else"))
            chosen = self.pick(root, "What was ads spend last week?")
            self.assertEqual(chosen["path"], mine)
            self.assertEqual(chosen["match"], "needle")
            self.assertEqual(chosen["product"], "cursor")

    def test_matches_needle_past_snippet_length(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tail = "unique-question-xyz"
            write(root, "sid", line("lead-in " * 100 + tail))
            self.assertEqual(self.pick(root, "lead-in " * 5)["match"], "needle")

    def test_short_first_message_does_not_match_longer_needle(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, "short", line("hi"))
            chosen = self.pick(root, "hi, how is this going with ads spend?")
            self.assertEqual(chosen["match"], "mtime_fallback")

    def test_falls_back_to_newest(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, "sid", line("hello"))
            self.assertEqual(
                self.pick(root, "not in any log")["match"], "mtime_fallback"
            )

    def test_skips_subagents_and_compaction(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            keep = write(root, "abc", line("hi"))
            write(root, "abc/subagents", line("hi"))
            write(root, "abc/compaction", line("hi"))
            self.assertEqual(
                [(p, product) for p, _, product in pkg.transcripts(root, NONE, NONE)],
                [(keep, "cursor")],
            )

    def test_log_without_user_message_is_not_a_match(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, "empty", "")
            self.assertEqual(
                self.pick(root, "some question")["match"], "mtime_fallback"
            )

    def test_none_when_empty(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            self.assertIsNone(pkg.pick(Path(tmp), NONE, NONE, "x", ""))


class ClaudeSurfaceTests(unittest.TestCase):
    def test_claude_code_vs_cowork_under_projects(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            code = root / "projects" / "-Users-me-repos-app" / "code.jsonl"
            cowork = (
                root
                / "projects"
                / "-Users-me-Library-Application-Support-Claude-scratch-workspaces-abc"
                / "cowork.jsonl"
            )
            for path, text in ((code, line("code q")), (cowork, line("cowork q"))):
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text, encoding="utf-8")
            found = {
                (product, path.name)
                for path, _, product in pkg.transcripts(NONE, root, NONE)
            }
            self.assertEqual(
                found, {("claude", "code.jsonl"), ("claude_cowork", "cowork.jsonl")}
            )

    def test_local_agent_mode_sessions_are_cowork(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            app = Path(tmp) / "Claude"
            path = (
                app
                / "local-agent-mode-sessions"
                / "u"
                / "s"
                / "local_1"
                / ".claude"
                / "projects"
                / "proj"
                / "sess.jsonl"
            )
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(line("pagerduty question"), encoding="utf-8")
            chosen = pkg.pick(NONE, NONE, NONE, "pagerduty question", "", [app])
            assert chosen is not None
            self.assertEqual(chosen["product"], "claude_cowork")
            self.assertEqual(chosen["match"], "needle")


if __name__ == "__main__":
    unittest.main()
