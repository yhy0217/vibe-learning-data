"""Tests for resolve_target_id.py."""

from __future__ import annotations

import json
from typing import Any

import pytest
import resolve_target_id


def _stdout_payload(capsys: pytest.CaptureFixture[str]) -> dict[str, Any]:
    captured = capsys.readouterr()
    return json.loads(captured.out)


# --------- pure function: PR mode ---------


def test_pr_mode_returns_pr_prefix() -> None:
    assert resolve_target_id.resolve_target_id(pr_number=519) == "pr_519"


def test_pr_mode_zero_padding_irrelevant() -> None:
    """PR numbers are integers — no zero padding, no string formatting magic."""
    assert resolve_target_id.resolve_target_id(pr_number=1) == "pr_1"
    assert resolve_target_id.resolve_target_id(pr_number=10000) == "pr_10000"


# --------- pure function: SHA mode ---------


def test_sha_mode_returns_sha_prefix_truncated_to_12() -> None:
    full = "abc123def456abcdef0123456789abcdef012345"  # 40 hex chars
    base = "0000000000000000000000000000000000000000"
    target = resolve_target_id.resolve_target_id(commit_sha=full, base_sha=base)
    assert target == "sha_abc123def456"


def test_sha_mode_accepts_exact_12_hex() -> None:
    """A 12-char SHA is the minimum width and is used as-is."""
    target = resolve_target_id.resolve_target_id(
        commit_sha="abcdef012345", base_sha="000000000000"
    )
    assert target == "sha_abcdef012345"


def test_sha_mode_uppercase_hex_accepted() -> None:
    """`int(s, 16)` accepts uppercase hex; canonicalization to lowercase
    is `checkout_sha`'s job (via `git rev-parse`), not this script's."""
    target = resolve_target_id.resolve_target_id(
        commit_sha="ABCDEF012345" + "0" * 28,
        base_sha="0" * 40,
    )
    # 12-char prefix preserved as supplied — canonicalization is upstream.
    assert target == "sha_ABCDEF012345"


# --------- pure function: error cases ---------


def test_both_unset_raises() -> None:
    with pytest.raises(resolve_target_id.TargetIdError) as exc:
        resolve_target_id.resolve_target_id()
    assert "Neither" in str(exc.value)


def test_both_set_raises() -> None:
    with pytest.raises(resolve_target_id.TargetIdError) as exc:
        resolve_target_id.resolve_target_id(
            pr_number=519,
            commit_sha="abcdef012345" + "0" * 28,
            base_sha="0" * 40,
        )
    assert "Both" in str(exc.value)


def test_pr_with_partial_sha_set_still_raises() -> None:
    """Mixing PR mode with a partial SHA pair must still trip the
    mutual-exclusion guard, not silently use one or the other."""
    with pytest.raises(resolve_target_id.TargetIdError):
        resolve_target_id.resolve_target_id(pr_number=519, commit_sha="a" * 40)
    with pytest.raises(resolve_target_id.TargetIdError):
        resolve_target_id.resolve_target_id(pr_number=519, base_sha="a" * 40)


def test_sha_mode_without_base_raises() -> None:
    with pytest.raises(resolve_target_id.TargetIdError) as exc:
        resolve_target_id.resolve_target_id(commit_sha="a" * 40)
    assert "base_sha" in str(exc.value)


def test_sha_mode_without_commit_raises() -> None:
    with pytest.raises(resolve_target_id.TargetIdError) as exc:
        resolve_target_id.resolve_target_id(base_sha="a" * 40)
    assert "commit_sha" in str(exc.value)


def test_sha_mode_non_hex_commit_raises() -> None:
    with pytest.raises(resolve_target_id.TargetIdError) as exc:
        resolve_target_id.resolve_target_id(
            commit_sha="zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz",
            base_sha="a" * 40,
        )
    assert "hex" in str(exc.value)


def test_sha_mode_non_hex_base_raises() -> None:
    with pytest.raises(resolve_target_id.TargetIdError) as exc:
        resolve_target_id.resolve_target_id(
            commit_sha="a" * 40,
            base_sha="zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz",
        )
    assert "hex" in str(exc.value)


def test_sha_mode_too_short_commit_raises() -> None:
    """Slice-1 contract: short SHAs are caller bugs. Slice 2 will route
    short SHAs through `checkout_sha`'s `git rev-parse` upstream of this
    script, so by the time we see them they are guaranteed full hex."""
    with pytest.raises(resolve_target_id.TargetIdError) as exc:
        resolve_target_id.resolve_target_id(commit_sha="abc123", base_sha="a" * 40)
    assert "12" in str(exc.value)


# --------- kind prefix uniqueness ---------


def test_kind_prefixes_disambiguate_modes() -> None:
    """`pr_<n>` and `sha_<short>` cannot collide because of the kind prefix.

    A PR number `123456789012` rendered as `pr_123456789012` is distinct
    from a SHA whose 12-char prefix happens to be `123456789012` —
    rendered as `sha_123456789012`. The prefix is the disambiguator on
    disk.
    """
    pr = resolve_target_id.resolve_target_id(pr_number=123456789012)
    sha = resolve_target_id.resolve_target_id(
        commit_sha="123456789012" + "0" * 28, base_sha="0" * 40
    )
    assert pr == "pr_123456789012"
    assert sha == "sha_123456789012"
    assert pr != sha


# --------- CLI: stdout JSON contract ---------


def test_cli_pr_mode_emits_target_id_json(
    capsys: pytest.CaptureFixture[str],
) -> None:
    code = resolve_target_id.main(["--pr-number", "519"])
    assert code == 0
    assert _stdout_payload(capsys) == {"target_id": "pr_519"}


def test_cli_sha_mode_emits_target_id_json(
    capsys: pytest.CaptureFixture[str],
) -> None:
    code = resolve_target_id.main(
        [
            "--commit-sha",
            "abc123def456" + "0" * 28,
            "--base-sha",
            "0" * 40,
        ]
    )
    assert code == 0
    assert _stdout_payload(capsys) == {"target_id": "sha_abc123def456"}


def test_cli_both_unset_exits_1(
    capsys: pytest.CaptureFixture[str], caplog: pytest.LogCaptureFixture
) -> None:
    with caplog.at_level("ERROR"):
        code = resolve_target_id.main([])
    assert code == 1
    assert any("Neither" in r.message for r in caplog.records)


def test_cli_both_set_exits_1(
    capsys: pytest.CaptureFixture[str], caplog: pytest.LogCaptureFixture
) -> None:
    with caplog.at_level("ERROR"):
        code = resolve_target_id.main(
            [
                "--pr-number",
                "519",
                "--commit-sha",
                "a" * 40,
                "--base-sha",
                "b" * 40,
            ]
        )
    assert code == 1
    assert any("Both" in r.message for r in caplog.records)


def test_cli_invalid_pr_number_exits_1(
    caplog: pytest.LogCaptureFixture,
) -> None:
    """A non-integer `--pr-number` is a normal input error, exit 1."""
    with caplog.at_level("ERROR"):
        code = resolve_target_id.main(["--pr-number", "not-an-int"])
    assert code == 1
    assert any("not a whole number" in r.message for r in caplog.records)


def test_cli_non_whole_float_pr_number_exits_1(
    caplog: pytest.LogCaptureFixture,
) -> None:
    """A fractional `--pr-number` (`30561.5`) is rejected — not a PR number."""
    with caplog.at_level("ERROR"):
        code = resolve_target_id.main(["--pr-number", "30561.5"])
    assert code == 1
    assert any("not a whole number" in r.message for r in caplog.records)


def test_cli_whole_number_float_pr_number_accepted(
    capsys: pytest.CaptureFixture[str],
) -> None:
    """The agent runtime renders the `type: number` pr_number input as a
    whole-number float string (`"30561.0"`); it must resolve to `pr_30561`."""
    code = resolve_target_id.main(["--pr-number", "30561.0"])
    assert code == 0
    assert json.loads(capsys.readouterr().out) == {"target_id": "pr_30561"}


def test_cli_empty_strings_treated_as_unset(
    caplog: pytest.LogCaptureFixture,
) -> None:
    """The orchestrator's Jinja template passes empty strings for fields
    that aren't supplied (e.g. PR mode passes `commit_sha=""`). The CLI
    must normalize empty/whitespace strings to `None` so the resolver
    sees only the supplied path."""
    code = resolve_target_id.main(
        [
            "--pr-number",
            "519",
            "--commit-sha",
            "",
            "--base-sha",
            "   ",
        ]
    )
    assert code == 0


def test_cli_all_empty_strings_exits_1(caplog: pytest.LogCaptureFixture) -> None:
    """All-empty input is the same as "neither supplied" — input error."""
    with caplog.at_level("ERROR"):
        code = resolve_target_id.main(
            [
                "--pr-number",
                "",
                "--commit-sha",
                "",
                "--base-sha",
                "",
            ]
        )
    assert code == 1
    assert any("Neither" in r.message for r in caplog.records)
