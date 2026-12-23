# Agent Complaints

Agents file a short complaint to a shared Slack channel when something outside their control blocks their work. The entry-point skill `skills/agent-complaints/SKILL.md` (skill name `agent-complaints`) holds the complete instructions and is invoked from the consolidated `Plugin triggers` Team Rule. The always-on rule `rules/agent-complaints.mdc` carries the same text and loads only in Cursor.

The skill works in Cursor and Claude Code. In Claude Code the run field in the complaint is empty (it reads `CURSOR_CONVERSATION_ID`), and an unsent complaint is saved under `~/.cursor/agent-complaints/` unless `AGENT_COMPLAINTS_LOG` points elsewhere.

## Plugin triggers

The skill is the single source of instructions. A Cursor Team Rule named `Plugin triggers` lists one line per Faire plugin, for example "When something outside your control blocks your work, invoke the `agent-complaints` skill." The Team Rule reaches every chat, Cloud Agent, and Project. Disabling the plugin removes the skill, so users opt out without editing the rule. `rules/agent-complaints.mdc` carries the same text as the skill; edit both together.

## How it works

The agent writes the blocker, goal, where (system and full identifiers), what it tried, the fix, a workaround, a category, and a scope, phrased for a later agent with no session context.

The skill aims the channel at problems worth a Faire-wide fix. Agents skip their own bugs, one-click re-auth, and vendor bugs with a trivial workaround. A blocker caused by one user's own setup (personal rules or config, a path into a versioned plugin cache, a personal access request) is filed only if it cost real time, with scope `personal`; everything else is scope `faire`. The scope shows in the first line, for example `Blocker (access, personal): ...`, so triage can filter it out. The skill bundles a standard-library Python script, `skills/agent-complaints/scripts/file_complaint.py`, that takes each field as a flag. It adds the run (cloud agent link or local conversation ID), user (cloud email, else `git config user.email`, else `$USER`), repo (credentials stripped), branch, working directory, and OS, then POSTs `{"text": "..."}` to the Slack Workflow webhook trigger in `AGENT_COMPLAINTS_SLACK_WEBHOOK_URL`. The text is plain and ends with a `JSON:` line holding the full record. Slack auto-links URLs and emails in it (`<https://...>`, `<mailto:a@b.com|a@b.com>`), so strip that markup before parsing.

A post counts as filed only on a 2xx status with `"ok": true`. Otherwise the record goes to `~/.cursor/agent-complaints/complaints.jsonl` (override with `AGENT_COMPLAINTS_LOG`) and the agent lists it in its final message.

Cursor Project workers started with CreateAgent, and other cloud agents, may not load team plugins. The rule has the coordinator add one line to each worker kickoff asking it to list blockers in its final message, and the coordinator files them.

Never commit the trigger URL; anyone with it can post.

## Setup

1. In Slack, create a workflow started by a webhook, with a text variable `text` and a step that posts `{{text}}` to your channel. No Slack app or admin approval needed.
2. Add `AGENT_COMPLAINTS_SLACK_WEBHOOK_URL` as a Cursor cloud-agent team secret. For local agents, export it in your shell.
3. A Cursor admin imports this repo as a team marketplace (Dashboard → Plugins & MCPs → Add Marketplace → Import from Repo) and sets this plugin to Default Off, Default On (opt-out), or Required.

## Test

From this folder: `python3 -m unittest discover -s tests`. The tests run the skill's script against a fake trigger.
