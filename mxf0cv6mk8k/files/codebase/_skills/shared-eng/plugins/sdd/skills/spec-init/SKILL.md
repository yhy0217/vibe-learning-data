---
name: spec-init
description: Initialize a new spec
allowed-tools:
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts:*)
  - Read
  - Write
  - AskUserQuestion
  - Skill
metadata:
  product_area: AI_PLATFORM
  id: b700ab1f-04f1-4ae0-aca0-21014bec166a
  version: 1
---

# Create Spec Skill

Initializes a new spec directory with proper state tracking.

## Usage

Invoked by the `/spec-init` command.

**Input:** Feature description (natural language) — optional, will prompt if not provided. Optional `--name` (kebab-case title override), `--owner` (email), `--ff` to force `quick_change` classification, and `--yes` to skip the confirmation dialog (Step 6).

**Invocation examples:**

```bash
/spec-init "Improve search relevance for retailers"
/spec-init
/spec-init --name "custom-title" "Feature description"
/spec-init --ff "Fix the false OOS nudge"
/spec-init --ff --yes --name "remove-flag" "Remove the FE_FOO setting"
```

---

## Execution Flow

Steps run in order:

1. Get description
2. Improve description
3. Classify type
4. Generate title
5. Get owner
6. Confirm with user
7. Run script + validate
8. Link Slack channel
9. Launch spec-continue

---

### Step 1: Get Description

**If arguments provided:** extract description and skip to Step 2.

**If no arguments:**

Ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or the ask-user-question skill:

```yaml
question: "Is there an existing doc for this feature? (e.g. Notion, Google Doc, Figma, Jira)"
header: "Existing doc"
options:
  - "Yes, I have a link"
  - "No, starting fresh"
```

- **"Yes, I have a link"** — ask for the URL, then attempt to read it (MCP integrations, WebFetch, etc.)
  - If readable: extract description. If clear → skip Step 2. If partial → pre-fill Step 2 with extracted text.
  - If unreadable: note it, continue to Step 2.
  - While reading: scan for any Slack channel URL (`*.slack.com/archives/{channel_id}`) — store for Step 7.
  - Store URL for PRD frontmatter `references:` field.
- **"No, starting fresh"** — continue to Step 2.

Then ask: **"What are you building?"**

If partial text was extracted from the doc, offer it as a starting point: _"Based on the doc, it looks like you're building [extracted] — is that right?"_

---

### Step 2: Improve Description

Analyze the description for clarity, specificity, and completeness.

**If already clear and specific:** skip this step, proceed to Step 3.

**If improvable:** present a comparison using AskUserQuestion (Claude Code), AskQuestion (Cursor), or the ask-user-question skill:

```yaml
question: |
  I can improve the description for clarity. Which version do you prefer?

  **Original:**
  {user's original description}

  **Improved:**
  {Claude's improved version}
header: "Description"
options:
  - label: "Use improved version"
    description: "Use the clearer, more specific description"
  - label: "Keep original"
    description: "Use my original wording as-is"
  - label: "Edit manually"
    description: "I'll provide a different description"
```

- **"Edit manually"** → ask "What should the description be?", then re-run this step on the new text.

**Improvement guidelines:** more specific and actionable, fix grammar/typos, add context if vague (e.g. "improve search" → "improve search relevance for retailers"), keep to 1–2 sentences, preserve intent.

---

### Step 3: Classify Type

Using the finalized description, infer the type. Do not ask — classify silently, then surface the result in the Step 5 confirmation where the user can correct it.

**Quick-change override:** If the user passed `--ff`, bypass the heuristic and set `type = quick_change` directly.

**Classification heuristic:**

- **`product_feature`** — User-facing capability; language around customers, retailers, brands, UX, onboarding, checkout, search, discovery, payments, notifications; verbs like "add," "build," "improve," "redesign" applied to user-visible behavior.
- **`technical_initiative`** — Engineering-driven; language around services, infrastructure, architecture, migrations, refactoring, performance, latency, extraction, decoupling, deprecation, scaling, technical debt; verbs like "extract," "migrate," "refactor," "split," "consolidate," "upgrade" applied to internal systems.
- **`quick_change`** — Scoped bug fix or lightweight improvement; keywords like "fix," "bug," "cleanup," "remove flag," "refactor," "update config"; signals include a single file or component and no cross-cutting concerns.

When signals are mixed, lean toward `product_feature` — it's safer to start product-framed and let the user correct downward than to miss customer context.

Store the classification as `type` (a local variable) for use in Steps 5 and 6.

---

### Step 4: Generate Title

**If user provided `--name`:** validate it's kebab-case. If not, offer to fix it.

**Otherwise:** extract 2–4 key words from description, convert to kebab-case.

- `"Revamp brand onboarding to increase completion"` → `revamp-brand-onboarding`
- `"Add guest checkout feature"` → `guest-checkout`
- `"Improve search relevance for retailers"` → `improve-search-relevance`

Guidelines: lowercase with hyphens, 2–4 words, action-noun format when possible, no special characters, 50-char max.

---

### Step 5: Get Owner

Run `git config user.email`. Use empty string if unavailable.

---

### Step 6: Confirm with User

**If `--yes` was provided:** Skip the interactive confirmation. Print the details (title, description, directory, owner, type) as an informational message and proceed directly to Step 7. This is used by automated callers like `/spec-fast` that have already validated the inputs.

**Otherwise:** Present details and ask for confirmation. Include the classified type with a brief note explaining it's correctable and consequential:

```text
I'll create a new spec with these details:

**Title:** [generated-title]
**Description:** [description]
**Directory:** .specs/[YYYYMMDD]-[generated-title]/
**Owner:** [email]
**Type:** [Product Feature | Technical Initiative | Quick Change] ← inferred from your description

The type shapes the questions we ask — e.g., customer metrics vs. engineering metrics, user stories vs. system contracts. You can change it here if I got it wrong.

Ready to proceed? (or let me know if you'd like to change anything)
```

- **Confirmed** → proceed.
- **Change requested** → apply (including type if mentioned) and re-present.
- **Cancelled** → exit: _"Spec creation cancelled. Run /spec-init again when ready."_

---

### Step 7: Run Script + Validate

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/spec_init.py \
  --name "[short-name]" \
  --description "[full description]" \
  --owner "[email]" \
  --type "[product_feature|technical_initiative|quick_change]" \
  --json
```

Script returns JSON:

```json
{
  "success": true,
  "spec_dir": ".specs/20260213-revamp-brand-onboarding",
  "spec_name": "20260213-revamp-brand-onboarding",
  "spec_file": ".specs/20260213-revamp-brand-onboarding/spec.json"
}
```

Validate:

- [ ] Directory exists
- [ ] `spec.json` is valid JSON with required fields: `version`, `id`, `type`, `spec.name`, `spec.description`, `spec.jira_key`
- [ ] `type` is one of `product_feature`, `technical_initiative`, `quick_change`
- [ ] `id` matches directory name
- [ ] Only `spec.json` exists (no extra files)
- [ ] `.gitignore` contains pattern for `.specs/**/.local/` (see `CLAUDE.md`/`AGENTS.md` for ephemeral file conventions)

Report success:

```text
✅ Spec initialized: 20260213-revamp-brand-onboarding
📁 Directory: .specs/20260213-revamp-brand-onboarding/
📄 Created: spec.json
```

---

### Step 7.5: Pre-warm Repo Cache (background)

After the spec directory is created, run the cache pre-warm script in the background — do not wait, do not block the flow:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/prewarm-repo-cache.py &
```

Print the script's output to the user. If `gh` is unavailable or the script errors, skip silently.

---

### Step 8: Link Slack Channel

**Fast path — channel found in reference doc (Step 1):**

1. Extract channel ID from `*.slack.com/archives/{channel_id}`.
2. Search Slack to resolve channel name.
3. Confirm: _"Found Slack channel **#[name]** in the reference doc — linking it to the spec."_
4. Write `slack_channel` (`{ "id": "...", "name": "..." }`) to `spec.json`.

**Standard path — no channel found:**

Ask: **"What's the Slack channel for this feature? (e.g. `#f-my-project`) — or type 'skip'."**

- Channel provided → parse (strip `#`, extract ID from URL if pasted) and write to `spec.json`.
- Skipped or blank → leave `slack_channel` as `null`.

This step never blocks — continue regardless of outcome.

---

### Step 9: Launch next workflow

Invoke the appropriate continuation:

```text
Skill(skill: "spec-continue")
```

- Always use `Skill("spec-continue")` on this branch, including `--ff` and auto-classified `quick_change` cases.
- `spec-continue` remains the only continuation entrypoint introduced at this stage of the stack.

If user cancels before this step, the spec directory remains valid — resume with `/spec-continue` from the spec directory.

---

## Error Handling

| Condition                | Message                                                | Recovery                                                     |
| ------------------------ | ------------------------------------------------------ | ------------------------------------------------------------ |
| User cancelled           | "Spec creation cancelled. No directory was created."   | Re-run `/spec-init`                                          |
| Directory already exists | "Spec with this name already exists: `.specs/[name]/`" | Use a different description or continue the existing spec    |
| Invalid name             | "Could not generate valid spec name."                  | Provide clearer description or use `--name`                  |
| Script failed            | "Failed to create spec directory. Details: [error]"    | Check write permissions, `.specs/` accessibility, disk space |

---

## State File

`spec.json` shape after creation:

```json
{
  "version": "1.0",
  "id": "20260213-revamp-brand-onboarding",
  "type": "product_feature",
  "spec": {
    "name": "Revamp Brand Onboarding",
    "description": "Revamp brand onboarding to increase completion rates",
    "jira_key": null,
    "jira_epic_url": null,
    "slack_channel": null
  }
}
```

- `id` — immutable, matches directory name (`YYYYMMDD-kebab-case`)
- `type` — `product_feature`, `technical_initiative`, or `quick_change`; set at init, readable by all downstream skills
- `spec.name` — human-readable Title Case
- `spec.slack_channel` — `{ "id": "C12345678", "name": "f-feature-name" }` or `null`
- Phase is not stored — determined by which artifact files exist in the directory.
- `execution_engine` — **NOT** set at init. This optional top-level field (`"orca"` or `"samurai"`) is written later by `/spec-apply` to record which engine was chosen. Downstream skills (`spec-continue`, `spec-plan-update`) treat its absence as `"samurai"` for backward compatibility.

---

## Example

**Input:** `/spec-init "Revamp brand onboarding to increase completion rates"`

1. Extract description.
2. Analyze — description improvable. User is shown comparison, selects "Keep original".
3. Classify: "revamp brand onboarding" → signals user-facing experience + completion metric → `product_feature`.
4. Generate title: `revamp-brand-onboarding`.
5. Get owner from git: `ryan.closner@faire.com`.
6. Confirm:
   ```text
   Title: revamp-brand-onboarding
   Description: Revamp brand onboarding to increase completion rates
   Directory: .specs/20260216-revamp-brand-onboarding/
   Owner: ryan.closner@faire.com
   Type: Product Feature ← inferred from your description
   → User: "Yes"
   ```
7. Script runs with `--type product_feature`, validation passes.
8. No Slack channel in args — user provides `#f-brand-onboarding`.
9. spec-continue launches → determines PRD is next → starts PRD creation.

---

**Input:** `/spec-init "Extract order service from the monolith"`

Step 3 classifies: "extract order service from monolith" → extraction + service boundary language → `technical_initiative`. Step 6 confirmation:

```text
Type: Technical Initiative ← inferred from your description

The type shapes the questions we ask — e.g., engineering metrics
instead of customer stories, system contracts instead of user journeys.
→ User: "Looks right, proceed"
```

Step 7 runs with `--type technical_initiative`.

---

**Input:** `/spec-init --ff "Fix the false OOS nudge"`

Step 3 bypasses heuristic classification because `--ff` was provided and sets `type = quick_change`. Step 6 confirmation highlights:

```text
Type: Quick Change

This is a scoped fix or lightweight improvement.
→ User: "Proceed"
```

Step 9 still invokes `Skill("spec-continue")` on this branch.

---

## Success Criteria

- [ ] Prompts for description when none provided
- [ ] Generates valid kebab-case title from description
- [ ] Accepts `--name` override and validates kebab-case
- [ ] Gets owner from git config automatically
- [ ] Classifies type silently from description (Step 3) — no extra prompt
- [ ] Confirmation screen shows type with explanatory note
- [ ] User can correct type from the confirmation step
- [ ] `type` written to `spec.json` as `product_feature`, `technical_initiative`, or `quick_change`
- [ ] Shows details for confirmation; allows edits; handles cancellation
- [ ] Directory created with `YYYYMMDD-name` prefix
- [ ] `spec.json` is valid JSON with all required fields
- [ ] `id` matches directory name; `name` is Title Case
- [ ] Slack channel linked or skipped without blocking
- [ ] Launches `spec-continue` automatically after Slack step
