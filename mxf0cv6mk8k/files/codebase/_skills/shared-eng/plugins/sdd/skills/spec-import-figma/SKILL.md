---
name: spec-import-figma
description: Generate Gherkin acceptance criteria from a Figma design and integrate into the active spec
allowed-tools:
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts:*)
  - Read
  - Write
  - Edit
  - AskUserQuestion
  - mcp__figma__*
metadata:
  product_area: AI_PLATFORM
---

# Spec Import Figma Skill

Extracts design structure from Figma via MCP, asks targeted clarifying questions, and generates comprehensive acceptance criteria in strict Gherkin format. When run inside a spec directory, saves output as `acceptance-criteria.md` and updates `spec.json`.

## Usage

Invoked by the `/spec-import-figma` command.

**Input:** Figma URL — optional, will prompt if not provided.

**Invocation examples:**

```bash
/spec-import-figma "https://www.figma.com/design/hdcvpXRiAEVbVZPmEx7em8/?node-id=2002-6"
/spec-import-figma
```

---

## Execution Flow

Steps run in order:

1. Get Figma URL
2. Fetch and analyze design
3. Present structure + confirm
4. Ask clarifying questions
5. Generate acceptance criteria
6. Save output

---

### Step 1: Get Figma URL

**If argument provided:** extract URL and skip to Step 2.

**If no argument:** ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or the ask-user-question skill:

```yaml
question: "What's the Figma URL for this design?"
header: "Figma URL"
options:
  - label: "I have a URL"
    description: "Paste a figma.com/design/... or figma.com/file/... link"
  - label: "No URL — describe design manually"
    description: "Skip Figma fetch and provide a description of the UI"
```

**If URL provided:** parse using `python3 ${CLAUDE_SKILL_DIR}/scripts/parse_figma_url.py`:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/parse_figma_url.py "<url>"
# Returns JSON: { "file_key": "...", "node_id": "...", "mode": "..." }
```

**Validation:** URL must match `figma.com/design/{fileKey}` or `figma.com/file/{fileKey}`. If invalid, show examples and re-prompt.

**If "describe manually":** skip Steps 2–3; use the provided description in Step 4.

---

### Step 2: Fetch and Analyze Design

Call Figma MCP with the extracted file key:

```javascript
figma_fetch_figma_file({
  key: "<file_key>",
  nodeIds: ["<node_id>"], // omit if no node ID
});
```

**On API failure:** offer retry, ask for different URL, or continue with manual description.

From the response, extract:

1. **File metadata** — name, last modified, thumbnail URL
2. **Node hierarchy** — section/frame names, types, nesting depth
3. **Component inventory** — component sets, total components (sample 5–10 names)
4. **Pattern detection** — scan frame names for keywords:
   - Modal: `modal`, `dialog`, `popup`, `overlay`
   - List/Table: `list`, `table`, `grid`, `items`
   - Form: `form`, `input`, `field`, `submit`
   - Multi-step: `step`, `wizard`, `flow`, `stage`
   - States: `default`, `hover`, `active`, `error`, `success`, `empty`

---

### Step 3: Present Structure and Confirm

Display structured summary:

```text
📊 Figma Design Analysis

File: [File Name]
Last Modified: [Date]
Link: [URL]

🎨 Structure:
  [Frame 1] (type: FRAME)
  [Frame 2] (type: FRAME)

🎯 Detected Patterns:
  • [Pattern 1]
  • [Pattern 2]

🔄 Inferred User Flow:
  [Best guess from frame names and structure]
```

Then ask:

```yaml
question: "Does this analysis match your understanding of the design?"
header: "Validation"
multiSelect: false
options:
  - label: "Yes, continue (Recommended)"
    description: "Analysis looks correct — proceed with questions"
  - label: "No, let me clarify"
    description: "Analysis is incorrect — describe what's wrong"
  - label: "Partial, needs context"
    description: "Mostly correct but missing details — describe"
```

- **"No"** or **"Partial"** → accept clarification via "Other" text, adjust understanding, re-present.

---

### Step 4: Ask Clarifying Questions

Ask **5–7 questions** across 3 batches based on detected patterns. Use AskUserQuestion (Claude Code), AskQuestion (Cursor), or the ask-user-question skill. See `references/questions/README.md` for full question templates.

#### Batch 1 — Feature Context (always ask, 2–3 questions)

```yaml
question: "What is the main goal of this feature from the user's perspective?"
header: "Feature Goal"
multiSelect: false
options:
  - label: "Complete a transaction"
    description: "Purchase, submit, or finalize something"
  - label: "Manage or organize data"
    description: "Create, update, delete, or organize information"
  - label: "Discover or browse content"
    description: "Search, filter, or explore options"
  - label: "Configure or customize"
    description: "Set preferences or personalization"
```

```yaml
question: "Who are the primary users of this feature?"
header: "User Types"
multiSelect: true
options:
  - label: "First-time users"
    description: "Completing this action for the first time"
  - label: "Returning users"
    description: "Users who have done this before"
  - label: "Admin / power users"
    description: "Elevated permissions or advanced needs"
  - label: "Multiple user types"
    description: "Different behaviors per user segment"
```

```yaml
question: "What is the happy path through this experience?"
header: "Happy Path"
multiSelect: false
options:
  - label: "Linear workflow"
    description: "Step 1 → Step 2 → Step 3 (describe in Other)"
  - label: "Branching workflow"
    description: "Different paths based on choices (describe in Other)"
  - label: "Iterative workflow"
    description: "Users can loop back or repeat steps (describe in Other)"
```

#### Batch 2 — Pattern-based (2–3 questions, conditional)

- **Modal detected →** "How can users close this modal?" (multi-select: X button, Cancel, Escape, Backdrop click); "What triggers it to open?"; "Any unsaved changes warnings?"
- **List/Table detected →** "What list features are available?" (Search, Filters, Sorting, Bulk actions); "How is pagination handled?"
- **Form detected →** "Which fields have validation?" (Required, Format, Conditional, Server-side)
- **Multi-step detected →** "What navigation exists?" (Linear, Back, Skip, Save progress)

#### Batch 3 — Edge Cases and Errors (always ask, 2 questions)

```yaml
question: "What edge cases should we test?"
header: "Edge Cases"
multiSelect: true
options:
  - label: "Empty state"
    description: "No data available or loaded"
  - label: "Maximum limits"
    description: "Too many items, character limits, etc."
  - label: "Duplicates"
    description: "Duplicate detection or prevention"
  - label: "Boundary conditions"
    description: "Min/max values, date ranges, etc."
```

```yaml
question: "What error scenarios should we test?"
header: "Error Cases"
multiSelect: true
options:
  - label: "API failures"
    description: "4xx, 5xx responses from backend"
  - label: "Network timeouts"
    description: "Slow or interrupted connections"
  - label: "Invalid data"
    description: "Malformed or unexpected input"
  - label: "Permissions"
    description: "Unauthorized or forbidden access"
```

---

### Step 5: Generate Acceptance Criteria

Generate **30+ acceptance criteria** across 8 dimensions. Follow `references/scenario-types/coverage-matrix.md` for dimension-specific guidance.

**Coverage dimensions:**

1. Happy Paths (3–5 criteria)
2. User Interactions (8–12 criteria)
3. Error Handling (3–5 criteria)
4. Edge Cases (3–5 criteria)
5. Accessibility (2–3 criteria)
6. Responsive Design (1–2 criteria)
7. Performance (1–2 criteria)
8. Cross-Cutting Concerns (2–4 criteria)

**Gherkin rules:**

- Business language, not technical jargon
- One action per `When` step
- Add Figma frame references as `# Figma: [frame-name]` comments
- Follow structure in `templates/feature-file-structure.md`

**Quality gate before outputting:**

- [ ] Minimum 25 scenarios (target 30–35)
- [ ] All 8 dimensions represented
- [ ] Valid Gherkin syntax throughout
- [ ] Figma references in ≥50% of scenarios
- [ ] No placeholder text (`[TODO]`, `[FILL IN]`)

See `references/validation-checklist.md` for full quality rubric.

---

### Step 6: Save Output

**Detect spec context:**

```bash
ls .specs/*/spec.json 2>/dev/null | head -1
```

**Ask where to save** using AskUserQuestion:

```yaml
question: "Where would you like to save the acceptance criteria?"
header: "Save Location"
multiSelect: false
options:
  # Include spec dir option if .specs/ detected
  - label: "In spec directory: .specs/{spec-id}/"
    description: "Save as acceptance-criteria.md alongside other spec artifacts"
  - label: "Current directory"
    description: "Save in the current working directory"
  - label: "Custom path"
    description: "Specify a different location (enter in Other)"
```

**Filename:** `acceptance-criteria.md` (default) or `{feature-name}.feature` if treating as a feature file.

**If saved to spec directory:**

1. Write `acceptance-criteria.md` to `{spec_dir}/`.
2. Update `spec.json` with `design_artifacts`:

```json
{
  "design_artifacts": {
    "figma_file": "<file_key>",
    "figma_node": "<node_id>",
    "figma_url": "<url>",
    "acceptance_criteria": "acceptance-criteria.md",
    "generated_date": "<YYYY-MM-DD>"
  }
}
```

**Post-save summary:**

```text
✅ Generated acceptance criteria

📄 File: {path}
📊 Statistics:
  • [X] total acceptance criteria
  • [Y] Gherkin scenarios defined

🎯 Coverage:
  ✅ Happy paths       ✅ User interactions
  ✅ Error handling    ✅ Edge cases
  ✅ Accessibility     ✅ Responsive design
  ✅ Performance       ✅ Cross-cutting concerns

📐 Figma references embedded throughout
```

Then ask next steps:

```yaml
question: "What would you like to do next?"
header: "Next Steps"
multiSelect: false
options:
  - label: "Use in FRD (Recommended)"
    description: "Run /spec-draft frd — acceptance criteria will be incorporated"
  - label: "Continue spec workflow"
    description: "Run /spec-continue to see what's next"
  - label: "Done"
    description: "No additional action needed"
```

---

## Spec Integration

When `acceptance-criteria.md` is present in a spec directory, `spec-draft frd` reads it automatically and uses the Gherkin scenarios as input for `AC-XXX` entries in the FRD. No manual linking required.

> **Note on temporary output:** `acceptance-criteria.md` is a committed spec artifact. This skill does not currently produce any temporary output. If future versions add intermediate or ephemeral output, it must follow the ephemeral file conventions in `CLAUDE.md`/`AGENTS.md`.

---

## Error Handling

| Condition             | Message                                          | Recovery                                     |
| --------------------- | ------------------------------------------------ | -------------------------------------------- |
| Invalid Figma URL     | "Invalid URL format."                            | Re-prompt with examples                      |
| Figma API failure     | "Unable to fetch Figma file. Check permissions." | Retry, different URL, or manual description  |
| No frames found       | "No frames detected in response."                | Try whole file or different node             |
| Empty structure       | "Minimal structure found."                       | Proceed with additional clarifying questions |
| Authentication needed | "Please log into Figma in your browser."         | Guide user to retry                          |

See `references/error-handling.md` for complete recovery flows.

---

## Success Criteria

- [ ] Parses Figma URL and extracts file key + node ID
- [ ] Fetches design structure via Figma MCP
- [ ] Presents analysis and confirms with user before proceeding
- [ ] Asks 5–7 relevant clarifying questions in batches
- [ ] Generates 30+ acceptance criteria across 8 dimensions
- [ ] Embeds Figma frame references in ≥50% of scenarios
- [ ] Produces valid Gherkin syntax
- [ ] Saves to spec directory and updates `spec.json` when in spec context
- [ ] Offers `/spec-draft frd` as next step

---

## Example

See `examples/catalog-connect-modal.md` for a full end-to-end walkthrough including design analysis, all questions, and generated scenarios.
