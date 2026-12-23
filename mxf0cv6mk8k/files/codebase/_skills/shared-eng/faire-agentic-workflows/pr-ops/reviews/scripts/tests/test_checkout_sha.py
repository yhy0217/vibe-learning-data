"""Tests for checkout_sha.py."""

from __future__ import annotations

import json

import checkout_sha
import pytest

_HEAD = "abc123def456abcdef0123456789abcdef012345"  # 40 hex
_BASE = "0123456789ab0123456789abcdef0123456789ab"  # 40 hex
_HEAD_SHORT = "abc123def456"
_BASE_SHORT = "0123456789ab"


def _cat_file(ref: str) -> tuple[str, ...]:
    return ("git", "cat-file", "-e", f"{ref}^{{commit}}")


def _seed_local(
    responses, *, commit: bool, base: bool, head=_HEAD_SHORT, b=_BASE_SHORT
):
    """Seed the local-existence checks. Return code 0 means the commit is in
    the local object store; 128 is what `git cat-file -e` returns when not."""
    responses[_cat_file(head)] = (0 if commit else 128, "", "")
    responses[_cat_file(b)] = (0 if base else 128, "", "")


def _seed_happy(responses) -> None:
    """Seed the success-path subprocess responses for both short-input
    invocations and full-hex idempotent re-resolution."""
    # Step 1: neither commit is local, so fetch (uses input as-supplied)
    _seed_local(responses, commit=False, base=False)
    responses[("git", "fetch", "--quiet", "origin", _HEAD_SHORT, _BASE_SHORT)] = (
        0,
        "",
        "",
    )
    # Step 2: canonicalize both inputs to full hex
    responses[("git", "rev-parse", _HEAD_SHORT)] = (0, _HEAD + "\n", "")
    responses[("git", "rev-parse", _BASE_SHORT)] = (0, _BASE + "\n", "")
    # Step 3: ancestor check (returncode 0 → ancestor)
    responses[("git", "merge-base", "--is-ancestor", _BASE, _HEAD)] = (0, "", "")
    # Step 4: detached checkout
    responses[("git", "checkout", "--quiet", "--detach", _HEAD)] = (0, "", "")
    # Step 5: verify HEAD
    responses[("git", "rev-parse", "HEAD")] = (0, _HEAD + "\n", "")


def test_happy_path(fake_subprocess_run, capsys):
    responses, calls = fake_subprocess_run
    _seed_happy(responses)

    code = checkout_sha.main(["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT])

    assert code == 0
    # Fetch happens first, with both objects in one command.
    assert ("git", "fetch", "--quiet", "origin", _HEAD_SHORT, _BASE_SHORT) in calls
    # Ancestor check runs against canonicalized full-hex SHAs.
    assert ("git", "merge-base", "--is-ancestor", _BASE, _HEAD) in calls
    # Detached checkout uses the canonicalized commit SHA.
    assert ("git", "checkout", "--quiet", "--detach", _HEAD) in calls

    # Stdout surfaces the canonicalized SHAs for downstream stages.
    captured = capsys.readouterr()
    assert json.loads(captured.out) == {"commit_sha": _HEAD, "base_sha": _BASE}


def test_short_sha_canonicalized_before_use(fake_subprocess_run):
    """`fetch` uses the supplied (possibly short) SHA, but every later
    step uses the canonicalized full hex. This is the seam slice 1's
    `resolve_target_id` expects: by the time downstream stages see the
    SHAs they are already full-width."""
    responses, calls = fake_subprocess_run
    _seed_happy(responses)

    code = checkout_sha.main(["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT])

    assert code == 0
    # Ancestor check sees full hex, not the short input.
    assert ("git", "merge-base", "--is-ancestor", _BASE, _HEAD) in calls
    # Detached checkout sees full hex, not the short input.
    assert ("git", "checkout", "--quiet", "--detach", _HEAD) in calls


def test_fetch_failure(fake_subprocess_run, caplog):
    """Unreachable SHA → fetch fails → exit 1 with stderr surfaced."""
    responses, _ = fake_subprocess_run
    _seed_local(responses, commit=False, base=False)
    responses[("git", "fetch", "--quiet", "origin", _HEAD_SHORT, _BASE_SHORT)] = (
        1,
        "",
        "fatal: couldn't find remote ref",
    )

    with caplog.at_level("ERROR"):
        code = checkout_sha.main(
            ["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT]
        )

    assert code == 1
    assert any("couldn't find remote ref" in r.message for r in caplog.records)


def test_non_ancestor_base_exits_1_naming_both_shas(fake_subprocess_run, caplog):
    """A non-ancestor base (reversed inputs, unrelated histories) MUST
    exit 1 with both SHAs named — caught upstream of any model call."""
    responses, _ = fake_subprocess_run
    _seed_local(responses, commit=False, base=False)
    responses[("git", "fetch", "--quiet", "origin", _HEAD_SHORT, _BASE_SHORT)] = (
        0,
        "",
        "",
    )
    responses[("git", "rev-parse", _HEAD_SHORT)] = (0, _HEAD + "\n", "")
    responses[("git", "rev-parse", _BASE_SHORT)] = (0, _BASE + "\n", "")
    # `--is-ancestor` returns exit 1 when base is NOT an ancestor of head.
    responses[("git", "merge-base", "--is-ancestor", _BASE, _HEAD)] = (1, "", "")

    with caplog.at_level("ERROR"):
        code = checkout_sha.main(
            ["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT]
        )

    assert code == 1
    msgs = " ".join(r.message for r in caplog.records)
    assert _HEAD in msgs
    assert _BASE in msgs
    assert "ancestor" in msgs.lower()


def test_head_mismatch_after_checkout(fake_subprocess_run, caplog):
    """If `git checkout --detach` reports success but HEAD doesn't match
    the canonicalized commit SHA, raise with expected/actual."""
    other_sha = "ffffffffffffffffffffffffffffffffffffffff"
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    # Override the verify-HEAD response with a different SHA than was checked out.
    responses[("git", "rev-parse", "HEAD")] = (0, other_sha + "\n", "")

    with caplog.at_level("ERROR"):
        code = checkout_sha.main(
            ["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT]
        )

    assert code == 1
    msgs = " ".join(r.message for r in caplog.records)
    assert other_sha in msgs
    assert _HEAD in msgs


def test_checkout_failure_surfaced(fake_subprocess_run, caplog):
    """If `git checkout --detach` itself fails, surface the stderr."""
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    responses[("git", "checkout", "--quiet", "--detach", _HEAD)] = (
        1,
        "",
        "error: pathspec did not match any file(s) known to git",
    )

    with caplog.at_level("ERROR"):
        code = checkout_sha.main(
            ["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT]
        )

    assert code == 1
    assert any("pathspec did not match" in r.message for r in caplog.records)


def test_full_hex_input_idempotent(fake_subprocess_run, capsys):
    """Full-hex input is canonicalized to the same value (no-op)."""
    responses, _ = fake_subprocess_run
    _seed_local(responses, commit=False, base=False, head=_HEAD, b=_BASE)
    responses[("git", "fetch", "--quiet", "origin", _HEAD, _BASE)] = (0, "", "")
    responses[("git", "rev-parse", _HEAD)] = (0, _HEAD + "\n", "")
    responses[("git", "rev-parse", _BASE)] = (0, _BASE + "\n", "")
    responses[("git", "merge-base", "--is-ancestor", _BASE, _HEAD)] = (0, "", "")
    responses[("git", "checkout", "--quiet", "--detach", _HEAD)] = (0, "", "")
    responses[("git", "rev-parse", "HEAD")] = (0, _HEAD + "\n", "")

    code = checkout_sha.main(["--commit-sha", _HEAD, "--base-sha", _BASE])
    assert code == 0
    assert json.loads(capsys.readouterr().out) == {
        "commit_sha": _HEAD,
        "base_sha": _BASE,
    }


def _seed_after_fetch(responses) -> None:
    """Seed steps 2-5 (canonicalize, ancestor check, checkout, verify)."""
    responses[("git", "rev-parse", _HEAD_SHORT)] = (0, _HEAD + "\n", "")
    responses[("git", "rev-parse", _BASE_SHORT)] = (0, _BASE + "\n", "")
    responses[("git", "merge-base", "--is-ancestor", _BASE, _HEAD)] = (0, "", "")
    responses[("git", "checkout", "--quiet", "--detach", _HEAD)] = (0, "", "")
    responses[("git", "rev-parse", "HEAD")] = (0, _HEAD + "\n", "")


def test_both_commits_local_skips_fetch(fake_subprocess_run, capsys, caplog):
    """Local-only commits (a snapshot commit that was never pushed) cannot be
    fetched. When both exist locally, skip the fetch and log one record that
    names both SHAs."""
    responses, calls = fake_subprocess_run
    _seed_local(responses, commit=True, base=True)
    _seed_after_fetch(responses)

    with caplog.at_level("INFO"):
        code = checkout_sha.main(
            ["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT]
        )

    assert code == 0
    assert not any(c[:2] == ("git", "fetch") for c in calls)
    assert _cat_file(_HEAD_SHORT) in calls
    assert _cat_file(_BASE_SHORT) in calls
    skipped = [r for r in caplog.records if "Skipped git fetch" in r.getMessage()]
    assert len(skipped) == 1
    assert _HEAD_SHORT in skipped[0].getMessage()
    assert _BASE_SHORT in skipped[0].getMessage()
    assert json.loads(capsys.readouterr().out) == {
        "commit_sha": _HEAD,
        "base_sha": _BASE,
    }


@pytest.mark.parametrize(
    ("commit_local", "base_local"),
    [(True, False), (False, True)],
    ids=["base-missing", "commit-missing"],
)
def test_one_commit_missing_fetches(
    fake_subprocess_run, caplog, commit_local, base_local
):
    """If either commit is missing locally, fetch both as before."""
    responses, calls = fake_subprocess_run
    _seed_local(responses, commit=commit_local, base=base_local)
    responses[("git", "fetch", "--quiet", "origin", _HEAD_SHORT, _BASE_SHORT)] = (
        0,
        "",
        "",
    )
    _seed_after_fetch(responses)

    with caplog.at_level("INFO"):
        code = checkout_sha.main(
            ["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT]
        )

    assert code == 0
    assert ("git", "fetch", "--quiet", "origin", _HEAD_SHORT, _BASE_SHORT) in calls
    assert not any("Skipped git fetch" in r.getMessage() for r in caplog.records)


def test_one_commit_missing_fetch_failure(fake_subprocess_run, caplog):
    """If a commit is missing locally and the fetch fails, the error is the
    same as before this change: exit 1 with the fetch stderr surfaced, and no
    later git step runs."""
    responses, calls = fake_subprocess_run
    _seed_local(responses, commit=True, base=False)
    responses[("git", "fetch", "--quiet", "origin", _HEAD_SHORT, _BASE_SHORT)] = (
        1,
        "",
        "fatal: couldn't find remote ref",
    )

    with caplog.at_level("ERROR"):
        code = checkout_sha.main(
            ["--commit-sha", _HEAD_SHORT, "--base-sha", _BASE_SHORT]
        )

    assert code == 1
    assert any("couldn't find remote ref" in r.message for r in caplog.records)
    assert any("git fetch --quiet origin" in r.message for r in caplog.records)
    assert calls[-1][:2] == ("git", "fetch")


def test_cli_requires_both_shas() -> None:
    """argparse rejects missing required args with exit 2."""
    with pytest.raises(SystemExit) as exc:
        checkout_sha.main(["--commit-sha", _HEAD])
    assert exc.value.code == 2
    with pytest.raises(SystemExit) as exc:
        checkout_sha.main(["--base-sha", _BASE])
    assert exc.value.code == 2
