---
name: session-reflect
description: >
  Analyze a completed agent session transcript to extract actionable learnings
  and draft skill updates. Captures user corrections, agent self-corrections,
  and workflow discoveries so future agents avoid repeated mistakes. Use this
  skill after a coding session ends, when the user says "reflect on this
  session", "extract learnings", "what did we learn", "update skills from this
  session", "create skill from this conversation", or any request to persist
  session knowledge into skills. Also use when someone says "self-reflect",
  "session learnings", or "continual learning".
metadata:
  id: 15082233-c470-4488-9fdc-fa0d6080984e
  version: 1
  product_area: AI_TOOLS
---

# Session Reflect

Extract actionable learnings from an agent-user session and produce drafted skill updates. The output is structured content ready for a downstream workflow to apply — this skill does not create branches or PRs itself.

## When This Produces Value

Not every session yields learnings. Only proceed when the transcript contains at least one of:

- **User correction** — the user told the agent it was wrong and provided the right approach
- **Agent self-correction** — the agent recognized its own mistake before the user intervened
- **Workflow discovery** — a non-obvious sequence of steps, tool usage, or configuration was discovered during the session
- **Environment gotcha** — a setup issue, missing dependency, or platform-specific behavior that cost time to debug

If none of these are present, respond: "No actionable learnings found in this session." and stop.

## Workflow

### Phase 1 — Extract Candidate Learnings

Scan the session transcript. For each candidate, capture:

| Field               | Description                                                                              |
| ------------------- | ---------------------------------------------------------------------------------------- |
| **Signal**          | A paraphrased description of the exchange that surfaced the learning (never raw quotes)  |
| **Category**        | One of: `user-correction`, `self-correction`, `workflow-discovery`, `environment-gotcha` |
| **Actionable rule** | A concise imperative instruction a future agent should follow                            |

#### Category Reference

These are patterns to **look for** in the transcript — not phrases to include verbatim in your output.

**user-correction** (high priority) — the user explicitly corrected the agent.
Look for: user saying something was wrong, redirecting the approach, reverting agent's work, providing the correct alternative.

**self-correction** (medium priority) — the agent caught its own mistake before the user did.
Look for: agent retrying after failure, agent acknowledging an error and switching approaches mid-task.

**workflow-discovery** (medium priority) — a non-obvious sequence of steps was essential to the task.
Look for: required ordering of operations, multi-step workarounds, tool combinations, config that had to be set.

**environment-gotcha** (low-medium priority) — setup or platform issues that consumed debugging time.
Look for: missing commands followed by installation, platform-specific behavior, undocumented service dependencies.

#### Filtering Criteria

**Discard** candidates that match any of:

- Specific to a single file path, variable name, or one-off debugging step
- Already common knowledge (e.g., "run tests before committing")
- Too vague to act on (e.g., "be more careful")
- Ephemeral state (e.g., "the staging server was down")
- User preference without rationale (e.g., "I prefer tabs" — unless the repo enforces it)

**Keep** candidates where:

- A new agent in the same area would waste 5+ minutes without this knowledge
- It prevents a class of errors, not just a single instance
- It captures institutional knowledge not written down elsewhere

### Phase 2 — Deduplicate Against Existing Skills

Scan existing skills in the repository to avoid proposing something already covered:

```bash
find "$(git rev-parse --show-toplevel)" -name "SKILL.md" \
  -not -path "*/node_modules/*" \
  -not -path "*/.venv/*" \
  -not -path "*/fixtures/*" \
  -not -path "*/examples/*" \
  -not -path "*/tests/*" \
  -not -path "*/session-reflect/*"
```

For each found skill, read the **frontmatter description and rule/instruction sections** (not the full body of large skills). A learning is **already covered** if an existing skill:

1. Contains an equivalent instruction or rule, OR
2. Addresses the same failure mode, even with different wording

Drop covered candidates. If all are covered, respond: "All learnings from this session are already captured in existing skills." and stop.

### Phase 3 — Decide: New Skill vs. Update

For each remaining candidate:

- **Update an existing skill** if the learning extends or refines a skill that already covers the same domain. Prefer updates over new skills to avoid fragmentation.
- **Create a new skill** only when no existing skill covers the domain and there are enough related learnings (2+) to justify a standalone skill, OR the single learning is significant enough to warrant its own.

Group related learnings — multiple corrections about the same topic become a single update, not separate entries.

### Phase 4 — Draft Changes

For **skill updates**, draft the specific lines to add. Follow the existing style and structure. Place new rules near related existing content.

For **new skills**, draft a complete SKILL.md following this template:

```markdown
---
name: <kebab-case-name>
description: >
  <One paragraph: what this skill teaches and when to use it. Include trigger phrases.>
metadata:
  id: <generate a new UUID v4>
  version: 1
  product_area: <appropriate area>
---

# <Title>

<1-2 sentence overview.>

## Rules

- <Imperative instruction 1>
- <Imperative instruction 2>

## Context

<Brief explanation of WHY these rules exist — what goes wrong without them.>
```

Drafting rules:

- Each rule is a single imperative sentence
- Include the "why" as a `## Context` section, not inline with each rule
- Keep new skills under 50 lines
- Scope the `description` to include realistic trigger phrases

## Output

Present the drafted changes in this structure:

```yaml
changes:
  - target_path: "skills/<name>/SKILL.md"
    change_type: "new"
    drafted_content: |
      <full SKILL.md content>
  - target_path: "skills/<existing>/SKILL.md"
    change_type: "update"
    drafted_content: |
      <the specific lines/section to add — not the full file>

summary:
  - category: user-correction
    signal: "<paraphrased description of what happened>"
    rule: "<the imperative rule>"
    target: "skills/<name>/SKILL.md"
```

**Example output:**

```yaml
changes:
  - target_path: "skills/languages-python/SKILL.md"
    change_type: "update"
    drafted_content: |
      - Use `uv sync` for dependency installation in all Python projects. Never use `pip install` directly.

summary:
  - category: user-correction
    signal: "Agent used pip install; user corrected to uv sync, explaining all projects use uv"
    rule: "Use uv sync for dependency installation, never pip install"
    target: "skills/languages-python/SKILL.md"
```

If no learnings survive filtering and dedup, do not produce this structure — respond with the appropriate no-op message and stop.

## Quality Gates

Before returning output, verify:

- [ ] Every proposed rule is **actionable** — a future agent can follow it without additional context
- [ ] Every proposed rule is **general** — it applies beyond the specific session where it was discovered
- [ ] No proposed rule **contradicts** an existing skill instruction
- [ ] New skills have a `description` that would realistically trigger in relevant scenarios
- [ ] The drafted content is **minimal** — no unnecessary additions
- [ ] No raw transcript content in the output — all signals are paraphrased
