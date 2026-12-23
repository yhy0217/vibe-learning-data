---
name: create-feature-spec
description: Create or update nested feature-spec skills when the user explicitly asks to write, generate, or edit a feature spec (SKILL.md). Do not use for ordinary code changes near an existing feature spec — read that spec for orientation, do not load this workflow to rewrite it.
disable-model-invocation: true
metadata:
  product_area: AI_TOOLS
  id: a3f8c912-4b6d-4e1a-9c7f-2d8e6a4b5c10
  version: 6
  default_install: true
---

# Create Feature Spec

Feature specs are nested Agent Skills that capture durable feature context for
agents (what the feature does, what must stay true, and whatever else the
**repo's guidance** requires). Content policy is repo-specific — do not assume
frontend or backend conventions.

> **Not SDD specs.** Feature specs are nested Agent Skills for product behavior —
> not software design document (SDD) specs or other planning artifacts.

## When this skill applies

This is a **write** workflow (it creates or edits spec files). Load it only when
the user asked to create, generate, or update a feature spec.

Do **not** load it because you are editing code near an existing feature spec.
The nested feature-spec skill itself is what agents should read. Rewriting that
doc on routine changes is the failure mode this skill exists to prevent.

## Repo contract

Each repository that uses feature specs should provide:

| Asset         | Path                                     | Purpose                                      |
| ------------- | ---------------------------------------- | -------------------------------------------- |
| Guidance      | `.agents/feature-specs/guidance.md`      | When to write specs, what to include/exclude |
| Spec template | `.agents/feature-specs/spec-template.md` | Repo-specific starting structure             |

**Before creating or updating a feature spec:**

1. Read `.agents/feature-specs/guidance.md` for when/what/how to write.
2. Read `.agents/feature-specs/spec-template.md` for structure.
3. Use `AGENTS.md` only for layout/placement hints if needed.

**If guidance or template is missing:**

- Ask the user before proceeding. Do **not** silently apply frontend (or any
  other) conventions.
- Optionally mention that a seed guidance file ships with this skill at
  `assets/guidance.md` (copy it to `.agents/feature-specs/guidance.md` and
  customize). Do **not** use the seed as a silent runtime fallback.

## Workflow

Creating a feature-spec skill involves these steps:

1. Determine scope and placement
2. Analyze the feature's behavior
3. Write the feature spec using the repo template and guidance
4. Create the Claude symlink mirror (when the repo uses Claude Code)
5. Validate the feature spec

### Step 1: Determine scope and placement

Feature-spec skills are scoped to a **feature or product area**, not to
individual files.

- Place the skill in the lowest directory that fully captures the feature scope.
- Use `.agents/skills/{spec_name}/SKILL.md` as the canonical path.
- The `spec_name` must be lowercase letters, numbers, and hyphens only, and must
  match the parent folder name.
- Do **not** create standalone feature-spec markdown files outside nested
  feature-spec skills.

**Placement heuristic** (adapt to the repo's layout — see `AGENTS.md` when
present):

- Single-feature module → `{module}/.agents/skills/feature-name/SKILL.md`
- Multi-feature module → `{module}/.agents/skills/feature-a/SKILL.md`,
  `{module}/.agents/skills/feature-b/SKILL.md`
- Feature within a source tree →
  `src/feature-area/.agents/skills/feature/SKILL.md`

Check for existing feature-spec skills in the target directory and nearby
ancestors before creating a new one. Extend an existing skill if the behavior
belongs to the same feature. To extend an existing skill, update its `paths`
globs to cover the new scope and add only content that the repo guidance says
belongs in the spec — do not duplicate existing content.

### Step 2: Analyze the feature's behavior

Before writing, build a mental model of the feature using the repo's
`guidance.md` as the content policy:

- Read the source code in the target package/directory.
- Identify behaviors, contracts, and edge cases the guidance says to capture.
- Prefer durable orientation over transient structure. Do not inventory every
  file unless the guidance requires it.

### Step 3: Write the feature spec

**Guidance and template decision:**

- If `.agents/feature-specs/guidance.md` exists → follow it for when to create
  vs update, what to include/exclude, and quality standards.
- If `.agents/feature-specs/spec-template.md` exists → use it as the starting
  structure.
- If either is missing → ask the user (see Repo contract). Do not silently
  assume a layout or content style.

**Frontmatter requirements:**

```yaml
---
name: feature-name
description: Behavior spec for <feature>. Use when changing <key surfaces or behaviors>.
metadata:
  product_area: <PRODUCT_AREA>
  spec_kind: feature-spec
  id: <generate with: python3 -c "import uuid; print(uuid.uuid4())">
  version: 1
paths:
  - "<repo-relative-glob>/**"
---
```

- `name` must match the parent folder name.
- `description` must state what the feature spec covers and when agents should
  use it.
- `metadata.spec_kind: feature-spec` distinguishes feature specs from workflow
  skills.
- `metadata.id` must be generated once (UUID) and never changed.
- `metadata.version` starts at `1` and increments when the skill content
  changes.
- `paths` or `documentation_triggers` (optional) scope the skill to matching
  files and enable documentation-audit discovery for cross-cutting feature
  specs in repos that support it.

**Adapting the template:**

- Follow the repo template and `guidance.md` for required sections, optional
  sections, and writing rules.
- Include sections only when they add value per the guidance. Delete empty
  sections.
- Rename section headings if a more natural name fits the feature and the
  guidance allows it.

### Step 4: Create the Claude symlink mirror

After creating the `.agents/skills/` directory, ensure Claude Code can discover
the skills when the repo uses Claude mirrors:

```bash
# If no .claude/skills exists yet at this level:
ln -sfn ../.agents/skills .claude/skills

# Per-skill symlink (only when .claude/skills/ already exists as a real directory):
# Verify the relative path from .claude/skills/ back to .agents/skills/ for your layout.
# For the common case where both live at the same repo level:
ln -sfn ../../.agents/skills/{spec_name} .claude/skills/{spec_name}
# Confirm with: ls -la .claude/skills/{spec_name}
```

Prefer a directory-level symlink (`**/.claude/skills -> ../.agents/skills`) when
the nested `.claude/skills` directory does not yet exist. Only use per-skill
symlinks when a real `.claude/skills` directory already contains other entries.
After creating any symlink, verify it resolves correctly with `ls -la` before
proceeding.

### Step 5: Validate the feature spec

After writing, verify:

#### Mechanical

- [ ] File is at `**/.agents/skills/{spec_name}/SKILL.md` with valid frontmatter
- [ ] `metadata.spec_kind` is `feature-spec`
- [ ] `name` matches the parent folder name
- [ ] Placed in the lowest directory that captures the full feature scope
- [ ] Matching `.claude/skills` symlink exists for Claude Code discovery (when
      applicable)
- [ ] Companion `references/` or `assets/` files are linked from `SKILL.md`
      when used

#### Content (repo-specific)

- [ ] Matches `.agents/feature-specs/guidance.md` (include/exclude rules,
      update gate, quality bar)
- [ ] Matches `.agents/feature-specs/spec-template.md` structure (required
      sections present; empty optional sections removed)

## Skill directory layout

Feature-spec skills use the standard skill folder anatomy:

```text
{spec_name}/
├── SKILL.md       # Required — primary feature-spec content
├── references/    # Optional — detailed topic docs
├── assets/        # Optional — templates, checklists, examples linked from SKILL.md
└── scripts/       # Optional — executable helpers (not markdown-audited)
```

### What goes where

| Location      | Use for                                                                                                    |
| ------------- | ---------------------------------------------------------------------------------------------------------- |
| `SKILL.md`    | Primary feature-spec content and links to companion files                                                  |
| `references/` | Long-form detail split out to keep `SKILL.md` scannable (per-topic guides, matrices, API notes)            |
| `assets/`     | Copy-paste templates, sample configs, or reference material agents reuse verbatim                          |
| `scripts/`    | Validation, codegen, or setup scripts agents may run; document the contract in `SKILL.md` or `references/` |

How much belongs in `SKILL.md` vs companions is defined by the repo's
`guidance.md`. Default to no companions unless guidance or the feature truly
needs them.

## Maintaining feature specs

When this skill was invoked to update a spec after a code change:

1. Find relevant feature specs: search for nested `.agents/skills/*/SKILL.md`
   with `metadata.spec_kind: feature-spec` in the working directory and ancestor
   directories up to the module root.
2. Read `.agents/feature-specs/guidance.md` (if present) and apply its update
   gate / include-exclude rules. If nothing documented is false under that
   policy, stop — do not edit the skill.
3. If a claim is false, update only the affected lines (`SKILL.md`,
   `references/`, `assets/`, and `scripts/` when applicable) in the same change
   as the code modification.
4. Prefer deleting stale content over expanding the feature spec, unless the
   repo guidance says otherwise.

In repos with automatic documentation audit, the system discovers `SKILL.md`
plus all markdown under `references/` and `assets/` under the skill directory
when upstream source changes. Treat audit hits as a **prompt to check the
update gate in repo guidance**, not a mandate to rewrite. `scripts/` are not
auto-discovered — mention script contracts in markdown so agents and audits
know when to update them.

See [references/documentation-audit.md](references/documentation-audit.md) for
audit discovery and mechanical maintenance rules.

## Resources

- **Repo guidance**: `.agents/feature-specs/guidance.md` — when to write specs
  and what they may contain
- **Repo template**: `.agents/feature-specs/spec-template.md` — starting
  structure for new feature-spec skills
- **Seed guidance** (copy into repos, do not use as silent fallback):
  [assets/guidance.md](assets/guidance.md)
- **Documentation audit**:
  [references/documentation-audit.md](references/documentation-audit.md) —
  discovery and mechanical maintenance rules for automated audits
