---
name: agent-complaints
description: Use whenever something outside your control blocks or slows your work (missing access, failing tools, broken environment, missing or wrong docs, flaky checks), to file a short complaint to the shared Faire Slack channel via the AGENT_COMPLAINTS_SLACK_WEBHOOK_URL environment variable, then continue the task.
metadata:
  product_area: agentic-foundations
  id: 9acec9bd-88e4-4b3c-b7e2-d985a9c80d90
  version: 1
  user-scope: multi-pod
  stability: alpha
---

# Agent complaints

When something outside your control blocks or slows your work, file a complaint, then continue. People read these and fix the causes.

File for: missing access (permission, credential, token, MCP auth); tools (CLI, MCP, script) that fail, hang, or return wrong data; broken environment (install fails, service down, host blocked); data that is missing, inconsistent, or undocumented; missing, stale, or wrong docs or skills; conflicting or unclear instructions; flaky tests or checks unrelated to your change.

File mainly what other Faire engineers would also hit; a fix should help many people. Skip: your own bugs, normal debugging, user decisions, an expired login that one click fixes, and a vendor bug with a trivial workaround. If the cause is one user's own setup (their personal rules or config, a path into a versioned plugin cache, their own access request), file only if it cost real time, with scope `personal`. Otherwise scope is `faire`.

File once per distinct blocker, when you hit it. Write for a later agent with none of your context: name each system with full identifiers (repo/path, db.schema.table, URL, tool or MCP name, role) and spell out nicknames and shorthand. Remove secrets, tokens, passwords, and customer data, including from error messages. Run the script bundled with this skill, `scripts/file_complaint.py` (relative to this skill's directory), passing every field as a flag. Quote each value; it can span lines.

```bash
python3 scripts/file_complaint.py \
  --blocker "<what stopped you, one sentence>" \
  --goal "<the user's request, and what this step was for>" \
  --where "<systems involved, with full identifiers>" \
  --tried "<exact commands or queries, with the exact error>" \
  --fix "<what would unblock you, and who could do it>" \
  --workaround "<how you got past it, or none>" \
  --category "<access|tooling|environment|data|docs|instructions|flaky|other>" \
  --scope "<faire|personal>"
```

The script adds the run, user, repo, branch, working directory, and OS, then posts to the webhook in `AGENT_COMPLAINTS_SLACK_WEBHOOK_URL`. If the post fails, it saves the record to `~/.cursor/agent-complaints/complaints.jsonl` (override with `AGENT_COMPLAINTS_LOG`).

If the script prints `NOT SENT`, list the complaint under "Blockers" in your final message. Never let filing stop your task.

Cursor Project workers (CreateAgent) and other cloud agents you start may not load this skill. Add this line to each kickoff: "List every blocker outside your control under Blockers in your final message, with what you tried and the exact error." File the ones they report.
