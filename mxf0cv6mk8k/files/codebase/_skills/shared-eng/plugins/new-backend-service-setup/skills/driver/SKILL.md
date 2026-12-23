---
name: driver
description: >-
  Orchestrate the end-to-end New Service Setup for a backend service by
  sequencing the individual setup sub-skills, reading live state to decide
  what's next, and pausing for human/Spacelift actions. Use whenever someone
  wants to be walked through standing up a whole new service — phrases like
  "set up a new service", "walk me through new service setup", "run the new
  service setup for <name>", "start the service setup", "onboard a new backend
  service end to end", or when they point at the New Service Setup Linear
  template/project. It works with OR without a Linear project. For a single
  step (just CI, just the DB), call that sub-skill directly instead.
metadata:
  product_area: INFRA
  id: 953b7771-67cc-4543-883a-aa79ed2ff15a
  version: 1
---

# New Service Setup Driver

Walk a user through standing up a new backend service by orchestrating the setup
sub-skills. This driver **owns the ordering and the pause points**; it does not
reimplement any step — each unit of work lives in its own sub-skill. Think of it
as a resumable "what's next?" loop, not a script that runs start-to-finish.

## Entry — link or name (ask only if absent)

Resolve the target in this order, and only fall through when a step yields
nothing:

1. **Explicit in the current prompt** — a Linear project link or service name in
   the message (e.g. "resume the `misc` setup" or a pasted project URL). Use it
   directly and **do not ask**. This is the common resume case: the driver is
   stateless between runs, so the user re-supplies the link/name, and re-prompting
   for what they just gave is friction.
2. **Implicit from this session's context** — the request is vague ("create a new
   service", "let's continue with the new service creation") but a service name or
   Linear project was already established earlier in **this same session** (an
   earlier sub-skill run or a prior turn). Don't ask blank — **confirm** it:
   _"Continue with `<name>`?"_ and proceed on yes.
3. **Nothing in prompt or session** — ask:
   **"Give me the Linear project link, or just the service name."**

- **Service name only** → run the flow with no Linear tracking. Validate the name
  (≤16 chars, permanent). This is the "no project" path.
- **Project link** → read the project to grab the service name, and **also update
  issue status** as you complete work (see "Linear is write-only" below). This is
  the "with project" path.
- If both are given and the names differ, surface both and ask the user which is
  correct; treat their choice as authoritative and thread it as `service_name`.

Thread the resolved `service_name` down to every sub-skill so they don't re-ask.

Also ask up front: **does this service need a database?** — `none` (the default;
most new services start with no DB access), `fresh MySQL`, `share existing MySQL
(monolith)`, `CockroachDB`, `DynamoDB`, or — only for a monolith extraction
migrating onto CockroachDB — **both** share-existing MySQL and CockroachDB
together (see `database-setup`'s dual-DB combination). Only route into
`database-setup` if they pick one of the non-`none` options (it handles all
four DB types, plus that one verified combination). If `none`, mark the DB step
`n/a` and never walk the user into it — they can add it later by running
`database-setup` directly.

## Tools / integrations needed

- **Linear MCP** — to read the project (when a link is given) and write issue
  status. Not needed on the name-only path.
- **GitHub** — the sub-skills open PRs across `backend` and `platform-configs`.
- Each sub-skill lists its own additional needs (Spacelift, Datadog, Buildkite,
  MySQL access, HTTP); the driver just sequences them.

## Core principle: live state is the source of truth

Every invocation does one loop:

1. **Read the real world**, not memory and not Linear. Each sub-skill self-checks
   on entry and reports status before doing work, so you invoke it normally — it
   no-ops and reports `done` if already complete. You don't need a separate
   "check" call; just don't skip the invocation.
2. **Compute the next ready node(s)** from the DAG below (unblocked + not done).
3. **Invoke that sub-skill** (delegate — never inline its logic).
4. **Hit a human gate → stop cleanly.** Before stopping, always print the full
   status table (step → state [`done` / `blocked` / `n/a`] → PR/stack link) so the
   user sees exactly where things stand and what action unblocks the next run.
   State precisely what the human must do and how to resume (re-run this driver).
   A pause is an exit in a `blocked` state, never a busy-wait.

Because the driver is stateless between runs and re-derives from live state, it's
safe to re-run any number of times — sub-skills self-check and no-op if already
done. Multi-day gaps (CI soak, keyset bot PR, Spacelift confirms) are handled by
this stop-and-resume model.

### Linear is write-only

When a project link is given, the driver **writes** issue status to mirror what
actually happened, but **never reads** issue status to decide what to do. If the
board is stale or hand-edited, the driver still does the right thing from live
state, then overwrites the status to match. The board can't lie the driver into
skipping real work. When a sub-skill reports it satisfied several issues (e.g.
`scaffold` covers both the ECR and barebones issues), mark **all** of
them.

## The DAG

Arrows = "must complete before". Sub-skills in `code font`; manual steps plain.

```text
confirm name (≤16 chars)  ─ manual
design doc (#backend-services-help)  ─ manual
        │
        ▼
`scaffold`   (provides code + ECR)
        │
        ├──►  `buildkite-ci`   (needs code + ECR; re-entrant, CI soak)
        │
        ▼
`provision-infra`   (deploy scaffolding; DB-agnostic)
        │
        ├──►  `database-setup`   (if DB needed)
        ├──►  `observability`
        ├──►  Slack channel ─ manual
        ├──►  keysets PR ─ manual (bot auto-merge)
        │
        ▼
`release-tool-onboard`
        │
        ▼
trigger + confirm first deploy (release-tool UI) ─ manual
        │
        ▼
`expose-web-api`   (needs a deployed, running service)
        │
        ▼
services directory ─ manual   ·   launch checklist ─ manual
```

Runnable in parallel once `provision-infra` lands: `database-setup`,
`release-tool-onboard`, `observability`. `buildkite-ci` is off the
critical path (its soak blocks nothing else). Manual/no-skill steps are surfaced
to the user, not automated: name confirmation, design doc, Slack channel,
keysets PR (verify the bot's auto-merged PR landed), services directory, launch
checklist.

**`release-tool-onboard` done ≠ deployed.** Its completion criterion is the
service being _selectable/deployable_ in release-tool — no skill here actually
triggers a deploy. Before invoking `expose-web-api` (or judging
`observability`'s logs/metrics, which also need a running service),
confirm with the user that they've triggered at least one deploy via the
release-tool UI and it succeeded. If not, stop and surface that as the next
manual action rather than invoking `expose-web-api` against a service that was
never actually deployed.

## Sub-skill map (name → what it does)

| Sub-skill              | One line                                                               |
| ---------------------- | ---------------------------------------------------------------------- |
| `scaffold`             | Backend code skeleton + ECR repo                                       |
| `buildkite-ci`         | CI pipeline (test mode → required)                                     |
| `provision-infra`      | platform-configs deployment scaffolding                                |
| `database-setup`       | Fresh MySQL, share existing MySQL (monolith), CockroachDB, or DynamoDB |
| `release-tool-onboard` | Make it deployable (FAIRE_RELEASE)                                     |
| `expose-web-api`       | Endpoints/protos via web-api                                           |
| `observability`        | Datadog log index + Prometheus                                         |

Manual (no skill): name confirmation, design doc, Slack channel, keysets (bot),
first deploy (release-tool UI), services directory, launch checklist.
(CockroachDB is handled by `database-setup` Mode C, not manual.)

## Human action / pause points to expect

Surface each clearly and stop until the post-condition is true on the next run:

- **PR review + merge** — the most frequent pause, and it applies to **every**
  sub-skill: they open PRs but never merge them. A sub-skill reporting `pr-open`
  means the next dependent step is blocked until a human reviews and merges, since
  each step checks for the merged **artifact**, not the PR. Surface the PR links
  and say plainly that they need review + merge before the run can continue. Note
  this comes _before_ any Spacelift confirm below — those are a second, separate
  action that only happens after the merge.
- **Spacelift confirms** — production stacks pause for a manual Confirm (often
  more than one, per prod workspace / per env). `provision-infra`,
  `database-setup`, `release-tool-onboard`, `expose-web-api` all can trigger
  these.
- **CI soak** — `buildkite-ci` phase 1 ends with a 1–2 day hand-back.
- **On-duty apply** — `observability` log-index PR is applied by the
  platform on-duty engineer.
- **First deploy** — `release-tool-onboard` only makes the service selectable
  in release-tool; nothing here triggers an actual deploy. Confirm the user has
  triggered and confirmed one via the release-tool UI before invoking
  `expose-web-api`.
- **Design doc** — a gate on `scaffold`, the very first executable step.
  Before invoking it, ask: _"Has the design doc been shared in
  #backend-services-help (data storage, APIs, tasks)?"_ It's what determines the
  DB choice and whether anything gets exposed via web-api, so don't scaffold ahead
  of it. If the user says it's not done, stop there — that's the next action.
- **Manual steps** — Slack channel, keysets-bot PR confirmation, services
  directory, launch checklist.

## Expected environment

This flow spans two repos: most sub-skills' work is in `platform-configs`, and
`scaffold` / `expose-web-api` also need `backend`. **Run
this from an environment where both are checked out** (e.g. side by side under
one parent directory).

Check for both, once, up front, and pass the paths to the sub-skills that need
them. A run starting from scratch needs both — `scaffold` is never
skippable and needs `backend`, and nearly every other step touches
`platform-configs`. On a **resume**, only require what the steps still to do
actually need: if scaffolding already landed, a missing `backend` doesn't block
the remaining platform-configs work.

**If a repo a remaining step needs is missing, stop and tell the user which one
and why** — don't clone it. A missing repo means the environment isn't set up for
this work, and cloning hides that: a bare clone can read files but has no Bazel
cache, no toolchain, and no Spacelift/terraform context, so the run fails later
and further from the cause. It also creates a second checkout that diverges from
the user's real one. Ask them to point at the existing path or set the repo up
first.

Reading one or two files to answer a state check (does `ecr.tf` already have the
entry?) doesn't need a checkout at all — use GitHub code search / file fetch for
that.

## How to run each step

Invoke each sub-skill through the **Skill tool**, by its name (e.g. the
`scaffold` skill), passing `service_name` as input plus `mode`/`pillar`
when that sub-skill's SKILL.md lists them. Read the sub-skill's SKILL.md for its
state-check contract and required inputs before calling — don't duplicate its
logic here.

After it returns, record its reported per-issue outcomes. If a project link was
given, write those to Linear: for each `{issue, status}` the sub-skill reports,
use the Linear MCP to set that issue's state — and when one sub-skill covers
several issues (e.g. `scaffold` → both the ECR and barebones issues),
update all of them in one pass.

## Completion

Setup is done when every **applicable** sub-skill reports `done` from live state
and the manual steps are checked off. Optional/conditional branches that the
service doesn't need are marked `n/a` (skipped) and **excluded from the done
condition** — don't run a skill just to satisfy the gate. In particular:

- `database-setup` — `n/a` if the design says the service needs no database.
- `observability` Prometheus part — `n/a` if there are no custom metrics
  (the log-index part is still required).
- `expose-web-api` — `n/a` if the service exposes nothing via web-api.
- Manual keysets / Slack / etc. — `n/a` when they don't apply.

So the gate is: every applicable sub-skill is `done` and every skipped one is a
deliberate `n/a`. A no-DB, no-web-api service can legitimately reach complete
without ever running those skills. **No-ops are never silent:** whenever a step is
already done or `n/a`, still list it in the status table (format in "Core
principle" above) with that state and a one-line reason, so the user sees the
decision was made, not missed.
