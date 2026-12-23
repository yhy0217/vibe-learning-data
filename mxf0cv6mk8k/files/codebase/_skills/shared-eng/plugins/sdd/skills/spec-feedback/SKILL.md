---
name: spec-feedback
description: Capture session feedback as a structured SDD system alert and file a Jira ticket
allowed-tools:
  - Bash
  - Read
  - Glob
  - Agent(sdd-feedback-collector)
  - AskUserQuestion
metadata:
  product_area: AI Tools
---

# Spec Feedback Skill

**Purpose:** Capture friction, bugs, and gaps encountered during an SDD session as a structured system alert. Files a Jira ticket with human-readable + machine-parseable metadata.

**Philosophy:** Treat feedback like structured service logs. Good system-level detail about what failed. AI agents will classify and route these.

**Invocation:** `/spec-feedback [optional note]`

---

## Step 1 — Ask One Question

Ask the user:

> "What was the most frustrating part of this session?"

Wait for their response. Store verbatim as `user_verbatim`.

This is the primary signal AI classifiers use. Do not rephrase or interpret — capture their exact words.

---

## Step 2 — Spec Detection (REQUIRED — Quality Gate)

Feedback without spec context is not actionable. A spec is mandatory.

### Tier 1: Scan conversation for spec paths

Look through the current conversation for any paths matching `.specs/YYYYMMDD-*` pattern.

- If exactly one unique path found → use it
- If multiple unique paths found → proceed to ask (show list)
- If none found → proceed to Tier 2

### Tier 2: Bash detection

```bash
ls -dt .specs/*/ 2>/dev/null
```

- If exactly 1 result → use it, announce: "Detected spec: `{spec-name}`"
- If multiple results → ask the user:
  > "Found {N} specs. Which is this feedback for?"
  > Show numbered list. Wait for selection.
- If 0 results → **STOP** (see below)

### Tier 3: No spec found → STOP

```text
No spec found. Feedback requires an active spec.

Run /spec-init first, or navigate to a directory with a .specs/ folder.
```

Do not proceed. Do not file a ticket. Exit.

### After detection

Once `spec_dir` is confirmed:

- Read `{spec_dir}/spec.json` to confirm valid spec
- Glob for `{spec_dir}/prd.md`, `{spec_dir}/frd.md`, `{spec_dir}/edd.md`, `{spec_dir}/tasks.md`
- Build `artifacts_existing` list (only files that exist)

---

## Step 3 — Build Session Summary

This step is the ONE thing only the skill can do — the agent does not see the conversation history.

Extract from the current conversation:

```text
sdd_skills_invoked: [list of /spec-* commands the user ran this session]
tool_errors: [raw error messages, failed tool calls, unexpected outputs — do not interpret, capture verbatim]
retries: [things the user had to ask to redo — e.g. "that didn't work, try again"]
user_frustration_signals: [phrases like "that didn't work", "wrong", "not what I wanted", "try again"]
user_verbatim: [the exact answer from Step 1]
```

Be thorough. If in doubt, include it. The agent will filter noise.

---

## Step 4 — Launch Agent

Launch `Agent(sdd-feedback-collector)` with this payload:

```json
{
  "session_summary": {
    "sdd_skills_invoked": <from Step 3>,
    "tool_errors": <from Step 3>,
    "retries": <from Step 3>,
    "user_frustration_signals": <from Step 3>,
    "user_verbatim": <from Step 1>
  },
  "spec_dir": "<spec_dir from Step 2>",
  "artifacts_existing": <list from Step 2>,
  "user_note": "$ARGUMENTS"
}
```

Announce: "Analyzing session and filing alert..." while the agent runs.

---

## Step 5 — Return Result

**SUCCESS (Jira ticket filed):**

```text
Alert filed → [SDD-XXX](https://TICKET_URL). Thank you — this helps us improve the tool.
Your feedback was written to: {spec_dir}/.local/feedback/{date}/

Want to discuss it with the team? Post in #f-spec-driven-development:
https://faire.enterprise.slack.com/archives/C0AGBGFACA0
```

**NO JIRA (Jira MCP unavailable or ticket creation failed):**

```text
Could not file a Jira ticket automatically. Thank you for taking the time — it helps us improve the tool.
Your feedback was written to: {spec_dir}/.local/feedback/{date}/

You can still share it:
  • Post in #f-spec-driven-development: https://faire.enterprise.slack.com/archives/C0AGBGFACA0
  • File manually in Jira: https://fairewholesale.atlassian.net/browse/FD-322575
```
