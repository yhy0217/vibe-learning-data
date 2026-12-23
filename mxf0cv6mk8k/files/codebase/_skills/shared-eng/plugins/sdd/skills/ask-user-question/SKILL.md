---
name: ask-user-question
description: Run a structured interview to gather requirements one question at a time. Use when the user says "interview me", "ask me questions about", or when requirements are ambiguous and need a guided, option-based questionnaire before proceeding.
allowed-tools:
  - AskUserQuestion
user-invocable: false
metadata:
  product_area: AI_PLATFORM
---

# Ask User Question

A portable structured interview skill. Gathers requirements through progressive, option-based
questions — one topic at a time. Works across Claude Code, Cursor, and Codex.

## When to Use

- User says "interview me", "ask me questions about", "use your interview skill"
- Requirements are ambiguous and you need guided input before proceeding
- Another skill instructs you to "follow the ask-user-question skill pattern"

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

```text
AskQuestion({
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

> **Note:** `AskQuestion` works in Cursor's Plan Mode and in Agent Mode with supported models.
> If it fails in Agent Mode, fall back to the markdown format below.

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
2. `AskQuestion` — Cursor (Plan Mode; Agent Mode with supported models)
3. `request_user_input` — Codex (requires `collaboration_modes = true`)
4. Numbered markdown list — fallback if no tool available

The domain-specific question content stays in the calling skill; this skill
provides the presentation and interaction mechanism.
