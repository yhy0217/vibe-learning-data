"""Recognize PR Bot issue comments that are automated notices, not review feedback.

Faire's PR Bot (`Faire/frontend` `packages/autobots/pr-bot`) posts top-level PR
comments for its own checks. Examples:

- Fairely Specific Requirements (FSR): "Bringing in <reviewer> on behalf of
  service-retailers ... This is a required, blocking review." PR Bot's own
  "Fairely specific requirements" status check already enforces that approval;
  the comment only announces who was requested.
- iOS proto enum detection: "Looks like you're using the proto enum `unknown`,
  please make sure this usage is intended."

`check_unresolved_comments` read such notices as unresolved reviewer concerns
and `approve_pr` withheld approval: until a human from the named team replied
(Faire/backend#316383), or until the author replied to a lint-style nudge
(Faire/ios#43574). Helpers here let `fetch_pr_metadata` drop PR Bot-authored
issue comments from `pr_comments.json` before any downstream stage can treat
them as review comments.

Filtering is author-only. PR Bot posts under two kinds of GitHub account:

- GitHub App installations (`faire-pr-bot-app[bot]`,
  `faire-pr-bot-backend-app-2[bot]`, ...). The App-slug prefix is matched, and
  the `[bot]` suffix guarantees the author is an App rather than a person who
  picked a look-alike username such as `faire-pr-bot-impostor`.
- The `faire-pr-bot` machine user (a GitHub User, so no `[bot]` suffix and
  REST `user.type == "User"`), which posts on Faire/ios. Only this exact login
  matches. GitHub logins are unique, so no other person can hold it.
"""

from __future__ import annotations

from typing import Any

PR_BOT_APP_LOGIN_PREFIX = "faire-pr-bot"
APP_LOGIN_SUFFIX = "[bot]"
PR_BOT_MACHINE_USER_LOGIN = "faire-pr-bot"


def is_pr_bot_comment_author(author: Any) -> bool:
    """True when ``author`` is PR Bot: one of its App logins or its machine user."""
    if not isinstance(author, str):
        return False
    login = author.lower()
    if login == PR_BOT_MACHINE_USER_LOGIN:
        return True
    return login.startswith(PR_BOT_APP_LOGIN_PREFIX) and login.endswith(
        APP_LOGIN_SUFFIX
    )
