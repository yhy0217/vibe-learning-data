# SDD (Spec-Driven Development)

A specification-driven development framework for Faire's EPDD process. Creates PRDs, FRDs,
EDDs, and task breakdowns through interactive AI guidance.

**Key Innovation:** Phase-aware orchestration with comprehensive Faire guidelines embedded in
every artifact.

---

## What It Does

Creates four types of specification artifacts aligned with EPDD phases:

1. **PRD (Product Requirements)** — Problem definition, objectives, metrics, business value (Understand)
2. **FRD (Functional Requirements)** — User stories, design principles, behavioral contracts (Explore)
3. **EDD (Engineering Design)** — Architecture, APIs, data models, implementation approach (Implement)
4. **Tasks** — Dependency-ordered implementation tasks organized by user story (Implement)

**EPDD Flow:**

```text
              [Figma]     [Codebase]
                 ↓ (opt)      ↓ (opt)
Understand → Explore → Implement ──────────────→ Analyze
    ↓           ↓          ↓                        ↓
   PRD    AC + FRD    EDD+Tasks → /spec-apply    Results
                                   (JIRA + Samurai)
```

`AC` = acceptance criteria from `/spec-import-figma` — optional input to Explore phase.
`Codebase` = patterns from `/spec-explore` — optional input before FRD or EDD.

Both `/spec-import-figma` and `/spec-explore` are optional enrichment skills — the core workflow (`init → draft → continue → validate`) works without them.

**Fast flow:** For scoped fixes, small improvements, refactors, config cleanups, and feature-flag removal, use `/spec-fast` for a lighter workflow: ingest context → validate requirements/scope → lightweight FRD → flat tasks. It skips PRD and EDD when the change stays small.

**Workflow Diagram:**

```mermaid
graph TD
    A["spec-init<br/>Initialize spec dir"] --> B
    Z["spec-import<br/>Import external artifacts"] --> B

    B["spec-continue<br/>🔄 Orchestration hub<br/>Detects state → recommends next step"]

    B --> C["spec-draft prd<br/>Problem definition & value"]
    C --> B

    B -.->|"optional, before FRD"| D["spec-import-figma<br/>Extract Figma acceptance criteria"]
    D --> B

    B -.->|"optional, before FRD or EDD"| E["spec-explore<br/>Ground spec in codebase"]
    E --> F["/clear + spec-continue<br/>Fresh session with findings"]
    F --> B

    B --> G["spec-draft frd<br/>User stories & behavioral contracts"]
    G --> B

    B --> H["spec-draft edd<br/>Architecture & design"]
    H --> B

    B --> I["spec-draft tasks<br/>Implementation task breakdown"]
    I --> B

    B -.->|"after tasks"| TS["spec-testplan<br/>test plan → test-spec.md"]
    TS --> B

    B -.->|"any phase"| J["spec-validate<br/>Check completeness & readiness"]
    J -.->|"issues found"| B

    B --> K["spec-apply<br/>JIRA + Samurai"]
    K -.->|"scope change"| PU["spec-plan-update<br/>reconcile plan; Full-context mode<br/>scans unlinked GitHub PRs"]
    PU --> K
    K --> L["Implementation Complete!"]

    style B fill:#DDA0DD
    style A fill:#87CEEB
    style Z fill:#87CEEB
    style D fill:#FFE4B5
    style E fill:#FFE4B5
    style F fill:#FFE4B5
    style L fill:#90EE90
```

---

## Available Skills

### spec-init

Initialize new spec directory and start PRD creation.

**Usage:** `/spec-init [description]`

**Creates:**

- `.specs/YYYYMMDD-feature-name/` directory structure
- `spec.json` with minimal state
- Launches `spec-continue` automatically

### spec-fast

Lightweight orchestration for scoped changes that do not need the full PRD → FRD → EDD → tasks flow.

**Usage:** `/spec-fast [description, Jira URL, or plan]`

**Flow:**

- Normalizes source material into `.specs/{id}/context/`
- Validates requirements for clarity, testability, and scope boundaries with minimal questioning
- Defaults to codebase exploration before drafting requirements, even for small changes
- Adds lightweight FRD/task self-review before handing off to implementation
- Biases generated tasks toward TDD-style vertical slices instead of a final standalone test task
- Escalates to the full workflow when the "quick change" is actually broader than one bounded implementation slice

### spec-draft

Create specification artifacts interactively with comprehensive references.

**Usage:** `/spec-draft <type>`

**Types:** `prd` · `frd` · `edd` · `tasks`

**Features:**

- Interactive questioning based on artifact type (via ask-user-question skill)
- Faire guidelines and best practices embedded
- Template-driven with comprehensive references
- Tracks clarifications and decisions

### spec-continue

Intelligent workflow orchestration — detects current state and recommends next action.

**Usage:** `/spec-continue`

**Analyzes:**

- Which artifacts exist?
- Are artifacts complete and non-stale?
- What should happen next?
- After core artifacts include **`tasks.md`**, whether **`test-spec.md`** exists — if not, offers **`spec-testplan`**.

### spec-testplan

Generates **`test-spec.md`** (test plan) from **`prd.md`**, **`frd.md`**, **`edd.md`**, and related inputs in the spec directory.

**Usage:** `/spec-testplan`

**Typical timing:** Run **after** **`tasks.md`** is created. **`spec-continue`** prompts when **`test-spec.md`** is missing. Use **`references:`** frontmatter in **`test-spec.md`** (pointing at upstream artifacts) so **`spec-validate`** can flag staleness; when **`test-spec.md`** is stale, **`spec-continue`** recommends **`spec-testplan`** instead of **`spec-draft`**.

### spec-validate

Validate completeness, staleness, and readiness for phase advancement.

**Usage:** `/spec-validate [--quick|--deep|--fix]`

**Checks:**

- **Completeness** — Required sections, no placeholders
- **Staleness** — Git-aware tracking of upstream changes
- **References** — Valid frontmatter and internal links
- **Readiness** — Can advance to next phase?

**Severity Levels:**

- 🚨 **Critical** — Blocks phase advancement
- ⚠️ **Major** — Should fix before advancing
- 💡 **Minor** — Optional improvements

### Optional Enrichment Skills

These skills are **never required** — the core workflow (`init → draft → continue → validate`) works without them. `spec-continue` offers them at relevant decision points.

#### spec-import

Import external artifacts (PRD, FRD) into the SDD pipeline from a `.spec-export.json` manifest or a directory of convention-named files.

**Usage:** `/spec-import [--from <path>] [--spec <id>] [--no-continue]`

**Flow:**

- Reads a `.spec-export.json` manifest (or falls back to convention scanning for `prd.md`/`frd.md`)
- Creates a new spec directory via `spec-init` (or reuses an existing one with `--spec`)
- Copies `sdd-native` artifacts into the spec directory, validates structure and sections
- Fast-forwards the pipeline: PRD-only imports auto-invoke `spec-draft frd`; PRD+FRD imports suggest `/spec-draft edd`
- Optionally pushes spec artifacts to GitHub as a PR

**Integrates with:**

- `spec-init` (creates spec directory if needed)
- `spec-validate` (runs quick validation on imported artifacts)
- `spec-draft frd` (auto-invoked when only PRD is imported)

#### spec-import-figma

Extract acceptance criteria from a Figma design in Gherkin format.

**Usage:** `/spec-import-figma [figma-url]`

**Produces:**

- `acceptance-criteria.md` with 30+ Gherkin scenarios across 8 dimensions
- `spec.json` updated with `design_artifacts` block (when run in a spec dir)

**Integrates with:**

- `spec-draft frd` reads `acceptance-criteria.md` automatically when present
- `spec-continue` offers this skill as an option before FRD creation

#### spec-apply

Execute tasks from a completed spec — parse the DAG, create JIRA tickets, and dispatch ready tasks to Samurai for parallel implementation.

**Usage:** `/spec-apply [spec-name] [--orca] [--retro]`

**Requires:** spec.json, tasks.md

**Init mode (first run):**

- Validates `tasks.md` and parses the dependency graph
- Generates `task-dag.md` (Mermaid flowchart) for visual review
- Creates a JIRA Epic + one Story per task in project `FD`
- Idempotent: reuses existing tickets (checked by label before creating)
- Dispatches selected ready tasks to Samurai

**Resume mode (subsequent runs):**

- Syncs JIRA status → marks completed tasks
- Triggers retro capture (when tasks complete) to summarize deviations vs the plan
- Recomputes which tasks are now ready
- Dispatches newly unblocked tasks

**Creates:**

- `.specs/{name}/.local/spec-apply/handoff.json` — task DAG + phase/group metadata handoff for downstream executors
- `.specs/{name}/execution-state.json` — task status, JIRA keys, Samurai session IDs
- `.specs/{name}/task-dag.md` — Mermaid dependency graph (init only)
- `.specs/{name}/deviations.md` — accumulated post-merge deviation log (retro mode)

**Integrates with:**

- `spec-continue` recommends `/spec-apply` when all artifacts are complete
- JIRA MCP: `jira:create_jira_issue`, `jira:fetch_jira_issue`, `jira:update_jira_issue`, `jira:search_jira_issues`
- Samurai MCP: `samurai:assign_work_to_samurai`

#### spec-plan-update

Reconcile `tasks.md`, JIRA, and `execution-state.json` when the implementation plan changes mid-flight (**Samurai/JIRA flow**). At Step 1.5 the user picks **Fast** (free-form description only) or **Full context** mode; Full context inlines a GitHub PR discovery sweep that scores recent unlinked PRs (yours and optional teammates') against the plan baseline before drafting the proposal. Optional inputs: deviation records from `/spec-apply --retro`, structured Slack signals from the spec channel.

**Usage:** `/spec-plan-update [spec-name]`

**See:** `skills/spec-plan-update/SKILL.md`

#### spec-explore

Explore the codebase to ground specs in real patterns, conventions, and existing code.

**Usage:** `/spec-explore`

**Produces:**

- `.specs/{name}/.local/EXPLORATION.md` — ephemeral codebase discovery doc (gitignored)
- `.specs/{name}/.local/.explore.json` — cached repo paths for re-runs

**Integrates with:**

- `spec-continue` offers explore at FRD and EDD decision points
- `spec-draft edd` reads `EXPLORATION.md` automatically when present (pre-populates Q1)
- After explore, always run `/clear` + `/spec-continue` to use findings in a fresh session

### Shared Utilities

#### ask-user-question

Internal structured interview utility. Not invoked directly by users — all SDD skills
follow its pattern to gather requirements one question at a time with option-based prompts.

See `ask-user-question/SKILL.md` for the full interaction pattern.

### Internal References

Unlike the skills above, these are not invocable at all — there's no slash command and no
"use when" trigger for an agent to pick up on its own. A calling skill must explicitly
`Read` the file directly; nothing loads it automatically.

#### linear-mcp

Shared reference for Linear MCP interaction patterns, read by `spec-linear-sync` (and the
planned Implementation publisher) before any Linear MCP write: the availability probe,
resolve/create idempotency, `labels` replace semantics, `parentId` vs `blocks`/`blockedBy`,
and the `task:*` label resolve-only rules.

See `linear-mcp/SKILL.md` for the full reference.

---

## Setup

### Cursor Plugin Installation

Install from the Cursor marketplace:

- [SDD plugin for Cursor](https://cursor.com/marketplace?pluginId=1992)

```text
/add-plugin sdd
```

### Claude Code Plugin Installation

The recommended way to install the SDD plugin is via the Claude Code plugin marketplace:

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install sdd@faire-shared-eng
/reload-plugins
```

### Codex (OpenAI) installation

This repository ships a repo-scoped Codex marketplace at `.agents/plugins/marketplace.json` that lists SDD with a local path to `plugins/sdd`. The Codex manifest is `plugins/sdd/.codex-plugin/plugin.json`. After cloning or updating shared-eng, open the Codex plugin directory, select the **Faire shared-eng** marketplace, and install **sdd** (restart Codex if the catalog does not appear).

### faire CLI Installation

Alternatively, install SDD skills into your project directory using the `faire` CLI.

```bash
# from inside your project repo
faire ai tools sdd install
```

Run from inside your project repo — skills are wired into the current directory by default.

### Flags

| Flag                    | Description                                |
| ----------------------- | ------------------------------------------ |
| `--target <dir>` / `-t` | Target project directory (defaults to cwd) |
| `--force`               | Re-download skills even if cache exists    |

### What it does

1. **Downloads skills** — fetches the latest SDD skills from shared-eng on GitHub into a local cache (`~/.faire/sdd-skills/`)
2. **Links skills** — symlinks each skill into `.agents/skills/` (the canonical location, shared across AI tools)
3. **Registers permissions** — adds `faire ai tools sdd *` to `.claude/settings.local.json` and `.cursor/cli.json`
4. **Updates git exclude** — adds `.specs/**/.local/` and `.specs/**/.draft/` to `.git/info/exclude`

### sync-skills

Keep your SDD skills up to date as shared-eng evolves.

```bash
faire ai tools sdd sync-skills
```

Force re-downloads the latest SDD skills from shared-eng and links any newly added skills into your project. Use this to pick up skill updates or new skills without a full reinstall.

| Flag                    | Description                                |
| ----------------------- | ------------------------------------------ |
| `--target <dir>` / `-t` | Target project directory (defaults to cwd) |

### Examples

```bash
# default — install into current directory
cd ~/faire/my-project
faire ai tools sdd install

# install into a specific directory
faire ai tools sdd install --target ~/faire/other-project

# re-download skills (force refresh cache)
faire ai tools sdd install --force

# update skills to latest version
faire ai tools sdd sync-skills
```

---

## Quick Start

```bash
/spec-init "Payment integration for checkout"
# Creates .specs/20260217-payment-integration/
# Launches spec-continue → starts PRD creation

/spec-fast "Fix the false OOS nudge"
# Creates a quick_change spec from scoped context
# Validates requirements, infers complexity, drafts lightweight FRD, then builds flat tasks

/spec-continue
# Detects: PRD complete → offers: create FRD | import Figma first

/spec-import-figma "https://www.figma.com/design/abc123/?node-id=1-2"
# Generates acceptance-criteria.md → updates spec.json

/spec-draft frd
# Interactive questions guide FRD creation
# Reads acceptance-criteria.md automatically if present

/spec-validate
# Reports: 🚨 1 critical | ⚠️ 2 major | 💡 3 minor

/spec-apply
# All artifacts complete → parses tasks.md DAG
# Creates JIRA epic + story per task in project FD
# Dispatches ready tasks to Samurai for parallel execution
# Run again later to sync progress + dispatch newly unblocked tasks
```

---

## State Tracking

**Minimal JSON at `.specs/YYYYMMDD-feature-name/spec.json`:**

```json
{
  "version": "1.0",
  "id": "20260217-feature-name",
  "spec": {
    "name": "Feature Name",
    "description": "Brief description",
    "jira_key": null,
    "slack_channel": null
  }
}
```

**Artifacts tracked by filesystem:**

- `prd.md` — Product requirements (understand phase)
- `frd.md` — Functional requirements (explore phase)
- `edd.md` — Engineering requirements (implement phase)
- `tasks.md` — Implementation tasks (implement phase)

**No explicit phase tracking** — phase determined by which artifacts exist.

For `quick_change` specs, only `frd.md` and `tasks.md` are required.

---

## Directory Structure

```text
shared-eng/spec-driven-development/
  skills/
    spec-init/
      SKILL.md
      scripts/spec_init.py

    spec-fast/
      SKILL.md
      modes/
        flow.md

    spec-draft/
      SKILL.md
      references/
        prd/       # PRD guides and questions
        frd/       # FRD guides and questions
        edd/       # EDD guides and questions
        tasks/     # Tasks guides, questions, examples, pitfalls
      schemas/
      scripts/
        validate_tasks.py
      templates/
        prd.md · frd.md · edd.md · tasks.md

    spec-continue/
      SKILL.md

    spec-validate/
      SKILL.md
      references/
        coherence.md
        readiness.md
        completeness/
          prd.md · frd.md · edd.md · tasks.md
      scripts/
        check_staleness.py
        validate_all.py
        validate_references.py

    spec-import/
      SKILL.md
      schema/
        spec-export.schema.json
      scripts/
        create_spec_pr.py
        tests/
          test_schema_validation.py
          fixtures/   # valid-prd-only, valid-prd-frd, empty-artifacts, invalid-format, …

    spec-import-figma/
      SKILL.md
      scripts/parse_figma_url.py
      references/
        gherkin/       # Gherkin syntax and best practices
        questions/     # Clarifying question templates
        scenario-types/ # Scenario pattern catalog + coverage matrix
        ui-patterns/   # UI pattern to scenario mappings
        error-handling.md
        validation-checklist.md
      templates/
        feature-file-structure.md · feature-header.md · scenario-templates.md
      examples/
        catalog-connect-modal.md

    spec-explore/
      SKILL.md
      references/
        questions.md   # Q0a-Q0d question patterns for repo paths, confirmation, deep dive
      templates/
        exploration.md # Template for .local/EXPLORATION.md

    spec-apply/
      SKILL.md         # Execution orchestration: DAG parsing, JIRA, Samurai dispatch, resume
      schema/
        handoff.json     # JSON schema for .local/spec-apply/handoff.json
      state-schema.json # JSON schema for execution-state.json

    spec-plan-update/
      SKILL.md         # Mid-flight plan updates: proposal, tasks.md, JIRA, execution-state. Full-context mode also surfaces unlinked PRs into candidates.json

    ask-user-question/
      SKILL.md      # Internal utility — structured interview pattern (used by all SDD skills)

    linear-mcp/
      SKILL.md      # Internal reference — Linear MCP interaction patterns (used by spec-linear-sync)
      references/
        patterns.md          # MCP probe, resolve/create idempotency, labels, parentId vs blocks/blockedBy
        orca-task-labels.md  # task:* label taxonomy — resolve-only, fail on missing/ambiguous
```

---

## Design Principles

1. **EPDD-Native** — Every artifact maps to an EPDD phase
2. **Guidance > Templates** — Interactive questioning beats fill-in-the-blank
3. **Minimal State** — Trust filesystem, track only essentials
4. **Phase-Aware** — Auto-detect progress, validate prerequisites
5. **Reference-Rich** — Faire guidelines embedded in every skill
6. **Tool-Agnostic** — Skills work on Claude Code, Cursor, and Codex

---

## Troubleshooting

**"No specs found"** → Run `/spec-init` to initialize a new spec

**"Artifact not found"** → Check you're in correct directory; verify `ls .specs/*/`

**"Not ready to advance"** → Run `/spec-validate` to see what's needed

**Get current status:** `/spec-continue` shows state and next steps

**"SDD plugin already exists"** → Uninstall and reinstall the plugin:

```text
/plugin uninstall sdd@faire-shared-eng
/plugin marketplace remove faire-shared-eng
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install sdd@faire-shared-eng
/reload-plugins
```

**"Failed to add marketplace" with SSH auth/timeouts on remote dev** → Use the HTTPS form (`faire/shared-eng`) or set up GitHub CLI HTTP auth fallback, then retry:

```bash
gh auth login
gh auth setup-git
claude plugin marketplace add faire/shared-eng
# or: claude plugin marketplace add git@github.com:Faire/shared-eng.git
```

`gh auth setup-git` configures Git to use GitHub CLI credentials over HTTPS as a workaround when SSH auth still times out on remote boxes.

**"spec-apply skill is a placeholder"** → Clear stale plugin cache:

```bash
rm -rf ~/.claude/plugins/cache/faire-plugins
```
