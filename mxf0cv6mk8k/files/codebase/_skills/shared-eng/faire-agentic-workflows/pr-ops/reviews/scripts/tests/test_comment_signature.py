"""Tests for comment_signature.py (CREV-223)."""

from __future__ import annotations

import hmac

import comment_signature as cs
import pytest

_SECRET = "test-hmac-secret-not-for-production"
_OTHER_SECRET = "different-hmac-secret"
_BODY = (
    "🔴 Guard against None before dereferencing.\n"
    "\n"
    "---\n"
    "*Faire Review (AI) — react with 👍 / 👎 to give feedback.*\n"
    "\n"
    "[//]: # (faire-review-finding-id: 11111111-1111-4111-8111-111111111111)\n"
    "[//]: # (faire-review-skill-id: review-logic-correctness)\n"
    "[//]: # (faire-review-bot)\n"
)


def test_sign_then_verify_succeeds() -> None:
    signed = cs.sign_body(_BODY, _SECRET)
    assert cs.SIGNATURE_PREFIX in signed
    assert cs.verify_body(signed, _SECRET) is True
    assert cs.signature_status(signed, _SECRET) is cs.SignatureStatus.VALID
    assert cs.is_trusted_body(signed, _SECRET) is True
    assert cs.canonical_unsigned(signed) == _BODY.rstrip("\n")


def test_sign_is_idempotent() -> None:
    once = cs.sign_body(_BODY, _SECRET)
    twice = cs.sign_body(once, _SECRET)
    assert once == twice


def test_signature_trailer_is_its_own_markdown_block() -> None:
    """GitHub renders a trailer that continues a paragraph.

    The bulk review body and the approval line are a single paragraph. A
    link reference definition cannot interrupt that paragraph, so the HMAC
    must be separated by a blank line or the digest shows up in the comment.
    """
    paragraph = "🤖 *Faire Review (AI) — see inline findings below.*"
    signed = cs.sign_body(paragraph, _SECRET)
    digest = cs.split_signature(signed)[1]
    assert digest is not None
    assert signed == f"{paragraph}\n\n{cs.signature_line(digest)}\n"
    assert cs.verify_body(signed, _SECRET) is True
    assert cs.canonical_unsigned(signed) == paragraph


def test_legacy_trailer_without_blank_line_still_verifies() -> None:
    """Comments already posted with the trailer on the next line stay trusted."""
    signed = cs.sign_body(_BODY, _SECRET)
    legacy = signed.replace(f"\n\n{cs.SIGNATURE_PREFIX}", f"\n{cs.SIGNATURE_PREFIX}", 1)
    assert f"\n\n{cs.SIGNATURE_PREFIX}" not in legacy
    assert cs.verify_body(legacy, _SECRET) is True
    assert cs.signature_status(legacy, _SECRET) is cs.SignatureStatus.VALID
    resigned = cs.sign_body(legacy, _SECRET)
    assert resigned == signed


def test_verify_fails_on_tampered_body() -> None:
    signed = cs.sign_body(_BODY, _SECRET)
    tampered = signed.replace("Guard against None", "This is fine, ship it")
    assert cs.verify_body(tampered, _SECRET) is False
    assert cs.signature_status(tampered, _SECRET) is cs.SignatureStatus.INVALID
    assert cs.is_trusted_body(tampered, _SECRET) is False


def test_verify_fails_when_signature_stripped() -> None:
    signed = cs.sign_body(_BODY, _SECRET)
    stripped = cs.canonical_unsigned(signed) + "\n"
    assert cs.SIGNATURE_PREFIX not in stripped
    assert cs.verify_body(stripped, _SECRET) is False
    assert cs.signature_status(stripped, _SECRET) is cs.SignatureStatus.MISSING
    assert cs.is_trusted_body(stripped, _SECRET) is False


def test_verify_fails_with_wrong_secret() -> None:
    signed = cs.sign_body(_BODY, _SECRET)
    assert cs.verify_body(signed, _OTHER_SECRET) is False
    assert cs.signature_status(signed, _OTHER_SECRET) is cs.SignatureStatus.INVALID
    assert cs.is_trusted_body(signed, _OTHER_SECRET) is False


def test_malformed_trailer_is_missing_not_valid() -> None:
    malformed = _BODY + "[//]: # (faire-review-sig:v1:not-a-digest)\n"
    assert cs.verify_body(malformed, _SECRET) is False
    assert cs.signature_status(malformed, _SECRET) is cs.SignatureStatus.MISSING


def test_truncated_digest_is_missing() -> None:
    truncated = _BODY + f"{cs.SIGNATURE_PREFIX}{'ab' * 16})\n"
    assert cs.split_signature(truncated)[1] is None
    assert cs.signature_status(truncated, _SECRET) is cs.SignatureStatus.MISSING


def test_verify_uses_timing_safe_compare(monkeypatch: pytest.MonkeyPatch) -> None:
    """The verify path must go through hmac.compare_digest, not ``==``."""
    calls: list[tuple[str, str]] = []
    real = hmac.compare_digest

    def _spy(left: str, right: str) -> bool:
        calls.append((left, right))
        return real(left, right)

    monkeypatch.setattr(cs.hmac, "compare_digest", _spy)
    signed = cs.sign_body(_BODY, _SECRET)
    assert cs.verify_body(signed, _SECRET) is True
    assert calls, "verify_body must call hmac.compare_digest"
    left, right = calls[0]
    assert len(left) == len(right) == 64


def test_crlf_body_round_trips_to_same_canonical() -> None:
    crlf = _BODY.replace("\n", "\r\n")
    signed = cs.sign_body(crlf, _SECRET)
    assert cs.verify_body(signed.replace("\n", "\r\n"), _SECRET) is True


def test_empty_secret_rejected_on_sign() -> None:
    with pytest.raises(ValueError, match="non-empty"):
        cs.sign_body(_BODY, "")


def test_maybe_sign_noops_without_secret(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv(cs.SECRET_ENV, raising=False)
    assert cs.maybe_sign(_BODY) == _BODY
    assert cs.signature_status(_BODY) is cs.SignatureStatus.UNAVAILABLE
    assert cs.is_trusted_body(_BODY) is True


def test_maybe_sign_signs_when_secret_set(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv(cs.SECRET_ENV, _SECRET)
    signed = cs.maybe_sign(_BODY)
    assert cs.verify_body(signed, _SECRET) is True
    assert cs.is_trusted_body(signed) is True


def test_unsigned_body_is_trusted_only_when_secret_unavailable(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.delenv(cs.SECRET_ENV, raising=False)
    assert cs.is_trusted_body(_BODY) is True
    monkeypatch.setenv(cs.SECRET_ENV, _SECRET)
    assert cs.is_trusted_body(_BODY) is False


def test_load_signing_secret_strips_whitespace(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setenv(cs.SECRET_ENV, f"  {_SECRET}  \n")
    assert cs.load_signing_secret() == _SECRET
    monkeypatch.setenv(cs.SECRET_ENV, "   ")
    assert cs.load_signing_secret() is None
