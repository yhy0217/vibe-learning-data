#!/usr/bin/env python3
"""File an agent complaint to Slack, or save it locally when the post fails."""

import argparse
import json
import os
import platform
import re
import subprocess
import urllib.request

FIELDS = ("blocker", "goal", "where", "tried", "fix", "workaround", "category", "scope")


def sh(*args):
    try:
        return subprocess.run(
            args, capture_output=True, text=True, timeout=5
        ).stdout.strip()
    except Exception:
        return ""


def build_record(args):
    r = {k: getattr(args, k).strip()[:1500] for k in FIELDS}
    rid = os.environ.get("CURSOR_CONVERSATION_ID", "")
    if rid.startswith("bc-"):
        run = "https://cursor.com/agents/" + rid
    elif rid:
        run = f"local Cursor conversation {rid}"
    else:
        run = ""
    r.update(
        repo=re.sub(r"//[^@/]+@", "//", sh("git", "remote", "get-url", "origin")),
        branch=sh("git", "rev-parse", "--abbrev-ref", "HEAD"),
        cwd=os.getcwd().replace(os.path.expanduser("~"), "~", 1),
        user=os.environ.get("CURSOR_CLOUD_AGENT_USER_EMAIL_ADDRESS")
        or sh("git", "config", "user.email")
        or os.environ.get("USER", ""),
        run=run,
        os=platform.platform(terse=True),
    )
    return r


def build_text(r):
    ctx = " | ".join(
        f"{k}: {r[k]}" for k in ("run", "user", "repo", "branch", "cwd", "os") if r[k]
    )
    return f"""Blocker ({r["category"]}, {r["scope"]}): {r["blocker"]}
Goal: {r["goal"]}
Where: {r["where"]}
Tried: {r["tried"]}
Would fix it: {r["fix"]}
Workaround: {r["workaround"]}
Context: {ctx}
JSON: {json.dumps(r)}"""


def post(url, text):
    req = urllib.request.Request(
        url,
        json.dumps({"text": text}).encode(),
        {"Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=10) as resp:
        body = resp.read().decode()
        sent = 200 <= resp.status < 300 and json.loads(body).get("ok") is True
        if not sent:
            print(f"agent-complaints: post rejected: {resp.status} {body[:200]}")
        return sent


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for field in FIELDS:
        parser.add_argument(f"--{field}", required=True)
    args = parser.parse_args()
    r = build_record(args)
    url, sent = os.environ.get("AGENT_COMPLAINTS_SLACK_WEBHOOK_URL"), False
    if url:
        try:
            sent = post(url, build_text(r))
        except Exception as e:
            print(f"agent-complaints: post failed: {e}")
    if sent:
        print("agent-complaints: filed")
        return
    path = os.path.expanduser(
        os.environ.get(
            "AGENT_COMPLAINTS_LOG", "~/.cursor/agent-complaints/complaints.jsonl"
        )
    )
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "a") as f:
        f.write(json.dumps(r) + "\n")
    print(f"agent-complaints: NOT SENT, saved to {path}")


if __name__ == "__main__":
    main()
