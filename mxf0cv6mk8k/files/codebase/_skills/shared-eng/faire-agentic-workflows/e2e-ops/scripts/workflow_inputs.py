#!/usr/bin/env python3
"""Normalize v2 culprit-finder workflow input strings."""

from __future__ import annotations

import os
import uuid
from collections.abc import Mapping

_MISSING_VALUES = {"", "none", "null"}
DEFAULT_ARTIFACTS_PATH = "./tmp"
# The run id each host provides, as agentic-testing's setup reads it: Warp (OZ_RUN_ID), Cursor, Samurai.
RUN_ID_ENV_NAMES = (
    "RUN_ID",
    "OZ_RUN_ID",
    "CURSOR_CONVERSATION_ID",
    "SAMURAI_REQUEST_TOKEN",
)
# git and gh fail fast on a credential or confirmation question instead of waiting for input.
NON_INTERACTIVE_ENV = {
    **os.environ,
    "GIT_TERMINAL_PROMPT": "0",
    "GH_PROMPT_DISABLED": "1",
    "GH_NO_UPDATE_NOTIFIER": "1",
}

PRODUCTION_MODE = "production"
TEST_MODE = "test"

# Modes that never act outside the sandbox: no revert PRs, no re-jail dispatch.
DRY_RUN_MODES = frozenset({"local", "shadow", TEST_MODE})


def normalize_optional(value: str | None) -> str:
    """Return a canonical empty string for unset Jinja/Samurai values."""
    if value is None:
        return ""
    stripped = str(value).strip()
    return "" if stripped.lower() in _MISSING_VALUES else stripped


def normalize_artifacts_path(value: str | None) -> str:
    """Return a usable local artifacts root, defaulting to ./tmp."""
    normalized = normalize_optional(value)
    return normalized or DEFAULT_ARTIFACTS_PATH


def normalize_s3_path(path: str) -> str:
    """Add the ``s3://`` scheme to a bare Faire bucket path; leave others alone.

    A value that is neither scheme-qualified nor ``faire-``-prefixed is a local
    path and is returned unchanged.
    """
    if path.startswith("s3://") or not path.startswith("faire-"):
        return path
    return f"s3://{path}"


def resolve_run_id(env: Mapping[str, str] | None = None) -> str:
    """Return the host's run id, or a new UUID when the host provides none."""
    env = os.environ if env is None else env
    for name in RUN_ID_ENV_NAMES:
        value = normalize_optional(env.get(name))
        if value:
            return value
    return str(uuid.uuid4())


if __name__ == "__main__":
    print(resolve_run_id())
