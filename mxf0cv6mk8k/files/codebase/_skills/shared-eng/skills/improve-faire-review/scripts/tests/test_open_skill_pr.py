#!/usr/bin/env python3
"""Tests for open_skill_pr.py — skill resolution through symlinks, patch scope, scratch-index commit, gh calls."""
from __future__ import annotations

import contextlib
import io
import json
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from typing import Any, Callable
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
for extra in (SCRIPTS, SCRIPTS / "tests"):
    if str(extra) not in sys.path:
        sys.path.insert(0, str(extra))

import open_skill_pr  # noqa: E402
from test_resolve_comment import _git, _init_repo  # noqa: E402

SKILL_MD = "---\nname: {name}\nmetadata:\n  product_area: AI_TOOLS\n---\n\n# {name}\n\nold rule\n"
PR_URL = "https://github.com/Faire/backend/pull/999"
OPEN_PR = json.dumps(
    [
        {
            "url": "https://github.com/Faire/backend/pull/5",
            "headRefName": "faire-review/improve-kotlin-testing-20261001",
        }
    ]
)
OPEN_PR_FOR_LONGER_SKILL = json.dumps(
    [
        {
            "url": "https://github.com/Faire/backend/pull/6",
            "headRefName": "faire-review/improve-kotlin-testing-extra-20261001",
        }
    ]
)
EVIDENCE = {
    "repo": "backend",
    "comment_urls": ["https://github.com/Faire/backend/pull/1#discussion_r2"],
    "diagnosis": "the skill asserted a harness behaviour it never verified.",
    "lever": "Tell the skill to confirm replay semantics before flagging.",
}


def _repo_with_origin(
    root: Path, name: str, files: dict[str, str]
) -> tuple[Path, Path]:
    """A clone with `files` committed on main and pushed to a bare origin; returns (clone, bare)."""
    bare = root / f"{name}.git"
    subprocess.run(["git", "init", "-q", "--bare", "-b", "main", str(bare)], check=True)
    clone = root / name
    subprocess.run(["git", "clone", "-q", str(bare), str(clone)], check=True)
    _init_repo(clone)
    for rel, text in files.items():
        (clone / rel).parent.mkdir(parents=True, exist_ok=True)
        (clone / rel).write_text(text)
    _git(clone, "add", "-A")
    _git(clone, "commit", "-q", "-m", "seed")
    _git(clone, "push", "-q", "-u", "origin", "main")
    return clone, bare


def _patch_for(repo: Path, rel: str, new_text: str) -> str:
    path = repo / rel
    original = path.read_text()
    path.write_text(new_text)
    diff = _git(repo, "diff", "--", rel) + "\n"
    path.write_text(original)
    return diff


def _gh_stub(
    pr_list_json: str,
    calls: list[list[str]],
    create_fails_first: bool = False,
    create_fail_stdout: str = "",
    head_pr_json: str = "[]",
    pr_view_json: str = "",
    body_edit_fails: bool = False,
    downvoters: dict[str, str] | None = None,
    failing_reviewers: tuple[str, ...] = (),
) -> Callable[..., subprocess.CompletedProcess[str]]:
    """`downvoters` maps a review-comment id to the logins its 👎 lookup prints."""
    real_run = subprocess.run
    failed_creates: list[list[str]] = []

    def fake_run(args: list[str], **kwargs: Any) -> subprocess.CompletedProcess[str]:
        if args[0] != "gh":
            return real_run(args, **kwargs)
        calls.append(list(args))
        if args[1:3] == ["pr", "list"]:
            exact = "--head" in args
            return subprocess.CompletedProcess(
                args, 0, head_pr_json if exact else pr_list_json, ""
            )
        if args[1] == "api" and "/reactions" in " ".join(args):
            comment_id = re.search(r"pulls/comments/(\d+)/", " ".join(args)).group(1)
            return subprocess.CompletedProcess(
                args, 0, (downvoters or {}).get(comment_id, ""), ""
            )
        if (
            "--add-reviewer" in args
            and args[args.index("--add-reviewer") + 1] in failing_reviewers
        ):
            return subprocess.CompletedProcess(args, 1, "", "not a collaborator")
        if body_edit_fails and args[1:3] == ["pr", "edit"] and "--body" in args:
            return subprocess.CompletedProcess(args, 1, "", "HTTP 502")
        if args[1:3] == ["pr", "view"]:
            return subprocess.CompletedProcess(args, 0, pr_view_json or _pr_view(), "")
        if args[1:3] == ["pr", "create"]:
            if create_fails_first and not failed_creates:
                failed_creates.append(args)
                return subprocess.CompletedProcess(
                    args, 1, create_fail_stdout, "HTTP 502"
                )
            return subprocess.CompletedProcess(args, 0, PR_URL + "\n", "")
        return subprocess.CompletedProcess(args, 0, "", "")

    return fake_run


def _requested(calls: list[list[str]]) -> list[str]:
    return [c[c.index("--add-reviewer") + 1] for c in calls if "--add-reviewer" in c]


def _pr_view(
    body: str = "[//]: # (improve-faire-review-comment: https://github.com/Faire/backend/pull/1#discussion_r2)",
    author: str = "test@example.com",
    head: str = "0" * 40,
) -> str:
    return json.dumps(
        {
            "headRefName": "faire-review/improve-kotlin-testing-20261001",
            "headRefOid": head,
            "title": "old title",
            "body": body,
            "commits": [{"authors": [{"email": author}]}],
        }
    )


class PureHelpersTests(unittest.TestCase):
    def test_check_patch_scope(self) -> None:
        skill = ".agents/skills/kotlin-testing"
        open_skill_pr.check_patch_scope(
            [f"{skill}/SKILL.md", f"{skill}/references/x.md"], skill
        )
        with self.assertRaises(SystemExit) as ctx:
            open_skill_pr.check_patch_scope(
                [f"{skill}/SKILL.md", "pr-ops/code-review-orchestrator.yaml"], skill
            )
        self.assertIn("code-review-orchestrator.yaml", str(ctx.exception))
        for escape in (
            f"{skill}/../../pr-ops/x.yaml",
            "/etc/passwd",
            f"../{skill}/SKILL.md",
        ):
            with self.assertRaises(SystemExit):
                open_skill_pr.check_patch_scope([escape], skill)
        with self.assertRaises(SystemExit):
            open_skill_pr.check_patch_scope([], skill)

    def test_validate_evidence_requires_keys_and_comments(self) -> None:
        open_skill_pr.validate_evidence(dict(EVIDENCE))
        with self.assertRaises(SystemExit) as ctx:
            open_skill_pr.validate_evidence(
                {k: v for k, v in EVIDENCE.items() if k != "lever"}
            )
        self.assertIn("lever", str(ctx.exception))
        for bad in ([], "url"):
            with self.assertRaises(SystemExit):
                open_skill_pr.validate_evidence({**EVIDENCE, "comment_urls": bad})

    def test_render_body(self) -> None:
        body = open_skill_pr.render_body(EVIDENCE, "kotlin-testing")
        why, rest = body.split("## What\n\n")
        self.assertTrue(
            why.startswith(
                "## Why\n\nEngineers downvoted 1 comment that Faire Review posted from the `kotlin-testing` skill on 1 PR."
            )
        )
        self.assertIn(EVIDENCE["diagnosis"], why)
        self.assertIn(f"- {EVIDENCE['lever']}\n", rest)
        self.assertIn("- The edit addresses this comment.", rest)
        self.assertIn(
            "## Verification\n\nNobody replayed reviews to test this edit.", rest
        )
        self.assertIn(
            "<details><summary>Downvoted comments this edit addresses (1)</summary>",
            body,
        )
        self.assertNotIn("does not address", body)
        self.assertNotIn("Pilot", body)
        self.assertIn(
            "- [`comment`](https://github.com/Faire/backend/pull/1/files#r2)\n", body
        )
        self.assertNotIn("Runs:", body)
        self.assertNotIn("/tmp/run", body)
        self.assertNotIn("Why it generalizes", body)

    def test_render_body_quotes_each_comment_at_its_lines(self) -> None:
        body = open_skill_pr.render_body(
            {
                **EVIDENCE,
                "comments": [
                    {
                        "url": "https://github.com/Faire/backend/pull/315609#discussion_r4404062930",
                        "file_path": "src/Api.kt",
                        "line_hint": [41, 44],
                        "concern": "Flags the dropped @BackendAccess.",
                    },
                    {
                        "url": "https://github.com/Faire/backend/pull/7#discussion_r8",
                        "file_path": "BUILD.bazel",
                        "line_hint": [47],
                        "concern": "x " * 200,
                    },
                ],
                "generalizes": "It teaches the rule, not the annotation.",
            },
            "kotlin-testing",
        )
        self.assertIn(
            "- [`Api.kt:L41-L44`](https://github.com/Faire/backend/pull/315609/files#r4404062930):"
            f" Flags the dropped @{open_skill_pr.WORD_JOINER}BackendAccess.",
            body,
        )
        line = next(row for row in body.splitlines() if "BUILD.bazel:L47" in row)
        self.assertTrue(line.endswith("…"))
        self.assertLess(len(line.split("): ", 1)[1]), open_skill_pr.COMMENT_CHARS + 2)
        self.assertIn("<summary>Why it generalizes</summary>", body)

    def test_what_says_what_the_edit_trimmed_and_its_size(self) -> None:
        body = open_skill_pr.render_body(
            {**EVIDENCE, "trimmed": "It folds two rules into one. Then more."},
            "s",
            lines=(3, 7),
        )
        self.assertIn(
            "- Tell the skill to confirm replay semantics before flagging. "
            "It folds two rules into one.\n",
            body,
        )
        self.assertIn("other skills. It adds 3 and removes 7 line(s).\n", body)
        self.assertNotIn("Then more.", body)

    def test_rejected_evidence_says_not_addressed_in_the_same_pr(self) -> None:
        url = EVIDENCE["comment_urls"][0]
        body = open_skill_pr.render_body({**EVIDENCE, "rejected_comments": [url]}, "s")
        self.assertIn(
            "Faire Review posted 1 comment from the `s` skill on 1 PR that was not "
            "addressed in the same PR, so it counts as rejected (not accepted).",
            body,
        )
        self.assertIn("weekly low-acceptance sweep", body)
        self.assertIn(
            "<summary>Rejected comments this edit addresses (1)</summary>", body
        )
        self.assertIn(f"(improve-faire-review-rejected-comment: {url})", body)
        self.assertNotIn("downvoted", body.lower())
        body = open_skill_pr.render_body(EVIDENCE, "s")
        self.assertIn("Engineers downvoted 1 comment", body)
        self.assertIn("nightly thumbs-down sweep", body)
        self.assertIn(f"(improve-faire-review-comment: {url})", body)

    def test_a_skipped_rejected_comment_is_explained(self) -> None:
        url = EVIDENCE["comment_urls"][0]
        body = open_skill_pr.render_body(
            {
                **EVIDENCE,
                "rejected_comments": [url],
                "comments": [
                    {"url": url, "addressed": False, "why_not": "It was right."}
                ],
            },
            "s",
        )
        self.assertIn(
            "A rejected comment the skill was right about stays as it is.", body
        )
        self.assertIn(
            "<summary>Rejected comments this edit does not address (1)</summary>", body
        )

    def test_mixed_evidence_counts_each_kind(self) -> None:
        urls = [
            "https://github.com/Faire/backend/pull/1#discussion_r2",
            "https://github.com/Faire/backend/pull/1#discussion_r3",
        ]
        body = open_skill_pr.render_body(
            {**EVIDENCE, "comment_urls": urls, "rejected_comments": urls[1:]}, "s"
        )
        self.assertIn(
            "Faire Review posted 2 comments from the `s` skill on 1 PR: engineers "
            "downvoted 1, and 1 was not addressed in the same PR",
            body,
        )
        self.assertIn("nightly thumbs-down and weekly low-acceptance sweeps", body)
        markers = open_skill_pr._COMMENT_MARKER_RE.findall(body)
        self.assertEqual(markers, [("", urls[0]), ("rejected-", urls[1])])

    def test_each_bullet_is_one_sentence_or_the_diagnosis_summary(self) -> None:
        url = "https://github.com/Faire/backend/pull/1#discussion_r2"
        long = (
            "The fixture is null. So the guard returns early. Then nothing is checked."
        )
        body = open_skill_pr.render_body(
            {**EVIDENCE, "comments": [{"url": url, "concern": long}]}, "s"
        )
        self.assertIn(": The fixture is null.\n", body)
        self.assertNotIn("So the guard", body)
        body = open_skill_pr.render_body(
            {
                **EVIDENCE,
                "comments": [
                    {
                        "url": url,
                        "concern": long,
                        "summary": "Claimed the guard hides a bug.",
                    }
                ],
            },
            "s",
        )
        self.assertIn(": Claimed the guard hides a bug.\n", body)

    def test_abbreviations_do_not_end_the_first_sentence(self) -> None:
        self.assertEqual(
            open_skill_pr.first_sentence(
                "Flags the dropped annotation, e.g. `X`, i.e. Y, vs. Z. Then more.", 200
            ),
            "Flags the dropped annotation, e.g. `X`, i.e. Y, vs. Z.",
        )

    def test_mentions_are_defused_everywhere(self) -> None:
        wj = open_skill_pr.WORD_JOINER
        self.assertEqual(
            open_skill_pr.defuse_mentions(
                "Drops @BackendAccess for `@ShippingAccess`, ``a`b @x``, a stray ` "
                "@octocat, mail a@b.com."
            ),
            f"Drops @{wj}BackendAccess for `@{wj}ShippingAccess`, ``a`b @{wj}x``, "
            f"a stray ` @{wj}octocat, mail a@b.com.",
        )
        self.assertEqual(open_skill_pr.defuse_mentions("@@octocat"), f"@@{wj}octocat")

    def test_render_body_lists_comments_the_edit_does_not_address(self) -> None:
        body = open_skill_pr.render_body(
            {
                **EVIDENCE,
                "prs": [{"pr_number": 1}, {"pr_number": 2}],
                "comments": [
                    {
                        "url": "https://github.com/Faire/backend/pull/1#discussion_r2",
                        "file_path": "a.kt",
                        "addressed": True,
                    },
                    {
                        "url": "https://github.com/Faire/backend/pull/2#discussion_r3",
                        "file_path": "b.kt",
                        "addressed": False,
                        "why_not": "needs a stage prompt",
                    },
                ],
            },
            "kotlin-testing",
        )
        self.assertIn(
            "2 comments that Faire Review posted from the `kotlin-testing` skill on 2 PRs",
            body,
        )
        self.assertIn(
            "The edit addresses 1 of the 2 comments. The list below gives the reason for the other 1 comment.",
            body,
        )
        addressed, skipped = body.split(
            "<details><summary>Downvoted comments this edit does not address (1)</summary>"
        )
        self.assertIn("a.kt", addressed.split("this edit addresses (1)</summary>")[1])
        self.assertNotIn("b.kt", addressed)
        self.assertIn("b.kt", skipped.split("</details>")[0])
        self.assertIn("Reason: needs a stage prompt", skipped)

    def test_render_body_omits_an_empty_comments_heading(self) -> None:
        body = open_skill_pr.render_body(
            {
                **EVIDENCE,
                "comments": [
                    {
                        "url": "https://github.com/Faire/backend/pull/1#discussion_r3",
                        "addressed": False,
                    }
                ],
            },
            "kotlin-testing",
        )
        self.assertNotIn("this edit addresses", body)
        self.assertIn("this edit does not address (1)", body)

    def test_clip_closes_a_code_span_it_cuts(self) -> None:
        clipped = open_skill_pr.clip("see `" + "x " * 50 + "`", 20)
        self.assertEqual(clipped.count("`") % 2, 0)
        self.assertTrue(clipped.endswith("`…"))

    def test_clip_keeps_sections_short(self) -> None:
        text = "word " * 200
        clipped = open_skill_pr.clip(text, open_skill_pr.SECTION_CHARS)
        self.assertLessEqual(len(clipped), open_skill_pr.SECTION_CHARS + 1)
        self.assertTrue(clipped.endswith("word…"))
        self.assertEqual(open_skill_pr.clip("  short   text ", 280), "short text")


class RepoTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        root = Path(self.tmp.name)
        self.target, self.target_bare = _repo_with_origin(
            root,
            "backend",
            {
                ".agents/skills/kotlin-testing/SKILL.md": SKILL_MD.format(
                    name='"kotlin-testing"'
                ),
                ".agents/skills/other/SKILL.md": SKILL_MD.format(name="other"),
                "README.md": "hi\n",
            },
        )
        self.shared, self.shared_bare = _repo_with_origin(
            root,
            "shared-eng",
            {
                "skills/review-logic-correctness/SKILL.md": SKILL_MD.format(
                    name="review-logic-correctness"
                )
            },
        )
        (self.target / ".agents/skills/review-logic-correctness").symlink_to(
            self.shared / "skills/review-logic-correctness"
        )
        self.patch_path = root / "skill.patch"
        self.patch_path.write_text(
            _patch_for(
                self.target,
                ".agents/skills/kotlin-testing/SKILL.md",
                SKILL_MD.format(name='"kotlin-testing"').replace(
                    "old rule", "new rule"
                ),
            )
        )
        self.evidence_path = root / "evidence.json"
        self.evidence_path.write_text(json.dumps(EVIDENCE))

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _main(
        self,
        *extra: str,
        skill_id: str = "kotlin-testing",
        pr_list_json: str = "[]",
        create_fails_first: bool = False,
        create_fail_stdout: str = "",
        head_pr_json: str = "[]",
        pr_view_json: str = "",
        body_edit_fails: bool = False,
        downvoters: dict[str, str] | None = None,
        failing_reviewers: tuple[str, ...] = (),
        pod: open_skill_pr.OwningPod | None = None,
    ) -> tuple[int, dict, list[list[str]]]:
        calls: list[list[str]] = []
        out = io.StringIO()
        with (
            patch(
                "open_skill_pr.subprocess.run",
                side_effect=_gh_stub(
                    pr_list_json,
                    calls,
                    create_fails_first,
                    create_fail_stdout,
                    head_pr_json,
                    pr_view_json,
                    body_edit_fails=body_edit_fails,
                    downvoters=downvoters,
                    failing_reviewers=failing_reviewers,
                ),
            ),
            patch("open_skill_pr.owning_pod", return_value=pod),
            contextlib.redirect_stdout(out),
        ):
            rc = open_skill_pr.main(
                ["--skill-id", skill_id, "--skills-root", str(self.target), *extra]
            )
        return rc, json.loads(out.getvalue()), calls

    def _full_args(self, patch_path: Path | None = None) -> list[str]:
        return [
            "--skill-patch",
            str(patch_path or self.patch_path),
            "--evidence",
            str(self.evidence_path),
        ]

    def test_resolve_skill_in_target_repo_and_through_symlink(self) -> None:
        self.assertEqual(
            open_skill_pr.resolve_skill(self.target, "kotlin-testing"),
            (self.target.resolve(), ".agents/skills/kotlin-testing"),
        )
        self.assertEqual(
            open_skill_pr.resolve_skill(self.target, "review-logic-correctness"),
            (self.shared.resolve(), "skills/review-logic-correctness"),
        )
        with self.assertRaises(SystemExit):
            open_skill_pr.resolve_skill(self.target, "missing-skill")

    def test_resolve_module_skill_nested_in_a_package(self) -> None:
        nested = (
            self.target
            / "packages/bots/src/reminders/.agents/skills/issue-sla-reminders"
        )
        nested.mkdir(parents=True)
        (nested / "SKILL.md").write_text("---\nname: issue-sla-reminders\n---\nbody\n")
        self.assertEqual(
            open_skill_pr.resolve_skill(self.target, "issue-sla-reminders"),
            (
                self.target.resolve(),
                "packages/bots/src/reminders/.agents/skills/issue-sla-reminders",
            ),
        )

    def test_dry_run_touches_nothing(self) -> None:
        rc, printed, calls = self._main(*self._full_args(), "--dry-run")
        self.assertEqual(rc, 0)
        self.assertEqual(printed["outcome"], "dry_run")
        self.assertEqual(printed["files"], [".agents/skills/kotlin-testing/SKILL.md"])
        self.assertEqual(printed["reviewers"], ["clair-faire", "aodanxin"])
        self.assertEqual(printed["base"], "main")
        self.assertTrue(
            printed["branch"].startswith("faire-review/improve-kotlin-testing-")
        )
        self.assertEqual(calls, [])
        self.assertNotIn("faire-review", _git(self.target_bare, "branch", "--list"))

    def test_refuses_rename_into_skill(self) -> None:
        _git(self.target, "mv", "README.md", ".agents/skills/kotlin-testing/README.md")
        rename = Path(self.tmp.name) / "rename.patch"
        rename.write_text(_git(self.target, "diff", "--cached", "-M") + "\n")
        _git(self.target, "reset", "-q", "--hard")
        with self.assertRaises(SystemExit) as ctx:
            self._main(*self._full_args(rename), "--dry-run")
        self.assertIn("renames or copies", str(ctx.exception))

    def test_refuses_patch_outside_skill(self) -> None:
        bad = Path(self.tmp.name) / "bad.patch"
        bad.write_text(_patch_for(self.target, "README.md", "changed\n"))
        with self.assertRaises(SystemExit) as ctx:
            self._main(*self._full_args(bad), "--dry-run")
        self.assertIn("README.md", str(ctx.exception))

    def test_check_only_reports_open_pr_for_exactly_this_skill(self) -> None:
        rc, printed, _calls = self._main("--check-only", pr_list_json=OPEN_PR)
        self.assertEqual(
            (rc, printed["outcome"], printed["pr_url"]),
            (3, "already_open", "https://github.com/Faire/backend/pull/5"),
        )
        rc, printed, _calls = self._main(
            "--check-only", pr_list_json=OPEN_PR_FOR_LONGER_SKILL
        )
        self.assertEqual((rc, printed["outcome"]), (0, "clear"))
        rc, printed, _calls = self._main("--check-only")
        self.assertEqual((rc, printed["outcome"]), (0, "clear"))

    def test_lands_commit_without_touching_the_checkout_and_opens_draft_pr(
        self,
    ) -> None:
        head_before = _git(self.target, "rev-parse", "HEAD")
        status_before = _git(self.target, "status", "--short")
        rc, printed, calls = self._main(
            *self._full_args(),
            "--label",
            "claude,faire-review",
            "--reviewer",
            "clair-faire, aodanxin",
        )
        self.assertEqual(rc, 0)
        self.assertEqual((printed["outcome"], printed["pr_url"]), ("opened", PR_URL))

        branch = printed["branch"]
        self.assertIn(
            branch, _git(self.target_bare, "branch", "--list", "faire-review/*")
        )
        self.assertIn(
            "new rule",
            _git(
                self.target_bare,
                "show",
                f"{branch}:.agents/skills/kotlin-testing/SKILL.md",
            ),
        )
        self.assertEqual(_git(self.target_bare, "show", f"{branch}:README.md"), "hi")
        self.assertEqual(
            _git(self.target_bare, "log", "--format=%s", "-1", branch),
            "[faire-review] Improve `kotlin-testing` from downvoted review comments",
        )
        self.assertEqual(_git(self.target, "rev-parse", "HEAD"), head_before)
        self.assertEqual(_git(self.target, "status", "--short"), status_before)
        self.assertEqual(_git(self.target, "branch", "--list", "faire-review/*"), "")

        create = next(c for c in calls if c[1:3] == ["pr", "create"])
        self.assertIn("--draft", create)
        self.assertEqual(create[create.index("--base") + 1], "main")
        self.assertEqual(create[create.index("--head") + 1], branch)
        self.assertNotIn("--reviewer", create)
        self.assertEqual(_requested(calls), ["clair-faire", "aodanxin"])
        self.assertIn(
            "Nobody replayed reviews to test this edit.",
            create[create.index("--body") + 1],
        )
        self.assertRegex(
            create[create.index("--body") + 1],
            r"not Faire Review or other skills\. It adds \d+ and removes \d+ line\(s\)\.",
        )
        label = next(
            c for c in calls if c[1:2] == ["api"] and c[-1].startswith("labels[]=")
        )
        self.assertIn("repos/Faire/backend/issues/999/labels", label)
        self.assertEqual(
            [a for a in label if a.startswith("labels[]=")],
            ["labels[]=claude", "labels[]=faire-review"],
        )

        evidence = json.loads(self.evidence_path.read_text())
        self.assertEqual(
            (evidence["outcome"], evidence["pr_url"], evidence["branch"]),
            ("opened", PR_URL, branch),
        )

    def test_shared_skill_lands_on_the_owning_repo(self) -> None:
        shared_patch = Path(self.tmp.name) / "shared.patch"
        shared_patch.write_text(
            _patch_for(
                self.shared,
                "skills/review-logic-correctness/SKILL.md",
                SKILL_MD.format(name="review-logic-correctness").replace(
                    "old rule", "shared rule"
                ),
            )
        )
        rc, printed, calls = self._main(
            *self._full_args(shared_patch), skill_id="review-logic-correctness"
        )
        self.assertEqual((rc, printed["outcome"]), (0, "opened"))
        self.assertIn(
            "faire-review/improve-review-logic-correctness-",
            _git(self.shared_bare, "branch", "--list"),
        )
        self.assertIn(
            "shared rule",
            _git(
                self.shared_bare,
                "show",
                f"{printed['branch']}:skills/review-logic-correctness/SKILL.md",
            ),
        )
        self.assertEqual(
            _git(self.target_bare, "branch", "--list", "faire-review/*"), ""
        )
        self.assertTrue(any(c[1:3] == ["pr", "create"] for c in calls))

    def test_check_only_reports_carried_comments_and_whether_the_loop_owns_the_pr(
        self,
    ) -> None:
        url = "https://github.com/Faire/backend/pull/1#discussion_r2"
        body = open_skill_pr.COMMENT_MARKER.format(url=url)
        for author, updatable in (
            ("test@example.com", True),
            ("someone@faire.com", False),
        ):
            rc, printed, _calls = self._main(
                "--check-only",
                pr_list_json=OPEN_PR,
                pr_view_json=_pr_view(body=body, author=author),
            )
            self.assertEqual(
                (rc, printed["carried"], printed["updatable"]), (3, [url], updatable)
            )

    def test_update_open_replaces_the_loops_branch_and_body(self) -> None:
        branch = "faire-review/improve-kotlin-testing-20261001"
        _git(self.target, "push", "-q", "origin", f"HEAD:refs/heads/{branch}")
        head = _git(self.target_bare, "rev-parse", branch)
        rc, printed, calls = self._main(
            *self._full_args(),
            "--update-open",
            pr_list_json=OPEN_PR,
            pr_view_json=_pr_view(head=head),
        )
        self.assertEqual(
            (rc, printed["outcome"], printed["branch"]), (0, "updated", branch)
        )
        self.assertIn(
            "new rule",
            _git(
                self.target_bare,
                "show",
                f"{branch}:.agents/skills/kotlin-testing/SKILL.md",
            ),
        )
        edit = next(c for c in calls if c[1:3] == ["pr", "edit"])
        self.assertIn(
            open_skill_pr.COMMENT_MARKER.format(url=EVIDENCE["comment_urls"][0]),
            edit[edit.index("--body") + 1],
        )
        self.assertEqual(
            edit[edit.index("--title") + 1],
            "[faire-review] Improve `kotlin-testing` from downvoted review comments",
        )
        self.assertFalse(any(c[1:3] == ["pr", "create"] for c in calls))

    def test_markers_survive_crlf_and_unread_carried_comments_stay_listed(self) -> None:
        url = "https://github.com/Faire/backend/pull/1#discussion_r2"
        crlf = open_skill_pr.COMMENT_MARKER.format(url=url) + "\r\n"
        self.assertEqual(open_skill_pr._COMMENT_MARKER_RE.findall(crlf), [("", url)])
        unread = "https://github.com/Faire/other/pull/9#discussion_r9"
        body = open_skill_pr.render_body(
            {**EVIDENCE, "unread_comments": [unread]}, "kotlin-testing"
        )
        self.assertIn(open_skill_pr.COMMENT_MARKER.format(url=unread), body)
        self.assertIn("Comments this run could not read (1)", body)

    def test_a_failed_push_restores_the_old_body(self) -> None:
        branch = "faire-review/improve-kotlin-testing-20261001"
        _git(self.target, "push", "-q", "origin", f"HEAD:refs/heads/{branch}")
        before = _git(self.target_bare, "rev-parse", branch)
        calls: list[list[str]] = []
        with patch(
            "open_skill_pr.subprocess.run",
            side_effect=_gh_stub(OPEN_PR, calls, pr_view_json=_pr_view(head="1" * 40)),
        ), self.assertRaises(SystemExit), contextlib.redirect_stdout(io.StringIO()):
            open_skill_pr.main(
                [
                    "--skill-id",
                    "kotlin-testing",
                    "--skills-root",
                    str(self.target),
                    *self._full_args(),
                    "--update-open",
                ]
            )
        edits = [c[c.index("--body") + 1] for c in calls if c[1:3] == ["pr", "edit"]]
        self.assertEqual(len(edits), 2)
        self.assertEqual(edits[1], json.loads(_pr_view())["body"])
        self.assertEqual(_git(self.target_bare, "rev-parse", branch), before)
        self.assertEqual(
            json.loads(self.evidence_path.read_text())["outcome"], "land_failed"
        )

    def test_a_failed_body_edit_changes_nothing(self) -> None:
        branch = "faire-review/improve-kotlin-testing-20261001"
        _git(self.target, "push", "-q", "origin", f"HEAD:refs/heads/{branch}")
        head = _git(self.target_bare, "rev-parse", branch)
        with self.assertRaises(SystemExit):
            self._main(
                *self._full_args(),
                "--update-open",
                pr_list_json=OPEN_PR,
                pr_view_json=_pr_view(head=head),
                body_edit_fails=True,
            )
        self.assertEqual(
            json.loads(self.evidence_path.read_text())["outcome"], "land_failed"
        )
        self.assertEqual(_git(self.target_bare, "rev-parse", branch), head)

    def test_loop_email_is_empty_without_an_identity(self) -> None:
        with patch(
            "open_skill_pr.subprocess.run",
            return_value=subprocess.CompletedProcess([], 128, "", "no ident"),
        ):
            self.assertEqual(open_skill_pr.loop_email(self.target), "")
        self.assertEqual(open_skill_pr.loop_email(self.target), "test@example.com")

    def test_a_pr_with_no_listed_commits_is_not_updatable(self) -> None:
        view = json.dumps(
            {"headRefName": "b", "headRefOid": "0" * 40, "body": "", "commits": []}
        )
        rc, printed, _calls = self._main(
            "--check-only", pr_list_json=OPEN_PR, pr_view_json=view
        )
        self.assertEqual((rc, printed["updatable"]), (3, False))

    def test_a_pr_without_markers_is_not_updatable(self) -> None:
        rc, printed, _calls = self._main(
            "--check-only",
            pr_list_json=OPEN_PR,
            pr_view_json=_pr_view(body="old description"),
        )
        self.assertEqual((rc, printed["updatable"]), (3, False))

    def test_update_open_requests_no_reviewers_again(self) -> None:
        branch = "faire-review/improve-kotlin-testing-20261001"
        _git(self.target, "push", "-q", "origin", f"HEAD:refs/heads/{branch}")
        head = _git(self.target_bare, "rev-parse", branch)
        rc, printed, calls = self._main(
            *self._full_args(),
            "--update-open",
            "--reviewers-from-thumbs-down",
            pr_list_json=OPEN_PR,
            pr_view_json=_pr_view(head=head),
            downvoters={"2": "alice\n"},
        )
        self.assertEqual((rc, printed["outcome"]), (0, "updated"))
        self.assertEqual(_requested(calls), [])

    def test_update_open_labels_the_pr_it_updates(self) -> None:
        branch = "faire-review/improve-kotlin-testing-20261001"
        _git(self.target, "push", "-q", "origin", f"HEAD:refs/heads/{branch}")
        head = _git(self.target_bare, "rev-parse", branch)
        rc, printed, calls = self._main(
            *self._full_args(),
            "--update-open",
            "--label",
            "faire-review,autopilot-ready-for-review",
            pr_list_json=OPEN_PR,
            pr_view_json=_pr_view(head=head),
        )
        self.assertEqual((rc, printed["outcome"]), (0, "updated"))
        label = next(
            c for c in calls if c[1:2] == ["api"] and c[-1].startswith("labels[]=")
        )
        self.assertIn("repos/Faire/backend/issues/5/labels", label)
        self.assertEqual(
            [a for a in label if a.startswith("labels[]=")],
            ["labels[]=faire-review", "labels[]=autopilot-ready-for-review"],
        )

    def test_update_open_refuses_while_a_comment_is_unreadable(self) -> None:
        self.evidence_path.write_text(
            json.dumps(
                {
                    **EVIDENCE,
                    "unread_comments": [
                        "https://github.com/Faire/x/pull/2#discussion_r3"
                    ],
                }
            )
        )
        rc, printed, calls = self._main(
            *self._full_args(),
            "--update-open",
            pr_list_json=OPEN_PR,
            pr_view_json=_pr_view(),
        )
        self.assertEqual((rc, printed["outcome"]), (0, "already_open"))
        self.assertFalse(any(c[1:3] == ["pr", "edit"] for c in calls))

    def test_update_open_leaves_a_pr_someone_else_pushed_to(self) -> None:
        rc, printed, calls = self._main(
            *self._full_args(),
            "--update-open",
            pr_list_json=OPEN_PR,
            pr_view_json=_pr_view(author="someone@faire.com"),
        )
        self.assertEqual((rc, printed["outcome"]), (0, "already_open"))
        self.assertFalse(any(c[1:3] == ["pr", "edit"] for c in calls))

    def test_without_update_open_an_open_pr_is_not_read_further(self) -> None:
        rc, printed, calls = self._main(
            *self._full_args(), pr_list_json=OPEN_PR, pr_view_json="not json"
        )
        self.assertEqual((rc, printed["outcome"]), (0, "already_open"))
        self.assertFalse(any(c[1:3] == ["pr", "view"] for c in calls))

    def test_existing_open_pr_short_circuits_before_pushing(self) -> None:
        rc, printed, calls = self._main(*self._full_args(), pr_list_json=OPEN_PR)
        self.assertEqual((rc, printed["outcome"]), (0, "already_open"))
        self.assertEqual([c[1:3] for c in calls], [["pr", "list"]])
        self.assertNotIn("faire-review", _git(self.target_bare, "branch", "--list"))
        self.assertEqual(
            json.loads(self.evidence_path.read_text())["outcome"], "already_open"
        )

    def test_retry_after_failed_pr_create_replaces_the_stranded_branch(self) -> None:
        with self.assertRaises(SystemExit) as ctx:
            self._main(*self._full_args(), create_fails_first=True)
        self.assertIn("HTTP 502", str(ctx.exception))
        evidence = json.loads(self.evidence_path.read_text())
        self.assertEqual(evidence["outcome"], "pr_create_failed")
        self.assertIn(
            evidence["branch"],
            _git(self.target_bare, "branch", "--list", "faire-review/*"),
        )

        rc, printed, _calls = self._main(*self._full_args())
        self.assertEqual(
            (rc, printed["outcome"], printed["branch"]),
            (0, "opened", evidence["branch"]),
        )
        self.assertIn(
            "new rule",
            _git(
                self.target_bare,
                "show",
                f"{printed['branch']}:.agents/skills/kotlin-testing/SKILL.md",
            ),
        )

    def test_reviewers_are_the_top_downvoters_most_downvotes_first(self) -> None:
        self.evidence_path.write_text(
            json.dumps(
                {
                    **EVIDENCE,
                    "comment_urls": [
                        f"https://github.com/Faire/backend/pull/1#discussion_r{n}"
                        for n in (2, 3, 4)
                    ],
                }
            )
        )
        rc, printed, calls = self._main(
            *self._full_args(),
            "--reviewers-from-thumbs-down",
            downvoters={
                "2": "a1\na2\na3\na4\na5\na6\n",
                "3": "a6\na4\na4\n",
                "4": "a6\n",
            },
        )
        self.assertEqual(
            (rc, printed["reviewers"]), (0, ["a6", "a4", "a1", "a2", "a3"])
        )
        self.assertEqual(_requested(calls), ["a6", "a4", "a1", "a2", "a3"])
        api = next(c for c in calls if c[1] == "api")
        self.assertIn(
            "repos/Faire/backend/pulls/comments/2/reactions?content=-1&per_page=100",
            api,
        )

    def test_no_downvoter_found_falls_back_to_reviewer_flag(self) -> None:
        rc, printed, calls = self._main(
            *self._full_args(),
            "--reviewers-from-thumbs-down",
            "--reviewer",
            "fallback-person",
        )
        self.assertEqual(_requested(calls), ["fallback-person"])
        self.assertEqual((rc, printed["reviewers"]), (0, ["fallback-person"]))

    def test_one_unrequestable_downvoter_does_not_drop_the_others(self) -> None:
        rc, printed, _calls = self._main(
            *self._full_args(),
            "--reviewers-from-thumbs-down",
            downvoters={"2": "alice\noutsider\n"},
            failing_reviewers=("outsider",),
        )
        self.assertEqual((rc, printed["reviewers_requested"]), (0, ["alice"]))

    def test_no_requestable_downvoter_falls_back_to_the_defaults(self) -> None:
        _rc, printed, _calls = self._main(
            *self._full_args(),
            "--reviewers-from-thumbs-down",
            downvoters={"2": "outsider\n"},
            failing_reviewers=("outsider",),
        )
        self.assertEqual(printed["reviewers_requested"], ["clair-faire", "aodanxin"])

    def test_unparseable_comment_url_counts_as_a_lookup_failure(self) -> None:
        self.evidence_path.write_text(
            json.dumps(
                {
                    **EVIDENCE,
                    "comment_urls": ["https://github.com/Faire/backend/pull/1"],
                }
            )
        )
        rc, printed, calls = self._main(
            *self._full_args(), "--reviewers-from-thumbs-down"
        )
        self.assertEqual((rc, printed["reviewer_lookup_failures"]), (0, 1))
        self.assertFalse(any(c[1] == "api" for c in calls))

    def test_comment_url_with_a_query_and_path_still_resolves(self) -> None:
        match = open_skill_pr._DISCUSSION_URL_RE.search(
            "https://github.com/Faire/backend/pull/9/files?diff=split#r123"
        )
        self.assertEqual(match.groups(), ("Faire", "backend", "123"))

    def test_dry_run_looks_up_no_downvoters(self) -> None:
        rc, printed, calls = self._main(
            *self._full_args(), "--dry-run", "--reviewers-from-thumbs-down"
        )
        self.assertEqual((rc, calls), (0, []))
        self.assertTrue(printed["reviewers_from_thumbs_down"])

    def test_body_names_the_owning_pod(self) -> None:
        _rc, _printed, calls = self._main(
            *self._full_args(),
            pod=open_skill_pr.OwningPod("AI_TOOLS", "Compass", "pod-compass"),
        )
        body = next(c for c in calls if c[1:3] == ["pr", "create"])
        self.assertIn(
            "belongs to the Compass pod (#pod-compass), from product area `AI_TOOLS`.",
            body[body.index("--body") + 1],
        )

    def test_the_pod_manager_is_requested_after_the_downvoters(self) -> None:
        pod = open_skill_pr.OwningPod(
            "AI_TOOLS", "Compass", "pod-compass", "FAIRE_POD_COMPASS", "mgr-gh"
        )
        rc, printed, calls = self._main(
            *self._full_args(),
            "--reviewers-from-thumbs-down",
            downvoters={"2": "alice\nmgr-gh\n"},
            pod=pod,
        )
        self.assertEqual((rc, printed["reviewers"]), (0, ["alice", "mgr-gh"]))
        _rc, printed, calls = self._main(
            *self._full_args(), "--reviewers-from-thumbs-down", pod=pod
        )
        self.assertEqual(_requested(calls), ["clair-faire", "aodanxin", "mgr-gh"])

    def test_a_weekly_only_pr_goes_to_the_default_reviewers(self) -> None:
        pod = open_skill_pr.OwningPod(
            "AI_TOOLS", "Compass", "pod-compass", "FAIRE_POD_COMPASS", "mgr-gh"
        )
        self.evidence_path.write_text(
            json.dumps({**EVIDENCE, "rejected_comments": EVIDENCE["comment_urls"]})
        )
        _rc, printed, calls = self._main(
            *self._full_args(),
            "--reviewers-from-thumbs-down",
            downvoters={"2": "alice\n"},
            pod=pod,
        )
        self.assertFalse(any(c[1] == "api" for c in calls))
        self.assertEqual(printed["reviewers_requested"], ["clair-faire", "aodanxin"])

    def test_defaults_are_requested_only_when_downvoters_and_manager_all_fail(
        self,
    ) -> None:
        pod = open_skill_pr.OwningPod(
            "AI_TOOLS", "Compass", "pod-compass", "FAIRE_POD_COMPASS", "mgr-gh"
        )
        _rc, printed, _calls = self._main(
            *self._full_args(),
            "--reviewers-from-thumbs-down",
            downvoters={"2": "outsider\n"},
            failing_reviewers=("outsider",),
            pod=pod,
        )
        self.assertEqual(printed["reviewers_requested"], ["mgr-gh"])
        _rc, printed, _calls = self._main(
            *self._full_args(),
            "--reviewers-from-thumbs-down",
            downvoters={"2": "outsider\n"},
            failing_reviewers=("outsider", "mgr-gh"),
            pod=pod,
        )
        self.assertEqual(printed["reviewers_requested"], ["clair-faire", "aodanxin"])

    def test_pr_create_exiting_nonzero_with_a_url_still_counts_as_opened(
        self,
    ) -> None:
        rc, printed, _calls = self._main(
            *self._full_args(),
            create_fails_first=True,
            create_fail_stdout=PR_URL + "\n",
        )
        self.assertEqual(
            (rc, printed["outcome"], printed["pr_url"]), (0, "opened", PR_URL)
        )
        self.assertEqual(printed["reviewers_requested"], ["clair-faire", "aodanxin"])
        self.assertEqual(
            json.loads(self.evidence_path.read_text())["outcome"], "opened"
        )

    def test_stranded_branch_with_a_live_pr_is_not_clobbered(self) -> None:
        with self.assertRaises(SystemExit):
            self._main(*self._full_args(), create_fails_first=True)
        branch = json.loads(self.evidence_path.read_text())["branch"]
        before = _git(self.target_bare, "rev-parse", branch)
        live = json.dumps([{"url": "https://github.com/Faire/backend/pull/7"}])
        rc, printed, _calls = self._main(*self._full_args(), head_pr_json=live)
        self.assertEqual(
            (rc, printed["outcome"], printed["pr_url"]),
            (0, "already_open", "https://github.com/Faire/backend/pull/7"),
        )
        self.assertEqual(_git(self.target_bare, "rev-parse", branch), before)

    def test_git_failure_is_written_back_as_land_failed(self) -> None:
        stale = Path(self.tmp.name) / "stale.patch"
        stale.write_text(
            self.patch_path.read_text().replace("-old rule", "-stale rule")
        )
        with self.assertRaises(SystemExit) as ctx:
            self._main(*self._full_args(stale))
        self.assertIn("apply", str(ctx.exception))
        evidence = json.loads(self.evidence_path.read_text())
        self.assertEqual(evidence["outcome"], "land_failed")
        self.assertIn("apply", evidence["error"])
        self.assertEqual(
            _git(self.target_bare, "branch", "--list", "faire-review/*"), ""
        )


if __name__ == "__main__":
    unittest.main()
