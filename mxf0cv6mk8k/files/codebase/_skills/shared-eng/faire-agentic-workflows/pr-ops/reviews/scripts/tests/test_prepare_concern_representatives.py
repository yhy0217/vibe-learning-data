"""Tests for prepare_concern_representatives.py.

The script turns the cluster_concerns LLM output into one representative
comment per concern. The LLM is advisory: these tests pin the fail-safe
behavior that guarantees every comment lands in exactly one concern no
matter how the model errs.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

import prepare_concern_representatives as mod


def _comment(
    idx: int, tool: str, *, cid: int | None = None, author: str | None = None
) -> dict[str, Any]:
    """A staged-comment dict as stage_pr_comments emits it, plus idx."""
    author = author or f"{tool}[bot]"
    return {
        "idx": idx,
        "id": cid if cid is not None else 1000 + idx,
        "tool": tool,
        "author": author,
        "source": "human" if tool == "human" else author,
        "body": f"comment {idx}",
        "path": f"src/F{idx}.kt",
        "line": idx,
        "outdated": False,
        "subject_type": "line",
        "original_finding_id": None,
    }


def _ids(concern: dict[str, Any]) -> list[int]:
    return concern["member_idxs"]


def test_merges_same_tool_cluster_and_picks_requested_representative() -> None:
    comments = [
        _comment(0, "faire-review"),
        _comment(1, "faire-review"),
        _comment(2, "faire-review"),
    ]
    clusters = [
        {"tool": "faire-review", "member_idxs": [0, 1, 2], "representative_idx": 1}
    ]
    concerns = mod.build_concerns(comments, clusters)
    assert len(concerns) == 1
    assert concerns[0]["representative_idx"] == 1
    assert _ids(concerns[0]) == [0, 1, 2]
    assert concerns[0]["concern_id"] == "concern-1"
    assert concerns[0]["member_count"] == 3
    assert concerns[0]["member_comment_ids"] == [1000, 1001, 1002]


def test_unassigned_comment_becomes_a_singleton_concern() -> None:
    comments = [_comment(0, "faire-review"), _comment(1, "faire-review")]
    clusters = [{"tool": "faire-review", "member_idxs": [0], "representative_idx": 0}]
    concerns = mod.build_concerns(comments, clusters)
    # idx 1 was never clustered — it must still be judged, as its own concern.
    assert [c["representative_idx"] for c in concerns] == [0, 1]
    assert all(c["member_count"] == 1 for c in concerns)


def test_mixed_tool_cluster_is_split_per_tool() -> None:
    comments = [_comment(0, "faire-review"), _comment(1, "cursor-bugbot")]
    clusters = [
        {"tool": "faire-review", "member_idxs": [0, 1], "representative_idx": 0}
    ]
    concerns = mod.build_concerns(comments, clusters)
    # The per-tool comparison must survive: one concern per tool.
    by_tool = {c["tool"]: c for c in concerns}
    assert set(by_tool) == {"faire-review", "cursor-bugbot"}
    assert by_tool["faire-review"]["member_idxs"] == [0]
    assert by_tool["cursor-bugbot"]["member_idxs"] == [1]


def test_mixed_author_cluster_is_split_per_author_within_one_tool() -> None:
    # Two unknown bots share tool `other-bot`, but `author` is what ships as
    # the verdict `source`, so each must keep their own concern/row.
    comments = [
        _comment(0, "other-bot", author="github-actions[bot]"),
        _comment(1, "other-bot", author="renovate[bot]"),
        _comment(2, "other-bot", author="GitHub-Actions[bot]"),  # case differs
    ]
    clusters = [
        {"tool": "other-bot", "member_idxs": [0, 1, 2], "representative_idx": 1}
    ]
    concerns = mod.build_concerns(comments, clusters)
    by_rep = {c["representative_idx"]: c for c in concerns}
    assert set(by_rep) == {0, 1}
    assert by_rep[0]["member_idxs"] == [0, 2]
    assert by_rep[0]["author"] == "github-actions[bot]"
    assert by_rep[1]["member_idxs"] == [1]
    assert by_rep[1]["author"] == "renovate[bot]"
    assert all(c["tool"] == "other-bot" for c in concerns)


def test_reviewer_and_pr_author_reply_never_share_a_concern() -> None:
    # Both are humans (same tool, same wire `source` "human"), but the split
    # keys on the real `author` login so a reviewer's concern can never be
    # absorbed into the PR author's "fixed" reply and dropped as
    # non-actionable.
    comments = [
        _comment(0, "human", author="reviewer"),
        _comment(1, "human", author="pr-author"),
        _comment(2, "human", author="reviewer"),
    ]
    clusters = [{"tool": "human", "member_idxs": [0, 1, 2], "representative_idx": 1}]
    concerns = mod.build_concerns(comments, clusters)
    by_rep = {c["representative_idx"]: c for c in concerns}
    assert set(by_rep) == {0, 1}
    assert by_rep[0]["member_idxs"] == [0, 2]
    assert by_rep[0]["author"] == "reviewer"
    assert by_rep[0]["source"] == "human"
    assert by_rep[1]["member_idxs"] == [1]
    assert by_rep[1]["author"] == "pr-author"
    assert by_rep[1]["source"] == "human"


def test_comment_claimed_by_two_clusters_is_kept_in_the_first() -> None:
    comments = [_comment(0, "faire-review"), _comment(1, "faire-review")]
    clusters = [
        {"tool": "faire-review", "member_idxs": [0, 1], "representative_idx": 0},
        {"tool": "faire-review", "member_idxs": [1], "representative_idx": 1},
    ]
    concerns = mod.build_concerns(comments, clusters)
    # idx 1 belongs to the first cluster; the second cluster loses it and,
    # having no members left, produces no concern.
    assert len(concerns) == 1
    assert _ids(concerns[0]) == [0, 1]


def test_invalid_representative_falls_back_to_lowest_member() -> None:
    comments = [_comment(0, "codex"), _comment(1, "codex")]
    clusters = [{"tool": "codex", "member_idxs": [0, 1], "representative_idx": 99}]
    concerns = mod.build_concerns(comments, clusters)
    assert concerns[0]["representative_idx"] == 0


def test_out_of_range_member_indices_are_dropped_then_recovered() -> None:
    comments = [_comment(0, "faire-review")]
    clusters = [
        {"tool": "faire-review", "member_idxs": [0, 7], "representative_idx": 0}
    ]
    concerns = mod.build_concerns(comments, clusters)
    # idx 7 doesn't exist and is ignored; idx 0 still forms its concern.
    assert len(concerns) == 1
    assert _ids(concerns[0]) == [0]


def test_empty_clusters_yields_one_concern_per_comment() -> None:
    comments = [_comment(0, "faire-review"), _comment(1, "cursor-bugbot")]
    concerns = mod.build_concerns(comments, [])
    assert [c["representative_idx"] for c in concerns] == [0, 1]
    assert all(c["member_count"] == 1 for c in concerns)


def test_concerns_are_sorted_by_representative_index() -> None:
    comments = [_comment(i, "faire-review") for i in range(4)]
    clusters = [
        {"tool": "faire-review", "member_idxs": [2, 3], "representative_idx": 3},
        {"tool": "faire-review", "member_idxs": [0, 1], "representative_idx": 0},
    ]
    concerns = mod.build_concerns(comments, clusters)
    assert [c["representative_idx"] for c in concerns] == [0, 3]


def test_main_writes_concern_map_and_emits_representatives(
    tmp_path: Path, capsys: Any
) -> None:
    staged = {
        "comments": [
            {**_comment(0, "faire-review")},
            {**_comment(1, "faire-review")},
            {**_comment(2, "cursor-bugbot")},
        ]
    }
    # Strip the helper-only `idx` key — the real staged file has none.
    for c in staged["comments"]:
        c.pop("idx")
    clusters = {
        "clusters": [
            {"tool": "faire-review", "member_idxs": [0, 1], "representative_idx": 0},
        ]
    }
    fpath = tmp_path / "staged_comments.json"
    cpath = tmp_path / "clusters.json"
    mpath = tmp_path / "concern_map.json"
    fpath.write_text(json.dumps(staged))
    cpath.write_text(json.dumps(clusters))

    rc = mod.main(
        [
            "--staged-comments",
            str(fpath),
            "--clusters",
            str(cpath),
            "--concern-map-out",
            str(mpath),
        ]
    )
    assert rc == 0

    concern_map = json.loads(mpath.read_text())
    # Two concerns: merged faire-review pair + singleton cursor comment.
    assert len(concern_map["concerns"]) == 2

    summary = json.loads(capsys.readouterr().out)
    assert summary["concern_count"] == 2
    assert summary["comment_count"] == 3
    assert summary["multi_member_count"] == 1
    reps = summary["representatives"]
    assert {r["concern_id"] for r in reps} == {"concern-0", "concern-2"}
    # Representatives carry the idx the judge write-paths key on.
    assert all("idx" in r for r in reps)


def test_main_tolerates_a_garbled_clusters_file(tmp_path: Path, capsys: Any) -> None:
    """A clusters.json with no `clusters` array degrades to one concern per
    comment rather than aborting the pipeline."""
    staged = {
        "comments": [
            {k: v for k, v in _comment(0, "faire-review").items() if k != "idx"},
            {k: v for k, v in _comment(1, "faire-review").items() if k != "idx"},
        ]
    }
    fpath = tmp_path / "staged_comments.json"
    cpath = tmp_path / "clusters.json"
    mpath = tmp_path / "concern_map.json"
    fpath.write_text(json.dumps(staged))
    cpath.write_text(json.dumps({"unexpected": "shape"}))

    rc = mod.main(
        [
            "--staged-comments",
            str(fpath),
            "--clusters",
            str(cpath),
            "--concern-map-out",
            str(mpath),
        ]
    )
    assert rc == 0
    summary = json.loads(capsys.readouterr().out)
    assert summary["concern_count"] == 2
    assert summary["multi_member_count"] == 0


def test_main_tolerates_unparseable_clusters_json(tmp_path: Path, capsys: Any) -> None:
    """A clusters.json that isn't valid JSON at all (the cluster_concerns LLM
    sometimes writes prose or fenced markdown) must degrade to one concern
    per comment — not crash and throw away the diff/comment fetch."""
    staged = {
        "comments": [
            {k: v for k, v in _comment(0, "faire-review").items() if k != "idx"},
            {k: v for k, v in _comment(1, "cursor-bugbot").items() if k != "idx"},
        ]
    }
    fpath = tmp_path / "staged_comments.json"
    cpath = tmp_path / "clusters.json"
    mpath = tmp_path / "concern_map.json"
    fpath.write_text(json.dumps(staged))
    # Not JSON — e.g. the model emitted a markdown fence or an apology.
    cpath.write_text('Here are the clusters:\n```json\n{"clusters": []}\n```')

    rc = mod.main(
        [
            "--staged-comments",
            str(fpath),
            "--clusters",
            str(cpath),
            "--concern-map-out",
            str(mpath),
        ]
    )
    assert rc == 0
    summary = json.loads(capsys.readouterr().out)
    # Both comments recovered as singletons; the run still posts verdicts.
    assert summary["concern_count"] == 2
    assert summary["multi_member_count"] == 0
