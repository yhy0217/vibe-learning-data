# Shared vs. Repo-Specific Agents

Before touching any files, decide which of these the new agent is — it
changes which repos you need, whether `shared-eng` is involved at all, and
whether the agent can be triggered directly or only via delegation.

| Scope                                                                                                                      | Profile lives in                                                                 | Package registration                                                                                                                                                              | Default callability                                                       |
| -------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------- |
| **Shared / generic** — useful across teams (the reference agent's case)                                                    | `faire-agentic-workflows/<domain>/<name>.yaml`                                   | New/updated entry in `analyze.pkg.yaml`, `visibility: visible`                                                                                                                    | Directly callable as a top-level MCP tool, incl. by a Jira/GitHub trigger |
| **Repo-specific** — only meaningful inside one codebase (e.g. an android release-notes agent, a backend migration-checker) | `<repo>/.agent-profiles/agents/<name>.yaml` (inside that repo, not `shared-eng`) | None if the repo is already one of the five registered (android, backend, datascience, frontend, ios); otherwise add a hidden package entry — see "Adding a brand-new repo" below | Delegation-only by default (see below)                                    |

All shared/generic agents live in `shared-eng` — there is no such thing as a
"generic" agent registered anywhere else. That's the path covered by Steps
1-2 in `SKILL.md` and `references/agent-profile.md` /
`references/package-registration.md`.

## Repo-specific agents

**Where the file goes:** `<repo>/.agent-profiles/agents/<name>.yaml` —
same YAML schema as a shared-eng profile (see `references/agent-profile.md`
for the fields), just physically located inside the target repo. Exception:
`ai-executor` itself uses `agents/` instead of `.agent-profiles/agents/`
(a path override baked into the discovery code — see below).

**Package registration is usually a no-op.** `android`, `backend`,
`datascience`, `frontend`, and `ios` are _already_ registered as `hidden`
packages in `agent-packages/analyze.pkg.yaml`, each pointing at
that repo's own `.agent-profiles/agents` directory. Package discovery reads
every YAML file in that directory automatically — dropping a new file in is
enough. You only need to touch `analyze.pkg.yaml` if the target repo _isn't_
one of those five yet (see "Adding a brand-new repo" below).

**It's delegation-only by default — this is the part people miss.** Those
five packages are all `visibility: hidden`, meaning agents inside them are
_not_ auto-exposed as top-level MCP tools (per the root `CLAUDE.md`:
"hidden packages are delegation-only targets ... not directly callable").
Concretely, this means the agent **can** be called by another agent that
lists the containing package in `depends_on` and delegates to it, but
**cannot** be targeted directly by a Jira/GitHub trigger's `enabledMcps`
entry the way a shared-eng agent can — the trigger calls through the
top-level `ai-executor` MCP server, which only exposes visible-package
agents.

**Always ask whether this actually needs to change before doing anything.**
Delegation-only is the correct end state for most repo-specific agents —
plenty of them are only ever meant to be called by another agent, a
coordinator, or a human running `faire-bot execute-profile` directly. Don't
assume independent event-triggering is needed just because it's possible;
ask the user explicitly: _"does this agent need to fire on its own from a
Jira/GitHub event, independent of any other agent?"_ If the answer is no,
stop here — nothing else to configure.

**If the answer is yes, the default fix is a `delegates:` wrapper — not
flipping the whole package to visible.** This is already a proven,
in-production pattern, not a workaround: the visible `ai-executor` agent
`faire-agentic-workflows/ai-executor/faire_rca.yaml` reaches
repo-specific hidden agents this exact way —

```yaml
delegates:
  - backend:rca_dispatcher
  - frontend:rca_dispatcher
  - ios:rca_dispatcher
  - android:rca_dispatcher
```

`ai-executor`'s own package entry in `analyze.pkg.yaml` already lists
`android`, `backend`, `datascience`, `frontend`, and `ios` in its
`depends_on` — so for any agent in these five repos, no package-level
wiring is needed at all. To make your repo-specific agent independently
triggerable:

1. Add (or extend) a profile in `faire-agentic-workflows/ai-executor/`
   with `delegates: [<repo>:<agent_id>]` pointing at your agent. Prefer a
   new, single-purpose wrapper whose `description`/`input_schema` matches
   your agent's intent exactly — bolting onto an existing multi-purpose
   coordinator's `delegates:` list (as `faire_rca.yaml` does for RCA
   dispatch specifically) only fits when the delegates share a real
   unifying concept; otherwise it dilutes that coordinator's description
   and prompt logic.
2. Wire Step 3's trigger (`jiraTasks.yml`/`githubTasks.yml`) at
   `server_name: "ai-executor", tool_name: "<the-wrapper's-filename>"` —
   same as any shared/generic agent.

This is still a `shared-eng` PR, just a small one (one delegate-only YAML
file, no `analyze.pkg.yaml` edit) — and it leaves every other agent already
in the repo's `.agent-profiles/agents/` untouched and still hidden.

**Do not suggest flipping the repo's whole package to `visibility: visible`**
as a way to solve this. It technically works, but it exposes _every_ agent
already in that repo's directory as a top-level tool, not just the one
you're adding — a shared, repo-wide decision with real blast radius (other
teams' agents becoming directly callable when they were written assuming
hidden/delegation-only semantics, plus top-level tool-name collision risk)
that shouldn't be a side effect of one new agent. Only bring it up at all if
the user explicitly says every agent in that repo's directory should become
independently callable — that's a deliberate, repo-wide call for its owners
to make, not a default recommendation.

## Adding a brand-new repo

If the target repo has no `.agent-profiles/agents` package registered at
all yet:

1. **`shared-eng`:** add a new `hidden` package entry in
   `agent-packages/analyze.pkg.yaml` pointing at
   `../../<repo>/.agent-profiles/agents`, and add that package name to
   whichever visible package(s) should be able to delegate to it (typically
   `ai-executor`'s `depends_on`).
2. **`frontend` (optional, cosmetic):** the internal agent-profile catalog
   UI reads from a hardcoded repo list
   (`FAIRE_REPOS` in `packages/autobots/autobots-shared/src/routers/ai/agent-profiles.ts`).
   Add the repo there if you want profiles in it to show up in that
   directory/listing UI — this has no effect on runtime callability, it's
   purely a discoverability nicety. Note the `REPO_PROFILE_PATH_OVERRIDES`
   map in that same file for repos (like `ai-executor`) whose profiles
   directory isn't the default `.agent-profiles/agents`.
