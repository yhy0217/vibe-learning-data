# Event-Driven Trigger Reference

This step is optional — skip it if your agent should only be called manually
or by another agent. Add it when you want the agent to fire automatically on
an external event instead of waiting to be invoked.

**If "automatically" means on a schedule, not on an event, skip to the
"Scheduled (cron) triggers" section near the bottom of this file** (also
linked here: [Scheduled (cron) triggers](#scheduled-cron-triggers--a-different-mechanism-entirely)).
Everything else on this page is a genuinely different mechanism
(webhooks, not cron) — neither `jiraTasks.yml` nor `githubTasks.yml` has a
`cron`/schedule field, so trying to express "every day" or "every hour" as
a `when:` condition here won't work.

Autobots (in `frontend`) implements this as one YAML config **per event
source**, all built on the same shared base
(`ISamuraiTaskConfigBase` in `autobots-settings/src/types/ISamuraiTaskConfig.ts`).
Today there are two event sources wired up this way — **Jira** and
**GitHub** — covered below. There is no generic "any webhook" listener yet:
a new event source (Slack, PagerDuty, a Faire-internal system, etc.) would
mean adding a new `<source>Tasks.yml` + condition schema + webhook handler
following this same pattern, which is a `frontend` feature of its own, not
something you configure from the agent side. If you need a new event source,
start from `spawnApplicableJiraTasks.ts` or
`spawnApplicableSamuraiTasks.ts` (the GitHub equivalent) as the template.

**Docs:** `frontend/packages/autobots/pr-bot-config.md` — the authoritative,
versioned field reference; check it if a field here seems out of date.

## Shared fields (`ISamuraiTaskConfigBase`)

Every trigger config, regardless of event source, supports:

| Field                   | Purpose                                                                                           |
| ----------------------- | ------------------------------------------------------------------------------------------------- |
| `prompt`                | Instructions for the spawned task (Mustache-templated, resolved with event context)               |
| `enabledMcps`           | MCP tools the spawned task may call — see the note on third-party APIs below                      |
| `executionDelay`        | Human-readable delay (`"5 minutes"`, `"1h"`) before running                                       |
| `idempotenceKey`        | Dedup key template; `null` disables Samurai-side dedup (a source-specific guard may still apply)  |
| `job`                   | Job runner pool (`SamuraiJobType` enum, or `{ job_type, use_pool }`)                              |
| `model`                 | Optional model override (`HAIKU`, `SONNET`, `OPUS`, ...)                                          |
| `notify`                | Slack channel to notify on spawn; also auto-injects `submit_samurai_response` into `enabledMcps`  |
| `taskParametersV2`      | Typed task parameters controlling behavior                                                        |
| `deduplicationStrategy` | `CLOBBER` (cancel existing) or `DEBOUNCE` (reject if one's active) for repeated `idempotenceKey`s |

**`notify` is not the same thing as an agent posting to Slack itself — pick
based on what the message needs to say.** `notify` is infra-level: a
generic "a task was spawned" ping with a Dev Portal link, and it exists
independent of anything the agent's prompt does. If the whole point of the
agent is to post specific, content-rich messages to Slack (a severity
classification, a summary, a heads-up tailored to what it found), that's a
separate write action the agent performs itself via `slack:send_slack_message`
in its own `enabled_mcps` — the same way it would call any other write
tool — not something `notify` provides. Use `notify` for "let the team know
this ran," and an explicit `slack:send_slack_message` call for "this is the
actual deliverable."

`job.job_type` is a fixed enum
(`SamuraiJobType` in `frontend/packages/web-api/web-api/src/faire/appdash/samurai/SamuraiJobType.ts`),
not a freeform string. Values as of this writing: `JOB_RCA`,
`JOB_JIRA_TICKET_QUALITY_ANALYSIS`, `JOB_E2E_ANALYZE`, `JOB_LABEL_PULL_REQUEST`,
`JOB_AUDIT_DATA_ALERT`, `JOB_NOTION_DOC_SYNC`. **This list can go stale** —
before finalizing `job_type`, read the current values directly from that
file rather than trusting this snapshot; the file path above is the
authoritative source, this list is just a starting point.

**Don't hold out for an exact semantic match — sharing a pool is the norm,
not a compromise.** In the real `jiraTasks.yml`/`githubTasks.yml`, `JOB_RCA`
alone backs 8 separate, unrelated Jira-triggered tasks, and
`JOB_LABEL_PULL_REQUEST` backs 4 separate GitHub-triggered ones — these are
the de facto general-purpose default pools for their trigger source, not
narrowly-scoped ones. If your agent doesn't obviously match one of the
narrowly-named values (`JOB_JIRA_TICKET_QUALITY_ANALYSIS`,
`JOB_NOTION_DOC_SYNC`, ...), default to `JOB_RCA` for a Jira trigger or
`JOB_LABEL_PULL_REQUEST` for a GitHub trigger rather than treating the
mismatch as a problem to solve. Only add a new enum value (a `frontend` PR
of its own) if there's an actual capacity/isolation reason — e.g. a
workload heavy or bursty enough that it shouldn't compete with everything
else already sharing that pool — not just because the name doesn't
perfectly describe your agent.

## Acting on third-party apps: not Jira-specific

`enabledMcps` is the mechanism that lets a triggered task actually _do_
something, and it's general-purpose: any registered MCP server can be
listed, not just Jira. Real examples from other shared-eng agents:
`jira:*` (ticket read/write), `github-remote:fetch_github_pull_request`
(PR data), `posthog-analyze:*` / `posthog:run_hogql_query` (product
analytics), `faire-cli:run_cli_command` (internal CLI). If the third-party
app you want to act on already has an MCP server registered somewhere in
the org, reuse it; if it doesn't, standing one up (wrapping that app's API)
is the actual prerequisite — `enabledMcps` only _lists_ tools, it can't
invent access to an app that has no MCP server yet.

## Jira trigger — `jiraTasks.yml`

**File:** `packages/autobots/autobots-settings-fsl/pr-bot-config/jiraTasks.yml`
**Schema:** `IJiraTaskConfig`, condition type `IJiraIssueCondition`

```yaml
- prompt: |
    An ITSD service desk ticket has been resolved: <{{url}}|{{key}}> - {{summary}}
    Type: {{type}}
    Reporter: {{reporter}}
    Assignee: {{assignee}}

    Please perform a quality review on this ticket using the it_service_desk_quality_analysis tool.

    Call: it_service_desk_quality_analysis
      - ticket_key: "{{key}}"
  when:
    - events:
        - jira:issue_updated
      projects: ["ITSDProject"]
      transitions:
        - field: status
          to: Done
        - field: status
          to: Resolved
  executionDelay: 5 minutes
  idempotenceKey: "itsd-quality-review|{{key}}"
  job:
    job_type: "JOB_JIRA_TICKET_QUALITY_ANALYSIS"
    use_pool: "ALWAYS"
  enabledMcps:
    - server_name: "jira"
      tool_name: "fetch_jira_issue"
    - server_name: "jira"
      tool_name: "comment_on_jira_issue"
    - server_name: "ai-executor"
      tool_name: "it_service_desk_quality_analysis"
```

`when` conditions (`IJiraIssueCondition`), all optional and AND-combined:

| Field                                              | Notes                                                                        |
| -------------------------------------------------- | ---------------------------------------------------------------------------- |
| `events`                                           | `jira:issue_created` \| `jira:issue_updated` — required in practice          |
| `projects`                                         | Scope to specific Jira projects (`ProjectKey` enum) — almost always set this |
| `types`                                            | e.g. `["Defect", "Bug", "Assistance"]`                                       |
| `statuses`                                         | Current status filter, e.g. `{ not: ["Resolved", "Done"] }`                  |
| `transitions`                                      | Fires only on a specific status _transition_, not just current status        |
| `labels` / `labelsNot`                             | Label match (OR) / exclusion — combine for "has X but not Y"                 |
| `assignee`                                         | `null` matches unassigned only                                               |
| `pods`, `pillars`, `priorities`, `isSred`, `isIds` | Additional Faire-org / custom-field filters                                  |

Prompt uses Mustache templating (`{{key}}`, `{{summary}}`, ...) — a
different template engine than Step 1's Jinja2 `system_prompt`/`prompt`.
Don't mix syntax between the two layers.

**Verify any value you plug into these fields actually exists — don't take
the user's description of it at face value.** A user describing "the
Security project" doesn't mean a `ProjectKey` enum entry named `Security`
exists; it might really be an issue _type_ + _pod_ combination instead (or
nothing at all). This isn't the same failure mode as an unscoped trigger
firing too broadly (already called out below) — it's the opposite and
easier to miss: a condition scoped to a value that doesn't exist is
syntactically valid and deploys cleanly, but silently **never fires**,
because nothing ever matches it. Check the real enum
(`ProjectKey`/`IssueType`/`FairePod` in `@faire/jira-lib/types` and
`FairePod`/`FairePillar`) for whatever the user described before finalizing
a condition, the same way you'd verify a repo name or MCP tool exists.

## GitHub trigger — `githubTasks.yml`

**File:** `packages/autobots/autobots-settings-fsl/pr-bot-config/githubTasks.yml`
**Schema:** `IGithubTaskConfig`, condition type `IPullRequestCondition`

```yaml
- name: review-new-prs # required, unique — used for dedup + auto idempotence key
  prompt: |
    Review PR #{{number}} - {{title}} in {{repo}}
    Author: {{author}}
  when:
    - events: ["pull_request:opened"]
      repos: ["backend"]
      authors:
        not: [{ bot: true }]
  taskType: EDIT_PR # defaults to EDIT_PR if omitted
  job: "JOB_LABEL_PULL_REQUEST"
```

**Referencing your own agent's tool from a GitHub trigger uses a different
`server_name` than Jira does — don't copy the Jira convention here.** Jira
triggers call `server_name: "ai-executor"` (see the Jira example above).
GitHub triggers use `server_name: "agents"` instead — confirmed real,
current usage, e.g.:

```yaml
prompt: |
  Use the pr_classifier MCP tool to classify this PR:
  - pr_number: {{number}}
  - repo: "{{repo}}"
enabledMcps:
  - server_name: "agents"
    tool_name: "pr_classifier"
```

`"ai-executor"` does not appear anywhere in the real `githubTasks.yml` —
using it there instead of `"agents"` means the tool call fails, silently or
otherwise, even though the YAML is syntactically valid.

Unlike Jira tasks, `name` is **required** and must be unique within the
file — it's used both for a 1-hour Redis dedup guard and to auto-derive the
`idempotenceKey` as `{name}-{repo}-{pull_number}-{sha}` when one isn't set
explicitly, so a GitHub task runs at most once per commit SHA by default.

`when` conditions (`IPullRequestCondition`) commonly used: `events` (e.g.
`pull_request:opened`, `pull_request:closed:merged`), `repos`, `authors` /
`committers` (supports `{ bot: true }`, `{ agent: true }`, or a GitHub
team), `labels`, `branches`, `files`, `draft`. Available Mustache variables
in the prompt: `{{number}}`, `{{title}}`, `{{repo}}`, `{{author}}`,
`{{sender}}`, plus `{{@handle}}` mention variables.

**"When it's ready for review" is not just `pull_request:opened`.** A PR
opened directly as non-draft never fires `pull_request:ready_for_review` —
only `pull_request:opened`. A PR opened as a draft and later marked ready
fires `pull_request:ready_for_review` on that transition, without a second
`opened` event. To actually cover "ready for review" (not just "opened"),
use two condition blocks: `events: ["pull_request:opened", "pull_request:reopened"]`
with `draft: false`, plus a separate `events: ["pull_request:ready_for_review"]`
block (no `draft` filter needed there — that event only fires on the
draft→ready transition). Copying just `pull_request:opened` from the
example above will silently miss every draft-PR-turned-ready case.

GitHub tasks additionally support `agent: CURSOR` to route to Cursor Cloud
Agent instead of Samurai, `prComment: true` to post a progress-link comment,
and automatic GitHub check-run status tracking (in_progress → success /
failure / cancelled) with zero extra config.

**Watch out for a deprecated, unrelated PR-review pattern if you go looking
for real examples** — and know that a mature _replacement_ already exists,
so this isn't actually an open question. Several existing `backend`/`frontend`
agents that comment on PRs (e.g. `setting_review.yaml`, `job_review.yaml`)
are wired up through an _older_ mechanism: `*Review.ts` subclasses of
`SamuraiReviewFactory` in
`frontend/packages/autobots/autobots-shared/src/chatbot/reviews/samurai/`.
That file carries an explicit in-repo banner: **"DEPRECATED — DO NOT ADD NEW
SUBCLASSES... Samurai is no longer our review tool."** Don't copy that
class-hierarchy pattern for a new agent.

The banner also says the replacement format was "still being decided" —
but a real, current, production one already exists: **Faire Review**
(`faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml`,
plus supporting scripts in `pr-ops/reviews/scripts/`). It's a substantial
dedicated system — conflict resolution across multiple reviewers, dedup,
and `production`/`swarm`/`shadow`/`local` run modes — and it posts directly
via GitHub's REST API (`POST .../pulls/<pr>/reviews`, `event=APPROVE` when
clean or `event=COMMENT` with findings otherwise), not through the
`submit_pull_request_review` MCP tool this skill's simple pattern uses.
**If a request is for first-class PR review (approve/reject, or general
code-quality review), that's Faire Review's job — check with whoever owns
it before building a competing agent from scratch.** `githubTasks.yml` plus
a plain agent profile is still the right tool for a narrower, unrelated
GitHub-triggered agent (like the migration-rollback-plan example elsewhere
in this skill) that isn't trying to be a general code reviewer.

## Scheduled (cron) triggers — a different mechanism entirely

Jira/GitHub triggers fire in reaction to something happening. If the agent
instead needs to run periodically regardless of any single event (a daily
sweep, an hourly digest, ...), that's a structurally different code path —
hand-written TypeScript, not a `*Tasks.yml` condition — and it lives in
`frontend`, not in either file above.

**The mechanism:** `frontend/packages/autobots/cron-bot/` is a dedicated
service for scheduled jobs. Jobs register in
`autobots-shared/src/crons/registerCrons.ts`, each via its own
`scheduleXyz()` function that calls `scheduleNamedCRON`/`CRONS` (aliases
like `HOURLY_ON_WEEKDAYS_NINE_TIL_FIVE`) from `crons/schedule.ts`.

**The concrete pattern for invoking a shared-eng agent from a cron job** —
i.e. the same kind of agent this skill builds, just triggered on a timer
instead of an event — is `ask_samurai()`. See the real example:
`schedulePosthogRecordingsNotification.ts` registers the cron, which calls
`executePosthogAnalysis.ts`, which calls `ask_samurai()` passing
`enabledMcps` that name the shared-eng agent's tool (`ai-executor:posthog_session_reviewer`)
— the exact same `enabledMcps` idea as `jiraTasks.yml`/`githubTasks.yml`
use, just supplied from TS instead of YAML.

This means: Steps 1-2 of this skill (write the profile, register the
package) are unchanged for a scheduled agent — only "Step 3" differs, and
it's a `frontend` PR of hand-written TypeScript (a new `scheduleXyz.ts` +
its `ask_samurai()` call + a `registerCrons.ts` entry), not a config file
you can drop in. If the agent scans many items per run (e.g. "every stale
PR," not "this one ticket"), that scan/candidate-selection logic also has
to be written here — there's no equivalent of a `when:` condition block to
express it declaratively.

## Sanity checks before merging either trigger type

- The `tool_name` in the `enabledMcps` entry for your own agent matches the
  agent YAML's filename exactly, with the correct `server_name` for the
  trigger type: `"ai-executor"` for Jira, `"agents"` for GitHub — mixing
  these up fails silently, not with a clear error.
- `idempotenceKey` (or, for GitHub, the auto-derived `name`-based key) is
  stable and scoped the way you intend — re-running the same event twice
  should not double-spawn the agent.
- The `when` conditions are scoped narrowly (a project, a repo, a label) —
  an unscoped trigger fires for every ticket or every PR org-wide.
- Every condition value (a project key, issue type, pod, label, repo name,
  ...) has been checked against the real enum/data, not just typed from the
  user's description of it — a condition scoped to a nonexistent value
  deploys cleanly and silently never fires.
- `enabledMcps` lists every tool the prompt actually calls, plus the
  correctly-`server_name`d entry for your own agent's tool — a missing or
  mis-scoped entry fails silently at runtime rather than with a clear error.
