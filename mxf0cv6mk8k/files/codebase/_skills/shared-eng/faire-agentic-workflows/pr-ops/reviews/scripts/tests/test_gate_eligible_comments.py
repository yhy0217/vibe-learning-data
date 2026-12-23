"""Tests for gate_eligible_comments.py (CREV-133)."""

from __future__ import annotations

import comment_signature
import gate_eligible_comments as gec


def test_pr_author_thumbs_down_ignores_bots() -> None:
    groups = [
        {
            "content": "THUMBS_DOWN",
            "reactors": {
                "nodes": [
                    {"login": "faire-review[bot]"},
                    {"login": "chatgpt-codex-connector[bot]"},
                ]
            },
        }
    ]
    assert gec.pr_author_has_thumbs_down(groups, pr_author="blairmcalpine") is False


def test_pr_author_thumbs_down_honors_author_only() -> None:
    groups = [
        {
            "content": "THUMBS_DOWN",
            "reactors": {
                "nodes": [
                    {"login": "faire-review[bot]"},
                    {"login": "blairmcalpine"},
                ]
            },
        }
    ]
    assert gec.pr_author_has_thumbs_down(groups, pr_author="blairmcalpine") is True
    assert gec.pr_author_has_thumbs_down(groups, pr_author="someone-else") is False


def test_unresolved_gate_payload_drops_resolved_keeps_open() -> None:
    payload = {
        "review_comments": [
            {"id": 1, "is_resolved": True, "author_thumbs_down": False},
            {"id": 2, "is_resolved": False, "author_thumbs_down": True},
            {"id": 3, "is_resolved": False, "author_thumbs_down": False},
        ],
        "issue_comments": [{"id": 9, "body": "note"}],
    }
    gate = gec.unresolved_gate_payload(payload)
    assert [c["id"] for c in gate["review_comments"]] == [3]
    assert gate["issue_comments"] == [
        {"id": 9, "body": "note", "blocking_eligible": True}
    ]


def test_drop_ineligible_unresolved_filters_resolved_review_entries() -> None:
    unresolved = [
        {"comment_id": 1, "comment_type": "review", "reason": "resolved"},
        {"comment_id": 2, "comment_type": "review", "reason": "open"},
        {"comment_id": 3, "comment_type": "issue", "reason": "issue note"},
    ]
    pr_comments = {
        "review_comments": [
            {"id": 1, "is_resolved": True, "author_thumbs_down": False},
            {"id": 2, "is_resolved": False, "author_thumbs_down": False},
        ],
        "issue_comments": [],
    }
    kept = gec.drop_ineligible_unresolved(unresolved, pr_comments)
    assert [c["comment_id"] for c in kept] == [2, 3]


def test_normalize_comment_id_accepts_int_str_and_whole_float() -> None:
    assert gec._normalize_comment_id(74802) == 74802
    assert gec._normalize_comment_id("74802") == 74802
    assert gec._normalize_comment_id(" 74802 ") == 74802
    assert gec._normalize_comment_id(74802.0) == 74802
    assert gec._normalize_comment_id("74802.0") == 74802
    assert gec._normalize_comment_id(True) is None
    assert gec._normalize_comment_id("not-an-id") is None
    assert gec._normalize_comment_id(None) is None
    assert gec._normalize_comment_id("") is None


def test_drop_ineligible_unresolved_normalizes_int_string_id_mismatch() -> None:
    """CREV-133: LLM may emit string comment_id while GraphQL id is int.

    Without normalization, the lookup fails open and a resolved Codex thread
    keeps blocking approval.
    """
    unresolved = [
        {
            "comment_id": "3589952287",
            "comment_type": "review",
            "reason": "LLM still thinks this is open",
        },
        {
            "comment_id": 20,
            "comment_type": "review",
            "reason": "genuinely open",
        },
    ]
    pr_comments = {
        "review_comments": [
            {
                "id": 3589952287,
                "is_resolved": True,
                "author_thumbs_down": True,
            },
            {
                "id": "20",
                "is_resolved": False,
                "author_thumbs_down": False,
            },
        ],
        "issue_comments": [],
    }
    kept = gec.drop_ineligible_unresolved(unresolved, pr_comments)
    assert [c["comment_id"] for c in kept] == [20]


def test_unresolved_gate_payload_flags_pr_author_comments_non_blocking() -> None:
    """CREV-377: author comments stay readable but can never block approval."""
    payload = {
        "review_comments": [
            {"id": 1, "author": "quinnbudan", "in_reply_to_id": None},
            {"id": 2, "author": "quinnbudan", "in_reply_to_id": 3},
            {"id": 3, "author": "carol", "in_reply_to_id": None},
        ],
        "issue_comments": [
            {"id": 9, "author": "quinnbudan", "body": "still need to clean this up"},
            {"id": 10, "author": "QuinnBudan", "body": "case-insensitive login"},
            {"id": 11, "author": "carol", "body": "please add a null check"},
        ],
    }
    gate = gec.unresolved_gate_payload(payload, pr_author="quinnbudan")

    # Nothing is removed: the author's "done" is how a reviewer's concern
    # closes, and for top-level issue comments it is the only linkage there is.
    assert {c["id"]: c["blocking_eligible"] for c in gate["review_comments"]} == {
        1: False,
        2: False,
        3: True,
    }
    assert {c["id"]: c["blocking_eligible"] for c in gate["issue_comments"]} == {
        9: False,
        10: False,
        11: True,
    }


def test_unresolved_gate_payload_without_pr_author_flags_everything_blocking() -> None:
    payload = {
        "review_comments": [{"id": 1, "author": "quinnbudan", "in_reply_to_id": None}],
        "issue_comments": [{"id": 9, "author": "quinnbudan", "body": "note"}],
    }
    gate = gec.unresolved_gate_payload(payload)
    assert all(c["blocking_eligible"] for c in gate["review_comments"])
    assert all(c["blocking_eligible"] for c in gate["issue_comments"])


def test_unresolved_gate_payload_does_not_mutate_input() -> None:
    """The annotation must not leak into the arrays other consumers read."""
    comment = {"id": 1, "author": "quinnbudan", "in_reply_to_id": None}
    payload = {"review_comments": [comment], "issue_comments": []}
    gec.unresolved_gate_payload(payload, pr_author="quinnbudan")
    assert "blocking_eligible" not in comment


def test_dedup_pool_excludes_pr_author_comments() -> None:
    """CREV-377: an author comment must not suppress a current-run finding.

    If it did, the finding would be dropped as a duplicate while the author
    comment itself can never block — the defect would silently auto-approve.
    """
    payload = {
        "review_comments": [
            {"id": 1, "author": "quinnbudan", "body": "this will NPE when empty"},
            {"id": 2, "author": "carol", "body": "reviewer concern"},
            # Resolved / outdated comments stay: dedup weighs those deliberately.
            {"id": 3, "author": "carol", "is_resolved": True, "outdated": True},
        ],
        "issue_comments": [
            {"id": 9, "author": "quinnbudan", "body": "author narration"},
            {"id": 10, "author": "carol", "body": "reviewer note"},
        ],
    }
    pool = gec.dedup_pool_payload(payload, pr_author="quinnbudan")
    assert [c["id"] for c in pool["review_comments"]] == [2, 3]
    assert [c["id"] for c in pool["issue_comments"]] == [10]


def test_dedup_pool_without_pr_author_keeps_everything() -> None:
    payload = {
        "review_comments": [{"id": 1, "author": "quinnbudan"}],
        "issue_comments": [{"id": 9, "author": "quinnbudan"}],
    }
    pool = gec.dedup_pool_payload(payload)
    assert [c["id"] for c in pool["review_comments"]] == [1]
    assert [c["id"] for c in pool["issue_comments"]] == [9]


def test_drop_ineligible_unresolved_filters_all_pr_author_entries() -> None:
    """CREV-377 defense in depth: the LLM may list a context-only comment."""
    unresolved = [
        {"comment_id": 1, "comment_type": "review", "reason": "author self-note"},
        {"comment_id": 2, "comment_type": "review", "reason": "author reply"},
        {"comment_id": 3, "comment_type": "review", "reason": "reviewer concern"},
        {
            "comment_id": 4,
            "comment_type": "review",
            "author": "quinnbudan",
            "reason": "id matches nothing staged",
        },
    ]
    pr_comments = {
        "review_comments": [
            {"id": 1, "author": "quinnbudan", "in_reply_to_id": None},
            {"id": 2, "author": "quinnbudan", "in_reply_to_id": 3},
            {"id": 3, "author": "carol", "in_reply_to_id": None},
        ],
        "issue_comments": [],
    }
    kept = gec.drop_ineligible_unresolved(
        unresolved, pr_comments, pr_author="quinnbudan"
    )
    # 4 survives: its id matches nothing staged, and the entry's own `author`
    # is LLM-written, so it cannot be trusted to disqualify a concern.
    assert [c["comment_id"] for c in kept] == [3, 4]


def test_drop_ineligible_unresolved_filters_pr_author_issue_entries() -> None:
    """CREV-377 defense in depth: a stale LLM judgment on an author comment."""
    unresolved = [
        {"comment_id": 9, "comment_type": "issue", "reason": "author note"},
        {"comment_id": 11, "comment_type": "issue", "reason": "reviewer concern"},
    ]
    pr_comments = {
        "review_comments": [],
        "issue_comments": [
            {"id": 9, "author": "quinnbudan"},
            {"id": 11, "author": "carol"},
        ],
    }
    kept = gec.drop_ineligible_unresolved(
        unresolved, pr_comments, pr_author="quinnbudan"
    )
    assert [c["comment_id"] for c in kept] == [11]


def test_drop_ineligible_unresolved_ignores_llm_written_author() -> None:
    """An unmatchable entry keeps blocking, whatever `author` it claims.

    The entry is LLM-written: trusting its `author` would let a hallucinated
    author/comment_id pair discard a real reviewer concern and auto-approve.
    A wrongly-withheld approval is the safe direction here.
    """
    unresolved = [
        {
            "comment_id": 999,
            "comment_type": "issue",
            "author": "quinnbudan",
            "reason": "claims to be the author, matches nothing staged",
        },
        {
            "comment_id": 998,
            "comment_type": "issue",
            "author": "carol",
            "reason": "reviewer concern",
        },
    ]
    kept = gec.drop_ineligible_unresolved(
        unresolved,
        {"review_comments": [], "issue_comments": []},
        pr_author="quinnbudan",
    )
    assert [c["comment_id"] for c in kept] == [999, 998]


def test_dedup_pool_drops_untrusted_faire_review_comments_when_secret_set(
    monkeypatch,
) -> None:
    """CREV-223: an unsigned/tampered Faire Review finding must not suppress
    a current-run duplicate (that would help the PR get approved)."""
    monkeypatch.setenv(comment_signature.SECRET_ENV, "test-hmac-secret")
    signed = comment_signature.sign_body(
        "NPE when the list is empty", "test-hmac-secret"
    )
    tampered = signed.replace("NPE", "LGTM")
    payload = {
        "review_comments": [
            {"id": 1, "author": "faire-review[bot]", "body": tampered},
            {"id": 2, "author": "faire-review[bot]", "body": signed},
            {"id": 3, "author": "carol", "body": "human reviewer concern"},
        ],
        "issue_comments": [],
    }
    pool = gec.dedup_pool_payload(payload)
    assert [c["id"] for c in pool["review_comments"]] == [2, 3]


def test_dedup_pool_keeps_unsigned_faire_review_without_secret() -> None:
    payload = {
        "review_comments": [
            {"id": 1, "author": "faire-review[bot]", "body": "unsigned finding"},
        ],
        "issue_comments": [],
    }
    pool = gec.dedup_pool_payload(payload)
    assert [c["id"] for c in pool["review_comments"]] == [1]


def test_merge_untrusted_findings_force_blocks_when_secret_set(monkeypatch) -> None:
    monkeypatch.setenv(comment_signature.SECRET_ENV, "test-hmac-secret")
    signed = comment_signature.sign_body("real finding", "test-hmac-secret")
    unsigned = "unsigned finding body"
    pr_comments = {
        "review_comments": [
            {
                "id": 1,
                "author": "faire-review[bot]",
                "body": unsigned,
                "is_resolved": False,
                "author_thumbs_down": False,
                "url": "https://example.com/1",
                "path": "src/a.py",
                "line": 10,
            },
            {
                "id": 2,
                "author": "faire-review[bot]",
                "body": signed,
                "is_resolved": False,
                "author_thumbs_down": False,
            },
            {
                "id": 3,
                "author": "faire-review[bot]",
                "body": unsigned,
                "is_resolved": True,
                "author_thumbs_down": False,
            },
        ],
        "issue_comments": [],
    }
    merged = gec.merge_untrusted_faire_review_findings([], pr_comments)
    assert [c["comment_id"] for c in merged] == [1]
    assert merged[0]["reason"] == gec.UNTRUSTED_FINDING_REASON


def test_merge_untrusted_findings_does_not_duplicate_existing() -> None:
    pr_comments = {
        "review_comments": [
            {
                "id": 1,
                "author": "faire-review[bot]",
                "body": "unsigned",
                "is_resolved": False,
                "author_thumbs_down": False,
            }
        ],
        "issue_comments": [],
    }
    existing = [{"comment_id": 1, "comment_type": "review", "reason": "llm"}]
    # Secret unset → is_trusted_body True → nothing forced.
    merged = gec.merge_untrusted_faire_review_findings(existing, pr_comments)
    assert merged == existing


def test_is_faire_review_login_accepts_graphql_and_rest_forms() -> None:
    """GraphQL review threads use the bare slug; REST uses `[bot]`."""
    assert gec.is_faire_review_login("faire-review[bot]") is True
    assert gec.is_faire_review_login("Faire-Review[bot]") is True
    assert gec.is_faire_review_login("faire-review") is True
    assert gec.is_faire_review_login("Faire-Review") is True
    assert gec.is_faire_review_login("cursor[bot]") is False
    assert gec.is_faire_review_login("faire-review-bot") is False
    assert gec.is_faire_review_login(None) is False


def test_dedup_and_merge_hmac_gate_bare_graphql_login(monkeypatch) -> None:
    """Unsigned GraphQL `faire-review` authors must not skip HMAC gating."""
    monkeypatch.setenv(comment_signature.SECRET_ENV, "test-hmac-secret")
    unsigned = "unsigned finding body"
    payload = {
        "review_comments": [
            {
                "id": 1,
                "author": "faire-review",
                "body": unsigned,
                "is_resolved": False,
                "author_thumbs_down": False,
                "url": "https://example.com/1",
                "path": "src/a.py",
                "line": 10,
            }
        ],
        "issue_comments": [],
    }
    pool = gec.dedup_pool_payload(payload)
    assert pool["review_comments"] == []
    merged = gec.merge_untrusted_faire_review_findings([], payload)
    assert [c["comment_id"] for c in merged] == [1]


def test_process_bot_issue_comments_are_not_blocking_eligible() -> None:
    """Faire/backend#323281: a Buildkite SOX notice is a process notice.

    Decided from the author alone, so the body text is irrelevant.
    """
    payload = {
        "review_comments": [],
        "issue_comments": [
            {
                "id": 1,
                "author": "faire-buildkite-pipelines[bot]",
                "author_is_bot": True,
                "body": "reworded: approvals were reset, please re-review",
            },
            {"id": 2, "author": "chatgpt-codex-connector[bot]", "author_is_bot": True},
            {"id": 3, "author": "faire-review[bot]", "author_is_bot": True},
            {"id": 4, "author": "copilot-pull-request-reviewer[bot]"},
            {"id": 5, "author": "carol", "author_is_bot": False},
            {"id": 6, "author": "some-new-automation[bot]"},
        ],
    }
    gate = gec.unresolved_gate_payload(payload, pr_author="quinnbudan")
    assert {c["id"]: c["blocking_eligible"] for c in gate["issue_comments"]} == {
        1: False,
        2: True,
        3: True,
        4: True,
        5: True,
        6: False,
    }


def test_process_bot_review_comments_stay_blocking_eligible() -> None:
    comment = {"id": 1, "author": "faire-buildkite-pipelines[bot]"}
    assert gec.is_blocking_eligible(comment, pr_author="quinnbudan") is True


def test_drop_ineligible_unresolved_filters_process_bot_issue_entries() -> None:
    unresolved = [
        {"comment_id": 1, "comment_type": "issue", "reason": "SOX re-review"},
        {"comment_id": 2, "comment_type": "issue", "reason": "codex concern"},
    ]
    pr_comments = {
        "review_comments": [],
        "issue_comments": [
            {
                "id": 1,
                "author": "faire-buildkite-pipelines[bot]",
                "author_is_bot": True,
            },
            {"id": 2, "author": "chatgpt-codex-connector[bot]", "author_is_bot": True},
        ],
    }
    kept = gec.drop_ineligible_unresolved(unresolved, pr_comments, pr_author="q")
    assert [c["comment_id"] for c in kept] == [2]


def test_unresolved_gate_payload_logs_non_blocking_bots(caplog) -> None:
    payload = {
        "review_comments": [],
        "issue_comments": [
            {"id": 1, "author": "some-new-reviewer[bot]", "author_is_bot": True},
            {"id": 2, "author": "carol", "author_is_bot": False},
        ],
    }
    with caplog.at_level("WARNING"):
        gec.unresolved_gate_payload(payload)
    assert any("some-new-reviewer[bot]" in r.getMessage() for r in caplog.records)
