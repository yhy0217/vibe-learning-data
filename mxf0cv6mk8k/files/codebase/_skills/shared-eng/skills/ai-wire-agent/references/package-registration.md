# Package Registration Reference

> This file covers **shared/generic** agents (living in `shared-eng`). If
> you're registering a **repo-specific** agent (living inside
> `<repo>/.agent-profiles/agents/`), read
> [repo-scope.md](repo-scope.md) instead — registration there is usually a
> no-op, but the callability rules are different.

Once the agent profile YAML exists, it's just a file — nothing can call it
until it's registered as a package. This is what turns it into a callable
MCP tool inside ai-executor. Registration happens in one file:
`agent-packages/analyze.pkg.yaml`.

## Current structure (live file, abridged)

```yaml
resolve_paths_from: package-file

packages:
  - name: ai-executor
    path: ../faire-agentic-workflows/ai-executor
    visibility: visible
    depends_on:
      - android
      - backend
      - datascience
      - frontend
      - ios
      - ai-executor-settings
      - shared-e2e-ops
      - shared-issue-ops
      - shared-pr-ops
      - shared-it-support-ops # <- a brand-new domain's package name would go here

  - name: android
    path: ../../android/.agent-profiles/agents
    visibility: hidden # per-repo agents: delegation-only, not top-level tools

  # ... backend, frontend, datascience, ios follow the same hidden pattern ...

  - name: shared-it-support-ops
    path: ../faire-agentic-workflows/it-support # <- adding a 2nd it-support agent? nothing
    visibility: visible #    to change here, just add the YAML file
```

## Adding your agent

**Check first: does this domain already have a package?** Package discovery
reads every YAML file in a registered directory automatically — it isn't
one-package-per-agent, it's one-package-per-directory. If you're adding a
_second_ (or third, ...) agent to a domain that already has one — e.g.
another IT-support agent alongside `it_service_desk_quality_analysis.yaml`
in `shared-it-support-ops` — the package entry above already covers it.
Drop your new YAML file in `faire-agentic-workflows/it-support/` (or
whichever domain) and you're done with this step; there's nothing to add
to `analyze.pkg.yaml`. The steps below only apply to a genuinely new domain.

**1. Add a package entry** pointing at your agent's new domain directory:

```yaml
- name: shared-<your-domain>-ops # unique, kebab-case
  path: ../faire-agentic-workflows/<your-domain> # matches Step 1's directory
  visibility: visible # see below
```

**2. Add that package name to `ai-executor`'s `depends_on` list.** This is
the step people forget — without it, ai-executor never loads your package,
even though the package definition itself is valid. The package system
exists specifically to prevent tool name collisions across domains (see the
root `CLAUDE.md`'s "Package-based MCP servers" section), so a package that
isn't declared as a dependency is invisible by design, not by accident.

## `visibility: visible` vs `hidden`

- **`visible`** — exposed as a directly callable MCP tool (e.g.
  `it_service_desk_quality_analysis`). Use this for any agent meant to be
  invoked directly, whether by a human, another agent, or an automation
  trigger (Step 3's Jira/GitHub triggers always call a `visible` package's
  tool).
- **`hidden`** — internal only, reachable exclusively via another agent's
  `depends_on`/delegation. This is how per-repo agent directories
  (`android`, `backend`, `frontend`, `datascience`, `ios`) stay out of the
  top-level tool list while still being delegatable — see the "Samurai
  auto-exposes agents from visible packages" note in the root `CLAUDE.md`.

If your new agent is meant to be called _only_ by another agent (not
directly by a human or an automation trigger), register it `hidden` and add
it to the calling agent's `depends_on` instead of `ai-executor`'s.

## Tool naming

The MCP tool name is derived from the agent YAML's filename with `.yaml`
stripped (e.g. `it_service_desk_quality_analysis.yaml` →
`it_service_desk_quality_analysis`), **not** from the `name:` field inside
the YAML. Step 3's trigger config (`jiraTasks.yml` or `githubTasks.yml`)
must reference this filename-derived name exactly — a common source of
"tool not found" failures is renaming the YAML file without updating the
trigger.
