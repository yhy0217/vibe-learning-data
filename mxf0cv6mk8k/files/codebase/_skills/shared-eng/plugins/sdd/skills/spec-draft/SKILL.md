---
name: spec-draft
description: Create or update specification artifacts
allowed-tools:
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts:*)
  - Read
  - Grep
  - Glob
  - Write
  - Edit
  - AskUserQuestion
  - Skill
  - Task
  - Agent(sdd-spec-analyzer)
metadata:
  product_area: AI_PLATFORM
  id: 6c87744d-7f07-44af-8901-6f7f706f58dd
  version: 1
---

# spec-draft

Consolidated skill for creating specification artifacts with automatic reference tracking and staleness checking.

## Prerequisites

- Must be in a spec directory (`.specs/*/spec.json` present)
- If not initialized, run `/spec-init` first

## Decision Tree: Which Artifact Do I Need?

```text
What phase are you in?

UNDERSTAND (Define the Problem)
├─ Document customer problem, objectives, metrics → prd

EXPLORE (Design the Solution)
└─ Functional requirements and behavioral contract → frd

IMPLEMENT (Build It)
├─ Technical architecture and design → edd
└─ Task breakdown for implementation → tasks
```

## Artifact Index

| Artifact  | Phase      | Output Path | References (`product_feature`) | References (`technical_initiative`)  | References (`quick_change`)                                       | Details             |
| --------- | ---------- | ----------- | ------------------------------ | ------------------------------------ | ----------------------------------------------------------------- | ------------------- |
| **prd**   | understand | `prd.md`    | none (root)                    | none (optional — skip if not needed) | n/a                                                               | `references/prd/`   |
| **frd**   | explore    | `frd.md`    | `[prd]` (required)             | `[]` (no prereqs — PRD is optional)  | `[]` (no prereqs; use lightweight template + questions)           | `references/frd/`   |
| **edd**   | implement  | `edd.md`    | `[prd, frd]`                   | `[frd]` (prd optional)               | n/a                                                               | `references/edd/`   |
| **tasks** | implement  | `tasks.md`  | `[prd, frd, edd]`              | `[frd, edd]` (prd optional)          | `[frd]` (use standard tasks.md shape, but keep scope lightweight) | `references/tasks/` |

**Note:** The "Phase" column above is for documentation/human understanding only. Phase is NOT tracked in spec.json - it's inferred from which artifacts exist on filesystem. See "State Tracking Philosophy" section for details.

## Usage

```bash
/spec-draft <type>
```

**Examples:**

```bash
/spec-draft prd        # Create Product Requirements Document
/spec-draft frd        # Create Functional Requirements Doc
/spec-draft edd        # Create Engineering Design Doc
/spec-draft tasks      # Create Task Breakdown
```

## How It Works

### 1. Validate Context

- Find current spec directory (look for `.specs/*/spec.json`)
- Load spec metadata (version, id, name, description, type, jira_key)
  - `type` determines artifact prerequisites (see Artifact Index above)
  - Default `type` to `product_feature` if field is missing (backward compat)
- If not found → error: "Run /spec-init first"

**Note:** spec.json phase and artifacts are inferred from filesystem, not tracked. See "State Tracking Philosophy" section for details.

### 2. Determine Configuration

Based on artifact type and spec `type`, load configuration:

- Output path pattern
- Required references (adjusted for spec type — see Artifact Index)
- Optional references
- Questions to ask
- Template to use

**Quick-change special case:**

- When `spec_type == "quick_change"` and artifact is `frd`, use `templates/frd-quick.md`
  and `references/frd/questions-quick.md`.
- For `quick_change` FRDs, no prior artifact is required — do not require `prd.md`.
- If `context/validated-summary.md` exists, read it as additional generation context before
  drafting the FRD.
- When `spec_type == "quick_change"` and artifact is `tasks`, still generate the normal
  `tasks.md` structure required by the current parser and validator.
- Keep the quick-change plan lightweight within that structure: max 5 tasks, minimal grouping,
  and every task must trace to at least one FRD requirement.

### 3. Check Prerequisites

For each required reference (adjusted based on spec `type`):

- **`product_feature`:** FRD requires prd.md; EDD requires prd.md + frd.md; tasks requires prd.md + frd.md + edd.md
- **`technical_initiative`:** FRD has no required prereqs (PRD is optional); EDD requires frd.md; tasks requires frd.md + edd.md; if prd.md exists, include it as optional context
- **`quick_change`:** FRD has no required prereqs; tasks requires frd.md only
- Verify required files exist
- If missing → error with helpful message
- Example (product_feature): "Required: prd.md. Create it with: /spec-draft prd"
- Example (technical_initiative creating FRD): No prerequisites required. Proceed directly.
- Example (quick_change creating FRD): No prerequisites required. Proceed directly.

### 3b. Check Exploration Data

When artifact type is `edd` or `tasks`:

- Check whether `.specs/{spec_id}/.local/EXPLORATION.md` exists
- If it exists → continue to Step 4
- If it does NOT exist, ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or ask-user-question skill. Do NOT print as plain text — wait for user response.

```yaml
question: "No codebase exploration found (.local/EXPLORATION.md missing). Code paths in the EDD will be guessed without real codebase data. Run /spec-explore first?"
header: "Missing Exploration"
multiSelect: false
options:
  - label: "Yes, run /spec-explore first (Recommended)"
    description: "Explore repos to discover real file paths, patterns, and conventions before generating"
  - label: "No, proceed without exploration"
    description: "Continue generation using only spec artifacts (code paths may be inaccurate)"
```

**Based on user's answer:**

- **"Yes, run /spec-explore first (Recommended)"** → exit and tell the user to run `/spec-explore` first
- **"No, proceed without exploration"** → continue with generation

### 4. Read References

**Note:** Staleness checking is now handled by spec-continue before invoking this skill.

For each reference file that exists:

- Read full content
- Extract relevant sections
- Use as context for artifact generation

For `quick_change` FRDs, also read `context/validated-summary.md` when present.

### 5. Check If Artifact Exists

Before generating, check if artifact file already exists:

**If artifact does NOT exist:**

- Proceed to interactive generation (Step 6)
- This is first-time creation

**If artifact ALREADY exists:**

- **STOP standard workflow**
- **Enter regeneration preview mode** (see "Regeneration Workflow" section)
- Do NOT proceed with Step 6-8
- The regeneration workflow handles the entire process

### 6. Generate Artifact (First-Time Creation Only)

Follow detailed instructions in `references/{type}/README.md`:

- **CRITICAL:** Present questions interactively, one topic at a time (follow the ask-user-question skill pattern at `../ask-user-question/SKILL.md`)
  - Present 1-3 related questions at a time (NOT a text wall)
  - Use the questions defined in `references/{type}/questions.md` if available
  - Offer multiple-choice options with recommended choices marked
  - Allow progressive disclosure - start with critical questions, add detail as needed
- Use type-specific template from `templates/{type}.md`
- Generate content based on references + user answers

For `quick_change` FRDs, use the lightweight FRD template and lighter question set from Step 2.

**Progressive Refinement (Optional):**
After initial generation, system may identify gaps or ambiguities:

- Ask 1-2 targeted follow-up questions to clarify
- Update artifact with clarifications
- Document decisions in Clarifications section

**Exception — `tasks` artifact uses a subagent-based flow:**

The `tasks` artifact does NOT follow the interactive question flow above. Instead it uses a
two-subagent pipeline. Invoke each stage using the **Task tool** with `subagent_type: "general-purpose"`.

When `spec_type == "quick_change"`, keep the generated output intentionally lightweight:

- still emit the standard `tasks.md` sections expected by the existing parser/validator
- at most 5 tasks
- keep phases/groups to the minimum needed by the current template
- every task must trace to at least one FRD requirement

**Stage 1 — Analyzer subagent:**

Read the full content of `references/tasks/prompts/analyzer.md` and spawn a subagent using
that content as the prompt. Include as inputs based on `spec_type`:

- `frd.md` — always required
- `edd.md` — only if `spec_type == "product_feature"` or `spec_type == "technical_initiative"`
- `prd.md` — only if it exists (always optional for `technical_initiative` and `quick_change`; required for `product_feature`)
- `EXPLORATION.md` — if present
- `spec_id`

Do not pass paths to files that don't exist or aren't required for the spec type.

The subagent returns a compact digest as plain text. If the digest contains `open_questions`,
surface them to the user and collect answers before proceeding.

**Stage 2 — Generator subagent:**

Read the full content of `references/tasks/prompts/generator.md` and spawn a subagent using
that content as the prompt. Include as inputs: the digest text from Stage 1, any user answers,
the `spec_id`, and the `draft_dir` path (`.specs/{spec_id}/.local/draft/`).

The subagent writes `.specs/{spec_id}/.local/draft/tasks.md.draft`. It must NOT re-read prd/frd/edd.

**Stage 3 — Validate:**

Run `validate_tasks.py` on the draft (see `references/tasks/README.md` for exact command and fix loop).

**Stage 4 — Confirm:**

Show task count, group breakdown, Mermaid Gantt, and validation result. Ask for confirmation
before writing `tasks.md`. On confirmation, copy draft → `tasks.md` and delete `.local/draft/`.

### 7. Add Front-Matter

Prepend YAML front-matter listing all files read as references.

For **prd** artifacts, also include any external reference URL provided during `spec-init` (e.g. a Notion doc, Google Doc, or Figma link shared by the user earlier in the session):

```yaml
---
references:
  - https://notion.so/faire/some-doc # if provided at spec-init
  - prd.md
  - frd.md
  - edd.md
last_modified_at: 2026-02-24T12:00:00Z
---
```

If no external URL was provided, omit it — only include artifact files.

### 8. Write Artifact (First-Time Creation Only)

- Write artifact to output path in spec directory root
- Filesystem automatically updates modification time
- Proceed to reporting success

**Note:** If artifact already exists, Step 5 diverted to plan mode. This step only runs for first-time creation.

### 9. Report Success

```text
✓ Created {type}: {output_path}

Referenced:
  - prd.md
  - frd.md
  - edd.md

Next steps:
  - Review the generated artifact
  - Continue: /spec-continue (checks staleness and recommends next artifact)
```

## State Tracking Philosophy

Minimal State with Filesystem Inference

The framework follows a "minimal state" philosophy - trust the filesystem as source of truth, not state files.

### What IS Tracked in spec.json

**Only 4 required fields:**

- `version` - Framework version
- `id` - Spec identifier (YYYYMMDD-feature-name)
- `name` - Human-readable spec name
- `description` - Brief description

**Plus 1 optional field:**

- `jira_key` - Optional Jira issue key (null by default)

### What is NOT Tracked in spec.json

**Do NOT track:**

- ❌ `phase` - Inferred from which artifacts exist (does prd.md exist? does frd.md exist?)
- ❌ `artifacts` array - Inferred by checking filesystem (list .md files in spec directory)
- ❌ `status` - Inferred from validation results
- ❌ `last_modified` - Filesystem provides modification times
- ❌ `current_artifact` - No concept of "current" - user decides what to work on

### How Phase is Determined

**Phase is inferred from filesystem, not tracked:**

For `product_feature`:

```text
Check filesystem:
- prd.md exists? → Understand phase started
- prd.md + frd.md exist? → Explore phase started
- prd.md + frd.md + edd.md exist? → Implement phase started
- All artifacts exist? → Ready for implementation
```

For `technical_initiative` (PRD is optional):

```text
Check filesystem:
- frd.md exists (no prd.md)? → Explore phase started (PRD was skipped)
- frd.md + edd.md exist? → Implement phase started
- frd.md + edd.md + tasks.md exist? → Ready for implementation
- prd.md also exists? → Treat same as product_feature phases
```

**Why infer instead of track?**

- Single source of truth (the files themselves)
- No sync issues between state file and filesystem
- Simpler to understand (look at directory, see what exists)
- Can't get out of sync (file exists or it doesn't)

### Artifact Presence Detection

**Check filesystem directly:**

```bash
# Does artifact exist?
test -f ".specs/20260216-feature/prd.md"

# What artifacts exist?
ls .specs/20260216-feature/*.md
```

**Do NOT maintain artifacts array in spec.json.**

### Rationale

**Benefits of minimal state:**

- Less state to keep in sync
- Simpler to understand (trust what you see)
- Harder to corrupt (filesystem is reliable)
- No "ghost" artifacts (if file doesn't exist, artifact doesn't exist)
- Clear single source of truth

**Trade-offs:**

- Must read filesystem to determine phase (acceptable - fast operation)
- No historical record of deleted artifacts (acceptable - use git history if needed)
- Can't track metadata beyond filesystem (acceptable - keep it simple)

---

## Staleness Checking

**Note:** Staleness checking is now handled by spec-continue.

After creating an artifact, run `/spec-continue` to:

- Check for stale artifacts
- Recommend next steps
- Ensure consistency across artifacts

## Reference Structure

Each artifact type has detailed documentation in `references/{type}/`:

```text
references/{type}/
  README.md         # Detailed creation instructions
  questions.md      # Questions to ask user
  examples/         # Example artifacts

templates/
  {type}.md         # Output template
```

## Error Handling

**Not in spec directory:**

```text
Error: No spec directory found
Run /spec-init to initialize a spec first
```

**Missing required reference:**

```text
Error: Required artifact not found: prd.md
Create it first: /spec-draft prd
```

**Stale reference detected:**

```text
Warning: prd.md was modified after frd.md
The functional requirements may not reflect latest PRD changes.

Options:
  1. Regenerate FRD: /spec-draft frd
  2. Proceed anyway (current artifacts will reference potentially stale FRD)
  3. Cancel
```

**File already exists:**

System automatically enters regeneration preview (no prompt):

- Generates new content as a draft (does NOT write to disk)
- Presents a summary of changes (sections added/modified/removed)
- User reviews/confirms before any disk write
- On approval: Creates .bak backup, writes atomically
- On cancel: Original unchanged, draft discarded

See "Regeneration Workflow" section below for details.

## Regeneration Workflow

**When artifact already exists, the regeneration preview is MANDATORY.**

### Why Preview is Required

**User Safety:**

- Prevents data loss risk (user invests 20+ minutes in interactive Q&A)
- Provides preview before commit (see full generated content before disk writes)
- Enables iteration (refine draft without writing to disk)
- Natural backup mechanism (existing artifact untouched until confirmed)
- User can cancel anytime without losing original content

**Workflow Benefits:**

- Reduces adoption friction (users trust they won't lose work)
- Eliminates binary "overwrite y/n?" anti-pattern
- Provides rich workflow: review → iterate → approve → write

### Regeneration Steps

**1. Detection:**

- Check if artifact file exists before generation
- If exists → Automatic entry to regeneration preview (no user prompt)

**2. Draft Generation:**

- Read the existing artifact content
- Ask any needed clarification questions
- Generate the new content as a draft (do NOT write to disk yet)
- Present a summary of changes:
  - Sections added / modified / removed
  - Key content differences

**3. User Confirmation:**

Present the following options to the user interactively.
Use AskUserQuestion (Claude Code), AskQuestion (Cursor), or fall back per the ask-user-question skill:

Question: "Review the draft above. How would you like to proceed?"
Header: "Apply changes"
Options:

1. "Apply changes (Recommended)" — create backup then write
2. "Edit first" — provide feedback, draft will be regenerated
3. "Cancel" — discard draft, keep original

**4. Implementation (On "Apply changes"):**

- Create backup: `{artifact}.bak`
  - If `.bak` already exists, append timestamp: `prd.md.bak.20260216-143022`
- Write using atomic pattern:
  - Write to `{artifact}.tmp`
  - Rename `{artifact}.tmp` to `{artifact}` (atomic operation)
- Original artifact preserved as `.bak` (recovery available)

**5. Cancellation:**

- If user selects "Cancel"
- Existing artifact unchanged
- Draft discarded
- No disk writes occurred

### Recovery from Failures

**Disk Full During Write:**

- Atomic write pattern prevents partial updates
- Original artifact remains unchanged

**Permission Denied:**

- No changes to original artifact
- User fixes permissions and retries

### Examples

#### Example 1: Regenerate PRD

```text
User: /spec-draft prd

System: [Detects prd.md exists]
System: [Asks questions, generates draft with new PRD content]
System: [Presents summary of changes]

User: [Reviews draft, requests adjustment]
System: [Regenerates draft based on feedback]

User: [Selects "Apply changes"]
System: [Creates prd.md.bak]
System: [Writes prd.md.tmp → renames to prd.md]
✓ PRD regenerated successfully (backup: prd.md.bak)
```

#### Example 2: Cancel Regeneration

```text
User: /spec-draft frd

System: [Detects frd.md exists]
System: [Generates draft, presents summary]

User: [Reviews draft, selects "Cancel"]

System: frd.md unchanged, draft discarded
```

### What the Regeneration Workflow Doesn't Handle

- **Merge/update workflows** - Keeping some sections, replacing others (deferred to V2)
- **Automatic diff computation** - User manually compares draft with existing (automated diff is enhancement)
- **Quick targeted edits** - This workflow is for full regeneration; use Edit tools for small changes

---

## Integration with Other Skills

**spec-continue**:

- Runs staleness checks before recommending next actions
- Suggests next artifact to create based on phase + existing artifacts
- Ensures artifacts are consistent before proceeding

**spec-validate --fix**:

- Updates file modification time automatically when fixes are applied
- Triggers staleness for downstream artifacts that reference the improved artifact

## Interactive Questioning Guidelines

**CRITICAL:** When generating artifacts, present questions interactively one topic at a time
(follow the ask-user-question skill pattern at `../ask-user-question/SKILL.md`). Use AskUserQuestion (Claude Code), AskQuestion (Cursor),
or request_user_input (Codex) if available; otherwise follow the ask-user-question skill pattern.

### How to Present Questions

**DO:**

- ✅ Present 1-3 related questions at a time (use AskUserQuestion (Claude Code), AskQuestion (Cursor), or request_user_input (Codex) if available)
- ✅ Load questions from `references/{type}/questions.md` when available
- ✅ Mark recommended options clearly in descriptions
- ✅ Use multiSelect when multiple answers apply
- ✅ Present questions progressively (critical first, refinements later)
- ✅ Summarize user answers before generating the artifact

**DON'T:**

- ❌ Present all questions as a wall of text
- ❌ Show 5+ questions at once
- ❌ Ask questions already answered in the PRD or user's description
- ❌ Force users through questions they've already addressed

### Question Flow Example

```text
Step 1: Present Q1-Q2 (scope and actors) interactively
↓
Step 2: User responds
↓
Step 3: Present Q3-Q4 (requirements structure) interactively
↓
Step 4: User responds
↓
Step 5: Present Q5-Q6 (edge cases) interactively
↓
Step 6: Generate artifact based on all answers
```

### Progressive Disclosure

Start with **essential questions** (3-4), then:

- Generate initial draft
- Identify gaps or ambiguities
- Ask **targeted follow-ups** (1-2 questions)
- Update artifact with clarifications

### Skipping Questions

If the user's initial request or the PRD already provides information, **skip those questions**. For example:

- PRD defines actors → skip actor question
- User specified scope → skip scope boundaries question
- Feature is stateless → skip state model question

---

## Design Principles

1. **Interactive Guidance** - Present questions progressively and interactively for conversational artifact creation
2. **Decision Tree Navigation** - Help users find the right artifact type
3. **Details in References** - Keep SKILL.md clean, put details in references/
4. **Automatic Tracking** - Front-matter references added automatically
5. **Filesystem Trust** - Use OS modification times, no manual tracking
6. **Staleness Awareness** - Check and warn, but don't block
7. **Flat Structure** - All artifacts in spec directory root for simplicity
