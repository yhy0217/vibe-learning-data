# Research Artifact Template

Every research artifact lives at `.scratchpad/skill-research/{skill-name}.md` and uses this
structure. If a completed research artifact already exists in that directory, use it as a
reference for the expected depth and format.

---

## 1. Skill Summary

One paragraph on what the skill does.

### User intent

Example prompts a developer would say to trigger the skill.

---

## 2. Activation Boundary

### Requests that SHOULD trigger this skill

Bullet list of example trigger phrases.

### Requests that SHOULD NOT trigger this skill

| Request pattern                      | Correct skill instead     |
| ------------------------------------ | ------------------------- |
| (example request that's a near-miss) | (name of the right skill) |

### Overlap notes

Explain how this skill relates to its neighbors — what's a precursor, what's adjacent, what's
downstream. Be specific about where one skill ends and another begins.

---

## 3. Source Inventory

### Methodology / strategy docs (primary sources)

| Source     | ID / URL                                 | Access                | Relevance           |
| ---------- | ---------------------------------------- | --------------------- | ------------------- |
| (doc name) | (Notion ID, Google Doc ID, or file path) | (how you accessed it) | (what it tells you) |

Record every source you attempted to access, including ones that were inaccessible — these are
important gaps to document.

### Code locations inspected

| Location    | What it shows                            |
| ----------- | ---------------------------------------- |
| (file path) | (what pattern or evidence this provides) |

Include at least 2-3 services worth of examples to distinguish universal patterns from
service-specific quirks.

### Existing agents / skills used as source material

| Artifact           | Path        | Role                                       |
| ------------------ | ----------- | ------------------------------------------ |
| (agent/skill name) | (file path) | (what it contributes and where it's stale) |

---

## 4. Extracted Workflow Pattern

### Decision tree

```text
User requests skill action
  ├── (first branch)
  │     └── ...
  └── (second branch)
        └── ...
```

### Case A: (primary case name)

**When:** (conditions)

**Steps:**

1. (step)
2. (step)
   ...

### Case B: (secondary case name, if applicable)

**When:** (conditions)

**Steps:**

1. (step)
   ...

---

## 5. Code and Repository Patterns

### Module placement rules

Where do the skill's output files go? Reference the `service-layout` skill for layout conventions.

### Naming conventions

| Artifact    | Convention                          | Example            |
| ----------- | ----------------------------------- | ------------------ |
| (file type) | (naming pattern with template vars) | (concrete example) |

### Recurring patterns across services

What's consistent across brands, shipping, orders?

### Anti-patterns observed

What legacy patterns should the skill avoid reproducing? Include PRs that are fixing these
if available.

---

## 6. Inputs, Outputs, and Invariants

### Required user inputs

| Input        | Required?           | How to infer if not provided |
| ------------ | ------------------- | ---------------------------- |
| (input name) | (Yes / Infer / Ask) | (heuristic or "—")           |

### Outputs

| Artifact           | Case A            | Case B            |
| ------------------ | ----------------- | ----------------- |
| (output file type) | (what's produced) | (what's produced) |

### Invariants

Numbered list of things that must always hold. For each, explain _why_ it matters — not just
the rule, but the consequence of violating it.

---

## 7. Parameterization and Generalization

### What varies by service / entity

List the template variables and what they represent.

### What must be removed from legacy agents

What's hardcoded or over-specific in the existing agents/commands that the skill must
generalize?

### What is universal

What patterns are the same regardless of service or entity?

---

## 8. Validation Plan

### Real scenario to test against

Pick a concrete entity/class/endpoint that:

- Is listed in an extraction plan but not yet migrated
- Exercises the main workflow steps
- Has transitive dependencies or edge cases worth testing

### Checks that prove correctness

Numbered list of specific assertions (file exists, annotation present, builds pass, etc.)

### Trigger-text validation

| Prompt           | Should trigger?   |
| ---------------- | ----------------- |
| (example prompt) | Yes / No (reason) |

---

## 9. Known Gaps and Open Questions

### Missing source material

Sources you couldn't access or that don't exist yet.

### Low-confidence assumptions

Things you're not sure about and why.

### Follow-up research needed

Specific questions that need answers before shipping, with resolution status.

---

## Appendix: Reconciliation of Docs vs. Code

### Where docs and code align

High-confidence patterns.

### Where code has evolved beyond docs

The code is likely correct; note the gap.

### Where old agent guidance appears stale or over-specific

What to drop vs generalize.

---

## Appendix: Canonical vs. Legacy Examples

### Canonical (use as primary references)

| Example | Service   | Pattern                        | Path              |
| ------- | --------- | ------------------------------ | ----------------- |
| (name)  | (service) | (what pattern it demonstrates) | (file path or PR) |

### Legacy / variant (note as contrast only)

| Example | Issue                  | Fix                                     |
| ------- | ---------------------- | --------------------------------------- |
| (name)  | (what's wrong with it) | (how it's being fixed, or PR reference) |
