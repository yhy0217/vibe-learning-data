"""Tests for impact_bot_comments.py."""

from __future__ import annotations

import impact_bot_comments as ibc

_CLCI_BODY = """<clci>

## :information_source: Codeless Tests

<details><summary><b>Changing 1 tables</b></summary>

* `dynamo.brand_catnav_node_image_staging`

</details>

---

<details><summary>:information_source: Table schema design does not follow best practices</summary>

* **`dynamo.brand_catnav_node_image_staging`**:
    * Should have a primary key column with one of the following names: {'UID', 'ENTITY_ID', 'ID', 'UUID'}

</details>
"""


def test_is_bot_author_accepts_bot_logins() -> None:
    assert ibc.is_bot_author("github-actions[bot]") is True
    assert ibc.is_bot_author("faire-review[bot]") is True
    assert ibc.is_bot_author("dependabot[bot]") is True


def test_is_bot_author_rejects_humans() -> None:
    assert ibc.is_bot_author("carol") is False
    assert ibc.is_bot_author("") is False
    assert ibc.is_bot_author(None) is False


def test_is_codeless_impact_comment_detects_clci_marker() -> None:
    assert ibc.is_codeless_impact_comment(_CLCI_BODY) is True
    assert ibc.is_codeless_impact_comment("## Codeless Tests\nChanging tables") is True


def test_is_codeless_impact_comment_rejects_unrelated_bodies() -> None:
    assert ibc.is_codeless_impact_comment("Please fix the null check.") is False
    assert ibc.is_codeless_impact_comment(None) is False
    assert ibc.is_codeless_impact_comment("") is False


def test_is_impact_only_bot_issue_comment_positive() -> None:
    assert (
        ibc.is_impact_only_bot_issue_comment("github-actions[bot]", _CLCI_BODY) is True
    )


def test_is_impact_only_bot_issue_comment_rejects_human_with_clci_body() -> None:
    assert ibc.is_impact_only_bot_issue_comment("carol", _CLCI_BODY) is False


def test_is_impact_only_bot_issue_comment_rejects_bot_without_clci_marker() -> None:
    assert (
        ibc.is_impact_only_bot_issue_comment(
            "github-actions[bot]",
            "CI failed: please fix the unit tests before merge.",
        )
        is False
    )


def test_is_impact_only_bot_issue_comment_rejects_faire_review_summary() -> None:
    body = (
        "**Findings:** 🔴 0 · 🟡 0\n\n"
        "[//]: # (faire-review-summary-skill-id: data-pr-review-peer)\n"
    )
    assert ibc.is_impact_only_bot_issue_comment("faire-review[bot]", body) is False
