#!/usr/bin/env python3
"""Tests for resolve_comment.py — parse, clean, merge-base, concern override."""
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

import resolve_comment  # noqa: E402


def _git(repo: Path, *args: str) -> str:
    proc = subprocess.run(
        ["git", "-C", str(repo), *args],
        capture_output=True,
        text=True,
        check=True,
    )
    return proc.stdout.strip()


def _init_repo(path: Path) -> None:
    subprocess.run(["git", "init", "-q", "-b", "main", str(path)], check=True)
    _git(path, "config", "user.email", "test@example.com")
    _git(path, "config", "user.name", "Test")
    _git(path, "config", "commit.gpgsign", "false")


class ParseAndCleanTests(unittest.TestCase):
    def test_parse_discussion_r_url(self) -> None:
        owner, repo, pr, cid = resolve_comment._parse_url(
            "https://github.com/Faire/backend/pull/299636#discussion_r4048153284"
        )
        self.assertEqual(
            (owner, repo, pr, cid), ("Faire", "backend", 299636, 4048153284)
        )

    def test_parse_rejects_pr_url_without_comment_id(self) -> None:
        with self.assertRaises(SystemExit) as ctx:
            resolve_comment._parse_url("https://github.com/Faire/backend/pull/299636")
        self.assertIn("comment id", str(ctx.exception))

    def test_parse_rejects_issuecomment_url(self) -> None:
        with self.assertRaises(SystemExit) as ctx:
            resolve_comment._parse_url(
                "https://github.com/Faire/backend/pull/1#issuecomment-99"
            )
        self.assertIn("issuecomment", str(ctx.exception).lower())

    def test_parse_files_tab_hash_r(self) -> None:
        owner, repo, pr, cid = resolve_comment._parse_url(
            "https://github.com/Faire/backend/pull/123/files#r456"
        )
        self.assertEqual((owner, repo, pr, cid), ("Faire", "backend", 123, 456))

    def test_clean_body_strips_emoji_attribution_and_trailers(self) -> None:
        body = (
            "🟠 `batch_scope_token` is varchar(63).\n"
            "MySQL cannot join varchar(63) with varchar(32).\n"
            "\n---\n"
            "*Faire Review (AI)*\n"
            "\n[//]: # (faire-review-finding-id: abc)\n"
        )
        cleaned = resolve_comment._clean_body(body)
        self.assertIn("MySQL cannot join", cleaned)
        self.assertNotIn("Faire Review", cleaned)
        self.assertNotIn("faire-review-finding-id", cleaned)
        self.assertFalse(cleaned.startswith("🟠"))

    def test_clean_body_strips_finding_type_badge_row(self) -> None:
        body = (
            '<picture><source media="(prefers-color-scheme: dark)" '
            'srcset="https://img.shields.io/badge/Edge%20case-6e7681?style=flat">'
            '<img alt="Edge case" '
            'src="https://img.shields.io/badge/Edge%20case-57606a?style=flat">'
            "</picture>\n\n"
            "🟠 **Problem:** A 429 drops the rest of the transcript.\n"
            "\n---\n"
            "*Faire Review (AI)*\n"
        )
        cleaned = resolve_comment._clean_body(body)
        self.assertEqual(
            cleaned, "**Problem:** A 429 drops the rest of the transcript."
        )

    def test_clean_body_strips_a_row_of_linked_badges(self) -> None:
        body = (
            '<a href="https://github.com/Faire/shared-eng/blob/main/BADGES.md">'
            '<picture><source media="(prefers-color-scheme: dark)" '
            'srcset="https://img.shields.io/badge/P1-Edge%20case-1b4b91?style=flat">'
            '<img alt="P1: Edge case" '
            'src="https://img.shields.io/badge/P1-Edge%20case-ddf4ff?style=flat">'
            "</picture></a> "
            '<a href="https://github.com/Faire/shared-eng/blob/main/SKILL.md">'
            '<picture><img alt="languages-python" src="x"></picture></a>\n\n'
            "> [!CAUTION]\n"
            "> **Problem:** A 429 drops the rest of the transcript.\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**Problem:** A 429 drops the rest of the transcript.",
        )

    def test_clean_body_strips_type_badge_row_above_badges_and_alert(self) -> None:
        body = (
            '<picture><source media="(prefers-color-scheme: dark)" '
            'srcset="https://img.shields.io/badge/Edge%20case-6e7681?style=flat">'
            '<img alt="Edge case" '
            'src="https://img.shields.io/badge/Edge%20case-57606a?style=flat">'
            "</picture>\n\n"
            "<kbd>P2</kbd> <kbd>languages-python</kbd>\n"
            "\n"
            "> [!WARNING]\n"
            "> **Problem:** A 429 drops the rest of the transcript.\n"
            "\n---\n"
            "*Faire Review (AI)*\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**Problem:** A 429 drops the rest of the transcript.",
        )

    def test_clean_body_strips_one_row_of_badges_and_alert(self) -> None:
        def badge(label: str) -> str:
            return (
                '<picture><source media="(prefers-color-scheme: dark)" '
                f'srcset="https://img.shields.io/badge/{label}-6e7681?style=flat">'
                f'<img alt="{label}" '
                f'src="https://img.shields.io/badge/{label}-57606a?style=flat">'
                "</picture>"
            )

        body = (
            f"{badge('Mismatch')} {badge('P2')} {badge('languages--python')}\n"
            "\n"
            "> [!WARNING]\n"
            "> **Problem:** A 429 drops the rest of the transcript.\n"
            "\n---\n"
            "*Faire Review (AI)*\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**Problem:** A 429 drops the rest of the transcript.",
        )

    def test_clean_body_strips_a_pr_bot_badge_row_and_alert(self) -> None:
        def badge(tone: str, label: str, alt: str) -> str:
            base = f"https://pr-bot.faire.team/badge/v1/{tone}/{label}"
            return (
                '<picture><source media="(prefers-color-scheme: dark)" '
                f'srcset="{base}.dark.svg">'
                f'<img alt="{alt}" src="{base}.light.svg">'
                "</picture>"
            )

        body = (
            f"{badge('warning', 'P2', 'P2')} "
            f"{badge('info', 'Doc%20vs.%20code', 'Doc vs. code')} "
            f"{badge('neutral', 'languages-python', 'languages-python')}\n"
            "\n"
            "> [!WARNING]\n"
            "> **Problem:** A 429 drops the rest of the transcript.\n"
            "\n---\n"
            "*Faire Review (AI)*\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**Problem:** A 429 drops the rest of the transcript.",
        )

    def test_clean_body_strips_a_row_ending_in_the_low_confidence_badge(
        self,
    ) -> None:
        def shields(label: str, light: str = "57606a", dark: str = "6e7681") -> str:
            return (
                '<picture><source media="(prefers-color-scheme: dark)" '
                f'srcset="https://img.shields.io/badge/{label}-{dark}?style=flat">'
                f'<img alt="{label}" '
                f'src="https://img.shields.io/badge/{label}-{light}?style=flat">'
                "</picture>"
            )

        def pr_bot(tone: str, label: str, alt: str) -> str:
            base = f"https://pr-bot.faire.team/badge/v1/{tone}/{label}"
            return (
                '<picture><source media="(prefers-color-scheme: dark)" '
                f'srcset="{base}.dark.svg">'
                f'<img alt="{alt}" src="{base}.light.svg">'
                "</picture>"
            )

        rows = {
            "shields": [
                shields("P2", "9a6700", "9e6a03"),
                shields("Edge%20case", "ddf4ff", "1b4b91"),
                shields("review--logic--correctness"),
                shields("low--confidence", "eac54f", "e3b341"),
            ],
            "pr-bot": [
                pr_bot("warning", "P2", "P2"),
                pr_bot("info", "Edge%20case", "Edge case"),
                pr_bot(
                    "neutral", "review-logic-correctness", "review-logic-correctness"
                ),
                pr_bot("warning", "low-confidence", "low-confidence"),
            ],
        }
        footer = (
            "<sub>[Feedback? #ai-code-review]"
            "(https://faire.enterprise.slack.com/archives/C08RBQEQQ5U)</sub>"
        )
        for host, badges in rows.items():
            with self.subTest(host=host):
                body = (
                    f"{' '.join(badges)}\n"
                    "\n"
                    "> [!WARNING]\n"
                    "> A 429 may drop the rest of the transcript.\n"
                    f"\n{footer}\n"
                    "\n[//]: # (faire-review-finding-id: abc)\n"
                )
                self.assertEqual(
                    resolve_comment._clean_body(body),
                    "A 429 may drop the rest of the transcript.",
                )

    def test_clean_body_strips_low_confidence_badge_row_without_an_alert(
        self,
    ) -> None:
        def badge(label: str, light: str = "57606a", dark: str = "6e7681") -> str:
            return (
                '<picture><source media="(prefers-color-scheme: dark)" '
                f'srcset="https://img.shields.io/badge/{label}-{dark}?style=flat">'
                f'<img alt="{label}" '
                f'src="https://img.shields.io/badge/{label}-{light}?style=flat">'
                "</picture>"
            )

        row = " ".join(
            [
                badge("P3"),
                badge("languages--python"),
                badge("low--confidence", "eac54f", "e3b341"),
            ]
        )
        body = (
            f"{row}\n"
            "\n"
            "**A 429 may drop the rest of the transcript.**\n"
            "\n<sub>[Feedback? #ai-code-review]"
            "(https://faire.enterprise.slack.com/archives/C08RBQEQQ5U)</sub>\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**A 429 may drop the rest of the transcript.**",
        )

    def test_clean_body_strips_badges_and_alert(self) -> None:
        body = (
            "<kbd>P2</kbd> <kbd>database-migrations</kbd>\n"
            "\n"
            "> [!WARNING]\n"
            "> **`batch_scope_token` is varchar(63).**\n"
            ">\n"
            "> MySQL cannot join varchar(63) with varchar(32).\n"
            "\n---\n"
            "*Faire Review (AI) [`database-migrations`]*\n"
            "\n[//]: # (faire-review-finding-id: abc)\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**`batch_scope_token` is varchar(63).**\n"
            "\n"
            "MySQL cannot join varchar(63) with varchar(32).",
        )

    def test_clean_body_strips_a_small_footer_with_no_rule(self) -> None:
        link = (
            "[Feedback? #ai-code-review]"
            "(https://faire.enterprise.slack.com/archives/C08RBQEQQ5U)"
        )
        footers = [
            f"<sub>*Owned by the `AI_TOOLS` pod* · {link}</sub>",
            f"<sub>{link}</sub>",
        ]
        for footer in footers:
            with self.subTest(footer=footer):
                body = (
                    "<kbd>P2</kbd> <kbd>languages-python</kbd>\n"
                    "\n"
                    "> [!WARNING]\n"
                    "> A 429 drops the rest of the transcript.\n"
                    f"\n{footer}\n"
                    "\n[//]: # (faire-review-finding-id: abc)\n"
                    "[//]: # (faire-review-skill-id: languages-python)\n"
                    "[//]: # (faire-review-bot)\n"
                )
                self.assertEqual(
                    resolve_comment._clean_body(body),
                    "A 429 drops the rest of the transcript.",
                )

    def test_clean_body_strips_every_footer_line(self) -> None:
        link = (
            "[Feedback? #ai-code-review]"
            "(https://faire.enterprise.slack.com/archives/C08RBQEQQ5U)"
        )
        footers = [
            "*Faire Review (AI) [`languages-python`] — owned by the `AI_TOOLS` pod*"
            f" · {link}",
            f"*Faire Review (AI) [`languages-python`]* · {link}",
            f"*Faire Review (AI)* · {link}",
            f"*Owned by the `AI_TOOLS` pod* · {link}",
            link,
        ]
        for footer in footers:
            with self.subTest(footer=footer):
                body = (
                    "<kbd>P2</kbd> <kbd>languages-python</kbd>\n"
                    "\n"
                    "> [!WARNING]\n"
                    "> A 429 drops the rest of the transcript.\n"
                    "\n---\n"
                    f"{footer}\n"
                    "\n[//]: # (faire-review-finding-id: abc)\n"
                    "[//]: # (faire-review-skill-id: languages-python)\n"
                    "[//]: # (faire-review-product-area: AI_TOOLS)\n"
                    "[//]: # (faire-review-bot)\n"
                )
                self.assertEqual(
                    resolve_comment._clean_body(body),
                    "A 429 drops the rest of the transcript.",
                )

    def test_clean_body_reads_problem_details_and_quoted_action(self) -> None:
        body = (
            "<kbd>P2</kbd> <kbd>languages-python</kbd>\n"
            "\n"
            "> [!WARNING]\n"
            "> A 429 drops the rest of the transcript.\n"
            "\n"
            "`fetch_page` treats 429 as final.\n"
            "\n"
            "> Add 429 to the retryable statuses:\n"
            ">\n"
            "> Then rerun.\n"
            "\n"
            "```suggestion\n"
            "> kept\n"
            "```\n"
            "\n---\n"
            "*Faire Review (AI) [`languages-python`]*\n"
            "\n[//]: # (faire-review-finding-id: abc)\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "A 429 drops the rest of the transcript.\n"
            "\n"
            "`fetch_page` treats 429 as final.\n"
            "\n"
            "Add 429 to the retryable statuses:\n"
            "\n"
            "Then rerun.\n"
            "\n"
            "```suggestion\n"
            "> kept\n"
            "```",
        )

    def test_clean_body_reads_labeled_fields_below_the_alert(self) -> None:
        body = (
            "<kbd>P2</kbd> <kbd>languages-python</kbd>\n"
            "\n"
            "> [!WARNING]\n"
            "> **Problem:** A 429 drops the rest of the transcript.\n"
            "\n"
            "<details>\n"
            "<summary><b>Description</b></summary>\n"
            "\n"
            "`fetch_page` treats 429 as final:\n"
            "\n"
            "> HTTP 429\n"
            "\n"
            "</details>\n"
            "\n"
            "**Suggested action:** Add 429 to the retryable statuses.\n"
            "\n---\n"
            "*Faire Review (AI) [`languages-python`]*\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**Problem:** A 429 drops the rest of the transcript.\n"
            "\n"
            "**Description:** `fetch_page` treats 429 as final:\n"
            "\n"
            "> HTTP 429\n"
            "\n"
            "**Suggested action:** Add 429 to the retryable statuses.",
        )

    def test_clean_body_reads_labeled_fields_inside_the_alert(self) -> None:
        body = (
            "<kbd>P2</kbd> <kbd>languages-python</kbd>\n"
            "\n"
            "> [!WARNING]\n"
            "> **Problem:** A 429 drops the rest of the transcript.\n"
            ">\n"
            "> **Description:** `fetch_page` treats 429 as final.\n"
            ">\n"
            "> **Suggested action:** Add 429 to the retryable statuses.\n"
            "\n---\n"
            "*Faire Review (AI) [`languages-python`]*\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**Problem:** A 429 drops the rest of the transcript.\n"
            "\n"
            "**Description:** `fetch_page` treats 429 as final.\n"
            "\n"
            "**Suggested action:** Add 429 to the retryable statuses.",
        )

    def test_clean_body_reads_a_p3_comment_without_an_alert(self) -> None:
        body = (
            "<kbd>P3</kbd> <kbd>languages-python</kbd>\n"
            "\n"
            "**The test name does not say what it checks.**\n"
            "\n"
            "It is called `test1`.\n"
            "\n"
            "> Rename it after the behavior.\n"
            "\n---\n"
            "*Faire Review (AI) [`languages-python`]*\n"
            "\n[//]: # (faire-review-finding-id: abc)\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "**The test name does not say what it checks.**\n"
            "\n"
            "It is called `test1`.\n"
            "\n"
            "Rename it after the behavior.",
        )

    def test_clean_body_unquotes_only_the_action(self) -> None:
        body = (
            "<kbd>P2</kbd> <kbd>languages-python</kbd>\n"
            "\n"
            "> [!WARNING]\n"
            "> A 429 drops the rest of the transcript.\n"
            "\n"
            "The server replies:\n"
            "\n"
            "> Too Many Requests\n"
            "\n"
            "~~~\n"
            "```\n"
            "> kept\n"
            "~~~\n"
            "\n"
            "> Add 429 to the retryable statuses.\n"
            "\n---\n"
            "*Faire Review (AI) [`languages-python`]*\n"
        )
        self.assertEqual(
            resolve_comment._clean_body(body),
            "A 429 drops the rest of the transcript.\n"
            "\n"
            "The server replies:\n"
            "\n"
            "> Too Many Requests\n"
            "\n"
            "~~~\n"
            "```\n"
            "> kept\n"
            "~~~\n"
            "\n"
            "Add 429 to the retryable statuses.",
        )

    def test_clean_body_keeps_kbd_text_without_an_alert(self) -> None:
        body = "<kbd>Ctrl</kbd> <kbd>C</kbd>\n\nCopies the row.\n---\n*bot*"
        self.assertEqual(
            resolve_comment._clean_body(body),
            "<kbd>Ctrl</kbd> <kbd>C</kbd>\n\nCopies the row.",
        )


class MergeBaseTests(unittest.TestCase):
    def test_merge_base_when_pr_base_is_not_ancestor(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            _init_repo(repo)
            _git(repo, "commit", "--allow-empty", "-q", "-m", "root")
            fork = _git(repo, "rev-parse", "HEAD")
            _git(repo, "checkout", "-q", "-b", "feature")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "feature work")
            commit_sha = _git(repo, "rev-parse", "HEAD")
            _git(repo, "checkout", "-q", "main")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "main moved")
            pr_base = _git(repo, "rev-parse", "HEAD")

            is_ancestor = (
                subprocess.run(
                    [
                        "git",
                        "-C",
                        str(repo),
                        "merge-base",
                        "--is-ancestor",
                        pr_base,
                        commit_sha,
                    ],
                    check=False,
                ).returncode
                == 0
            )
            self.assertFalse(is_ancestor)

            corrected, note = resolve_comment.ancestor_base_sha(
                repo, commit_sha, pr_base
            )
            self.assertEqual(corrected, fork)
            self.assertIsNotNone(note)
            self.assertIn("merge-base", note or "")
            self.assertNotEqual(corrected, pr_base)

    def test_keeps_base_when_already_ancestor(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            _init_repo(repo)
            _git(repo, "commit", "--allow-empty", "-q", "-m", "root")
            base = _git(repo, "rev-parse", "HEAD")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "child")
            commit = _git(repo, "rev-parse", "HEAD")
            corrected, note = resolve_comment.ancestor_base_sha(repo, commit, base)
            self.assertEqual(corrected, base)
            self.assertIsNone(note)

    def test_empty_diff_after_merge_base_exits(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            _init_repo(repo)
            _git(repo, "commit", "--allow-empty", "-q", "-m", "root")
            commit = _git(repo, "rev-parse", "HEAD")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "later main")
            later = _git(repo, "rev-parse", "HEAD")
            with self.assertRaises(SystemExit) as ctx:
                resolve_comment.ancestor_base_sha(repo, commit, later)
            self.assertIn("empty", str(ctx.exception).lower())
            self.assertIn("--base-sha", str(ctx.exception))

    def test_base_sha_override_recovers_merged_pr(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            _init_repo(repo)
            _git(repo, "commit", "--allow-empty", "-q", "-m", "root")
            fork = _git(repo, "rev-parse", "HEAD")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "pr commit")
            commit = _git(repo, "rev-parse", "HEAD")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "merged to main")
            later = _git(repo, "rev-parse", "HEAD")
            with self.assertRaises(SystemExit):
                resolve_comment.ancestor_base_sha(repo, commit, later)
            corrected, note = resolve_comment.ancestor_base_sha(
                repo, commit, later, override=fork
            )
            self.assertEqual(corrected, fork)
            self.assertIn("--base-sha", note or "")

    def test_missing_checkout_skips_correction(self) -> None:
        missing = Path("/tmp/definitely-not-a-git-repo-improve-faire-review")
        base, note = resolve_comment.ancestor_base_sha(
            missing,
            "a" * 40,
            "b" * 40,
        )
        self.assertEqual(base, "b" * 40)
        self.assertIn("skipped merge-base", note or "")

    def test_uppercase_base_sha_override_is_accepted(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            _init_repo(repo)
            _git(repo, "commit", "--allow-empty", "-q", "-m", "root")
            fork = _git(repo, "rev-parse", "HEAD")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "pr commit")
            commit = _git(repo, "rev-parse", "HEAD")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "merged to main")
            later = _git(repo, "rev-parse", "HEAD")
            corrected, note = resolve_comment.ancestor_base_sha(
                repo, commit, later, override=fork.upper()
            )
            self.assertEqual(corrected, fork)
            self.assertIn("--base-sha", note or "")

    def test_fetch_failure_reports_fetch_error_not_topology(self) -> None:
        def fake_git(repo_dir: Path, *args: str) -> subprocess.CompletedProcess[str]:
            if args[:1] == ("rev-parse",):
                return subprocess.CompletedProcess(
                    list(args), 0, stdout="true\n", stderr=""
                )
            if args[:2] == ("cat-file", "-e"):
                return subprocess.CompletedProcess(list(args), 1, stdout="", stderr="")
            if args[:1] == ("fetch",):
                return subprocess.CompletedProcess(
                    list(args),
                    1,
                    stdout="",
                    stderr="fatal: couldn't find remote ref",
                )
            return subprocess.CompletedProcess(list(args), 0, stdout="", stderr="")

        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            _init_repo(repo)
            with patch.object(resolve_comment, "_git", side_effect=fake_git):
                with self.assertRaises(SystemExit) as ctx:
                    resolve_comment.ancestor_base_sha(
                        repo, "a" * 40, "b" * 40, override="c" * 40
                    )
        message = str(ctx.exception)
        self.assertIn("git fetch origin", message)
        self.assertIn("couldn't find remote ref", message)
        self.assertNotIn("not an ancestor", message)

    def test_target_repo_dir_expands_user(self) -> None:
        with patch.dict(os.environ, {"TARGET_REPO_DIR": "~/backend"}):
            got = resolve_comment.default_target_repo_dir("ignored")
        self.assertEqual(got, Path.home() / "backend")
        self.assertNotIn("~", str(got))


class BuildPlanTests(unittest.TestCase):
    def test_concern_override_and_help(self) -> None:
        proc = subprocess.run(
            [sys.executable, str(SCRIPTS / "resolve_comment.py"), "--help"],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(proc.returncode, 0)
        self.assertIn("--concern", proc.stdout)
        self.assertIn("--repo-dir", proc.stdout)
        self.assertIn("--base-sha", proc.stdout)
        self.assertIn("merge-base", proc.stdout)

    def test_build_plan_uses_concern_and_merge_base(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            _init_repo(repo)
            _git(repo, "commit", "--allow-empty", "-q", "-m", "root")
            fork = _git(repo, "rev-parse", "HEAD")
            _git(repo, "checkout", "-q", "-b", "feature")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "feature")
            commit_sha = _git(repo, "rev-parse", "HEAD")
            _git(repo, "checkout", "-q", "main")
            _git(repo, "commit", "--allow-empty", "-q", "-m", "main moved")
            pr_base = _git(repo, "rev-parse", "HEAD")

            comment = {
                "original_commit_id": commit_sha,
                "commit_id": commit_sha,
                "path": "db/migration.sql",
                "line": 2,
                "body": "🟠 whole long comment about VARCHAR(32) AND a false join claim\n---\n*bot*",
                "user": {"login": "faire-review[bot]"},
                "in_reply_to_id": None,
            }
            pr_view = {"baseRefOid": pr_base, "headRefOid": commit_sha}

            def fake_gh(args: list[str]) -> dict:
                if args[:1] == ["api"]:
                    return comment
                if args[:1] == ["pr"]:
                    return pr_view
                raise AssertionError(args)

            url = "https://github.com/Faire/backend/pull/1#discussion_r99"
            with patch.object(resolve_comment, "_gh_json", side_effect=fake_gh):
                plan = resolve_comment.build_plan(
                    [url],
                    "suppress",
                    repo_dir=repo,
                    concern="false MySQL join incompatibility from VARCHAR width mismatch",
                )
            self.assertEqual(plan["repo"], "backend")
            self.assertEqual(plan["commit_sha"], commit_sha)
            self.assertEqual(plan["base_sha"], fork)
            self.assertNotEqual(plan["base_sha"], pr_base)
            self.assertEqual(
                plan["assertions"][0]["concern"],
                "false MySQL join incompatibility from VARCHAR width mismatch",
            )


if __name__ == "__main__":
    unittest.main()
