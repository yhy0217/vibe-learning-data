# Skills Guide

Skills are an [industry-standard format](https://agentskills.io) for reusable instructions that help AI do things better. AI already knows how to write code, review PRs, etc. — skills teach it to do those things _your way_ (Faire's conventions, your team's standards).

**Who uses them**: AI (via Cursor/Claude and agents) and humans. Skills are human-readable, so one file serves both.

**When to create one**: You find yourself repeatedly explaining the same thing to AI, or AI keeps doing something wrong that you have to correct.

**Format**: `SKILL.md` files with YAML frontmatter. Required Faire `metadata` fields are listed in [faire-skill-creator](../plugins/default-eng/skills/faire-skill-creator). For how to write a skill, use the harness's built-in knowledge and [Anthropic's Skill guide](https://resources.anthropic.com/hubfs/The-Complete-Guide-to-Building-Skill-for-Claude.pdf) if you want a deeper reference.

## Types of Skills

Skills can take many forms:

- **Procedures** — Step-by-step instructions ("How to write a PR description")
- **Guidelines** — Standards and rules to follow ("Code review standards")
- **Workflows** — Organization-specific processes ("Data analysis workflow")
- **Domain expertise** — Specialized knowledge for specific task types

The key question: Does this help AI perform tasks better? If yes, it's a valid skill.

## Where Skills Go

| Skill applies to... | Location                                                                                                     |
| ------------------- | ------------------------------------------------------------------------------------------------------------ |
| Multiple repos      | [`plugins/`](https://github.com/Faire/shared-eng/tree/main/plugins) in shared-eng (preferred for cross-repo) |
| Multiple repos      | `shared-eng/skills/{category}/` (symlinked via `faire agent skills manage`)                                  |
| One repo only       | `{repo}/.agents/skills`                                                                                      |
| RCA across repos    | `shared-eng/skills/{name}/` with `metadata.spec_kind: rca-troubleshooting`, which Fab's RCA stage reads      |

If a skill is intended for use across all repos, add it to a plugin under [Faire/shared-eng `plugins/`](https://github.com/Faire/shared-eng/tree/main/plugins) rather than only in a single project. Engineers may create a new plugin or add skills to an existing one — follow the structure and conventions in existing plugins (manifests, `skills/<name>/SKILL.md`, version bumps, marketplace entries). See [agent-plugin-maintenance](../plugins/agent-plugins/skills/agent-plugin-maintenance/SKILL.md) for the full checklist.

## Categories

```text
shared-eng/skills/
├── ai/         # Writing skills, creating agents
├── sdd/        # Spec-driven development (EPDD workflow)
├── mobile/     # Android + iOS patterns
└── kotlin/     # Backend + Android patterns
```

| Category  | Applies To                                     |
| --------- | ---------------------------------------------- |
| `ai/`     | AI tooling authors                             |
| `sdd/`    | Spec-driven development (PRD, FRD, EDD, tasks) |
| `mobile/` | Android, iOS                                   |
| `kotlin/` | Backend, Android                               |

### Adding a Category

Create a new category when:

- Skills apply to 2+ repos but not all
- There's a clear grouping (language, platform, domain)

## Using shared-eng Skills

Run `faire agent skills manage` to interactively select and enable skills in specific, locally cloned repos. It symlinks categories into the repo's `.agents/skills/`, manages `.git/info/exclude` so symlinks don't appear as untracked files, and tracks ownership via a manifest.

Or manually symlink a category:

```bash
# Example: backend repo using kotlin skills
ln -s ../../shared-eng/skills/kotlin .agents/skills/kotlin
```

## Validation

Skills in `shared-eng/skills/` are validated by the [skill-testing framework](../skill-testing/README.md):

- **schema** — Valid frontmatter, generates XML via `agentskills` CLI
- **lint** — Body length, description length, internal links exist, required metadata
- **judge** — LLM-based quality assessment (optional)

### Bypassing validation

Add the `skip-skills-validation` label to a PR to skip skill validation CI checks while still passing required status checks. Use this when a cross-cutting change (e.g. adding a new required metadata field) touches skills you don't own and can't fix in the same PR. The label exists in all Faire repos (`shared-eng`, `frontend`, `android`, `ios`, `backend`, `datascience`).

### Required Metadata

All skills must include these frontmatter fields:

```yaml
---
name: skill-name # Required: Unique identifier
description: Brief description # Required: Min 10 chars
metadata: # Required object
  product_area: "PRODUCT_AREA" # Required: Product area for ownership
  id: 550e8400-e29b-41d4-a716-446655440000 # Required: UUID v4, stable for the skill's lifetime
  version: 1 # Required: integer; bump when behavior changes
---
```

**Product Area**: Indicates which team maintains this skill. Must be a non-empty string. Conventionally matches backend ProductArea proto values (e.g., `WEB_PLATFORM`, `PLATFORM_PRODUCTIVITY`, `AI_PLATFORM`).

**id**: Generate once at creation (`python3 -c "import uuid; print(uuid.uuid4())"`). Never change it after the skill is first committed.

**version**: Start at `1`. Bump when instructions change significantly, not for typos or formatting.

## Testing Skills

Use the `skill-test-authoring` skill to write a `promptfooconfig.yaml` that runs the skill through a sandboxed agent loop and asserts on deterministic outputs. These run in CI and catch regressions. Two test types are available:

- **Enactment** — skill runs in an isolated filesystem; assertions check files written, tools called, response structure. Use when the skill has observable side effects.
- **Intent** — assertions check which tools were called and with what arguments, without executing side effects. Use for fast, deterministic validation of tool-use patterns.

| You want to know…                                   | Use                                                 |
| --------------------------------------------------- | --------------------------------------------------- |
| Does this skill still work correctly after changes? | Promptfoo regression tests (`skill-test-authoring`) |
| Does the skill produce the right files/structure?   | Promptfoo enactment tests                           |
| Does the skill cause the right tool calls?          | Promptfoo intent tests                              |

## Further Reading

- [faire-skill-creator](../plugins/default-eng/skills/faire-skill-creator/SKILL.md) — Faire-required skill frontmatter (`product_area`, `id`, `version`)
- [agentskills.io](https://agentskills.io) — The Agent Skills specification
- [Anthropic Skill Guide](https://resources.anthropic.com/hubfs/The-Complete-Guide-to-Building-Skill-for-Claude.pdf) — Deeper reference on skill authoring from Anthropic
- [Introduction to Agent Skills](https://anthropic.skilljar.com/introduction-to-agent-skills/434525) — Free Anthropic Academy course covering skill creation, triggering, sharing, and troubleshooting
