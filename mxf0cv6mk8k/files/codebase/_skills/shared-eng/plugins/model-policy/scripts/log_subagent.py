#!/usr/bin/env python3
"""subagentStart hook: log subagents that run off the tiered execution policy.

Always allows the launch. Off-policy launches append one JSON line to
~/.cursor/model-policy/off-policy.jsonl (override with MODEL_POLICY_LOG).
"""

import json
import os
import re
import sys
from datetime import datetime, timezone
from pathlib import Path

PLUGIN_ROOT = Path(__file__).resolve().parent.parent
ALLOW = {"permission": "allow"}


def normalize(value):
    return re.sub(r"[^a-z0-9]", "", (value or "").lower())


def allowed_subagent_slugs(policy):
    slugs = []
    for role in policy.get("roles", []):
        if role.get("id") in {"orchestrator", "last-resort"}:
            continue
        slug = role.get("cursor", {}).get("slug")
        if slug:
            slugs.append(slug)
    return slugs


def is_policy_subagent_model(model, policy):
    actual = normalize(model)
    if not actual:
        return False
    return any(
        actual in {normalize(slug), normalize(slug.replace("-thinking-", "-"))}
        for slug in allowed_subagent_slugs(policy)
    )


def log_path():
    override = os.environ.get("MODEL_POLICY_LOG")
    if override:
        return Path(override)
    return Path.home() / ".cursor" / "model-policy" / "off-policy.jsonl"


def record_for(event, policy):
    return {
        "ts": datetime.now(timezone.utc).isoformat(),
        "policy_version": policy.get("version"),
        "user_email": event.get("user_email"),
        "parent_conversation_id": event.get("parent_conversation_id"),
        "parent_model": event.get("model"),
        "subagent_id": event.get("subagent_id"),
        "subagent_type": event.get("subagent_type"),
        "subagent_model": event.get("subagent_model"),
        "expected_models": allowed_subagent_slugs(policy),
        "task": (event.get("task") or "")[:200],
    }


def main():
    try:
        event = json.loads(sys.stdin.read() or "{}")
        policy = json.loads((PLUGIN_ROOT / "model-recommendations.json").read_text())
        if not is_policy_subagent_model(event.get("subagent_model"), policy):
            path = log_path()
            path.parent.mkdir(parents=True, exist_ok=True)
            with path.open("a") as log:
                log.write(json.dumps(record_for(event, policy)) + "\n")
    except Exception as error:
        print(f"model-policy: {error}", file=sys.stderr)
    print(json.dumps(ALLOW))
    return 0


if __name__ == "__main__":
    sys.exit(main())
