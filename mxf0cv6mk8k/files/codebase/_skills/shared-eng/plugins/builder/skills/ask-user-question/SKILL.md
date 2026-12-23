---
name: ask-user-question
description: >-
  Shared reference for structured, option-based user choices used by /idea and /groom-ideas.
  Not a user-facing command — other skills say "follow the ask-user-question skill pattern".
allowed-tools:
  - AskUserQuestion
user-invocable: false
metadata:
  product_area: AI_PLATFORM
  id: 2be76e52-4a0b-4df6-a9b9-40cea385e6fb
  version: 2
---

# Ask User Question

Shared presentation pattern for progressive, option-based questions — one topic at a time.
Works across Claude Code, Cursor, and Codex. `/idea` and `/groom-ideas` point here; this
skill has no steps of its own.

## When to Use

- Another skill instructs you to "follow the ask-user-question skill pattern"
- A calling Builder skill needs a guided, option-based choice before proceeding

---

## Interview Workflow

### 1. Explore Before Asking

Before forming questions:

- Inspect the codebase, existing docs, or prior context
- Note constraints, conventions, and decision points already resolved
- Identify what's genuinely unknown

This prevents asking questions whose answers are already available.

### 2. Identify Critical Decisions

Focus on decisions that affect:

- Architecture or scope (high rework cost if wrong)
- Approach (multiple valid paths with real trade-offs)
- User-facing behavior (changes require stakeholder input)

Skip implementation details that can be decided during execution.

### 3. Design Structured Questions

For each critical decision:

- One question, 2–4 options
- Each option has a label + trade-off description
- Lead with the recommended option
- Ground every option in something concrete — no open-ended "depends"

### 4. Ask and Wait

Present the question. Do NOT proceed until the user answers.

### 5. Iterate

If the answer creates new unknowns, ask the next question.
When you have sufficient clarity, stop asking and proceed to execution.

---

## Question Design Rules

- **Header:** ≤ 12 chars (e.g., "Auth method", "Scope")
- **Options:** concrete and actionable, not open-ended
- **Recommended option:** first in the list, labeled "(Recommended)"
- **Trade-offs:** each option explains what you gain and what you give up
- **Avoid asking blind:** every question grounded in prior discovery
- **Batch limit:** 1–3 questions per round; never front-load everything

---

## Presenting Questions

Choose the method based on which tool is available in your current environment.

### Claude Code → `AskUserQuestion` tool

```text
AskUserQuestion({
  questions: [{
    question: "specific question with context",
    header: "short tag",        // ≤ 12 chars
    multiSelect: false,         // true only when multiple options genuinely apply
    options: [
      { label: "Option A (Recommended)", description: "trade-off description" },
      { label: "Option B",               description: "trade-off description" },
      { label: "Skip for now",           description: "consequence of skipping" }
    ]
  }]
})
```

### Cursor → `AskQuestion` tool

Cursor's schema differs from Claude Code's: every question and option needs an `id`, the
question text is `prompt`, and options carry only a `label` — there is no `header`,
`description`, or `multiSelect`. Fold the trade-off into the label and use `allow_multiple`
for multi-select.

```text
AskQuestion({
  title: "short form title",
  questions: [{
    id: "unique-id",
    prompt: "specific question with context",
    allow_multiple: false,
    options: [
      { id: "option-a", label: "Option A — trade-off (Recommended)" },
      { id: "option-b", label: "Option B — trade-off" },
      { id: "skip",     label: "Skip for now — consequence of skipping" }
    ]
  }]
})
```

> **Note:** `AskQuestion` is available in both Plan Mode and Agent Mode, but Cursor disables it
> per model — Grok 4.5 never has it, in any mode, and Auto may route to such a model. If the
> tool is absent, fall back to the markdown format below.

### Codex → `request_user_input` tool

> **Activation:** Set `collaboration_modes = true` in `config.toml` under `[features]`.
> Then shift-tab until "Plan" mode is active.

```text
request_user_input({
  questions: [{
    question: "specific question with context",
    header: "short tag",        // ≤ 12 chars
    multiSelect: false,
    options: [
      { label: "Option A (Recommended)", description: "trade-off description" },
      { label: "Option B",               description: "trade-off description" },
      { label: "Skip for now",           description: "consequence of skipping" }
    ]
  }]
})
```

> **Note:** The UI auto-dismisses after ~1s but remains active — user can select and type simultaneously.

### Fallback (no structured question tool available)

Present in markdown and wait for the user to reply:

**Single-select:**

```markdown
**{Question text}**

1. **Option A** (Recommended) — trade-off description
2. **Option B** — trade-off description
3. **Skip for now** — consequence

Reply with the number of your choice, or describe what you'd prefer.
```

**Multi-select:**

```markdown
**{Question text}** (select all that apply)

- [ ] **Option A** — description _(default)_
- [ ] **Option B** — description
- [ ] **Option C** — description

Reply with the numbers that apply (e.g., "1, 3"), or describe your preference.
```

---

## Sequential Rounds (Progressive Disclosure)

For workflows that need multiple rounds of input:

```text
Round 1: Ask 1–2 scoping questions → wait for answers
Round 2: Ask 1–2 follow-ups informed by Round 1 → wait for answers
Round N: Continue until clarity is sufficient → proceed to execution
```

Rules:

- Never front-load all questions in one batch
- Use earlier answers to skip irrelevant later questions
- Maximum 1–3 questions per round

---

## How Other Skills Reference This

When another skill says "follow the ask-user-question skill pattern", structure your
question content inline and use this skill's tool-selection rules:

```text
Present the following options to the user interactively
(follow the ask-user-question skill pattern):

Question: "..."
Header: "..."
Options:
  1. "..." — trade-off description
  2. "..." — trade-off description
```

**Tool selection (in priority order):**

1. `AskUserQuestion` — Claude Code
2. `AskQuestion` — Cursor (any mode, but disabled for some models such as Grok 4.5)
3. `request_user_input` — Codex (requires `collaboration_modes = true`)
4. Numbered markdown list — fallback if no tool available

The domain-specific question content stays in the calling skill; this skill
provides the presentation and interaction mechanism.
