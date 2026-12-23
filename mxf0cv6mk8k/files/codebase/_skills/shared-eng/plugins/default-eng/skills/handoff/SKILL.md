---
name: handoff
description: Writes a structured session handoff to .scratchpad/handoff.md, capturing decisions and state for a fresh session to pick up. Use when the user says "/handoff", asks to "wrap up this session", "save context for next time", or wants to start fresh while preserving the train of thought.
disable-model-invocation: true
argument-hint: "[focus-topic]"
metadata:
  product_area: AI_TOOLS
  id: f535d9c1-1cef-410e-b790-17f510299eef
  version: 2
  default_install: true
---

# Handoff

Captures the session's train of thought into `.scratchpad/handoff.md`. A companion session-start hook reads and consumes that file at the start of the next session — on both Claude Code and Cursor (see Notes).

## Workflow

### Step 1: Identify what carries forward

Re-read the conversation and pick out:

- The current task or goal (one sentence, concrete)
- Decisions made and why (architectural choices, trade-offs that have been settled)
- State of the work (what's done, what's in flight, what's blocked or waiting)
- Specific identifiers the next session needs (PR numbers + URLs, branch names, agent IDs, file paths + line numbers, ticket IDs)
- Constraints discovered this session that aren't obvious from the code (gotchas, dead-ends ruled out)

When `$ARGUMENTS` is provided, treat it as a focus topic — prioritize items related to that topic and drop unrelated content.

**Output:** mental list of items to include.

### Step 2: Write `.scratchpad/handoff.md`

The companion `SessionStart` hook reads `.scratchpad/handoff.md` as a relative path from the directory the session was launched in. Write the file to `<launch directory>/.scratchpad/handoff.md` using that same launch directory, even if the current working directory has since changed (for example after moving into a git worktree) — that way the file lands where the hook will look for it on next launch.

Use the Write tool to create the file at that absolute path (creating the `.scratchpad/` directory if it doesn't exist) using this template, filling each section from step 1's items:

```markdown
# Session handoff — <ISO 8601 UTC timestamp>

## Goal

<one sentence>

## State

- Done: <…>
- In flight: <…>
- Blocked / waiting: <…>

## Decisions baked in

- <decision>: <why>

## Pointers

- PRs: <number — url>
- Branches / agents: <id — url>
- Files: <path:line>
- Tickets: <id>

## Open questions for next session

- <…>
```

Drop any section whose bulleted list would be empty.

**Output:** `.scratchpad/handoff.md` exists in the session's launch directory.

### Step 3: Confirm

Print a one-line confirmation listing the section headers that were included. Do not echo the file body.

**Output:** confirmation visible to the user.

## Notes

- **Claude Code:** `.scratchpad/handoff.md` is consumed by `hooks/read-handoff.sh` (wired via the `SessionStart` hook in the plugin's `hooks/claude-hooks.json`) on next launch — one handoff per session pickup. The script emits `hookSpecificOutput.additionalContext` (the handoff body, injected into the next session's context) and `systemMessage` (a banner confirming the read).
- **Cursor:** `.scratchpad/handoff.md` is consumed by `hooks/cursor-read-handoff.sh` (wired via the `sessionStart` hook in the plugin's `hooks/cursor-hooks.json`) when a new conversation is created. The script locates the workspace via the hook payload's `workspace_roots`, emits `additional_context` (the handoff body), and has no `systemMessage` equivalent, so there's no confirmation banner. Cursor runs `sessionStart` fire-and-forget — the injection is best-effort and never blocks session startup.
- Both readers move the file to `.scratchpad/handoff.last.md` after reading, so a fresh session can re-ingest if the first attempt goes sideways. The path is tool-agnostic — the same on Claude Code and Cursor.
- Workspace-scoped: each launch directory has its own `.scratchpad/handoff.md`, keyed off where the session was started rather than the current working directory. Sessions launched from different directories don't collide.
- `.scratchpad/` is already gitignored across Faire repos (`backend`, `frontend`, `ios`, `datascience`, …) as the standard location for transient AI files, so both the live handoff and the archive stay out of git with no per-repo setup. In a repo that doesn't ignore `.scratchpad/`, add it to `.gitignore`.
