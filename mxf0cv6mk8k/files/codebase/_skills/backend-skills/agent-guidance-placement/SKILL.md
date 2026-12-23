---
name: agent-guidance-placement
description: Decide where agent-facing guidance belongs before editing AGENTS.md, CLAUDE.md, GEMINI.md, agent profiles, or skills. Use when reviewing or proposing prompt/instruction changes, when a reviewer asks whether guidance belongs in AGENTS.md, or when converting repeated review feedback into durable agent behavior.
paths:
  - "**/AGENTS.md"
  - "**/CLAUDE.md"
  - GEMINI.md
  - "**/.agents/**"
  - .agent-profiles/**
  - .cursor/rules/**
metadata:
  id: d9d29657-f277-471d-9816-d0d978c74bfa
  version: 2
  product_area: SAMURAI
---

## Placement order

Use the narrowest reliable mechanism that will change behavior. Do not add narrow
preferences directly to `AGENTS.md` when tooling, targeted documentation, or skills
can produce the desired behavior.

Evaluate guidance in this order:

1. **Deterministic tooling first**

   - Formatter or existing lint rule when the desired output is syntax/format.
   - Custom linter or Detekt rule when the pattern is mechanically detectable.
   - Compiler, tests, generated-code validation, or CI check when correctness can be
     asserted without model judgment.
   - Codemod or autofix when the rule should rewrite existing code consistently.

2. **Targeted documentation and skills for judgment calls**

   - Language style guidance belongs in the relevant styleguide plus its review skill.
   - Domain or framework guidance belongs in the domain/framework skill.
   - Workflow guidance for a specific operation belongs in that operation's skill.
   - Skill descriptions and trigger phrases should make the guidance discoverable
     without loading unrelated global instructions.

3. **`AGENTS.md` only for broad repo operation and safety**
   Add to `AGENTS.md` only when the guidance is durable, repo-wide, and applies before
   a task-specific skill can reasonably be chosen.

## Where a skill belongs

Put a skill under the narrowest module or workspace it serves. For example, the
[ads inference inputs skill](../../../search/.agents/skills/ads-inference-builder-inputs/SKILL.md)
lives in Search because that is where the request builder and scoring models are edited.
Keep broadly applicable skills at the repo root. When moving a skill, update existing
caller paths and verify any review triggers it relies on; don't add a root copy or index.

## What belongs in `AGENTS.md`

Good `AGENTS.md` content usually falls into one of these categories:

- Repo-wide workflow constraints, such as branch naming, PR base branch, or protected
  branches.
- Build/test/lint selection that affects many modules or languages.
- Safety rules for broad repo operations that are not already owned by a
  task-specific skill or deterministic tool.
- High-level routing pointers to a styleguide, tool, or skill when agents otherwise
  cannot know where to look.

Keep entries short. Put detailed examples, edge cases, exceptions, and implementation
recipes in the targeted skill or styleguide.

## What does not belong in `AGENTS.md`

Move these elsewhere:

- Narrow language-style preferences, such as a single Kotlin call-site idiom.
- Domain-specific review nits, such as one framework's preferred helper or assertion.
- API-specific examples that only apply to one service, library, or test fixture.
- One-off reviewer feedback that has not generalized into a durable rule.
- Rules that a formatter, linter, CI check, or codemod can enforce.

## Review checklist for guidance changes

When reviewing a proposed `AGENTS.md` change, ask:

1. Can a formatter, linter, compiler check, test, CI check, or codemod enforce this?
2. If not, is the rule specific to a language, domain, framework, or workflow that
   already has a styleguide or skill?
3. Does the rule need nuanced human/model judgment, and if so, would a targeted skill
   give better context than global instructions?
4. Is the proposed `AGENTS.md` text short, durable, and repo-wide?
5. Would loading this instruction for every agent task reduce mistakes more than it
   adds global prompt noise?

If any of the first three answers is "yes", prefer that destination over `AGENTS.md`.
Only approve the `AGENTS.md` placement when the last two answers are also "yes".

## Examples

| Guidance                                                    | Best destination                                                                                          | Why                                                                             |
| ----------------------------------------------------------- | --------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------- |
| Branch names must be lowercase and PRs target `main`        | `AGENTS.md` summary plus branch protection, hooks, or CI where possible                                   | Repo-wide workflow rule that applies before task-specific routing.              |
| Prefer `value.toToken<TYPE>()` over `Token.of(value, TYPE)` | Kotlin styleguide + `kotlin-review` skill; Detekt if mechanical                                           | Language/library style preference, not global workflow.                         |
| Do not pass arguments equal to parameter defaults           | Investigate Detekt/type-resolution enforcement first; otherwise Kotlin styleguide + `kotlin-review` skill | Semantic Kotlin call-site rule; too narrow for global instructions.             |
| Use `create_migration.py` and one table per migration file  | `database-migrations` skill plus deterministic migration generation or validation where possible          | Operation-specific workflow with detailed edge cases; not a global instruction. |
| Use a specific fake for one service's tests                 | That service or testing skill                                                                             | Domain/test-fixture-specific guidance.                                          |

## Responding to proposed `AGENTS.md` additions

When pushing back, give a concrete alternate destination instead of only rejecting the
change. A useful response names:

- the deterministic tool to investigate, if any;
- the styleguide or skill to update if judgment is required;
- whether a short `AGENTS.md` routing note is still justified.
