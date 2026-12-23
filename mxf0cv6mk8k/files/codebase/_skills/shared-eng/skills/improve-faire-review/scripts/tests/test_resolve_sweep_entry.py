#!/usr/bin/env python3
"""Tests for resolve_sweep_entry.py."""
from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import resolve_sweep_entry  # noqa: E402

URL = "https://github.com/Faire/backend/pull/{pr}#discussion_r{cid}"
TRAILERS = "\n\n---\n*Faire Review (AI)*\n\n[//]: # (faire-review-skill-id: reduce-test-reruns)\n[//]: # (faire-review-bot)\n"


def _comment(cid: int, pr: int, created: str) -> dict:
    return {
        "url": URL.format(pr=pr, cid=cid),
        "repo": "Faire/backend",
        "pr_number": pr,
        "created_at": created,
    }


PLAN = {
    "skills": [
        {
            "skill_id": "reduce-test-reruns",
            "comments": [
                _comment(1, 10, "2026-10-17T18:03:13"),
                _comment(2, 10, "2026-10-17T18:03:13"),
                _comment(3, 11, "2026-10-18T09:00:00"),
            ],
        }
    ]
}

COMMENTS = {
    1: {
        "id": 1,
        "path": "x/BUILD.bazel",
        "line": 17,
        "body": "🟠 dep unused" + TRAILERS,
    },
    2: {
        "id": 2,
        "path": "y/BUILD.bazel",
        "line": 19,
        "body": "🟠 also unused" + TRAILERS,
    },
    3: {"id": 3, "path": "z/Thing.kt", "line": 5, "body": "🟠 other pr" + TRAILERS},
}

REPLIES = [
    {
        "id": 50,
        "in_reply_to_id": 1,
        "html_url": URL.format(pr=10, cid=50),
        "body": "Keeping this one.",
        "user": {"login": "mboos", "type": "User"},
    },
    {
        "id": 51,
        "in_reply_to_id": 1,
        "html_url": URL.format(pr=10, cid=51),
        "body": "bot reply",
        "user": {"login": "faire-review[bot]", "type": "Bot"},
    },
    {
        "id": 52,
        "in_reply_to_id": 99,
        "html_url": URL.format(pr=10, cid=52),
        "body": "unrelated",
        "user": {"login": "someone", "type": "User"},
    },
    {
        "id": 53,
        "in_reply_to_id": 1,
        "html_url": URL.format(pr=10, cid=53),
        "body": "from a deleted account",
        "user": None,
    },
    {
        "id": 54,
        "in_reply_to_id": 3,
        "html_url": URL.format(pr=11, cid=54),
        "body": "Not a bug.",
        "user": {"login": "alice", "type": "User"},
    },
]


FILES = {
    10: [
        {
            "filename": "x/BUILD.bazel",
            "status": "modified",
            "patch": "@@ -15,3 +15,4 @@\n a\n+b\n",
        },
        {
            "filename": "y/BUILD.bazel",
            "status": "modified",
            "patch": "@@ -18,2 +18,3 @@\n c\n+d\n",
        },
        {"filename": "untouched.kt", "status": "added", "patch": "@@ -0,0 +1 @@\n+e\n"},
    ],
    11: [{"filename": "z/Thing.kt", "status": "modified"}],
}


def _gh_fake(args: list[str]):
    if args[0] == "api" and "/files?" in args[-1]:
        pr = int(args[-1].split("/pulls/")[1].split("/")[0])
        return [FILES[pr]]
    if args[0] == "api" and "/comments?" in args[-1]:
        assert "--slurp" in args, args
        pr = int(args[-1].split("/pulls/")[1].split("/")[0])
        return [[r for r in REPLIES if f"/pull/{pr}#" in r["html_url"]]]
    if args[0] == "api":
        return COMMENTS[int(args[-1].rsplit("/", 1)[1])]
    raise AssertionError(args)


class ResolveSweepEntryTests(unittest.TestCase):
    def test_build_lists_the_comments_nobody_downvoted(self) -> None:
        with patch.object(resolve_sweep_entry, "_gh_json", side_effect=_gh_fake):
            weekly = resolve_sweep_entry.build(
                {**PLAN, "signal": "rejected"}, "reduce-test-reruns"
            )
        self.assertEqual(
            weekly["rejected"], sorted(a["source"] for a in weekly["assertions"])
        )

    def test_a_downvote_outranks_not_acted_on_in_either_sweep(self) -> None:
        urls = [c["url"] for c in PLAN["skills"][0]["comments"]]
        with patch.object(resolve_sweep_entry, "_gh_json", side_effect=_gh_fake):
            weekly = resolve_sweep_entry.build(
                {**PLAN, "signal": "rejected"},
                "reduce-test-reruns",
                carried=[urls[0]],
            )
            nightly = resolve_sweep_entry.build(
                PLAN,
                "reduce-test-reruns",
                carried=[urls[0]],
                carried_rejected=[urls[0]],
            )
        self.assertNotIn(urls[0], weekly["rejected"])
        self.assertIn(urls[1], weekly["rejected"])
        self.assertEqual(nightly["rejected"], [])

    def test_group_by_pr_orders_by_thumbs_down(self) -> None:
        groups = resolve_sweep_entry.group_by_pr(PLAN["skills"][0]["comments"])
        self.assertEqual(
            [(r, pr, len(c)) for r, pr, c in groups],
            [("Faire/backend", 10, 2), ("Faire/backend", 11, 1)],
        )
        self.assertEqual(
            resolve_sweep_entry.pick_pr(PLAN["skills"][0]["comments"])[1], 10
        )

    def test_build_turns_every_comment_on_every_pr_into_an_assertion(self) -> None:
        with patch.object(resolve_sweep_entry, "_gh_json", side_effect=_gh_fake):
            plan = resolve_sweep_entry.build(PLAN, "reduce-test-reruns")
        self.assertEqual(plan["repo"], "backend")
        self.assertEqual(plan["rejected"], [])
        self.assertEqual(
            [(a["id"], a["pr_number"], a["concern"]) for a in plan["assertions"]],
            [
                ("a1", 10, "dep unused"),
                ("a2", 10, "also unused"),
                ("a3", 11, "other pr"),
            ],
        )
        self.assertEqual(plan["assertions"][0]["line_hint"], [17, 17])
        self.assertEqual(
            [r["author"] for r in plan["context"]["replies"]], ["mboos", None, "alice"]
        )
        self.assertEqual(
            [(p["pr_number"], p["comments"], p["diff"]) for p in plan["prs"]],
            [(10, 2, None), (11, 1, None)],
        )

    def test_diff_dir_keeps_the_file_list_and_only_commented_patches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp, patch.object(
            resolve_sweep_entry, "_gh_json", side_effect=_gh_fake
        ):
            plan = resolve_sweep_entry.build(PLAN, "reduce-test-reruns", Path(tmp))
            first, second = (Path(p["diff"]).read_text() for p in plan["prs"])
        self.assertIn("# Faire/backend#10: 3 changed file(s)", first)
        self.assertIn("#   added untouched.kt", first)
        self.assertIn(
            "diff --git a/x/BUILD.bazel b/x/BUILD.bazel\n@@ -15,3 +15,4 @@", first
        )
        self.assertNotIn("+e", first)
        self.assertIn("(no patch from GitHub", second)

    def test_focus_patch_keeps_only_hunks_near_the_comment(self) -> None:
        near = "@@ -100,2 +100,3 @@\n" + " x\n" * 2 + "+near\n"
        far = "@@ -5000,2 +5000,3 @@\n" + " y\n" * 2 + "+far\n"
        filler = "@@ -1,1 +1,1 @@\n" + "+z\n" * (
            resolve_sweep_entry.MAX_FILE_PATCH_CHARS // 3
        )
        focused = resolve_sweep_entry.focus_patch(filler + near + far, [101])
        self.assertIn("+near", focused)
        self.assertNotIn("+far", focused)
        self.assertNotIn("+z", focused)
        self.assertIn("2 hunk(s) omitted", focused)
        self.assertEqual(resolve_sweep_entry.focus_patch(near, [9999]), near)

    def test_focus_patch_stays_bounded_without_a_line(self) -> None:
        big = "@@ -1,1 +1,1 @@\n" + "+z\n" * resolve_sweep_entry.MAX_FILE_PATCH_CHARS
        focused = resolve_sweep_entry.focus_patch(big, [])
        self.assertLess(len(focused), resolve_sweep_entry.MAX_FILE_PATCH_CHARS + 100)
        self.assertIn("more characters omitted", focused)

    def test_focus_patch_keeps_the_nearest_hunk_when_none_is_close(self) -> None:
        filler = "@@ -1,1 +1,1 @@\n" + "+z\n" * (
            resolve_sweep_entry.MAX_FILE_PATCH_CHARS // 3
        )
        nearest = "@@ -900,2 +900,3 @@\n x\n+nearest\n"
        focused = resolve_sweep_entry.focus_patch(filler + nearest, [5000])
        self.assertIn("+nearest", focused)
        self.assertNotIn("+z", focused)

    def test_outdated_comment_keeps_its_own_hunk_and_no_stale_line(self) -> None:
        assertions = [
            {
                "id": "a1",
                "file_path": "x.kt",
                "line_hint": [80, 80],
                "outdated": True,
                "diff_hunk": "@@ -70,3 +70,4 @@\n+old code\n",
            },
            {"id": "a2", "file_path": "x.kt", "line_hint": [5, 5], "outdated": False},
        ]
        self.assertEqual(
            resolve_sweep_entry.commented_lines(assertions), {"x.kt": [5, 5]}
        )
        files = [
            {
                "filename": "x.kt",
                "status": "modified",
                "patch": "@@ -4,1 +4,2 @@\n+new\n",
            }
        ]
        with tempfile.TemporaryDirectory() as tmp, patch.object(
            resolve_sweep_entry, "_gh_json", return_value=[files]
        ):
            text = Path(
                resolve_sweep_entry.save_pr_diff(
                    "Faire", "backend", 1, Path(tmp), assertions
                )
            ).read_text()
        self.assertIn("+new", text)
        self.assertIn("a1 was posted on an earlier commit", text)
        self.assertIn("+old code", text)

    def test_a_big_neighbour_never_crowds_out_the_commented_hunk(self) -> None:
        budget = resolve_sweep_entry.MAX_FILE_PATCH_CHARS
        neighbour = "@@ -10,1 +10,40 @@\n" + "+n\n" * (budget // 2)
        commented = "@@ -60,1 +60,2 @@\n x\n+commented\n"
        focused = resolve_sweep_entry.focus_patch(neighbour + commented, [61])
        self.assertIn("@@ -60,1 +60,2 @@", focused)
        self.assertIn("+commented", focused)

    def test_a_huge_commented_hunk_is_cut_around_the_comment(self) -> None:
        rows = "".join(f"+line {n}\n" for n in range(1, 20001))
        focused = resolve_sweep_entry.focus_patch(
            "@@ -0,0 +1,20000 @@\n" + rows, [15000]
        )
        self.assertIn("+line 15000\n", focused)
        self.assertNotIn("+line 1\n", focused)
        self.assertLess(len(focused), resolve_sweep_entry.MAX_FILE_PATCH_CHARS + 200)
        self.assertIn("line(s) of this hunk omitted", focused)

    def test_two_commented_hunks_both_survive_the_budget(self) -> None:
        budget = resolve_sweep_entry.MAX_FILE_PATCH_CHARS
        rows = "".join(f"+a {n}\n" for n in range(1, budget // 4))
        first = "@@ -0,0 +1,%d @@\n" % (budget // 4) + rows
        second = "@@ -9000,0 +9000,%d @@\n" % (budget // 4) + "".join(
            f"+b {n}\n" for n in range(9000, 9000 + budget // 4)
        )
        focused = resolve_sweep_entry.focus_patch(first + second, [100, 9100])
        self.assertIn("+a 100\n", focused)
        self.assertIn("+b 9100\n", focused)
        self.assertLess(len(focused), budget + 600)

    def test_a_final_hunk_without_a_newline_does_not_merge_lines(self) -> None:
        filler = "@@ -1,1 +1,1 @@\n" + "+z\n" * (
            resolve_sweep_entry.MAX_FILE_PATCH_CHARS // 3
        )
        last = "@@ -500,1 +500,2 @@\n x\n+last"
        focused = resolve_sweep_entry.focus_patch(filler + last, [501])
        self.assertIn("+last\n(…", focused)

    def test_a_huge_hunk_keeps_the_code_around_every_comment_in_it(self) -> None:
        rows = "".join(f"+line {n}\n" for n in range(1, 20001))
        focused = resolve_sweep_entry.focus_patch(
            "@@ -0,0 +1,20000 @@\n" + rows, [2000, 18000]
        )
        self.assertIn("+line 2000\n", focused)
        self.assertIn("+line 18000\n", focused)
        self.assertLess(len(focused), resolve_sweep_entry.MAX_FILE_PATCH_CHARS + 400)

    def test_a_form_feed_in_a_row_does_not_shift_the_numbering(self) -> None:
        rows = "".join(
            f"+line {n}\n" if n != 10 else "+page\x0cbreak\n" for n in range(1, 20001)
        )
        focused = resolve_sweep_entry.focus_patch(
            "@@ -0,0 +1,20000 @@\n" + rows, [15000]
        )
        self.assertIn("+line 15000\n", focused)
        self.assertIn("+line 14800\n", focused)
        self.assertIn("+line 15200\n", focused)

    def test_one_huge_row_is_cut_so_the_window_stays_bounded(self) -> None:
        budget = resolve_sweep_entry.MAX_FILE_PATCH_CHARS
        patch = "@@ -0,0 +1,3 @@\n+before\n+" + "m" * (budget * 3) + "\n+after\n"
        focused = resolve_sweep_entry.focus_patch(patch, [2])
        self.assertLess(len(focused), budget + 200)
        self.assertIn("characters omitted", focused)

    def test_many_long_rows_still_fit_the_budget(self) -> None:
        budget = resolve_sweep_entry.MAX_FILE_PATCH_CHARS
        rows = "".join("+" + "m" * (budget // 2) + "\n" for _ in range(10))
        focused = resolve_sweep_entry.focus_patch("@@ -0,0 +1,10 @@\n" + rows, [5])
        self.assertLessEqual(len(focused), budget)

    def test_a_long_commented_row_keeps_more_than_its_neighbours(self) -> None:
        budget = resolve_sweep_entry.MAX_FILE_PATCH_CHARS
        rows = "+" + "a" * budget + "\n+" + "C" * budget + "\n+" + "b" * budget + "\n"
        focused = resolve_sweep_entry.focus_patch("@@ -0,0 +1,3 @@\n" + rows, [2])
        self.assertGreater(focused.count("C"), budget // 2)
        self.assertLessEqual(len(focused), budget)

    def test_the_window_centres_on_the_kept_row_after_a_deletion_run(self) -> None:
        deleted = "".join(f"-old {n}\n" for n in range(4000))
        patch = (
            "@@ -1,4001 +1,1 @@\n"
            + deleted
            + "+commented\n"
            + "".join(f"+after {n}\n" for n in range(4000))
        )
        focused = resolve_sweep_entry._window(patch, 1, [1], 2000)
        self.assertIn("+commented\n", focused)

    def test_a_tiny_share_never_turns_negative(self) -> None:
        hunk = "@@ -0,0 +1,2 @@\n+" + "x" * 5000 + "\n+y\n"
        windowed = resolve_sweep_entry._window(hunk, 1, list(range(1, 60)), 200)
        self.assertNotIn("characters omitted)\n" + "x", windowed)
        self.assertLess(len(windowed), 1000)

    def test_many_comments_in_one_hunk_stay_within_the_budget(self) -> None:
        rows = "".join(f"+line {n} " + "z" * 80 + "\n" for n in range(1, 5001))
        lines = list(range(50, 5000, 50))
        windowed = resolve_sweep_entry._window(
            "@@ -0,0 +1,5000 @@\n" + rows, 1, lines, 20000
        )
        self.assertLessEqual(len(windowed), 20000)
        self.assertIn("more commented line(s) in this hunk not shown", windowed)
        self.assertIn("+line 50 ", windowed)

    def test_the_hard_cap_never_overshoots_its_budget(self) -> None:
        rows = "".join("+" + "q" * 30 + "\n" for _ in range(400))
        windowed = resolve_sweep_entry._window(
            "@@ -0,0 +1,400 @@\n" + rows, 1, [200], 450
        )
        self.assertLessEqual(len(windowed), 450)

    def test_many_commented_hunks_in_one_file_stay_within_the_budget(self) -> None:
        hunks = "".join(
            f"@@ -{n * 100},1 +{n * 100},2 @@\n x\n+" + "w" * 900 + "\n"
            for n in range(1, 120)
        )
        focused = resolve_sweep_entry.focus_patch(
            hunks, [n * 100 + 1 for n in range(1, 120)]
        )
        self.assertLessEqual(
            len(focused), resolve_sweep_entry.MAX_FILE_PATCH_CHARS + 200
        )
        self.assertIn("hunk(s) omitted", focused)

    def test_top_repo_counts_all_comments(self) -> None:
        comments = [
            {"repo": "Faire/a", "pr_number": 1, "created_at": "1"},
            {"repo": "Faire/a", "pr_number": 1, "created_at": "1"},
            {"repo": "Faire/a", "pr_number": 1, "created_at": "1"},
            {"repo": "Faire/b", "pr_number": 2, "created_at": "2"},
            {"repo": "Faire/b", "pr_number": 2, "created_at": "2"},
            {"repo": "Faire/b", "pr_number": 3, "created_at": "3"},
            {"repo": "Faire/b", "pr_number": 3, "created_at": "3"},
        ]
        self.assertEqual(resolve_sweep_entry.pick_pr(comments)[0], "Faire/a")
        self.assertEqual(resolve_sweep_entry.top_repo(comments), "Faire/b")

    def test_an_unreadable_pr_is_skipped_not_fatal(self) -> None:
        def flaky(args: list[str]):
            if "/pulls/11/" in args[-1] or args[-1].endswith("/comments/3"):
                raise SystemExit("HTTP 403")
            return _gh_fake(args)

        with tempfile.TemporaryDirectory() as tmp, patch.object(
            resolve_sweep_entry, "_gh_json", side_effect=flaky
        ):
            plan = resolve_sweep_entry.build(PLAN, "reduce-test-reruns", Path(tmp))
        self.assertEqual([a["pr_number"] for a in plan["assertions"]], [10, 10])
        self.assertEqual([s["pr_number"] for s in plan["skipped_prs"]], [11])

    def test_a_pr_without_a_readable_diff_keeps_its_comments(self) -> None:
        def no_files(args: list[str]):
            if "/files?" in args[-1]:
                raise SystemExit("HTTP 406")
            return _gh_fake(args)

        with tempfile.TemporaryDirectory() as tmp, patch.object(
            resolve_sweep_entry, "_gh_json", side_effect=no_files
        ):
            plan = resolve_sweep_entry.build(PLAN, "reduce-test-reruns", Path(tmp))
        self.assertEqual(len(plan["assertions"]), 3)
        self.assertEqual([p["diff"] for p in plan["prs"]], [None, None])

    def test_carried_comments_join_the_sweep_ones_once(self) -> None:
        carried = [URL.format(pr=10, cid=1), URL.format(pr=12, cid=7)]
        merged = resolve_sweep_entry.with_carried(
            PLAN["skills"][0]["comments"], carried
        )
        self.assertEqual(len(merged), 4)
        self.assertEqual(
            (merged[-1]["repo"], merged[-1]["pr_number"]), ("Faire/backend", 12)
        )

    def test_carried_comments_of_an_unreadable_pr_are_kept_as_unread(self) -> None:
        carried = [URL.format(pr=12, cid=7)]

        def flaky(args: list[str]):
            if "/pulls/12/" in args[-1] or args[-1].endswith("/comments/7"):
                raise SystemExit("HTTP 403")
            return _gh_fake(args)

        with patch.object(resolve_sweep_entry, "_gh_json", side_effect=flaky):
            plan = resolve_sweep_entry.build(PLAN, "reduce-test-reruns", None, carried)
        self.assertEqual(plan["unread_comments"], carried)

    def test_a_carried_comment_from_another_skill_is_dropped(self) -> None:
        carried = [URL.format(pr=12, cid=8)]
        other = {
            "id": 8,
            "path": "o.kt",
            "line": 1,
            "body": "🟠 other skill\n\n[//]: # (faire-review-skill-id: kotlin-testing)\n",
        }

        def with_other(args: list[str]):
            if args[0] == "api" and args[-1].endswith("/comments/8"):
                return other
            if args[0] == "api" and "/pulls/12/" in args[-1]:
                return [[]]
            return _gh_fake(args)

        with patch.object(resolve_sweep_entry, "_gh_json", side_effect=with_other):
            plan = resolve_sweep_entry.build(PLAN, "reduce-test-reruns", None, carried)
        self.assertNotIn(carried[0], [a["source"] for a in plan["assertions"]])
        self.assertEqual(plan["unread_comments"], [])

    def test_one_unreadable_comment_keeps_the_rest_of_its_pr(self) -> None:
        def flaky(args: list[str]):
            if args[-1].endswith("/comments/2"):
                raise SystemExit("HTTP 404")
            return _gh_fake(args)

        with patch.object(resolve_sweep_entry, "_gh_json", side_effect=flaky):
            plan = resolve_sweep_entry.build(PLAN, "reduce-test-reruns")
        self.assertEqual(
            [a["source"] for a in plan["assertions"]],
            [URL.format(pr=10, cid=1), URL.format(pr=11, cid=3)],
        )
        self.assertEqual([a["id"] for a in plan["assertions"]], ["a1", "a2"])
        self.assertEqual(plan["unread_comments"], [URL.format(pr=10, cid=2)])
        self.assertEqual(plan["skipped_prs"], [])

    def test_a_malformed_carried_marker_is_skipped(self) -> None:
        merged = resolve_sweep_entry.with_carried(
            PLAN["skills"][0]["comments"], ["not a url", URL.format(pr=12, cid=7)]
        )
        self.assertEqual(len(merged), 4)

    def test_missing_skill_exits(self) -> None:
        with self.assertRaises(SystemExit):
            resolve_sweep_entry.skill_entry(PLAN, "nope")


if __name__ == "__main__":
    unittest.main()
