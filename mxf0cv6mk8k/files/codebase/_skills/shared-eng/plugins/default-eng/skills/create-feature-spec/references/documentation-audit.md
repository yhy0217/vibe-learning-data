# Feature Spec Documentation Audit

Guidance for agents auditing or maintaining feature-spec documentation when
code changes.

## What is a feature spec

Feature specs are nested Agent Skills at `**/.agents/skills/{spec_name}/SKILL.md`
with `metadata.spec_kind: feature-spec`. Root workflow skills under repo-root
`.agents/skills/`, `.cursor/skills/`, or `.claude/skills/` are **not** feature
specs.

What a feature spec may contain (code references, business rules only, length,
required sections, etc.) is defined by the **repo**, not this file. Before
judging content quality or what to add/remove, read
`.agents/feature-specs/guidance.md` when it exists.

## Discovery

In repos with documentation-audit automation, discovery typically returns:

- Nested feature-spec `SKILL.md` files upstream of changed source files
- Markdown under `references/` and `assets/` in matched skill directories
- Cross-cutting specs whose `paths` or `documentation_triggers` frontmatter
  matches changed files

Discovery means "check whether the feature spec is still correct." It does
**not** mean "rewrite or expand the feature spec."

`scripts/` under a feature-spec skill are not auto-discovered. Document script
contracts in markdown when agents or audits need to know when to update them.

## Maintenance rules

**Default: no edit.**

1. If `.agents/feature-specs/guidance.md` exists, read it for include/exclude
   rules and the update policy.
2. Read the matched feature-spec markdown.
3. Ask: did this code change make a **documented claim** false, or leave the
   spec incomplete in a way that would mislead the next agent under the repo's
   guidance?
4. If **no** → leave the feature spec untouched (even if nearby code changed a
   lot).
5. If **yes** → make the smallest fix that restores correctness. Prefer
   deleting stale sentences over adding new sections, unless repo guidance says
   otherwise.
6. Do **not** expand the feature spec "for completeness" beyond what repo
   guidance allows.
7. Only update **existing** nested feature-spec documentation during audits.
8. Do not treat root workflow skills as feature specs.
9. Do not add documentation for new surfaces unless a nearby doc already lists
   comparable surfaces **and** the list would otherwise mislead (and repo
   guidance allows that kind of list).

Update feature-spec docs in the **same PR** as the code change only when the
gate above is true.

## Required frontmatter

```yaml
name: feature-name
description: Behavior spec for <feature>. Use when changing <key surfaces or behaviors>.
metadata:
  spec_kind: feature-spec
```

Optional `paths` globs enable cross-cutting audit discovery when code changes
fall outside the skill's ancestor directories.

## Skill directory layout

```text
{spec_name}/
├── SKILL.md       # Required — audited
├── references/    # Optional — audited markdown companions
├── assets/        # Optional — audited markdown companions
└── scripts/       # Optional — not auto-discovered
```
