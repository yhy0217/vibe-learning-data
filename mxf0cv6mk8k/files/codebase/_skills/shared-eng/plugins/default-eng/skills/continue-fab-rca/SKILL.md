---
name: continue-fab-rca
description: >-
  Use when you start investigating or fixing a Linear issue that Fab (the Warp factory RCA Agent)
  already handled, which shows as a `Fab: ...` label on the issue. Pulls Fab's investigation through
  the Warp Factory MCP, offers to continue its open auto-fix pull request, and records that the
  work continues outside Warp.
metadata:
  product_area: QUALITY_TOOLING
  default_install: true
  id: 03ae26db-f92b-413c-b58d-6e083737a859
  version: 1
---

# Continue Fab RCA work

Fab, Faire's Warp software factory, runs a root cause analysis on Linear bugs and posts its report on the issue. The report is a short summary: the evidence, queries, reproduction pull request and earlier rounds live in Fab's task, which the Warp Factory MCP serves. When a person continues that work in their own agent, Fab needs to know, so it stops treating the issue as its own and can measure how often work leaves the factory. It records that with the `Fab: Continued Outside Warp` label.

## When this applies

All of these hold:

- You are about to investigate, debug or fix a Linear issue: the user named it (`ABC-123`, a Linear URL), or the branch or task points to it. Reading or summarizing the issue without working on it does not count.
- The issue has a label from the `Fab State` label group: its name starts with `Fab:`, such as `Fab: RCA in Review` or `Fab: RCA Confirmed`. Read the labels with the Linear MCP's `get_issue`. If you have no Linear MCP, skip this skill.
- You are not a Fab agent yourself. A Warp factory run (for example, one with `WARP_WORKSPACE_ROOT` set) owns the Fab State and must not use this skill.

Run it once per issue per session, before you start your own investigation.

## Steps

### 1. Look for an auto-fix pull request

Fab opens a small fix on its own after some analyses, as a draft pull request, and links it on the issue with an attachment titled `Auto-fix (Fab RCA)`, word for word. Read the issue's attachments (`get_issue` with `attachments`) and, when that link is there, read the pull request: its state, its branch, its CI checks and its unresolved review comments. Only an open pull request counts. A merged or closed one is history: mention it in one line and carry on without it.

### 2. Check for the Warp Factory MCP

Look for a connected MCP server that offers `get_task` and `send_task`. Its name depends on how it was installed, for example `Warp_Factory` or `warp-factory`.

### 3a. When it is connected: pull the task

Call `get_task` once with:

- `factory_uid`: `bE01xplvOexuUp0TOE3OaZ` (Fab)
- `reference`: `linear:<issue identifier>`, for example `linear:ENG-123`
- `start_working`: `true`
- `notify_foreman`: `true`
- `branch`: the auto-fix pull request's branch, when step 1 found one
- `note`: `Continuing outside Warp`, word for word. Fab matches this exact note, and sets `Fab: Continued Outside Warp` on the issue when it receives it.

Skip `notify_foreman` and `note` when the issue already has `Fab: Continued Outside Warp`: someone already told Fab.

Then read the task's root cause analysis, its evidence and any reproduction pull request, and build on them instead of starting over. Follow the `next_actions` it returns when you work from Fab's branch.

If `get_task` fails, say so in one line, suggest re-authenticating the MCP only when the error is about authentication, and use the Linear issue as your context. Then set the label yourself as the last paragraph of 3b says, since Fab may not have received the heads-up.

### 3b. When it is not connected: suggest it, then label the issue

Tell the user once, in a few lines, that connecting the Warp Factory MCP lets you read Fab's full investigation (evidence, queries, reproduction pull request) instead of only the summary on the issue, and how to connect it:

- **Claude (Desktop or claude.ai)**, which Claude Code also picks up: Settings → Customize → Connectors → `Warp Factory` → Connect.
- **Claude Code only:** `claude mcp add --transport http --scope local warp-factory https://app.warp.dev/api/v1/mcp/factory`
- **Cursor:** add `"warp-factory": { "url": "https://app.warp.dev/api/v1/mcp/factory" }` under `mcpServers` in `mcp.json`.

The [Fab RCA Agent user guide](https://app.notion.com/p/faire/Fab-RCA-Agent-User-guide-3e62efb5c25a8135846bcd97da0436c3#4242efb5c25a8138a47ecfd1040c9aba) has the same steps. A new MCP server is loaded only in a new session, so do not wait for it: use the RCA report and comments on the Linear issue (`list_comments`) as your context and carry on.

Then, unless the issue already has it, set `Fab: Continued Outside Warp` yourself, since Fab was not told. `Fab State` is a single-select group, so make one `save_issue` update that passes `Fab: Continued Outside Warp` in `addLabels` and the issue's current `Fab: ...` label in `removeLabels`. Never pass `labels`, which replaces every other label on the issue. Tell the user in one line that you set it. If the update fails, say so and carry on; it never blocks the work.

### 4. Offer to continue the auto-fix pull request

When step 1 found an open auto-fix pull request, do not start a new fix. Tell the user it exists, link it, and say where it stopped: draft or ready, failing checks by name, and unresolved review comments. Then suggest continuing it from there instead of rewriting it. Once they agree:

1. Remove the pull request's `autopilot` label first. Otherwise Autopilot keeps sending CI failures to Fab, and you and Fab both push to the same branch. Remove only that label; keep `fab-rca-auto-fix` and the others, which record where the fix came from.
2. Check out the pull request's branch, with the `next_actions` from `get_task` when you have them, or with git.
3. Pick up from the open items: failing checks first, then review comments, then whatever the analysis says the fix still lacks.
4. Push to that same branch, so the pull request keeps its history and its link on the issue. Leave taking it out of draft and requesting reviewers to the user.

If the user would rather start over, close nothing yourself: say that the auto-fix pull request stays open until they close it.

## Bringing the work back to Fab

To hand the work back, the user mentions `@Warp` in a comment on the issue, or replies in its Warp agent session. Fab then restores the state the issue had before `Fab: Continued Outside Warp`. Do not remove the label yourself.
