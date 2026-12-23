"""Recognize Samurai's agent-session status comment.

Faire's autobots (`Faire/frontend` `packages/autobots/autobots-shared`,
`upsertAgentTasksStatusComment.ts`) keep one top-level "Agent sessions" issue
comment per PR listing the Samurai and Claude sessions working on it. On Faire
repos the `faire-samurai` machine user posts it, and GitHub reports that
account as a User (REST `user.type == "User"`). Its body ends with the hidden
marker `[//]: # (samurai-pr-status)`.

A comment matches only when the author is exactly `faire-samurai` and the body
carries that marker.
"""

from __future__ import annotations

from typing import Any

SAMURAI_MACHINE_USER_LOGIN = "faire-samurai"
SAMURAI_PR_STATUS_MARKER = "[//]: # (samurai-pr-status)"


def is_samurai_status_comment(author: Any, body: Any) -> bool:
    """True when ``author`` is `faire-samurai` and ``body`` has the status marker."""
    if not isinstance(author, str) or not isinstance(body, str):
        return False
    return (
        author.lower() == SAMURAI_MACHINE_USER_LOGIN
        and SAMURAI_PR_STATUS_MARKER in body
    )
