"""Tests for stack_comments.py (cross-stack dedup pool)."""

from __future__ import annotations

import json
import subprocess

import comment_signature
import pytest
import stack_comments

FINDING_ID = "[//]: # (faire-review-finding-id: 11111111-2222-4333-8444-555555555555)"
SECRET = "test-secret"  # nosec B105


def _links_argv(number: int) -> tuple[str, ...]:
    return (
        "gh",
        "api",
        "graphql",
        "-F",
        "owner=Faire",
        "-F",
        "name=backend",
        "-F",
        f"number={number}",
        "-f",
        f"query={stack_comments.STACK_LINKS_QUERY}",
    )


def _links(
    base: str,
    open_parents: list[dict] | None = None,
    previous_bases: list[str] | None = None,
) -> str:
    return json.dumps(
        {
            "data": {
                "repository": {
                    "pullRequest": {
                        "baseRefName": base,
                        "baseRef": {
                            "associatedPullRequests": {"nodes": open_parents or []}
                        },
                        "timelineItems": {
                            "nodes": [
                                {"previousRefName": ref} for ref in previous_bases or []
                            ]
                        },
                    }
                }
            }
        }
    )


def _open_pr(number: int) -> dict:
    return {
        "number": number,
        "url": f"https://github.com/Faire/backend/pull/{number}",
        "headRefName": f"b{number}",
        "headRefOid": f"sha{number}",
        "isCrossRepository": False,
    }


def _comments_argv(number: int) -> tuple[str, ...]:
    return (
        "gh",
        "api",
        "--paginate",
        f"repos/Faire/backend/pulls/{number}/comments",
        "-q",
        ".[]",
    )


def _merged_argv(ref: str) -> tuple[str, ...]:
    return (
        "gh",
        "api",
        f"repos/Faire/backend/pulls?head=Faire:{ref}&state=closed&per_page=10",
    )


def _comment(
    cid: int,
    body: str,
    *,
    login: str = "faire-review[bot]",
    reply_to: int | None = None,
) -> dict:
    return {
        "id": cid,
        "html_url": f"https://github.com/Faire/backend/pull/1#discussion_r{cid}",
        "path": "src/Foo.kt",
        "line": 10,
        "original_line": 10,
        "subject_type": "line",
        "body": body,
        "user": {"login": login},
        "in_reply_to_id": reply_to,
    }


def _ndjson(items: list[dict]) -> str:
    return "".join(json.dumps(i) + "\n" for i in items)


class FakeGh:
    def __init__(self) -> None:
        self.responses: dict[tuple[str, ...], str | Exception] = {}
        self.calls: list[tuple[str, ...]] = []

    def __call__(self, argv: list[str]) -> str:
        key = tuple(argv)
        self.calls.append(key)
        if key not in self.responses:
            raise AssertionError(f"Unexpected gh call: {argv}")
        out = self.responses[key]
        if isinstance(out, Exception):
            raise out
        return out


def test_unstacked_pr_makes_one_call_and_returns_empty_pool() -> None:
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("main")

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c1"], run=gh)

    assert pool == {"source_prs": [], "review_comments": []}
    assert gh.calls == [_links_argv(3)]


def test_open_stack_collects_findings_from_every_ancestor() -> None:
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("b2", [_open_pr(2)])
    gh.responses[_links_argv(2)] = _links("b1", [_open_pr(1)])
    gh.responses[_links_argv(1)] = _links("main")
    gh.responses[_comments_argv(2)] = _ndjson(
        [
            _comment(20, f"Null check missing on `foo`.\n\n{FINDING_ID}"),
            # A Faire Review thread reply (acceptance verdict etc.) is not a finding.
            _comment(21, f"Thanks, resolved.\n\n{FINDING_ID}", reply_to=20),
            # A human reviewer's comment never suppresses a finding cross-stack.
            _comment(22, "nit: rename this", login="alice"),
            # A Faire Review comment without a finding-id trailer is not a finding.
            _comment(23, "Some other bot note"),
        ]
    )
    gh.responses[_comments_argv(1)] = _ndjson(
        [_comment(10, f"Race on `bar`.\n\n{FINDING_ID}")]
    )

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert [p["number"] for p in pool["source_prs"]] == [2, 1]
    assert all(p["state"] == "open" for p in pool["source_prs"])
    assert [(c["id"], c["source_pr"]) for c in pool["review_comments"]] == [
        (20, 2),
        (10, 1),
    ]
    first = pool["review_comments"][0]
    assert first["path"] == "src/Foo.kt"
    assert first["line"] == 10
    assert first["source_pr_state"] == "open"
    assert first["author"] == "faire-review[bot]"


def test_descendants_are_never_looked_up() -> None:
    """Only the base side is walked: no call can return a PR stacked on top."""
    gh = FakeGh()
    gh.responses[_links_argv(2)] = _links("b1", [_open_pr(1)])
    gh.responses[_links_argv(1)] = _links("main")
    gh.responses[_comments_argv(1)] = ""

    pool = stack_comments.fetch_stack_dedup_pool("backend", 2, ["c2"], run=gh)

    assert [p["number"] for p in pool["source_prs"]] == [1]
    assert _comments_argv(3) not in gh.calls


def test_merged_parent_still_in_history_is_included() -> None:
    """Parent squash-merged, child retargeted to trunk but not restacked."""
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("main", previous_bases=["b2"])
    gh.responses[_merged_argv("b2")] = json.dumps(
        [
            {
                "number": 2,
                "html_url": "https://github.com/Faire/backend/pull/2",
                "merged_at": "2026-12-01T00:00:00Z",
                "head": {"sha": "p2"},
            },
            # Closed without merging: its code never landed, so its comments
            # must not stand in for a finding on this PR.
            {
                "number": 9,
                "html_url": "https://github.com/Faire/backend/pull/9",
                "merged_at": None,
                "head": {"sha": "p2"},
            },
        ]
    )
    gh.responses[_links_argv(2)] = _links("main")
    gh.responses[_comments_argv(2)] = _ndjson(
        [_comment(20, f"Null check missing.\n\n{FINDING_ID}")]
    )

    pool = stack_comments.fetch_stack_dedup_pool(
        "backend", 3, ["p1", "p2", "c3"], run=gh
    )

    assert pool["source_prs"] == [
        {
            "number": 2,
            "url": "https://github.com/Faire/backend/pull/2",
            "state": "merged",
        }
    ]
    assert [c["source_pr_state"] for c in pool["review_comments"]] == ["merged"]


def test_merged_parent_after_restack_is_excluded() -> None:
    """Once restacked, the parent's commits leave this PR and so does its pool."""
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("main", previous_bases=["b2"])
    gh.responses[_merged_argv("b2")] = json.dumps(
        [
            {
                "number": 2,
                "html_url": "https://github.com/Faire/backend/pull/2",
                "merged_at": "2026-12-01T00:00:00Z",
                "head": {"sha": "p2"},
            }
        ]
    )

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert pool == {"source_prs": [], "review_comments": []}


def test_previous_base_equal_to_current_base_is_not_looked_up() -> None:
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("main", previous_bases=["main"])

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert pool["source_prs"] == []
    assert gh.calls == [_links_argv(3)]


def test_cross_repository_parent_is_ignored() -> None:
    gh = FakeGh()
    fork = {**_open_pr(2), "isCrossRepository": True}
    gh.responses[_links_argv(3)] = _links("b2", [fork])

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert pool["source_prs"] == []


def test_untrusted_findings_are_dropped_when_secret_set(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setenv(comment_signature.SECRET_ENV, SECRET)
    signed = comment_signature.sign_body(f"Signed finding.\n\n{FINDING_ID}", SECRET)
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("b2", [_open_pr(2)])
    gh.responses[_links_argv(2)] = _links("main")
    gh.responses[_comments_argv(2)] = _ndjson(
        [
            _comment(20, signed),
            _comment(21, f"Unsigned finding.\n\n{FINDING_ID}"),
        ]
    )

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert [c["id"] for c in pool["review_comments"]] == [20]


def test_ancestor_lookup_failure_returns_empty_pool() -> None:
    gh = FakeGh()
    gh.responses[_links_argv(3)] = subprocess.CalledProcessError(1, ["gh"])

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert pool == {"source_prs": [], "review_comments": []}


def test_failure_partway_through_the_walk_keeps_ancestors_found() -> None:
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("b2", [_open_pr(2)])
    gh.responses[_links_argv(2)] = subprocess.CalledProcessError(1, ["gh"])
    gh.responses[_comments_argv(2)] = _ndjson(
        [_comment(20, f"Null check missing.\n\n{FINDING_ID}")]
    )

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert [p["number"] for p in pool["source_prs"]] == [2]
    assert [c["id"] for c in pool["review_comments"]] == [20]


def test_merged_lookup_failure_keeps_open_parents() -> None:
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("b2", [_open_pr(2)], previous_bases=["old"])
    gh.responses[_merged_argv("old")] = subprocess.CalledProcessError(1, ["gh"])
    gh.responses[_links_argv(2)] = _links("main")
    gh.responses[_comments_argv(2)] = ""

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert [p["number"] for p in pool["source_prs"]] == [2]


def test_comment_fetch_failure_skips_only_that_ancestor() -> None:
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("b2", [_open_pr(2)])
    gh.responses[_links_argv(2)] = _links("b1", [_open_pr(1)])
    gh.responses[_links_argv(1)] = _links("main")
    gh.responses[_comments_argv(2)] = subprocess.CalledProcessError(1, ["gh"])
    gh.responses[_comments_argv(1)] = _ndjson(
        [_comment(10, f"Race on `bar`.\n\n{FINDING_ID}")]
    )

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert [p["number"] for p in pool["source_prs"]] == [1]
    assert [c["id"] for c in pool["review_comments"]] == [10]


def test_walk_stops_at_the_ancestor_cap(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(stack_comments, "MAX_STACK_ANCESTORS", 2)
    gh = FakeGh()
    gh.responses[_links_argv(4)] = _links("b3", [_open_pr(3)])
    gh.responses[_links_argv(3)] = _links("b2", [_open_pr(2)])
    gh.responses[_comments_argv(3)] = ""
    gh.responses[_comments_argv(2)] = ""

    pool = stack_comments.fetch_stack_dedup_pool("backend", 4, ["c4"], run=gh)

    assert [p["number"] for p in pool["source_prs"]] == [3, 2]
    assert _links_argv(2) not in gh.calls


def test_cycle_does_not_revisit_a_pr() -> None:
    gh = FakeGh()
    gh.responses[_links_argv(3)] = _links("b2", [_open_pr(2)])
    # A retarget loop pointing back at the reviewed PR must not recurse.
    gh.responses[_links_argv(2)] = _links("b3", [_open_pr(3)])
    gh.responses[_comments_argv(2)] = ""

    pool = stack_comments.fetch_stack_dedup_pool("backend", 3, ["c3"], run=gh)

    assert [p["number"] for p in pool["source_prs"]] == [2]


def test_pool_comment_keeps_deleted_side() -> None:
    """A stack ancestor's finding on deleted lines keeps `side` for dedup."""
    source = {"number": 7, "state": "OPEN"}
    left = {**_comment(1, "body"), "side": "LEFT"}
    right = {**_comment(2, "body"), "side": "RIGHT"}

    assert stack_comments._pool_comment(left, source)["side"] == "LEFT"
    assert "side" not in stack_comments._pool_comment(right, source)
