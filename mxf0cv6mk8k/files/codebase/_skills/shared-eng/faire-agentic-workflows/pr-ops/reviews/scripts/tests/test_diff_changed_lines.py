"""Tests for diff_changed_lines.py."""

from __future__ import annotations

import json
from pathlib import Path

from diff_changed_lines import (
    finding_side,
    intersect_changed_lines,
    line_range_intersects_changed_lines,
    load_changed_lines,
    load_deleted_lines,
    parse_changed_new_lines,
    parse_deleted_line_texts,
    parse_deleted_old_lines,
    serialize_changed_lines,
)

_SAMPLE_DIFF = """\
diff --git a/src/a.py b/src/a.py
index 111..222 100644
--- a/src/a.py
+++ b/src/a.py
@@ -8,6 +8,9 @@ def foo():
     unchanged_context = True
+    added_one = 1
+    added_two = 2
     still_context = True
diff --git a/src/removed.py b/src/removed.py
index 333..444 100644
--- a/src/removed.py
+++ /dev/null
@@ -1,3 +0,0 @@
-line one
-line two
"""


def test_parse_changed_new_lines_collects_plus_lines_only() -> None:
    changed = parse_changed_new_lines(_SAMPLE_DIFF)

    assert changed["src/a.py"] == {9, 10}
    assert "src/removed.py" not in changed


def test_line_range_intersects_changed_lines() -> None:
    changed = parse_changed_new_lines(_SAMPLE_DIFF)

    assert line_range_intersects_changed_lines("src/a.py", 9, 9, changed)
    assert line_range_intersects_changed_lines("src/a.py", 9, 11, changed)
    assert not line_range_intersects_changed_lines("src/a.py", 11, 11, changed)
    assert not line_range_intersects_changed_lines("src/a.py", 8, 8, changed)
    assert not line_range_intersects_changed_lines("src/a.py", 13, 20, changed)
    assert not line_range_intersects_changed_lines("src/missing.py", 1, 1, changed)


def test_normalizes_b_prefix_on_paths() -> None:
    changed = parse_changed_new_lines(_SAMPLE_DIFF)

    assert line_range_intersects_changed_lines("b/src/a.py", 9, 9, changed)


def test_quoted_path_headers_match_unquoted_file_paths() -> None:
    diff = """\
diff --git a/path with space.txt b/path with space.txt
--- a/path with space.txt
+++ "b/path with space.txt"
@@ -1,1 +1,2 @@
 old
+new
"""
    changed = parse_changed_new_lines(diff)

    assert changed["path with space.txt"] == {2}
    assert line_range_intersects_changed_lines("path with space.txt", 2, 2, changed)


def test_plus_plus_plus_line_in_hunk_does_not_reset_current_file() -> None:
    diff = """\
diff --git a/src/a.py b/src/a.py
--- a/src/a.py
+++ b/src/a.py
@@ -1,1 +1,3 @@
 x = 1
+ +++ not a file header
+real_add = 2
"""
    changed = parse_changed_new_lines(diff)

    assert changed["src/a.py"] == {2, 3}


def test_spurious_metadata_style_line_in_hunk_is_treated_as_added_content() -> None:
    """Lines starting with `+` in a hunk are additions even if content looks like a header."""
    diff = """\
diff --git a/src/a.py b/src/a.py
--- a/src/a.py
+++ b/src/a.py
@@ -1,1 +1,2 @@
 x = 1
+++ not a file header
"""
    changed = parse_changed_new_lines(diff)

    assert changed["src/a.py"] == {2}


def test_metadata_plus_plus_plus_header_not_reapplied_inside_hunk() -> None:
    diff = """\
diff --git a/src/a.py b/src/a.py
--- a/src/a.py
+++ b/src/a.py
@@ -1,1 +1,2 @@
 x = 1
+still_in_same_file = 3
+++ b/other.py
"""
    changed = parse_changed_new_lines(diff)

    assert changed["src/a.py"] == {2, 3}
    assert "other.py" not in changed


def test_large_line_range_does_not_linear_scan() -> None:
    changed = {"src/a.py": {42}}
    assert line_range_intersects_changed_lines("src/a.py", 1, 100_000_000, changed)
    assert not line_range_intersects_changed_lines(
        "src/a.py", 1, 100_000_000, {"src/a.py": set()}
    )


def test_intersect_changed_lines_keeps_shared_plus_lines_only() -> None:
    left = {"src/a.py": {10, 11, 50, 51}, "other.py": {1}}
    right = {"src/a.py": {11, 51, 99}, "gone.py": {3}}

    assert intersect_changed_lines(left, right) == {"src/a.py": {11, 51}}


def test_serialize_and_load_changed_lines_round_trip(tmp_path: Path) -> None:
    path = tmp_path / "changed_lines.json"
    original = {"src/a.py": {10, 2}, "b/lib.kt": {7}}
    path.write_text(serialize_changed_lines(original), encoding="utf-8")

    loaded = load_changed_lines(path)

    assert loaded == {"src/a.py": {2, 10}, "lib.kt": {7}}
    assert json.loads(path.read_text(encoding="utf-8")) == {
        "files": {"lib.kt": [7], "src/a.py": [2, 10]}
    }


def test_load_changed_lines_returns_none_when_missing_or_malformed(
    tmp_path: Path,
) -> None:
    assert load_changed_lines(tmp_path / "missing.json") is None
    bad = tmp_path / "bad.json"
    bad.write_text('{"files": "nope"}\n', encoding="utf-8")
    assert load_changed_lines(bad) is None


_DELETION_DIFF = """\
diff --git a/src/a.py b/src/a.py
index 111..222 100644
--- a/src/a.py
+++ b/src/a.py
@@ -100,6 +100,4 @@ def foo():
     keep = True
-    guard()
-    abort()
     keep_two = True
@@ -200,2 +198,3 @@ def bar():
     x = 1
+    y = 2
\\ No newline at end of file
diff --git "a/infra/web hooks.tf" "b/infra/web hooks.tf"
deleted file mode 100644
index 333..000
--- "a/infra/web hooks.tf"
+++ /dev/null
@@ -1,3 +0,0 @@
-module "webhook" {
-  name = "x"
-}
"""


def test_parse_deleted_old_lines_uses_pre_image_numbers() -> None:
    deleted = parse_deleted_old_lines(_DELETION_DIFF)

    assert deleted["src/a.py"] == {101, 102}
    # A deleted file is keyed by its old path, without the `a/` prefix.
    assert deleted["infra/web hooks.tf"] == {1, 2, 3}


def test_parse_deleted_old_lines_ignores_added_lines() -> None:
    assert parse_changed_new_lines(_DELETION_DIFF) == {"src/a.py": {199}}
    assert 199 not in parse_deleted_old_lines(_DELETION_DIFF)["src/a.py"]


def test_parse_deleted_line_texts_keeps_line_text() -> None:
    texts = parse_deleted_line_texts(_DELETION_DIFF)

    assert texts["src/a.py"] == {101: "    guard()", 102: "    abort()"}


def test_sample_diff_removed_file_lines_are_deleted_lines() -> None:
    """The file `parse_changed_new_lines` skips is fully covered by deletions."""
    assert parse_deleted_old_lines(_SAMPLE_DIFF)["src/removed.py"] == {1, 2}


def test_serialize_round_trips_deleted_lines(tmp_path: Path) -> None:
    path = tmp_path / "changed_lines.json"
    path.write_text(
        serialize_changed_lines(
            parse_changed_new_lines(_DELETION_DIFF),
            parse_deleted_old_lines(_DELETION_DIFF),
        ),
        encoding="utf-8",
    )

    assert json.loads(path.read_text())["deleted"] == {
        "infra/web hooks.tf": [1, 2, 3],
        "src/a.py": [101, 102],
    }
    assert load_changed_lines(path) == {"src/a.py": {199}}
    assert load_deleted_lines(path) == {
        "infra/web hooks.tf": {1, 2, 3},
        "src/a.py": {101, 102},
    }


def test_serialize_without_deleted_keeps_old_schema() -> None:
    assert json.loads(serialize_changed_lines({"a.py": {1}})) == {
        "files": {"a.py": [1]}
    }


def test_load_deleted_lines_tolerates_artifact_without_deleted(tmp_path: Path) -> None:
    path = tmp_path / "changed_lines.json"
    path.write_text(json.dumps({"files": {"a.py": [1]}}), encoding="utf-8")

    assert load_deleted_lines(path) == {}
    assert load_deleted_lines(tmp_path / "missing.json") is None


def test_finding_side_only_accepts_left() -> None:
    assert finding_side({"side": "LEFT"}) == "LEFT"
    assert finding_side({"side": " left "}) == "LEFT"
    assert finding_side({"side": "RIGHT"}) == "RIGHT"
    assert finding_side({"side": "<original side>"}) == "RIGHT"
    assert finding_side({}) == "RIGHT"
