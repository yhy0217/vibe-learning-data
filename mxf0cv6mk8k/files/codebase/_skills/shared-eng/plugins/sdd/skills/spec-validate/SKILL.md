---
name: spec-validate
description: Validate spec artifacts for completeness, coherence, and readiness
allowed-tools:
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts:*)
  - Read
  - Grep
  - Glob
  - Task
  - Agent(sdd-completeness-validator)
  - AskUserQuestion
metadata:
  product_area: AI_PLATFORM
---

# Spec Validate Skill

**Purpose:** Comprehensive validation of spec artifacts using hybrid approach: structural validation (bundled Python scripts) for speed + semantic validation (LLM-based) for deep quality checks.

**Invocation:** Run manually or automatically before phase transitions.

---

## What This Skill Validates

### Structural Validation (Bundled Python Scripts - Fast)

1. **Staleness** - Git-aware checking for outdated artifacts
2. **Reference Integrity** - Frontmatter references and internal links valid

Time: < 1 second

### Semantic Validation (LLM-Based - Thorough)

3. **Completeness** - Content quality, not just presence (SMART objectives, measurable metrics, testable requirements)
4. **Coherence** - Cross-artifact alignment (PRD objectives → FRD requirements → EDD architecture → Tasks)
5. **Phase Readiness** - Can we advance to the next EPDD phase?

Time: 5-10 seconds per artifact

---

## Prerequisites

Before starting, verify:

- ✅ At least one spec directory exists in `.specs/`
- Spec has `spec.json` file
- At least one artifact exists (prd.md, frd.md, edd.md, tasks.md)

---

## Process Overview

```text
1. Find and Load Spec
2. Run Validation Checks
   a. Structural Validation (bundled Python scripts - fast)
      • Staleness (git-aware)
      • Reference Integrity (links)
   b. Semantic Validation (LLM - thorough)
      • Completeness (content quality)
      • Coherence (cross-artifact alignment)
      • Phase Readiness (can advance?)
3. Categorize Issues by Severity
4. Generate Report
5. Recommend Actions
```

---

## Phase 1: Find and Load Spec

**Goal:** Locate spec and load its current state.

### Find Spec

**If user specifies spec directory:**
Use provided path.

**If no spec specified:**
Use most recently modified spec:

```bash
ls -dt .specs/*/ 2>/dev/null | head -1
```

**If no specs found:**

```text
No specs found. Create a new spec first:
  /spec-init
```

### Load Spec Metadata

**Read:** `{spec_dir}/spec.json`

**Extract:**

- Spec name
- Description
- `type` field (`product_feature` or `technical_initiative`; default to `product_feature` if missing)

**Identify existing artifacts:**

```bash
find {spec_dir} -name "*.md" -type f -not -path "*/.local/*"
```

---

## Phase 2: Run Validation Checks

**Goal:** Execute structural and semantic validations to collect issues.

**Validation Strategy:**

1. **Structural validation** (bundled Python scripts) - Fast checks (~1 second)
2. **Semantic validation** (LLM-based) - Thorough checks (~5-10 seconds per artifact)

---

### Step 2.1: Structural Validation (Bundled Python Scripts)

**Run fast structural checks first.**

#### Validation 1: Staleness Check

**Script:** `scripts/check_staleness.py` (located in this skill's directory)

**What it checks:**

- Git-aware staleness detection
- Compares artifact modification times with their references
- Detects uncommitted changes

**Execute:**

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/check_staleness.py {spec_dir}
```

**Collect issues:**

- 🚨 **Critical**: Reference has uncommitted changes (actively being modified)
- ⚠️ **Major**: Artifact is stale (dependency updated after it)

---

#### Validation 2: Reference Integrity Check

**Script:** `scripts/validate_references.py`

**What it checks:**

**Frontmatter References:**

```yaml
---
references:
  - prd.md
  - frd.md
---
```

- ✓ All referenced files exist
- ✓ Paths are correct (relative to spec dir)

**Internal Markdown Links:**

```markdown
See [Architecture](#architecture) for details.
See PRD (prd.md) for requirements.
```

- ✓ Section links point to existing headers
- ✓ File links point to existing files
- ✓ No broken links

**Execute:**

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/validate_references.py {spec_dir}
```

**Collect issues:**

- 🚨 **Critical**: Frontmatter reference to non-existent file
- ⚠️ **Major**: Broken internal link
- 💡 **Minor**: Missing references that should exist

Total structural validation time: < 1 second

---

### Step 2.2: Semantic Validation (Subagent-Based)

**Semantic validation uses subagents to protect main context. Each validator runs as an isolated Task tool call.**

**Subagent tool usage:** Before launching any subagent Task call, read `references/subagent-guidance.md` (absolute path) and prepend its contents to the subagent's prompt. This ensures all subagents use the correct (non-destructive) Read tool for file reading instead of Bash commands like `sed`.

**Mode Selection:**

- `--quick`: Skip semantic validation entirely (structure only)
- Default: Run completeness subagents only
- `--deep`: Run completeness + coherence + readiness subagents

#### Validation 3: Completeness Validation

**Default and deep modes. Skip entirely if `--quick`.**

**If specific artifact requested** (e.g. `/spec-validate prd`): launch only that artifact's subagent.

**Otherwise, launch one subagent per present artifact in parallel** — single message, parallel Task tool calls:

| Artifact present | Subagent prompt                            | Inputs passed                                                                                                        |
| ---------------- | ------------------------------------------ | -------------------------------------------------------------------------------------------------------------------- |
| `prd.md`         | `references/completeness/prompts/prd.md`   | `reference_path`, `artifact_path`, `type`                                                                            |
| `frd.md`         | `references/completeness/prompts/frd.md`   | `reference_path`, `artifact_path`, `prd_path` (if present), `type`                                                   |
| `edd.md`         | `references/completeness/prompts/edd.md`   | `reference_path`, `artifact_path`, `frd_path` (if present), `prd_path` (if present), `type`                          |
| `tasks.md`       | `references/completeness/prompts/tasks.md` | `reference_path`, `artifact_path`, `frd_path` (if present), `edd_path` (if present), `prd_path` (if present), `type` |

All `reference_path` values use **absolute paths** to the skill's `references/completeness/` directory.

**Wait for all completeness subagents to complete**, then aggregate their returned JSON arrays into a single issue list.

Time: ~5-10 seconds (parallel, not sequential)

---

#### Validation 3.5: Exploration Alignment Check (Conditional — MINOR only)

**Only run if** `.local/EXPLORATION.md` exists in the spec directory. (`.local/` is gitignored ephemeral storage.)

**Fire in parallel with completeness subagents** (same message, additional Task call).

**Not in the artifact validation chain.** Exploration is ephemeral context, not a required spec artifact.

Check lightweight FRD coherence against exploration findings inline (no subagent needed — minor-only, low context impact):

1. Read `.local/EXPLORATION.md`
2. Read `frd.md` (if exists)
3. Check:
   - FRD actors match user types found in explored codebase patterns
   - FRD requirements don't contradict known codebase constraints
   - FRD doesn't propose patterns that conflict with conventions in EXPLORATION.md

**Severity:** All issues from this check are 💡 **MINOR** — exploration is informational context, not authoritative spec.

**Do not block** on these issues. Surface them as suggestions only.

---

#### Validation 4: Coherence Validation (`--deep` only)

**Only run if `--deep` flag is set AND 2+ artifacts exist.**

Launch a single Task tool call after completeness subagents complete:

- **Prompt:** `references/prompts/coherence.md`
- **Inputs:** absolute paths for all present artifacts + `completeness_issues` (aggregated JSON from Validation 3) + `type`

Wait for the coherence subagent to return its JSON array. Append results to the aggregated issue list.

Time: ~10-15 seconds

---

#### Validation 5: Phase Readiness Check (`--deep` only)

**Only run if `--deep` flag is set.**

Launch a single Task tool call after Validation 4 completes (needs coherence results as input):

- **Prompt:** `references/prompts/readiness.md`
- **Inputs:** absolute paths for all present artifacts + `aggregated_issues` (completeness + coherence JSON) + `type`

Wait for the readiness subagent to return its JSON array. Append results to the aggregated issue list.

Time: ~5 seconds

---

#### Aggregation

After all subagents complete, the main context merges all returned JSON arrays into a unified issue list. The main context never reads artifact file contents directly — all semantic analysis happens inside subagents.

Pass the unified issue list to Phase 3.

---

### Validation Mode Summary

**Quick Mode (`--quick`):**

- Structural validation only (staleness, references)
- No subagents launched
- Time: < 1 second
- Use case: Fast sanity check, CI/CD

**Default Mode:**

- Structural + completeness subagents (parallel, one per artifact)
- Time: 5-10 seconds total (parallel, not sequential)
- Use case: Pre-phase transition, manual validation

**Deep Mode (`--deep`):**

- Structural + completeness subagents (parallel) → coherence subagent → readiness subagent
- Time: 15-30 seconds total
- Use case: Before stakeholder review, phase transition

**Artifact-Specific:**

```bash
/spec-validate prd
```

- Validates only PRD (structural + semantic)
- Time: ~5-10 seconds
- Use case: After editing specific artifact

---

## Phase 3: Categorize Issues by Severity

**Goal:** Organize all collected issues by severity level.

### Severity Definitions

**🚨 Critical (Blocking):**

**Structural:**

- Stale artifacts with uncommitted changes
- Broken frontmatter references

**Semantic:**

- Missing required sections (Customer Problem, Objectives, Metrics)
- Content fundamentally wrong (tech-focused problem, output objectives, unmeasurable metrics)
- Requirements describe implementation instead of behavior
- Architecture can't deliver functional requirements
- Tasks don't cover requirements

**Coherence:**

- FRD doesn't address PRD objectives
- EDD can't satisfy FRD requirements
- Major scope creep or misalignment

**Test:** "Would this block phase advancement or cause major failures?"

---

**⚠️ Major (Should Fix):**

**Structural:**

- Stale artifacts (committed but outdated)
- Broken internal links

**Semantic:**

- Content incomplete (missing evidence, vague objectives, no mitigations)
- Quality below standard (not SMART, generic risks, missing metric types)
- Multiple placeholders in important sections
- Requirements not atomic or testable
- No error handling tasks

**Coherence:**

- Some PRD objectives have no FRD requirements
- Incomplete task coverage
- Metrics not measurable

**Test:** "Would this cause significant problems during implementation?"

---

**💡 Minor (Nice to Fix):**

**Structural:**

- Missing references that could be added

**Semantic:**

- Content could be more detailed or specific
- Optional sections missing
- Minor placeholders in non-critical areas
- Clarity or readability improvements

**Coherence:**

- Traceability could be more explicit
- Minor scope additions

**Test:** "Would this be nice to improve but work can proceed?"

---

### Issue Structure

Each issue should have:

```json
{
  "severity": "critical|major|minor",
  "category": "staleness|completeness|coherence|references|readiness",
  "artifact": "prd.md",
  "section": "Success Metrics",
  "issue": "North Star metric is not measurable",
  "recommendation": "Add specific target and timeframe. Example: 'Increase checkout conversion from 40% to 55% by Q3 2026'",
  "line": 87,
  "example": "See PRD completeness reference Section 3"
}
```

---

## Phase 4: Generate Report

**Goal:** Create clear, actionable validation report combining structural and semantic findings.

### Report Structure

```markdown
🔍 Spec Validation: {spec-name}

Status: {✅ Ready|⚠️ Issues Found|🚨 Blocked}

┌─────────────────────────────────────────────┐
│ Validation Categories │
├─────────────────────────────────────────────┤
│ {✅|⚠️|🚨} Staleness {status} │
│ {✅|⚠️|🚨} References {status} │
│ {✅|⚠️|🚨} Completeness {status} │
│ {✅|⚠️|🚨} Coherence {status} │
│ {✅|⚠️|🚨} Phase Readiness {status} │
└─────────────────────────────────────────────┘

{If critical issues:}
🚨 Critical Issues ({count}):

1. {artifact}: {issue description}
   Section: {section}, Line: {line}
   → {recommendation}
   → {example reference if applicable}

2. {artifact}: {issue description}
   Section: {section}, Line: {line}
   → {recommendation}
   → {example reference if applicable}

{If major issues:}
⚠️ Major Issues ({count}):

3. {artifact}: {issue description}
   → {recommendation}

4. {artifact}: {issue description}
   → {recommendation}

{If minor issues:}
💡 Minor Issues ({count}):

5. {artifact}: {issue description}
   → {recommendation}

{Summary section:}
📊 Summary:

- Total issues: {count}
- Critical: {count} (must fix)
- Major: {count} (should fix)
- Minor: {count} (nice to fix)

{Next steps:}
🎯 Recommended Next Steps:

1. {Most important action}
2. {Second most important action}
3. {Third most important action}

{Phase readiness:}
To advance to {next_phase} phase:

- {Requirement 1} {✓|✗}
- {Requirement 2} {✓|✗}
- {Requirement 3} {✓|✗}

{If ready:}
✅ Ready to advance! Run /spec-continue to proceed.

{If not ready:}
⚠️ Not ready to advance. Fix {critical_count} critical issues first.

{Commands:}
Commands to fix issues:
/spec-validate {artifact} --fix - Fix quality issues interactively
/spec-draft {artifact} - Regenerate artifact
/spec-validate - Re-run validation

---

VALIDATION_SUMMARY
STATUS: {READY|BLOCKED|WARN}
BLOCKING_ISSUE: {STALENESS|MISSING|CRITICAL|NONE}
STALENESS_COUNT: {number}
MISSING_COUNT: {number}
CRITICAL_COUNT: {number}
MAJOR_COUNT: {number}
MINOR_COUNT: {number}
NEXT_ARTIFACT: {prd|frd|edd|tasks|none}

---
```

**VALIDATION_SUMMARY Format:**

This machine-parseable section is included at the end of every validation report for spec-continue to interpret.

**Fields:**

- `STATUS`: Overall validation status
  - `READY` - No blocking issues, safe to proceed
  - `WARN` - Has major/minor issues but not blocking
  - `BLOCKED` - Has blocking issues that must be fixed

- `BLOCKING_ISSUE`: Highest priority blocking issue type (checked in priority order)
  - `STALENESS` - Stale artifacts found (dependency updated after artifact)
  - `MISSING` - Required prerequisite artifacts missing
  - `CRITICAL` - Critical quality issues found
  - `NONE` - No blocking issues

- Issue counts:
  - `STALENESS_COUNT`: Number of stale artifacts
  - `MISSING_COUNT`: Number of missing required artifacts
  - `CRITICAL_COUNT`: Number of critical quality issues
  - `MAJOR_COUNT`: Number of major quality issues (not blocking)
  - `MINOR_COUNT`: Number of minor quality issues (not blocking)

- Next action:
  - `NEXT_ARTIFACT`: Next artifact to create (`prd`|`frd`|`edd`|`tasks`|`none`)

**Priority for BLOCKING_ISSUE:**

1. STALENESS (highest priority - check first)
2. MISSING (second priority - check if no staleness)
3. CRITICAL (third priority - check if artifacts exist and not stale)
4. NONE (no blocking issues)

**How NEXT_ARTIFACT is determined:**

- Checks which artifacts exist based on spec `type`:
  - `product_feature`: order is `prd → frd → edd → tasks` — returns first missing, or "none" if all present
  - `technical_initiative`: order is `frd → edd → tasks` — PRD is optional and never required; returns first missing, or "none" if all present
- No phase concept needed - just artifact dependencies

### Report Modes

**Default (Interactive):**

- Full report with colors
- Actionable recommendations
- Suggested commands

**Quick Mode (`--quick`):**

- Summary only
- Issue counts
- Pass/fail status

**JSON Mode (`--json`):**

- Machine-readable output
- For CI/CD integration
- Structured issue list

**Report Mode (`--report`):**

- Markdown file output
- Saved to `{spec_dir}/.local/validate/validation-report.md`
- Timestamped

---

## Phase 5: Interactive Fixing (Optional --fix mode)

**Goal:** Guide user through fixing issues interactively with clear options and immediate feedback.

**Trigger:** User invokes with `--fix` flag: `/spec-validate prd --fix`

**When to enter fixing mode:**

- After validation report is generated
- If issues were found (critical, major, or minor)
- User requested interactive fixing with `--fix` flag

### Step 5.1: Present Triage Summary

After showing the validation report, if `--fix` mode is active and issues exist, present issue selection.

Present the issue list interactively with multi-select
(follow the ask-user-question skill pattern with `multiSelect: true`).

Example schema:

```text
question: "Which issues would you like to address?"
header: "Triage"
multiSelect: true
options:
  - label: "#1: {Issue title} ({Severity})"
    description: "Lines {start}-{end}"
  - label: "All critical issues (Recommended)"
    description: "Address all blocking issues first"
  - label: "All major improvements"
    description: "Address all quality improvements"
  - label: "Skip for now"
    description: "Continue without fixing"
```

**Format:**

- Show up to 10 issues grouped by severity
- Number issues consecutively (1, 2, 3...)
- Include brief title + line range for each issue
- Offer convenience options: "All critical", "All major", "Skip for now"

**Example:**

```markdown
Which issues would you like to address?

Options:

- #1: Objective-metric misalignment (Critical) - Lines 45-67
- #2: Missing guardrail metric (Major) - Lines 56-62
- #3: Weak problem statement (Major) - Lines 23-35
- #4: Insufficient risk analysis (Major) - Lines 187-195
- #5: Unclear edge case (Minor) - Lines 134-138
- All critical issues (Recommended)
- All major improvements
- Skip for now
```

### Step 5.2: Interactive Refinement Loop

**For each selected issue, follow the two-step pattern:**

#### Step 1: Show Issue Context (Markdown)

```markdown
{emoji} {Severity} Issue {N}/{total}: {Title}

📍 Location: {Section name} (lines {start}-{end})

Current state:
{Quote actual content from artifact}

❗ Why this matters:
{Explain impact in 2-3 sentences}
{One-line consequence: X → Y → Z}
```

#### Step 2: Present Fix Options

**CRITICAL:** Present fix options interactively (follow the ask-user-question skill pattern).
Use `multiSelect: false` — exactly one fix at a time.

**Structure:**

- Question: "How would you like to fix {issue title}?"
- 3-4 specific fix choices with clear descriptions
- Mark recommended option: "(Recommended)"
- Include "Skip for now" option with consequence

**Example** (follow ask-user-question pattern):

```text
question: "How would you like to fix the objective-metric misalignment?"
header: "Fix approach"
multiSelect: false
options:
  - label: "Measure support directly (Recommended)"
    description: "Change North Star to 'Reduce support tickets from 15K to 5K/month'"
  - label: "Match objective to adoption"
    description: "Change objective to 'Increase retailer engagement with search'"
  - label: "Skip for now"
    description: "Will block progression to next phase"
```

#### Step 3: Apply Fix

Based on user's selection:

**If clear fix chosen:**

1. Edit file using StrReplace tool
2. Show before/after diff:

   ```text
   ✅ Updated {what} in {file} (lines {range})

   Before:
     {Old content with indentation}

   After:
     {New content with indentation}
   ```

3. Display progress: `📊 Progress: ▓▓░░░░░░ 2/8 issues addressed`

**If needs user input:**

1. Ask follow-up questions (follow the ask-user-question skill pattern)
2. Collect necessary details
3. Apply fix with user's input
4. Show before/after diff

**If skip:**

1. Note decision: "Skipped - noted for later"
2. Move to next issue

#### Step 4: Continue or Exit

After each fix:

- Update issue counter
- Preview next issue if available
- Ask: "Continue to next issue?" or "Stop for now?"

### Step 5.3: Completion Summary

**After refinement loop exits (user chooses "Stop" or all selected issues addressed):**

```markdown
📊 Review Progress Summary

✅ Addressed: {count}
• {issue 1 title} ({severity})
• {issue 2 title} ({severity})
• {issue 3 title} ({severity})

⏳ Remaining: {count}
🚨 {count} critical items
⚠️ {count} major items
💡 {count} minor items

🎯 Status: {Ready | Needs work | In progress}

{Context-specific recommendation based on what was fixed}

What's next?
{Present next action options — follow the ask-user-question skill pattern}
```

**Next action options:**

- Continue fixing remaining issues
- Re-run validation to verify fixes
- Advance to next phase (if ready)
- Exit and return later

---

## Phase 6: Recommend Actions

**Goal:** Give user clear next steps based on validation results.

### Action Priority

**If critical issues:**

```text
Priority: Fix critical issues immediately
  1. Fix issue with highest impact
  2. Re-run validation
  3. Then address major issues

Blocking: Cannot advance to next phase
```

**If major issues only:**

```text
Priority: Should fix before advancing
  1. Address major issues
  2. Re-run validation
  3. Consider advancing with minor issues

Recommended: Fix before phase transition
```

**If minor issues only:**

```text
Priority: Can advance, improve later
  1. Advance to next phase if ready
  2. Track minor issues for future cleanup
  3. Address during next artifact update

Optional: Safe to proceed
```

**If no issues:**

```text
✅ All validations passed!

Next steps:
  - Advance to next phase: /spec-continue
  - Or improve quality: /spec-validate {artifact} --fix
```

---

## Interactive Fixing UX Guide (--fix mode)

**CRITICAL REQUIREMENT:** When in `--fix` mode, MUST present ALL interactive decision points
using the ask-user-question skill pattern. DO NOT present options as plain text bullets.

### Core UX Principles

#### 1. Progressive Disclosure

- Start with high-level summary → dive into specifics
- Show critical issues → major → minor
- One issue at a time, not all at once

#### 2. Action-First Approach

- Start with the decision, not the data
- Present "How to fix" before lengthy explanation
- Every screen has 3-4 clear options with recommended path

#### 3. Visual Hierarchy

- Use emojis consistently (🚨 Critical, ⚠️ Major, 💡 Minor)
- Visual progress bars (▓▓░░░░░░)
- Scannable formatting with location, state, impact

#### 4. One Thing at a Time

- Triage summary → user selects issues → fix one by one
- Don't dump all findings at once
- Sequential: show issue → get choice → apply fix → show progress → next

#### 5. Bias Towards Action

- Every decision point has clear options
- Recommended path always marked "(Recommended)"
- Time estimates included where relevant
- "Skip for now" option with consequence

### The Two-Step Pattern

**MANDATORY for every decision point:**

#### Step 1: Show Context (Markdown)

```markdown
{emoji} {Severity} Issue {N}/{total}: {Title}

📍 Location: {Section name} (lines {start}-{end})

Current state:
{Quote actual content from artifact}

❗ Why this matters:
{Explain impact in 2-3 sentences}
{One-line consequence: X → Y → Z}
```

#### Step 2: Present Options (ask-user-question skill pattern)

Present fix options following the ask-user-question skill pattern:

```text
question: "How would you like to fix {issue title}?"
header: "Fix approach"
multiSelect: false
options:
  - label: "{Option A} (Recommended)"
    description: "{Specific action with context or example}"
  - label: "{Option B}"
    description: "{Alternative action with context}"
  - label: "Skip for now"
    description: "{Consequence of skipping}"
```

Use AskUserQuestion (Claude Code), AskQuestion (Cursor), request_user_input (Codex), or fall back per the ask-user-question skill.

**DO NOT show plain text checkbox lists:**

```markdown
❌ WRONG:
[ ] Option A (Recommended)
[ ] Option B
[ ] Skip for now
```

### Question Design Guidelines

**Question text:**

- Clear and specific, ends with question mark
- Example: "How would you like to fix the objective-metric misalignment?"

**Header:**

- Short label (5-12 chars): "Fix approach", "Next action", "Metric focus"

**Single vs multi-select:**

- Single-select (default) for all fix choices and decisions
- Multi-select ONLY for the initial triage issue selection

**Options:**

- 3-4 max — more is overwhelming
- Short, action-oriented labels ("Add guardrail metric")
- Always mark one "(Recommended)"
- Each option explains what happens if chosen

### Common Mistakes to Avoid

❌ **Never show plain checkbox lists** — always follow the ask-user-question pattern
❌ **Don't use multi-select for fix options** — single-select only
❌ **Don't skip the two-step pattern** — context first, then options
❌ **Don't provide more than 4 options** — keep it scannable
❌ **Don't hide the recommended path** — always mark one option

✅ **Always follow the ask-user-question pattern for decisions**
✅ **Follow two-step pattern: context → options**
✅ **Single-select for fix options**
✅ **3-4 options max**
✅ **Mark recommended option in label**

### Visual Hierarchy for --fix Mode

**Consistent emoji usage throughout:**

**Severity:**

- 🚨 Critical (blocks progression)
- ⚠️ Major (strengthen quality)
- 💡 Minor (nice-to-have)
- ✅ Strength (working well)

**Context:**

- 🎯 Summary/Status
- 📍 Location
- 📊 Progress
- 🤔 Challenge (use sparingly for critical issues)

**Outcomes:**

- ❗ Impact/Why
- ✨ Solution/How
- ⏳ Remaining
- 🔄 Alternative

### Best Practices for --fix Mode

**Be Specific and Concrete:**

- Quote actual content from the artifact
- Provide specific line numbers
- Show concrete before/after examples

**Example:**

```markdown
✅ Current (lines 34-36): "We want to improve the user experience"
Problem: Vague objective without measurable outcome
Suggested: "Reduce checkout abandonment from 35% to 20%"

❌ "The objectives section needs to be more specific and measurable."
```

**Explain the "Why":**

- Why does this matter?
- What's the impact of not fixing it?

**Example:**

```markdown
✅ ❗ Why this matters:
Misaligned metrics lead to wrong prioritization. You could hit
30% adoption but support tickets increase. Team celebrates
success while problem gets worse.

❌ "Problem: Metric doesn't match objective."
```

**Track Progress Visually:**

```markdown
✅ Updated metric in prd.md

Progress: ▓▓░░░░░░ 2/8 issues addressed

Next: ⚠️ Major improvement 1/3 - Add guardrail metric
```

**Acknowledge Strengths:**

```markdown
✅ Strengths:
• Clear business value: $2.4M GMV impact well-quantified
• Strong user stories: 9 stories, all follow format
• Solid evidence: 5 pieces from support + interviews
```

---

### Integration with Other Skills

**With spec-continue:**

```bash
# spec-continue calls spec-validate before phase transitions
/spec-continue
  → Runs /spec-validate automatically
  → If critical issues: blocks advancement, recommends --fix mode
  → If major issues: asks for confirmation or suggests --fix
  → If minor only: proceeds with warning
```

**With --fix mode:**

```bash
# After validation, can launch interactive fixing
/spec-validate prd
  → Finds 5 semantic issues in PRD
  → Shows validation report

/spec-validate prd --fix
  → Finds 5 semantic issues
  → Launches interactive fixing loop
  → Guides through fixing each issue
  → Shows before/after diffs
```

**With spec-draft:**

```bash
# Can recommend artifact updates
/spec-validate
  → Finds FRD is stale (PRD updated after it)
  → Recommends: Review PRD changes and update FRD
  → User can run: /spec-draft frd (to regenerate or update)
```

---

## Usage

### Basic Usage

```bash
# Validate current/most recent spec
/spec-validate

# Validate specific spec
/spec-validate .specs/20260216-feature

# Quick validation (structure only, < 1 second)
/spec-validate --quick

# Deep validation (includes coherence + readiness, 15-30 seconds)
/spec-validate --deep

# JSON output (for automation)
/spec-validate --json

# Save report to file
/spec-validate --report
```

### With Validation Modes

```bash
# Quick mode (structure only, < 1 second)
/spec-validate --quick

# Default mode (structure + semantic, 5-10 seconds per artifact)
/spec-validate

# Deep mode (includes coherence + readiness, 15-30 seconds)
/spec-validate --deep
```

### With Artifact Type

```bash
# Validate specific artifact
/spec-validate prd
/spec-validate frd
/spec-validate edd
/spec-validate tasks
```

### With Interactive Fixing

```bash
# Validate + fix issues interactively
/spec-validate prd --fix          # Validate PRD + interactive fixing
/spec-validate frd --fix          # Validate FRD + interactive fixing
/spec-validate edd --fix          # Validate EDD + interactive fixing
/spec-validate --fix              # Validate all artifacts + interactive fixing

# Combined with other modes
/spec-validate prd --deep --fix   # Deep validation + fixing
```

**How --fix mode works:**

1. Runs full validation (structural + semantic)
2. Generates report showing all issues
3. If issues found, launches interactive fixing loop
4. Guides you through fixing issues one-by-one
5. Shows before/after diffs for each fix
6. Tracks progress visually

**When to use --fix:**

- After creating/updating an artifact
- Before phase transitions
- When validation report shows issues
- To improve spec quality interactively

---

## Error Handling

### Error: No Specs Found

```markdown
❌ Error: No specs found

No spec directories found in .specs/

Create a new spec first:
/spec-init
```

### Error: Invalid Spec

```markdown
❌ Error: Invalid spec directory

The directory exists but spec.json is missing or invalid.

Fix:

1. Check .specs/{name}/spec.json exists
2. Verify it's valid JSON
3. Re-run /spec-init if needed
```

### Error: No Artifacts

```markdown
⚠️ Warning: No artifacts found

Spec exists but has no markdown artifacts.

Next step:
/spec-draft prd - Create PRD first
```

---

## Success Criteria

Validation is successful if:

**Execution:**
✅ All validation checks run without errors
✅ Issues are correctly categorized by severity
✅ Report is clear and actionable
✅ Recommendations are specific

**Accuracy:**
✅ No false positives (flagging valid content as issues)
✅ No false negatives (missing real issues)
✅ Severity levels are appropriate

**Usability:**
✅ User understands what's wrong
✅ User knows how to fix it
✅ Clear path to next steps

**Integration:**
✅ Works with spec-continue (before phase transitions)
✅ Interactive fixing mode (--fix flag) for issue resolution
✅ Works standalone (manual validation)

---

## Examples

### Example 1: All Validations Pass

```text
🔍 Spec Validation: payment-integration

Status: ✅ Ready

┌─────────────────────────────────────────────┐
│ Validation Categories                       │
├─────────────────────────────────────────────┤
│ ✅ Staleness       No stale artifacts       │
│ ✅ References      All links valid          │
│ ✅ Completeness    All sections complete    │
│ ✅ Coherence       Artifacts aligned        │
│ ✅ Phase Readiness Ready for Implement      │
└─────────────────────────────────────────────┘

📊 Summary:
  - Total issues: 0
  - All validations passed!

🎯 Next Steps:
  ✅ Ready to advance to Implement phase

Run /spec-continue to proceed.
```

### Example 2: Critical Issues Found

```text
🔍 Spec Validation: payment-integration

Status: 🚨 Blocked

┌─────────────────────────────────────────────┐
│ Validation Categories                       │
├─────────────────────────────────────────────┤
│ ✅ Staleness       No stale artifacts       │
│ ✅ References      All links valid          │
│ 🚨 Completeness    2 critical issues        │
│ ⚠️  Coherence       1 major issue           │
│ 🚨 Phase Readiness Blocked                  │
└─────────────────────────────────────────────┘

🚨 Critical Issues (2):

  1. prd.md: North Star metric is not measurable
     Section: Success Metrics, Line: 87
     → Current: "Improve checkout experience"
     → Fix: Add specific target and timeframe
     → Example: "Increase checkout conversion from 40% to 55% by Q3 2026"
     → See: PRD completeness reference Section 3

  2. prd.md: Objectives are outputs instead of outcomes
     Section: Objectives, Line: 42
     → Current: "Build new checkout flow"
     → Fix: Rewrite as measurable outcome
     → Example: "Reduce checkout abandonment from 40% to 25%"

⚠️ Major Issues (1):

  3. Coherence: PRD objective 'Improve mobile experience' has no FRD requirements
     Artifacts: prd.md, frd.md
     → Add functional requirements for mobile in FRD:
       - Responsive design down to 320px
       - Touch-optimized UI (44px tap targets)
       - Mobile-specific user journeys

📊 Summary:
  - Total issues: 3
  - Critical: 2 (must fix to advance)
  - Major: 1 (should fix)

🎯 Recommended Next Steps:
  1. Fix critical: Make North Star metric measurable
  2. Fix critical: Rewrite objectives as outcomes
  3. Fix major: Add mobile requirements to FRD
  4. Re-run /spec-validate to verify fixes

To advance to Explore phase:
  - Fix 2 critical issues (blocking)
  - Recommended: Fix 1 major issue

Commands to fix:
  /spec-improve prd  - Improve PRD quality
  /spec-draft frd    - Add missing FRD requirements
```

---

This skill provides comprehensive validation using hybrid approach: fast structural checks (bundled scripts) + deep semantic analysis (LLM-based) to ensure specs are high-quality and ready for progression through EPDD phases.
