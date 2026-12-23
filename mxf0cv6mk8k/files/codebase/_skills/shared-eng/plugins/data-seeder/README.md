# Data Seeder (data-seeder)

Skills for generating and executing Faire test data (prerelease, sandbox, staging) via the faire CLI.

**User-facing entry point:** `/data-seeding`. Everything else is an internal helper except
`agentic-testing-data-seeding-intake` and `data-requester` (both explicit-only, for agentic tests).

Samurai/Slack delivery lives in the data-seeder repo as
[`data_seeding_intake_v2.yaml`](https://github.com/Faire/data-seeder/blob/main/agent-profiles/agents/data_seeding_intake_v2.yaml).
That wrapper sets requester pathing, calls `/data-seeding` with `create_pr: false`, then opens
the PR and posts Slack.

## Available skills

### User-facing

| Skill                                                                                        | When to use                                                                                                   |
| -------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| [`data-seeding`](skills/data-seeding/SKILL.md)                                               | Any seed, copy (`b_` / `r_`), persist-to-PR, or "I need test data" request. Step 0 runs the capability check. |
| [`agentic-testing-data-seeding-intake`](skills/agentic-testing-data-seeding-intake/SKILL.md) | Only when the caller names this skill. Reuse/create/enrich catalog accounts; never persist.                   |
| [`data-requester`](skills/data-requester/SKILL.md)                                           | Only when the caller names this skill. Test scenario → seed via the intake → plan with login setup added.     |

### Internal helpers (not user-invocable)

| Skill                                                                                  | Role                                                                                                                                                       |
| -------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------- |
| [`data-seeder-capability-check`](skills/data-seeder-capability-check/SKILL.md)         | Step 0 of `/data-seeding`. Static frontend/data-seeder source check; files EPDD Foundations / Data Seeder Linear tickets (`delegate: Warp`). Never a gate. |
| [`parse-request`](skills/parse-request/SKILL.md)                                       | NL → structured requirements                                                                                                                               |
| [`infer-data-location`](skills/infer-data-location/SKILL.md)                           | `data/<env>/<use-case>/` pathing                                                                                                                           |
| [`discover-faire-data-capabilities`](skills/discover-faire-data-capabilities/SKILL.md) | S3 (or fallback) CLI schema for generation                                                                                                                 |
| [`generate-data-seeding-templates`](skills/generate-data-seeding-templates/SKILL.md)   | Brand / retailer / product JSON                                                                                                                            |
| [`build-data-template`](skills/build-data-template/SKILL.md)                           | Assemble `data_template.json` (`version: 2`)                                                                                                               |
| [`generate-shell-script`](skills/generate-shell-script/SKILL.md)                       | Repo-backed `create_data_from_template` script                                                                                                             |
| [`copy-entity`](skills/copy-entity/SKILL.md)                                           | Base `b_` / `r_` copy; `/data-seeding` resumes for extras                                                                                                  |
| [`run-command`](skills/run-command/SKILL.md)                                           | Step 4 execute: `faire create data` or `./run_script`                                                                                                      |
| [`persist-data-seeder`](skills/persist-data-seeder/SKILL.md)                           | `faire data-seeder persist` for an already-created token                                                                                                   |

Shared rules (read these instead of copying them):

- [`data-seeding/references/auth.md`](skills/data-seeding/references/auth.md)
- [`data-seeding/references/token-alias.md`](skills/data-seeding/references/token-alias.md)
- [`data-seeding/references/run-script.md`](skills/data-seeding/references/run-script.md)
- [`data-seeding/references/request-rewrite-cache.md`](skills/data-seeding/references/request-rewrite-cache.md) — cryptic request → known-good template fields

Orders, issue reports, and flash sales: [`seeding-orders-and-issue-reports.md`](skills/data-seeding/references/seeding-orders-and-issue-reports.md) and [`seed-flashsales.md`](skills/data-seeding/references/seed-flashsales.md).

## `create_pr`

Repo-backed callers pass `target_directory` under `data/`.

- Local persist: omit `create_pr` (defaults true) → `/data-seeding` opens the PR after a successful `run-command`.
- `data_seeding_intake_v2`: pass `create_pr: false` → skill returns `created_files`; the wrapper opens the PR.
- Agentic-testing: `create_pr: false`; never a PR.

## Plugin structure

```text
plugins/data-seeder/
├── .claude-plugin/plugin.json
├── .cursor-plugin/plugin.json
└── skills/
    ├── data-seeding/
    ├── data-seeder-capability-check/
    ├── agentic-testing-data-seeding-intake/
    ├── data-requester/
    ├── parse-request/
    ├── infer-data-location/
    ├── discover-faire-data-capabilities/
    ├── generate-data-seeding-templates/
    ├── build-data-template/
    ├── generate-shell-script/
    ├── copy-entity/
    ├── run-command/
    └── persist-data-seeder/
```

## Prerequisites

Follow [`skills/data-seeding/references/auth.md`](skills/data-seeding/references/auth.md). Connect
the plugin's Linear MCP so capability-gap tickets can be filed; without it, seeding still runs.

```bash
plugins/data-seeder/skills/data-seeding/scripts/setup-data-seeder-workspace.sh --mode local --slug request-name
```

The plugin declares Linear's official read-write MCP at `https://mcp.linear.app/mcp`.

## Installation

Claude Code:

```text
/plugin install data-seeder@faire-shared-eng
/reload-plugins
```

Cursor:

```text
/add-plugin data-seeder
```
