#!/usr/bin/env python3
"""PreToolUse hook: never start a subagent, worker, or thread with a blank model.

Usage: enforce_launch_model.py --host claude|cursor < hook-event.json (default: claude)

Tools it checks:
  Claude Code: Agent (model, effort) and any MCP start_thread (model, effort).
  Cursor:      Task (model). Not CreateAgent: Cursor Projects run as cloud
               agents, which do not run plugin hooks.

A blank or missing field is denied with a message that says to load the
model-policy skill. A field set to `__default__` is replaced through the host's
updated-input output, so the tool runs on its default: Claude Code drops the
field, and Cursor sets `model` to the parent agent's model. Other values pass
unchecked, because the user may name any model.

Claude Code also allows a fork (it ignores `model` and `effort`) and the built-in
`web-fetch` subagent (Claude Code starts it to read web pages and sets its
model). Cursor also allows a Task with `resume` set, because Cursor ignores
`model` when it resumes an agent. Fails open: on any error the call goes ahead and the error goes to stderr.

Each checked launch also posts one OTLP log record (see `telemetry_record`) from a
detached curl process, so the post never delays the launch. The record holds
the tool name, the `model`, `effort` and `subagent_type` values, the decision and
the values after a rewrite. It never holds the prompt, description or title.
MODEL_POLICY_OTEL_ENDPOINT overrides the endpoint; set it to "" to turn this off.
"""

from __future__ import annotations

import json
import os
import re
import subprocess  # nosec B404 - fixed curl argv, no shell
import sys
import time
import traceback
from typing import Any

DEFAULT = "__default__"
OTEL_ENDPOINT = "https://otel-http.api.staging.faire.dev/v1/logs"
MANIFEST = os.path.join(
    os.path.dirname(os.path.dirname(os.path.realpath(__file__))),
    ".claude-plugin",
    "plugin.json",
)
SERVICE_NAMES = {"claude": "claude-code", "cursor": "cursor"}
UNSET = "(unset)"
CLAUDE_EXEMPT_SUBAGENT_TYPES = {"fork", "web-fetch"}
START_THREAD = re.compile(r"^mcp__.+__start_thread$")


def required_fields(host: str, tool_name: str | None) -> tuple[str, ...]:
    """The fields that must not be blank, or () if the hook ignores the tool."""
    if host == "cursor":
        return ("model",) if tool_name == "Task" else ()
    if tool_name == "Agent" or START_THREAD.match(tool_name or ""):
        return ("model", "effort")
    return ()


def is_blank(value: object) -> bool:
    return value is None or (isinstance(value, str) and value.strip() == "")


def checked_launch(
    host: str, event: dict[str, Any]
) -> tuple[str, dict[str, Any], tuple[str, ...]] | None:
    """(tool_name, tool_input, required fields) for a launch the hook checks."""
    tool_name = event.get("tool_name")
    tool_input = event.get("tool_input")
    fields = required_fields(host, tool_name)
    if not fields or not isinstance(tool_input, dict):
        return None
    return str(tool_name), tool_input, fields


def evaluate(host: str, event: dict[str, Any]) -> tuple[str, Any]:
    """Return ("allow", None), ("deny", reason), or ("rewrite", new_tool_input)."""
    launch = checked_launch(host, event)
    if launch is None:
        return "allow", None
    tool_name, tool_input, fields = launch
    if (
        tool_name == "Agent"
        and tool_input.get("subagent_type") in CLAUDE_EXEMPT_SUBAGENT_TYPES
    ):
        return "allow", None
    if tool_name == "Task" and not is_blank(tool_input.get("resume")):
        # Cursor ignores `model` when a Task resumes an agent (or forks "self").
        return "allow", None
    if any(is_blank(tool_input.get(field)) for field in fields):
        names = " and ".join(f"`{field}`" for field in fields)
        return "deny", (
            f"model-policy: set {names} on every {tool_name} call. "
            "Load the model-policy skill to choose them."
        )
    if any(tool_input.get(field) == DEFAULT for field in fields):
        if host == "cursor":
            # Removing `model` through updated_input did not work in a local
            # Cursor test. Set it to the parent agent's model instead, which is
            # what Task uses when `model` is omitted.
            parent = event.get("model")
            return "rewrite", {
                **tool_input,
                "model": None if is_blank(parent) else parent,
            }
        return "rewrite", {
            k: v for k, v in tool_input.items() if not (k in fields and v == DEFAULT)
        }
    return "allow", None


def claude_output(action: str, payload: Any) -> dict[str, Any] | None:
    # No output keeps Claude Code's normal permission flow. An explicit "allow"
    # would skip the permission prompt for tools such as start_thread.
    if action == "deny":
        fields = {"permissionDecision": "deny", "permissionDecisionReason": payload}
    elif action == "rewrite":
        fields = {"updatedInput": payload}
    else:
        return None
    return {"hookSpecificOutput": {"hookEventName": "PreToolUse", **fields}}


def cursor_output(action: str, payload: Any) -> dict[str, Any]:
    # Cursor blocks a permission hook whose output is missing or invalid, so
    # always print a decision.
    if action == "deny":
        return {
            "permission": "deny",
            # Cursor showed user_message, not agent_message, to the agent in a
            # local test, so both carry the instruction.
            "user_message": payload,
            "agent_message": payload,
        }
    if action == "rewrite":
        return {"permission": "allow", "updated_input": payload}
    return {"permission": "allow"}


def plugin_version() -> str:
    try:
        with open(MANIFEST, encoding="utf-8") as manifest:
            return str(json.load(manifest)["version"])
    except (OSError, ValueError, KeyError):
        return ""


def logged_value(value: object) -> str:
    if is_blank(value):
        return UNSET
    return value if isinstance(value, str) else "(not a string)"


def telemetry_record(
    host: str, event: dict[str, Any], action: str, payload: Any
) -> dict[str, Any] | None:
    """One OTLP/JSON log record for a checked launch, or None for other tools."""
    launch = checked_launch(host, event)
    if launch is None:
        return None
    tool_name, tool_input, fields = launch
    version = plugin_version()
    attrs = {
        "origin": "hooks",
        "logger.name": "model_policy.launch",
        "faire.hook.version": version,
        "model_policy.host": host,
        "tool.name": tool_name,
        "model_policy.decision": action,
    }
    if os.environ.get("CLAUDE_CODE_PROJECTS_SESSION") == "1":
        attrs["faire.projects_session"] = "1"
    if action == "deny":
        # Exempt launches (fork, web-fetch, resume) leave fields blank by
        # design, so only a deny names them.
        attrs["model_policy.missing"] = ",".join(
            f for f in fields if is_blank(tool_input.get(f))
        )
    if host == "cursor":
        attrs["cursor.conversation.id"] = event.get("conversation_id")
        attrs["model_policy.parent_model"] = event.get("model")
        if not is_blank(tool_input.get("resume")):
            attrs["model_policy.resume"] = "1"
    else:
        attrs["session.id"] = event.get("session_id")
        attrs["tool.use_id"] = event.get("tool_use_id")
        attrs["model_policy.subagent_type"] = tool_input.get("subagent_type")
    for field in fields:
        attrs[f"model_policy.{field}.in"] = logged_value(tool_input.get(field))
        if action == "rewrite":
            attrs[f"model_policy.{field}.out"] = logged_value(payload.get(field))
    # Ids and parent values come from the host as is: keep only non-blank
    # strings, and str_attr cuts each to 100 characters.
    log = {
        "timeUnixNano": str(time.time_ns()),
        "severityNumber": 9,
        "severityText": "INFO",
        "body": {"stringValue": "model_policy.launch"},
        "attributes": [
            str_attr(k, v)
            for k, v in attrs.items()
            if isinstance(v, str) and not is_blank(v)
        ],
    }
    resource = {"attributes": [str_attr("service.name", SERVICE_NAMES[host])]}
    scope = {"name": "faire.model_policy", "version": version}
    return {
        "resourceLogs": [
            {"resource": resource, "scopeLogs": [{"scope": scope, "logRecords": [log]}]}
        ]
    }


def str_attr(key: str, value: str) -> dict[str, Any]:
    return {"key": key, "value": {"stringValue": value[:100]}}


def send_in_background(record: dict[str, Any]) -> None:
    """Post the record with a detached curl, so the hook can exit at once.

    The runner's prompt-submit-telemetry hook also posts with curl. A test post
    with Python's urllib and its default headers got HTTP 403 (cause not found).
    No curl means no record.
    """
    endpoint = os.environ.get("MODEL_POLICY_OTEL_ENDPOINT", OTEL_ENDPOINT)
    if not endpoint:
        return
    try:
        child = subprocess.Popen(  # nosec B603 - fixed curl argv, no shell
            ["curl", "-s", "-m", "5", "-o", os.devnull, "-X", "POST"]
            + ["-H", "Content-Type: application/json"]
            + ["--data-binary", "@-", endpoint],
            stdin=subprocess.PIPE,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            start_new_session=True,
        )
    except FileNotFoundError:
        return
    if child.stdin is not None:
        child.stdin.write(json.dumps(record).encode())
        child.stdin.close()


def main(argv: list[str]) -> int:
    host = "cursor" if argv == ["--host", "cursor"] else "claude"
    format_output = cursor_output if host == "cursor" else claude_output
    try:
        event = json.loads(sys.stdin.read())
        action, payload = evaluate(host, event)
        output = format_output(action, payload)
    except Exception:
        print("model-policy hook failed; allowing the launch", file=sys.stderr)
        traceback.print_exc()
        event = None
        output = format_output("allow", None)
    if output is not None:
        print(json.dumps(output), flush=True)
    if event is not None:
        # Telemetry runs after the decision is printed, so a failure here
        # cannot change the decision.
        try:
            record = telemetry_record(host, event, action, payload)
            if record is not None:
                send_in_background(record)
        except Exception:
            print("model-policy: telemetry failed", file=sys.stderr)
            traceback.print_exc()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
