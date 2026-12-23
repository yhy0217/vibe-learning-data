---
name: spec-explore
description: Explore codebase to ground spec artifacts in real code — discover patterns, conventions, and relevant existing implementations
allowed-tools:
  - Read
  - Grep
  - Glob
  - Task
  - Agent(sdd-codebase-explorer)
  - AskUserQuestion
  - Write
metadata:
  product_area: AI_PLATFORM
---

# Spec Explore Skill

Discovers and documents the actual codebase so specs describe real paths, real patterns, and real constraints — not imaginary ones. Produces an ephemeral `EXPLORATION.md` that informs FRD and EDD without becoming a spec artifact.

**Optional skill** — never required. `spec-continue` suggests it before FRD and EDD, but the workflow proceeds without it.

## Usage

Invoked by the `/spec-explore` command.

**Input:** None required — reads from existing spec context.

**Invocation examples:**

```bash
/spec-explore
/spec-explore .specs/20260302-my-feature
```

---

## Execution Flow

Steps run in order:

1. Load context + infer needed repos
2. Resolve repo paths (cache → defaults → ask)
3. Explore all repos in parallel
4. Aggregate findings
5. Present findings + confirm
6. Spec challenge (conditional)
7. Write EXPLORATION.md
8. Session handoff

---

### Step 1: Load Context + Infer Needed Repos

1. Find most recent spec (or use user-specified):

   ```bash
   ls -dt .specs/*/ 2>/dev/null | head -1
   ```

2. Read `spec.json` — extract spec name and description.

3. Read `prd.md`, `frd.md`, `edd.md` (whichever exist) and extract:
   - Feature name, entity names, service names, technical keywords → **search terms for Step 3**
   - Signals to determine which repos are needed (see table below)

**Repo inference table — read EDD/FRD, apply all matching rows:**

| Signal in EDD or FRD                                                             | Repo needed        |
| -------------------------------------------------------------------------------- | ------------------ |
| Any backend service name, Kotlin path, `.proto`, `*Api.kt`, DB migration         | `backend`          |
| Any `packages/` path, React component, TypeScript, `useQuery`, `@faire/web-api`  | `frontend`         |
| New cross-service RPC call, `ServiceClientModule`, configvar, K8s service, infra | `platform_configs` |
| DAG, pipeline, ETL, ML, model, experiment, analytics, datascience                | `datascience`      |

`backend` and `frontend` match almost every feature — include them unless the spec is purely infra or purely data.

---

### Step 2: Look Up Local Paths

**Resolution order — for each inferred repo, try in order:**

1. **Per-spec override:** `{spec_dir}/.local/.explore.json` — takes precedence. Use when you have a local feature branch with uncommitted changes to ground the spec in. Tip: use a git worktree if you need a specific branch, then point this override at the worktree path.
2. **Well-known local paths:** probe `~/faire/{repo_name}` then `~/{repo_name}` — use the first that exists.
3. **Global cache:** `~/.specs/repos/{repo_name}` — shallow clone on `main`, pre-warmed at `/spec-init` time.
4. **Ask:** If none of the above exist, follow the ask-user-question skill pattern (see 2b).

**2a. Resolve paths:**

> `.local/` is the gitignored directory for machine-specific ephemeral data. See `CLAUDE.md`/`AGENTS.md` for conventions.
> Only load these resolution steps if `{spec_dir}/.local/.explore.json` is absent or missing a key for the repo.

```bash
# Per-spec override
cat {spec_dir}/.local/.explore.json 2>/dev/null

# Well-known local paths (for any repo not in .explore.json)
ls ~/faire/{repo_name} 2>/dev/null || ls ~/{repo_name} 2>/dev/null

# Global cache fallback
ls ~/.specs/repos/{repo_name} 2>/dev/null
```

For each repo inferred in Step 1: check override → check well-known paths → check cache → mark unresolved if none found.

**2b. Ask for any still-unresolved paths** — one question per missing repo:

```text
Present the following options to the user interactively
(follow the ask-user-question skill pattern):

Question: "I need a local path for {repo_name} to explore {reason}. Provide a path or skip."
Header: "{repo_name} path"
Options:
  1. "Use my local checkout (Recommended)" — type the absolute path in Other; use when you have local branch changes to ground the spec in
  2. "Skip {repo_name}" — {what_will_be_missing} will not be covered in EXPLORATION.md
```

Reason and missing coverage per repo type:

- `backend` → reason: "service patterns, DB schemas, API contracts"; missing: "API patterns, migrations, service structure"
- `frontend` → reason: "component and hook patterns"; missing: "component conventions, hook patterns, UI structure"
- `platform_configs` → reason: "cross-service RPC wiring"; missing: "CROSS_SERVICE_ELIGIBILITY — RPC client eligibility"
- `datascience` → reason: "pipeline and ML patterns"; missing: "DAG conventions, model serving patterns"

Ask once per missing repo.

**2c. Write confirmed paths back to the registry:**

```json
// {spec_dir}/.local/.explore.json
{
  "backend": "/absolute/path/to/backend",
  "frontend": "/absolute/path/to/frontend",
  "platform_configs": "/absolute/path/to/platform-configs",
  "datascience": "/absolute/path/to/datascience"
}
```

Merge — do not overwrite keys already present. If user skips a repo, omit its key.

If a repo has no resolved path → skip its subagent, note it as unavailable in the handoff.

---

### Step 3: Explore All Repos in Parallel

Launch **one subagent per resolved repo simultaneously** — do not wait for one to finish before starting another.

**Backend / Frontend / Datascience subagent prompt:**

```text
Explore the codebase at {repo_path} to understand patterns relevant to this feature.

Feature: {spec_name} — {spec_description}
Domain terms to search for: {terms_from_step_1}

Find and document:

1. Existing patterns and conventions:
   - Directory structure, naming conventions
   - API endpoint style, request/response patterns
   - Service/module organization
   - Test conventions (unit, integration, e2e)
   - DB migration patterns
   - Feature flag usage
   - Error handling patterns
   - Logging/observability conventions

2. Relevant existing code:
   - Services, controllers, models related to domain terms
   - Similar features already implemented (for precedent)
   - Shared utilities/helpers relevant to this feature
   - Related DB schemas and migrations
   - Related API contracts

3. External service integrations relevant to domain

4. Gaps: what's missing that this feature would need to introduce

5. Constraints & risks from existing code

Return: file paths (with line ranges), code snippets, pattern descriptions.
Go deep — this is a discovery run with no limits.
```

**Platform-configs subagent prompt** (targeted — different goals):

```text
Explore the platform-configs repo at {platform_configs_path} for cross-service wiring relevant to this feature.

Feature: {spec_name} — {spec_description}
Services involved (inferred from EDD/FRD): {service_names}

For each cross-service pair mentioned in the spec, find and document:

1. RPC client eligibility:
   - Does `{caller}/src/main/kotlin/**/*{Callee}ServiceClientModule.kt` exist in the backend repo?
   - Is `{CALLEE}_BASE_URL` present in `infra/terraform/platform/backend/configs/production/configvars.yaml`?
   - Is there a K8s service resource for {callee} under `infra/terraform/platform/{callee}/`?

2. Existing configvars:
   - All `*_BASE_URL` entries in configvars.yaml relevant to involved services
   - Flag any missing entries

3. K8s service resources:
   - Service definitions for involved services under `infra/terraform/platform/`

4. Gaps: which eligibility signals are missing per service pair

Return exact file paths, relevant YAML entries, and a per-pair eligibility summary in this format:
  { caller, callee, rpc_client_exists, configvar_exists, k8s_service_exists }

This output feeds directly into cross_service_eligibility in EXPLORATION.md.
```

---

### Step 4: Aggregate Findings

Once all subagents complete, merge their outputs:

- Backend → patterns, services, DB schemas, API contracts, gaps
- Frontend → component patterns, hook usage, bundle conventions, gaps
- Platform-configs → `cross_service_eligibility` per service pair
- Datascience → pipeline patterns, DAG conventions, model serving patterns

Note any conflicts between repos (e.g. EDD proposes a service that already exists differently).

---

### Step 5: Present Findings + Confirm

Show a summary of findings to the user. Ask for confirmation:

```yaml
question: "Do these findings look accurate? Any corrections needed?"
header: "Findings"
multiSelect: false
options:
  - label: "Looks accurate, proceed (Recommended)"
    description: "Write EXPLORATION.md with these findings"
  - label: "Some corrections needed"
    description: "Clarify or correct specific findings before writing"
  - label: "Investigate further"
    description: "Dig deeper into a specific area"
```

---

### Step 6: Spec Challenge (Conditional)

**Only run if** aggregated findings show friction with existing spec artifacts.

Examples of friction:

- EDD proposes building a service that already exists
- FRD describes a UX pattern that conflicts with existing component library
- PRD targets a latency that existing infrastructure can't achieve
- Exploration reveals a much simpler existing solution

If friction found, present:

```yaml
question: "Exploration found friction with the current spec. How do you want to proceed?"
header: "Spec Friction"
multiSelect: false
options:
  - label: "Proceed — note friction in EXPLORATION.md (Recommended)"
    description: "Continue without changing spec artifacts now. Revisit during EDD/FRD."
  - label: "Adjust spec first"
    description: "Run /spec-draft to revise conflicting artifacts before proceeding"
  - label: "Investigate further"
    description: "Explore the friction area more deeply before deciding"
```

---

### Step 7: Write EXPLORATION.md

Write or update `.specs/{name}/.local/EXPLORATION.md` using the template at `templates/exploration.md`.

The file is ephemeral — it lives in `.local/` which is gitignored. It's a working document, not a deliverable.

**Populate from findings:**

- Map backend findings to "Backend" section
- Map frontend findings to "Frontend" section
- Map DB findings to "Database" section
- Map platform-configs findings to "Cross-Service Eligibility" section
- Map external service findings to "External Services" section
- Extract patterns to "Existing Patterns" and "Conventions" sections
- Note gaps in "Gaps" section
- Note friction points in "Constraints & Risks" and "Open Questions"

---

### Step 8: Session Handoff

After writing `EXPLORATION.md`, always show:

```text
✅ Exploration complete — EXPLORATION.md written to .specs/{name}/.local/

Repos explored: {list of repos actually explored}
Repos skipped:  {list of repos not resolved, if any}

Run /spec-continue to proceed to the next artifact.
EXPLORATION.md will be picked up automatically.
```

---

## Spec Integration

When `EXPLORATION.md` is present in a spec's `.local/` directory, `spec-draft edd` and `spec-draft frd` read it automatically and pre-populate Q1 (Current Architecture) from findings. No manual linking required.

---

## Error Handling

| Condition              | Message                                   | Recovery                                  |
| ---------------------- | ----------------------------------------- | ----------------------------------------- |
| No specs found         | "No specs found. Run /spec-init first."   | Re-run after `/spec-init`                 |
| Repo path not resolved | "Could not find {repo} at default paths." | Ask user once for path; skip if not given |
| Subagent failure       | "Exploration failed for {repo}."          | Retry or skip that repo                   |
| No findings            | "No relevant code found for these terms." | Broaden search terms or check repo path   |
| EXPLORATION.md exists  | "Existing exploration found. Overwrite?"  | User confirms overwrite or keeps existing |

---

## Success Criteria

- [ ] EDD/FRD read to infer needed repos (not asked)
- [ ] Paths resolved via override → well-known paths → cache → ask (in that order)
- [ ] Resolved paths stored in `.explore.json`
- [ ] One subagent per repo launched in parallel
- [ ] Findings aggregated across all repos
- [ ] Findings presented to user for confirmation
- [ ] Spec friction surfaced if found (conditional)
- [ ] `EXPLORATION.md` written with populated sections
- [ ] Session handoff message shown with `/clear` recommendation
