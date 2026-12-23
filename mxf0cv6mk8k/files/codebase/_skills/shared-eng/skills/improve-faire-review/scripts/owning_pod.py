"""Resolve a skill's owning pod from its `metadata.product_area` through PR Bot.

PR Bot's `/external/product-area-ownership` maps every `ProductArea` enum name to
its pod, from the same generated metadata that powers who-owns-what, so nothing
is vendored here. The pod's manager comes from the pod's `managerEmail` in
backend's `pod.proto` (read with `gh`, so the caller's token needs backend) and
PR Bot's `who_is` lookup, which maps a work email to a GitHub login. Every step
fails open: an error yields None for that piece and the PR goes out without it.
"""

from __future__ import annotations

import dataclasses
import http.client
import json
import os
import re
import subprocess
import sys
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from resolve_comment import shared_eng_root

sys.path.insert(
    0, str(shared_eng_root() / "faire-agentic-workflows/pr-ops/reviews/scripts")
)
from skill_frontmatter import load_frontmatter  # noqa: E402
from skill_owner import extract_product_area  # noqa: E402

DEFAULT_API_BASE_URL = "https://pr-bot.webhook.faire.team"
OWNERSHIP_PATH = "/external/product-area-ownership"
WHO_IS_PATH = "/external/ai/functions/who_is/invoke"
POD_PROTO = "protos/protos-backend-logging/src/main/proto/faire/logging/pod.proto"
HTTP_TIMEOUT_SECONDS = 15


@dataclass(frozen=True)
class OwningPod:
    product_area: str
    name: str
    slack_channel: str
    pod_enum: str = ""
    manager_login: str | None = None


def _auth_headers() -> dict[str, str]:
    """Send whichever PR Bot credential is set; allowlisted callers need none."""
    headers = {}
    if token := os.environ.get("PR_BOT_AUTH_TOKEN"):
        headers["X-PR-BOT-AUTH-TOKEN"] = token
    if api_key := os.environ.get("PR_BOT_API_KEY"):
        headers["Authorization"] = f"Bearer {api_key}"
    return headers


def _pr_bot(path: str, payload: dict | None = None) -> Any:
    base = (os.environ.get("PR_BOT_API_BASE_URL") or DEFAULT_API_BASE_URL).rstrip("/")
    headers = {"Accept": "application/json", **_auth_headers()}
    data = None
    if payload is not None:
        data = json.dumps(payload).encode("utf-8")
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(base + path, data=data, headers=headers)
    with urllib.request.urlopen(  # nosec B310
        request, timeout=HTTP_TIMEOUT_SECONDS
    ) as response:
        return json.loads(response.read().decode("utf-8"))


def fetch_ownership() -> Any:
    return _pr_bot(OWNERSHIP_PATH)


def manager_email(proto_text: str, pod_enum: str) -> str | None:
    """`managerEmail` of pod_enum's entry in pod.proto, or None when it sets none."""
    match = re.search(
        rf"\b{re.escape(pod_enum)}\s*=\s*\d+\s*\[(.*?)\];", proto_text, re.S
    )
    email = match and re.search(r'managerEmail\)\s*=\s*"([^"]+)"', match.group(1))
    return email.group(1) if email else None


def fetch_pod_proto() -> str:
    proc = subprocess.run(
        [
            "gh",
            "api",
            "-H",
            "Accept: application/vnd.github.raw",
            f"repos/Faire/backend/contents/{POD_PROTO}",
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise OSError(f"gh could not read {POD_PROTO}: {proc.stderr.strip()}")
    return proc.stdout


def github_login(email: str) -> str | None:
    """The GitHub login PR Bot's `who_is` records for email, or None."""
    reply = _pr_bot(WHO_IS_PATH, {"lookup": [{"type": "PERSON", "query": email}]})
    result = reply.get("result", reply) if isinstance(reply, dict) else reply
    if isinstance(result, str):
        result = json.loads(result)
    for entry in (result.get("results") or [{}])[0].get("matches") or []:
        person = entry.get("person") or {}
        if str(person.get("email", "")).lower() == email.lower():
            return person.get("github_username") or None
    return None


def pod_manager_login(pod_enum: str) -> str | None:
    """The GitHub login of pod_enum's manager; None when any step fails."""
    try:
        email = manager_email(fetch_pod_proto(), pod_enum)
        return github_login(email) if email else None
    except (http.client.HTTPException, OSError, ValueError, AttributeError) as exc:
        print(f"warning: could not resolve the pod manager: {exc}", file=sys.stderr)
        return None


def pod_for_area(payload: Any, product_area: str) -> OwningPod | None:
    """The pod PR Bot names for product_area, or None when it names none."""
    entry = payload.get(product_area) if isinstance(payload, dict) else None
    if not isinstance(entry, dict):
        return None
    name, channel = entry.get("podName"), entry.get("slackChannel")
    if not (isinstance(name, str) and name and isinstance(channel, str) and channel):
        return None
    return OwningPod(
        product_area=product_area,
        name=name,
        slack_channel=channel,
        pod_enum=str(entry.get("podEnum") or ""),
    )


def owning_pod(skill_md: Path) -> OwningPod | None:
    """The owning pod of the skill at skill_md; None when unknown or the lookup fails."""
    meta = load_frontmatter(skill_md)
    product_area = extract_product_area(meta) if meta else None
    if product_area is None:
        return None
    try:
        pod = pod_for_area(fetch_ownership(), product_area)
    except (http.client.HTTPException, OSError, ValueError) as exc:
        print(f"warning: could not resolve the owning pod: {exc}", file=sys.stderr)
        return None
    if pod is None or not pod.pod_enum:
        return pod
    return dataclasses.replace(pod, manager_login=pod_manager_login(pod.pod_enum))
