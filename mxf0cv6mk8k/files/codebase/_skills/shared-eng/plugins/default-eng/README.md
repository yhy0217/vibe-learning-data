# Default Engineering Skills (default-eng)

Essential skills installed by default for engineering staff at Faire. This plugin bundles the core development workflows, code review guidance, Faire skill metadata requirements, and testing utilities that every engineer should have access to.

## What It Does

Provides fundamental engineering skills for:

- **Code review and change descriptions**: Writing high-quality PR descriptions and commit messages
- **Feature-spec documentation**: Nested feature-spec Agent Skills with repo-local guidance and templates (content policy is per-repo; update gate defaults to no edit)
- **Incident post-mortems**: Guided privacy checks, evidence collection, and drafting in the official Notion template
- **Snowflake MCP queries**: Rules for every `sql_exec_tool` call, including the `agent_tag` comment and timeout recovery
- **Skill testing**: Promptfoo test configs for AI skills
- **Fab RCA handoff**: Continuing Fab's root cause analysis work in your own agent
- **Faire settings**: Cross-platform feature flag, experiment, and runtime setting workflows (create, cleanup, exposure, rollout, shared review protocol, and mobile compatibility) routed to on-demand references and each repo's `faire-settings-<platform>` skill

## Available Skills

### describe-changes

Guidelines for writing high-quality descriptions of code changes.

**Use when:**

- Generating PR descriptions
- Writing commit messages
- Creating change summaries

**Key features:**

- Focus on "why" over "what"
- Structured format (Summary / Why This Change Is Needed / Related)
- Clear, concise language
- Links to external context (Jira, Slack, Notion)

See [skills/describe-changes/SKILL.md](skills/describe-changes/SKILL.md) for full documentation.

### fsr-configuration

Write and edit FSR v2 (`.fsr.yml`) configs: required approvals, AI-approval exceptions, locked approvals, merge blocks, waivers and `faire fsr validate`.

**Use when:** adding or changing a `.fsr.yml` file or setting code ownership for a directory.

See [skills/fsr-configuration/SKILL.md](skills/fsr-configuration/SKILL.md).

### faire-skill-creator

Required Faire skill frontmatter: `metadata.product_area`, `metadata.id`, `metadata.version`.

**Use when:** creating or editing a skill in a Faire repo.

See [skills/faire-skill-creator/SKILL.md](skills/faire-skill-creator/SKILL.md).

### skill-test-authoring

Guided workflow for authoring promptfooconfig.yaml test configurations for Faire AI skills.

**Use when:**

- Testing a skill
- Writing a test config
- Creating a promptfooconfig.yaml
- Setting up skill evals
- Running automated skill tests

**Key features:**

- Uses faire-promptfoo-provider
- Step-by-step test config creation
- Example-based guidance
- Integration with promptfoo ecosystem

See [skills/skill-test-authoring/SKILL.md](skills/skill-test-authoring/SKILL.md) for full documentation.

### create-feature-spec

Create and maintain nested feature-spec Agent Skills. Mechanics (placement,
frontmatter, symlinks) live in the skill; **what** to write is defined per repo.

**Use when:**

- The user asks to create a feature spec for a new feature or package
- The user asks to update a feature spec (still default: no edit unless a claim is false under repo guidance)

Do **not** auto-invoke this skill on ordinary code changes near an existing feature spec.

**Key features:**

- Repo-local guidance at `.agents/feature-specs/guidance.md` (when/what/how to write)
- Repo-local template at `.agents/feature-specs/spec-template.md` (structure)
- Seed guidance at `skills/create-feature-spec/assets/guidance.md` for copying into repos
- Placement, frontmatter, and mechanical validation
- Claude symlink mirror instructions for cross-tool discovery

See [skills/create-feature-spec/SKILL.md](skills/create-feature-spec/SKILL.md) for full documentation.

### handoff

Write a structured session handoff to `.scratchpad/handoff.md` so a fresh session can pick up the train of thought.

**Use when:**

- Running `/handoff`
- Wrapping up a session or saving context for next time
- Starting fresh while preserving decisions and in-flight state

**Key features:**

- Captures goal, state, baked-in decisions, pointers (PRs/branches/files/tickets), and open questions
- Optional focus topic to scope the handoff
- Bundled session-start reader hooks auto-inject `.scratchpad/handoff.md` into the next session and archive it to `.scratchpad/handoff.last.md` — on both **Claude Code** (`SessionStart`) and **Cursor** (`sessionStart`)
- Lives under `.scratchpad/`, already gitignored across Faire repos, so nothing leaks into git with no per-repo setup
- Cursor injection is fire-and-forget (best-effort, never blocks session startup) and has no confirmation banner

See [skills/handoff/SKILL.md](skills/handoff/SKILL.md) for full documentation.

### post-mortem-writing

Guide the owner of a Faire incident post-mortem through privacy checks, evidence collection, author reflection, and clear drafting in the official Notion template.

**Use when:**

- Creating, writing, updating, filling, reconstructing, drafting, or improving a post-mortem
- Given an incident Slack channel, Rootly incident, PagerDuty incident, or Post-Mortem Library page
- The user says "help me write the post-mortem", "fill in the post-mortem", or "turn this into a post-mortem"

**Key features:**

- Classifies restricted vs non-restricted privacy before collecting details
- Collects evidence and drafts from owner-confirmed answers
- Keeps contributing factors, lessons, and action items as owner decisions
- Complements the existing post-mortem reviewer rather than replacing it

See [skills/post-mortem-writing/SKILL.md](skills/post-mortem-writing/SKILL.md) for full documentation.

### create-fairespace-site

Create, deploy, or update a static Fairespace tenant site at a live URL.

**Use when:**

- Running `/create-fairespace-site` or `/fairespace`
- The user wants a Fairespace site at `{slug}.space.faire.team`
- Publishing, hosting, or updating a static internal page on the Fairespace platform

**Key features:**

- Manual-only (`disable-model-invocation: true`) — deploy is side-effectful
- Gathers missing CLI flags for new sites, writes a static folder with root `index.html`, runs `faire space deploy`
- Overwrites an existing slug with assets only (omit metadata flags) or assets plus selected metadata flags
- Slash-command aliases: `/create-fairespace-site` and `/fairespace`

See [skills/create-fairespace-site/SKILL.md](skills/create-fairespace-site/SKILL.md) for full documentation.

### snowflake-sql-exec-tool

Rules for every call to `sql_exec_tool` on Faire's Snowflake MCP, which ships by default in Cursor and Claude Code under several server names (`snowflake-oauth`, `Snowflake`, `faire-snowflake`, `snowflake`).

**Use when:**

- An agent is about to run SQL with `sql_exec_tool`, including when the user only asks to count, sample, or explore Snowflake data

Not for SQL that is only written or reviewed (dbt models, `.sql` files, Airflow DAGs) or for other Snowflake clients (snowsql, Python connectors).

**Key features:**

- One statement per call, fully qualified `ANALYTICS.<schema>.<table>` names
- A trailing `/* agent_tag: {...} */` comment on every query so agentic usage can be reported
- Timeout recovery: find the still-running query, wait for it, and read its result with `RESULT_SCAN` instead of resending

Moved from the `snowflake` plugin, where it was named `snowflake-oauth`. That plugin is removed.

See [skills/snowflake-sql-exec-tool/SKILL.md](skills/snowflake-sql-exec-tool/SKILL.md) for full documentation.

### gh-stack

GitHub's own `gh-stack` skill (upstream v0.3.0, unmodified apart from Faire metadata and local reference links), plus Faire-authored `references/cursor-cloud.md` and `references/faire-stacking.md` guides.

**Use when:** creating, editing, pushing, syncing or reading a stack of PRs with `gh stack`.

Keep upstream files in sync rather than editing them directly. Put Faire stack-planning additions in `references/faire-stacking.md`, Cursor Cloud specifics in `references/cursor-cloud.md`, landing rules in `merge-stack`, and repo-specific rules in a repo's `AGENTS.md`.

See [skills/gh-stack/SKILL.md](skills/gh-stack/SKILL.md) for full documentation.

### merge-stack

Faire's rules for landing a stack: PR Bot (`/merge`) in Trunk merge queue repos, `gh stack merge` everywhere else, and restacking after a layer merges.

**Use when:** merging or landing a stack, or restacking after a merge.

Repos say in their `AGENTS.md` whether they use the Trunk merge queue and which ref branches start from. Only a repo that starts branches from a ref other than trunk adds its own skill, and only for that start-ref step; landing stays in `merge-stack`.

See [skills/merge-stack/SKILL.md](skills/merge-stack/SKILL.md) for full documentation.

### continue-fab-rca

Continue a Linear issue that Fab (the Warp factory RCA Agent) already handled: pull its investigation through the Warp Factory MCP, or suggest connecting the MCP when it is missing, offer to continue Fab's open auto-fix pull request from where it stopped, and record the handoff with the `Fab: Continued Outside Warp` label.

**Use when:** starting to investigate or fix a Linear issue that has a `Fab: ...` label.

See [skills/continue-fab-rca/SKILL.md](skills/continue-fab-rca/SKILL.md).

### faire-settings

Common cross-platform Faire settings router covering creation/changes, cleanup, exposure/environment/assignment investigation, staged rollout planning, shared settings review protocol, and cross-repo mobile compatibility.

**Use when:** creating, changing, cleaning up, investigating, or rolling out a Faire feature flag, experiment, or runtime setting across backend, web, Android, or iOS.

Routes each workflow to concise on-demand references under `skills/faire-settings/references/` (`create.md`, `cleanup.md`, `exposure.md`, `rollout.md`, `settings-mobile.md`, `platform-skills.md`, `review.md`), and hands off platform-only definitions, commands, and exceptions one-way to the owning repo's `faire-settings-backend`, `faire-settings-frontend`, `faire-settings-android`, or `faire-settings-ios` skill.

See [skills/faire-settings/SKILL.md](skills/faire-settings/SKILL.md).

## Plugin Structure

```text
plugins/default-eng/
├── .claude-plugin/
│   └── plugin.json           # Claude Code manifest
├── .cursor-plugin/
│   └── plugin.json           # Cursor manifest
├── skills/
│   ├── describe-changes/
│   │   └── SKILL.md
│   ├── faire-skill-creator/
│   │   └── SKILL.md
│   ├── create-feature-spec/
│   │   ├── SKILL.md
│   │   ├── assets/           # Seed guidance.md for repos
│   │   └── references/       # Documentation-audit rules
│   ├── skill-test-authoring/
│   │   ├── SKILL.md
│   │   ├── examples/         # Example test configs
│   │   └── tests/            # Test infrastructure
│   ├── handoff/
│   │   └── SKILL.md
│   ├── post-mortem-writing/
│   │   ├── SKILL.md
│   │   └── references/       # Stable authoring rules
│   ├── create-fairespace-site/
│   │   └── SKILL.md
│   ├── snowflake-sql-exec-tool/
│   │   └── SKILL.md
│   ├── gh-stack/
│   │   ├── SKILL.md
│   │   └── references/       # Command behavior, Cursor Cloud, Faire stacking, stack design, troubleshooting
│   ├── merge-stack/
│   │   └── SKILL.md
│   ├── continue-fab-rca/
│   │   └── SKILL.md
│   └── faire-settings/
│       ├── SKILL.md
│       └── references/       # On-demand guides: create, cleanup, exposure, rollout, settings-mobile, platform-skills, review
├── commands/
│   ├── create-fairespace-site.md
│   └── fairespace.md
├── hooks/
│   ├── claude-hooks.json      # Claude Code SessionStart reader wiring
│   ├── read-handoff.sh        # Claude Code: consumes .scratchpad/handoff.md into the next session
│   ├── cursor-hooks.json      # Cursor sessionStart reader wiring
│   └── cursor-read-handoff.sh # Cursor: consumes .scratchpad/handoff.md into the next session
└── README.md                 # This file
```

## Installation

### Claude Code

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install default-eng@faire-shared-eng
/reload-plugins
```

### Cursor

```text
/add-plugin default-eng
```

## Validation

Run the validation tool to ensure plugin structure is correct:

```bash
cd plugin-testing
uv sync  # Install dependencies
uv run python validate_plugin.py --repo-root .. plugins/default-eng
```

The validator checks:

- Both `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` exist
- Required fields are present
- Names and versions match across manifests
- Skills directory structure is correct
- All skills have SKILL.md files

## Why These Skills?

This plugin includes skills marked with `metadata.default_install: true` that are universally applicable:

1. **describe-changes** - Essential for all PRs and commits across the codebase
2. **create-feature-spec** - Nested feature-spec skills with repo-local guidance + template (write only when asked; do not auto-update on nearby code)
3. **faire-skill-creator** - Required Faire skill metadata (product_area, id, version)
4. **skill-test-authoring** - Testing framework for validating skill behavior
5. **post-mortem-writing** - Guided incident post-mortem authoring in the official Notion template
6. **create-fairespace-site** - Create, deploy, or update static internal sites at `{slug}.space.faire.team`
7. **snowflake-sql-exec-tool** - Rules for every query run through the default Snowflake MCP's `sql_exec_tool`
8. **gh-stack** - Stacked PRs with `gh stack`, the stacking tool for every Faire repo
9. **merge-stack** - Faire's rules for landing and restacking a stack
10. **continue-fab-rca** - Picking up Fab's root cause analysis in Claude or Cursor without losing its context
11. **faire-settings** - Common cross-platform Faire settings workflows routed to on-demand references and each repo's `faire-settings-<platform>` skill

Language-specific skills (like `languages-python`) and specialized tools (like `agent-plugin-maintenance`) are available as separate plugins for opt-in installation.

## External References

- [Claude Code Plugins Documentation](https://docs.anthropic.com/en/docs/build-with-claude/claude-for-vscode/plugins)
- [Cursor Plugins Documentation](https://docs.cursor.com/context/plugins)
- [Agent Skills Specification](https://agentskills.io)
- [Faire shared-eng Repository](https://github.com/Faire/shared-eng)

## Contributing

When adding new default skills:

1. Add `metadata.default_install: true` to the skill's frontmatter
2. Copy the skill to this plugin's `skills/` directory
3. Update this README with the new skill documentation
4. Bump the plugin version in both manifest files
5. Run validation to ensure structure is correct
6. Test installation on both Claude Code and Cursor
