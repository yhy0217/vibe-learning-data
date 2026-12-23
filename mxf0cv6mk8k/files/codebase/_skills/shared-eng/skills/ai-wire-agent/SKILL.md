---
name: ai-wire-agent
description: Wires an already-authored Faire agent profile into the system — registers it as a callable MCP package, adds an automatic trigger (Jira, GitHub, or a cron schedule), and tests it locally with a dry run before merging. Use once an agent profile YAML exists (including right after using ai-create-agent to write one) and you need it to actually become callable or fire automatically — registering a new or existing domain's package in analyze.pkg.yaml, wiring a Jira/GitHub webhook or a scheduled cron job, deciding between a shared vs. repo-specific agent, or debugging why an existing agent isn't discovered as an MCP tool or isn't firing on its trigger. Not for writing the agent profile YAML's fields/prompts/DAG from scratch — see ai-create-agent for that.
metadata:
  product_area: AI_TOOLS
  id: 672f6902-f636-4804-903f-739dba89b00d
  version: 1
---

# Wiring an Agent Into Faire

Authoring the agent profile YAML is only step one. A fully wired agent
spans two repos and three more layers on top of that, each independently
necessary — a profile with no package registration is just a file nobody
can call, and a registered package with no automation trigger only runs
when invoked manually.

| Layer                | Repo         | What it does                                                                                       |
| -------------------- | ------------ | -------------------------------------------------------------------------------------------------- |
| Agent definition     | `shared-eng` | The profile itself — see **ai-create-agent** for authoring it                                      |
| Package registration | `shared-eng` | Makes the agent callable as an MCP tool from `ai-executor`                                         |
| Automation trigger   | `frontend`   | Fires the agent automatically on an event (Jira ticket change, GitHub PR event) or a cron schedule |

This skill covers the last two layers, plus local testing, plus the
decisions that come before either (is this even a new agent, and where
should it live). It assumes a profile already exists or is being written
alongside this — for the profile's own fields, DAG features, templating,
and best practices, use **ai-create-agent**.

The reference implementation used throughout is the **IT Service Desk
Quality Analysis** agent
(`faire-agentic-workflows/it-support/it_service_desk_quality_analysis.yaml`),
a **shared/generic** agent, plus its real trigger in `frontend`'s
`jiraTasks.yml`. Point a fresh session or teammate at the real files for
the full, current version — the bundled reference files excerpt and
explain them, they don't replace reading the source.

## Check for prior art first

Before deciding where a new agent goes, check whether something already
covers the need — a redundant agent is expensive to notice and unwind
later, and Faire already has substantial existing agents for common
requests. Search `faire-agentic-workflows/` (all domains, not just the one
that seems closest) and, if this looks repo-specific, the target repo's own
`.agent-profiles/agents/` directory.

**Code review is the case to know by name.** If the request is any form of
"review PR code changes" — quality checks, approve/reject, inline comments
— Faire already has a substantial production system for exactly this:
**Faire Review**, in `faire-agentic-workflows/pr-ops/`. It's a different,
larger system than anything this skill's simple pattern builds. See
`references/event-triggers.md`'s GitHub trigger section for what it actually
is and how it works, and check with the user whether they want to
extend/point at that instead of building a narrower, competing agent from
scratch. A genuinely separate, narrower need (e.g. a single-purpose check
unrelated to general code review) is a fine reason to still build something
new here — just make that call deliberately, having actually checked, not
by accident.

If nothing existing fits, continue below.

## Step 0 — Decide: shared or repo-specific?

**Shared/generic** — useful to more than one team, potentially triggered by
Jira/GitHub directly. Lives in this repo (`faire-agentic-workflows/<domain>/`),
following Steps 1-2 as written. This is the common case and what the rest
of this file assumes.

**Repo-specific** — only meaningful inside one codebase (e.g. an
android-only release-notes agent). Goes in
`<repo>/.agent-profiles/agents/<name>.yaml` _inside that other repo_, not
here. `android`, `backend`, `datascience`, `frontend`, and `ios` already
have this wired up, so for those five, Step 2 is usually a no-op — just
drop the file in. The catch: agents there are **delegation-only by
default** (not independently callable by a Jira/GitHub trigger) unless
another visible agent explicitly delegates to them — and that's usually
fine, so don't assume otherwise. Ask the user whether this one genuinely
needs to fire on its own from an event, independent of any other agent; if
so, the fix is a small `delegates:` addition here, not flipping the whole
repo's package visible. Read **[references/repo-scope.md](references/repo-scope.md)**
before starting if this is your case — it covers the delegation mechanics,
what changes if the target repo isn't one of the five yet, and exactly how
to wire independent triggering when it's actually needed.

## Before you start

Repo-specific agents need the target repo on disk (not just this one) —
don't assume it's checked out just because this repo is. Even then,
recommend having that repo available regardless: a repo-specific agent can
end up needing a small edit here later if it turns out to need independent
event-triggering (see `references/repo-scope.md`'s `delegates:` fix), and
discovering that gap mid-task, after the agent already seemed done, is
worse than checking for it up front. Step 3 (if used) needs `frontend` too.

If a repo you need isn't available in this session, stop and ask the user
where it lives or to open/clone it — do not guess a path.

Separately, later on: if a write attempt fails with a permission or sandbox
error, that's expected for paths outside this project, not a sign the repo
is missing — surface the error and the intended write path to the user and
wait for approval before retrying, don't silently retry or give up.

## Step 1 — Write the agent profile YAML

Use **ai-create-agent** for the profile's fields, DAG features
(`depends_on`, `when`, loops), templating, model/permission-mode choices,
and its "is this a good agent candidate" and review checklists — that
skill covers profile authoring in more depth than this one does.

This skill's own **[references/agent-profile.md](references/agent-profile.md)**
only adds what that one doesn't: a verified real example of writing to
GitHub (not just Jira), guidance on scaling `dry_run` caution to how
reversible the write action is, and a heads-up about the reference file's
prompt style. Read it alongside ai-create-agent, not instead of it.

One thing worth restating regardless of which reference you're following:
the `description` field deserves the most care — it's what ai-executor
uses to decide whether to invoke this agent as a tool at all, so a vague
description means the agent gets skipped or called with the wrong inputs.

## Step 2 — Register the agent package

**File:** `agent-packages/analyze.pkg.yaml`

**Check whether your domain already has a package before adding anything.**
If another agent already lives in the same `faire-agentic-workflows/<domain>/`
directory (e.g. adding a second IT-support agent alongside
`it_service_desk_quality_analysis.yaml`), that domain's package already
exists — package discovery reads every YAML file in a registered directory
automatically, so dropping your new file in is the entire step. Only add a
new package entry if this is genuinely a new domain.

If it is a new domain: add a package entry pointing at it, then — this is
the step people forget — add that package's name to `ai-executor`'s own
`depends_on` list in the same file. The package system exists to prevent
tool-name collisions across domains, so a package that isn't declared as a
dependency simply never loads, with no error.

Set `visibility: visible` for **shared/generic** agents callable directly
(by a human, another agent, or an automation trigger); use `hidden` only
for agents that should be reachable exclusively via another agent's
`depends_on`. **For repo-specific agents, leave the package `hidden` even
if it needs independent triggering** — that's handled via a `delegates:`
wrapper in a shared-eng profile (see `references/repo-scope.md`), not by
flipping visibility, which would expose every other agent already in that
repo's directory as a side effect.

The resulting MCP tool name is derived from the **YAML filename**, not the
`name:` field inside it — keep this in mind for Step 3.

Read **[references/package-registration.md](references/package-registration.md)**
for the current package list and the visible/hidden distinction in detail.

## Step 3 — Add an automation trigger (`frontend`) — optional

Skip this step if the agent should only run when called manually or
delegated to by another agent. If instead it needs to run **on a schedule**
(daily, hourly, ...) rather than in reaction to an event, that's a
different mechanism entirely — skip straight to `references/event-triggers.md`'s
"Scheduled (cron) triggers" section rather than trying to express a
schedule as a `when:` condition below (there's no field for it).

Autobots (in `frontend`) spawns agent runs off external events through one
YAML config per event source, all sharing a common base schema
(`ISamuraiTaskConfigBase`). Two sources are wired up today:

- **Jira** — `packages/autobots/autobots-settings-fsl/pr-bot-config/jiraTasks.yml`,
  fires on ticket create/update/transition (the IT Service Desk Quality
  Analysis reference agent uses this).
- **GitHub** — `packages/autobots/autobots-settings-fsl/pr-bot-config/githubTasks.yml`,
  fires on PR/issue events (opened, merged, labeled, ...), and can route to
  either Samurai or Cursor Cloud Agent.

Both share the same shape: a Mustache-templated `prompt` (a different
template engine than the profile's own Jinja2 — don't mix syntax between
the two layers), `when` conditions scoping which events fire it, an
`executionDelay` (give the source system time to finish writing event
history before the agent reads it), an `idempotenceKey`/dedup guard to
prevent duplicate runs when the same webhook fires twice, a `job.job_type`
(a fixed enum selecting which Samurai runner pool executes the task — not
freeform), and `enabledMcps` listing every tool the prompt calls plus an
`ai-executor` entry naming your agent's tool from Step 2.

There's no generic "fire on any webhook" listener yet — wiring up a new
event source (Slack, PagerDuty, an internal system) means adding a new
`<source>Tasks.yml` following this same pattern, which is a `frontend`
feature of its own, not a config-only change.

Read **[references/event-triggers.md](references/event-triggers.md)** for the
full condition schemas for both sources, the current `job_type` enum
values, why `enabledMcps` isn't Jira-specific, and a pre-merge checklist.

## Step 4 — Test locally before merging

Run the profile directly with `faire-bot` (`ai-executor`'s CLI) instead of
waiting for a real trigger event to fire. Run this from the `shared-eng`
repo root (not a subdirectory you may have `cd`'d into during earlier
steps) — the path below is relative to there:

```bash
# Path is relative to the shared-eng repo root — run this command from there.
# Example: faire-agentic-workflows/it-support/it_service_desk_quality_analysis.yaml
poetry run faire-bot execute-profile faire-agentic-workflows/<your-domain>/<your-agent-name>.yaml \
  --template-var dry_run=true \
  --permission-mode default
```

`--template-var key=value` is repeatable — pass every input your `dry_run`
path needs (e.g. `--template-var dry_run=true --template-var debug=true`) so
you can inspect the agent's reasoning and any `.scratchpad/` artifacts
without it writing to Jira, GitHub, or whatever third-party app it targets.
Never pass `--permission-mode bypassPermissions` just to make a local run go
faster — a dry run that needs it usually means the profile isn't actually
gating its write calls behind `dry_run` in the prompt.

Only merge once a dry run against a real (or representative) input produces
the output you expect.

## Checklist

- [ ] Decided shared vs. repo-specific — see Step 0
- [ ] Agent profile YAML with `name`, `author`, `tags`, a precise
      `description`, `input_schema`, `defaults`, `operations`, in the right
      location for that choice (see ai-create-agent)
- [ ] Package entry in `agent-packages/analyze.pkg.yaml`, and that package
      name added to `ai-executor`'s `depends_on` — shared agents only;
      repo-specific agents in an already-registered repo skip this
- [ ] Repo-specific only: confirmed whether delegation-only callability is
      fine, or whether a trigger/wrapper is needed per `references/repo-scope.md`
- [ ] `frontend` (if automating): a `jiraTasks.yml` or `githubTasks.yml`
      task with scoped `when` conditions, `executionDelay`,
      `idempotenceKey`, `job.job_type`, and a complete `enabledMcps` list
- [ ] Jira trigger: `enabledMcps` entry uses `server_name: "ai-executor"` and
      `tool_name` matches the agent YAML's filename exactly (no `.yaml`,
      correct underscores)
- [ ] GitHub trigger: `enabledMcps` entry uses `server_name: "agents"` (not
      `"ai-executor"`) and `tool_name` matches the agent YAML's filename
      exactly — using `"ai-executor"` here fails silently
- [ ] `enabledMcps` lists an MCP server for every third-party app the agent
      actually touches — if one doesn't exist yet for that app, standing it
      up is a prerequisite, not something the trigger config can paper over
- [ ] Dry-run tested locally via `faire-bot execute-profile ... --template-var dry_run=true`
      before merging any of the above

## Common failures

- **"Agent not found" / tool never gets called** — almost always a missing
  `depends_on` entry in Step 2, not a problem with the YAML itself.
- **Trigger never fires** — check the `when` conditions are actually scoped
  to match your event (right `projects`/`transitions` for Jira, right
  `repos`/`events` for GitHub), and that any condition value (a project key,
  issue type, pod, label, ...) actually exists rather than being a
  never-satisfiable typo of the user's description.
- **Trigger fires but tool call fails silently** — `enabledMcps` in the
  trigger config is missing an entry the prompt actually calls, or the
  `tool_name` doesn't match the agent's filename.
- **Wrong or removed `job_type`** — `SamuraiJobType` values can be added or
  removed; use `github-remote:fetch_github_file_contents` to read
  `frontend/packages/web-api/web-api/src/faire/appdash/samurai/SamuraiJobType.ts`
  directly before finalizing `job_type` rather than relying on the snapshot
  in `references/event-triggers.md`. If GitHub MCP access isn't available,
  ask the user to paste the current enum values instead of guessing.
- **Agent can't act on the third-party app you want** — check an MCP server
  for that app is actually registered and listed in `enabled_mcps`; wanting
  to act on a new app (not Jira/GitHub/PostHog/...) means someone needs to
  stand up an MCP server for its API first, which is a separate piece of
  work from writing the agent profile.
- **Agent writes to the external system during a "dry run"** — the `dry_run`
  guard is only as good as the prompt; verify both the `system_prompt` and
  every operation `prompt` gate the actual write call (Jira comment, GitHub
  review, Slack message, ...), not just one of them.
- **Repo-specific agent can't be reached by a trigger or another team** —
  expected if its package is `hidden` (the default for per-repo packages);
  it's delegation-only, which is correct unless the user actually needs
  independent triggering. See `references/repo-scope.md` for the `delegates:`
  fix — don't reach for flipping the whole package visible.
