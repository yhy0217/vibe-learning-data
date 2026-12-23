"""HMAC-SHA256 signatures for Faire Review comment bodies (CREV-223).

Faire Review comments can change whether a PR is approved: self-review traces
skip or re-emit prior state, and existing inline findings can suppress a
current-run finding via dedup. Those bodies are public and editable, so a
plaintext marker is not integrity. This module signs the canonical unsigned
body with HMAC-SHA256 and embeds the digest in a hidden markdown trailer,
matching the FSR dismissal pattern (canonical payload, hidden marker,
timing-safe compare).

Trailer format (always the last non-whitespace line, with a blank line
before it so GitHub does not render it):

    [//]: # (faire-review-sig:v1:<64-char-hex>)

A link reference definition cannot interrupt a paragraph. Signing used to
append the trailer on the next line of a one-line review body (the bulk
"see inline findings below" comment and the approval line), and GitHub
showed the digest as visible text. The blank line makes the trailer its
own block, which Markdown drops. Verification still accepts trailers that
were posted without that blank line.

The MAC is HMAC-SHA256 over the UTF-8 bytes of ``v1``, a newline, and the
canonical body. ``canonical_body`` is the comment with any existing trailer
stripped, CRLF normalized to LF, and trailing newlines removed.

Secret material
---------------
Read from ``FAIRE_REVIEW_COMMENT_HMAC_SECRET``. That value must come from the
faire-review runner's secret store (Buildkite / ``platform-configs`` pipeline
env), never from the PR checkout and never from this repo.

Generate a high-entropy secret (e.g. ``openssl rand -hex 32``) and export it
on the same job that runs ``code-review-orchestrator``. No core sign/verify
logic belongs in ``platform-configs`` — only the env wire.

Until the env var is present, ``maybe_sign`` leaves bodies unsigned and
``is_trusted_body`` stays true so incremental review keeps working. Once it is
set, missing, malformed, or invalid signatures are untrusted: they must not
contribute toward approval (traces / dedup). Tampering a previously signed
comment fails verification on the next run.
"""

from __future__ import annotations

import hashlib
import hmac
import logging
import os
import re
from enum import StrEnum

logger = logging.getLogger(__name__)

SECRET_ENV = "FAIRE_REVIEW_COMMENT_HMAC_SECRET"  # nosec B105
SIGNATURE_VERSION = "v1"
SIGNATURE_PREFIX = f"[//]: # (faire-review-sig:{SIGNATURE_VERSION}:"
# Trailer is the last non-whitespace line. Captures the 64-char lowercase hex
# digest. Leading newline is consumed so the unsigned body does not grow a
# stray blank line on round-trip.
_SIGNATURE_RE = re.compile(rf"\n{re.escape(SIGNATURE_PREFIX)}([0-9a-f]{{64}})\)\s*$")

_logged_missing_secret = False


class SignatureStatus(StrEnum):
    """Outcome of verifying a comment body against the configured secret."""

    VALID = "valid"
    MISSING = "missing"
    INVALID = "invalid"
    UNAVAILABLE = "unavailable"


def load_signing_secret() -> str | None:
    """Return the HMAC secret from the environment, or None if unset/blank."""
    raw = os.environ.get(SECRET_ENV)
    if raw is None:
        return None
    secret = raw.strip()
    return secret or None


def _normalize_newlines(body: str) -> str:
    return body.replace("\r\n", "\n").replace("\r", "\n")


def canonical_unsigned(body: str) -> str:
    """Trusted fields of ``body``: signature trailer stripped, newlines normalized.

    Trailing newlines are removed so GitHub's storage of a final newline cannot
    change the MAC. CRLF is folded to LF for the same reason.
    """
    normalized = _normalize_newlines(body)
    match = _SIGNATURE_RE.search(normalized)
    unsigned = normalized[: match.start()] if match is not None else normalized
    return unsigned.rstrip("\n")


def split_signature(body: str) -> tuple[str, str | None]:
    """Return ``(canonical_unsigned, hex_digest_or_none)``."""
    normalized = _normalize_newlines(body)
    match = _SIGNATURE_RE.search(normalized)
    digest = match.group(1) if match is not None else None
    return canonical_unsigned(body), digest


def signature_line(digest: str) -> str:
    return f"{SIGNATURE_PREFIX}{digest})"


def _mac_input(canonical: str) -> bytes:
    return f"{SIGNATURE_VERSION}\n{canonical}".encode("utf-8")


def _digest(canonical: str, secret: str) -> str:
    return hmac.new(
        secret.encode("utf-8"), _mac_input(canonical), hashlib.sha256
    ).hexdigest()


def sign_body(body: str, secret: str) -> str:
    """Return ``body`` with an HMAC trailer. Idempotent: re-signing replaces."""
    if not secret:
        raise ValueError("HMAC secret must be a non-empty string")
    canonical = canonical_unsigned(body)
    digest = _digest(canonical, secret)
    # Blank line: a link reference definition cannot interrupt a paragraph.
    # Without it, GitHub renders the HMAC on one-line review bodies.
    return f"{canonical}\n\n{signature_line(digest)}\n"


def verify_body(body: str, secret: str) -> bool:
    """True when ``body`` carries a trailer matching ``secret``. Timing-safe."""
    if not secret:
        return False
    canonical, digest = split_signature(body)
    if digest is None:
        return False
    expected = _digest(canonical, secret)
    return hmac.compare_digest(expected, digest)


def signature_status(body: str, secret: str | None = None) -> SignatureStatus:
    """Classify ``body`` against ``secret`` (or the env secret when omitted)."""
    if secret is None:
        secret = load_signing_secret()
    if secret is None:
        return SignatureStatus.UNAVAILABLE
    _canonical, digest = split_signature(body)
    if digest is None:
        return SignatureStatus.MISSING
    if verify_body(body, secret):
        return SignatureStatus.VALID
    return SignatureStatus.INVALID


def is_trusted_body(body: str, secret: str | None = None) -> bool:
    """True when ``body`` may contribute to approval-related decisions.

    With no secret configured, unsigned (and currently-uncheckable) bodies stay
    trusted so a missing Buildkite wire does not disable incremental review.
    Once a secret is present, only a valid HMAC counts — missing, malformed, or
    wrong-secret trailers are untrusted and must not help the PR get approved.
    """
    status = signature_status(body, secret)
    if status is SignatureStatus.UNAVAILABLE:
        return True
    return status is SignatureStatus.VALID


def maybe_sign(body: str) -> str:
    """Sign ``body`` when the env secret is set; otherwise return it unchanged.

    Logs once per process if the secret is missing, so a production job that
    forgot the platform-configs wire is visible without spamming every comment.
    """
    global _logged_missing_secret
    secret = load_signing_secret()
    if secret is None:
        if not _logged_missing_secret:
            logger.warning(
                "%s is unset; posting unsigned Faire Review comments. "
                "Unsigned bodies cannot contribute to approval once the secret "
                "is configured. Set it on the faire-review Buildkite pipeline "
                "(platform-configs); do not put it in the PR checkout.",
                SECRET_ENV,
            )
            _logged_missing_secret = True
        return body
    return sign_body(body, secret)
