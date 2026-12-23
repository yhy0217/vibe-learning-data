---
name: combine-two-skills
description: Combine two skills into one. Use when you have two overlapping, redundant, or complementary skills and want to consolidate them — absorbing the best instructions, trigger phrases, scripts, references, or examples from the secondary skill into the primary skill so you end up with one cleaner skill instead of two competing ones. Prefer this skill whenever the task is to merge, combine, consolidate, absorb, fold in, unify, or deduplicate two related skills rather than create a brand-new skill from scratch.
disable-model-invocation: true
argument-hint: "[primary-skill-dir] [secondary-skill-dir]"
arguments:
  - primary_skill_dir
  - secondary_skill_dir
metadata:
  product_area: AI_TOOLS
  id: 5465c30d-27a4-4e79-b412-2e8e79e3ec8b
  version: 4
---

# Combine Two Skills

Merge `$secondary_skill_dir` into `$primary_skill_dir`.

The secondary skill is always archived into `_archived/<secondary-skill-name>/` inside the primary skill directory after the merge is reviewed. You will be asked at the end whether to keep the archive or remove it completely.

This is a manual skill because merging skills can change repository behavior, triggering, and supporting files. Preserve the primary skill's identity by default unless there is a strong, explicit reason to rename it.

## Goal

Produce one high-quality merged skill that:

- keeps the primary skill as the canonical destination by default
- absorbs the best complementary material from the secondary skill
- removes duplicated or conflicting guidance
- preserves or improves triggering quality
- keeps the primary `SKILL.md` focused and well-structured
- moves bulky detail into supporting files only when helpful
- leaves a clear cleanup path for the secondary skill

Do not simply concatenate the two skills.

## Step 1: Validate inputs and inspect both skills

1. Confirm both `$primary_skill_dir` and `$secondary_skill_dir` exist and each contains a `SKILL.md`.
2. Read both `SKILL.md` files first.
3. Inventory supporting files for both skills:
   - `scripts/`
   - `references/`
   - `assets/`
   - any examples, templates, or helper files referenced from `SKILL.md`
4. Identify, for each skill:
   - primary user intent
   - likely trigger phrases
   - whether it is manual-only or auto-invocable
   - arguments and expected inputs
   - output shape
   - bundled scripts and why they exist
   - reference files and whether they are still necessary
5. Stop and explain if any of the following are true: (1) the two skills have different primary user intents that cannot be expressed in a single description sentence; (2) one skill is manual-only (side-effectful) and the other is auto-invocable and the merged trigger would cause unintended auto-invocation; (3) the merged `SKILL.md` would exceed 500 lines even after moving all reference material to supporting files. Recommend either keeping them separate or extracting shared material into references or helper scripts.

## Step 2: Decide what survives from each skill

By default:

- keep the primary skill directory, name, and overall identity
- keep the primary skill's workflow skeleton unless the secondary skill has a clearly better structure
- absorb the best trigger phrases, examples, scripts, and references from the secondary skill
- keep the stricter or safer frontmatter behavior when there is a conflict

Use these merge rules:

### Frontmatter

- Keep the primary skill `name` unless the current name is clearly worse and the user explicitly asked for a rename.
- Rewrite `description` so it captures the merged skill's one primary intent, including strong trigger phrases and concrete usage situations.
- Keep `disable-model-invocation: true` if either source skill is clearly manual-only or side-effectful.
- Keep `argument-hint` and `arguments` only if the merged workflow still uses them coherently.
- Keep `paths`, `allowed-tools`, or other frontmatter only when they still match the merged skill's real scope.
- Prefer narrower triggering over vague catch-all descriptions.

### Body content

- Keep one primary workflow in the main file.
- Deduplicate repeated paragraphs, repeated checklists, and repeated examples.
- Remove content that is repository fact rather than workflow guidance if it clearly belongs somewhere else.
- Preserve complementary details only if they strengthen the merged skill's actual use case.
- Avoid stuffing multiple unrelated workflows into one skill.
- If the merged content contains package-specific, framework-specific, or helper-specific branches with distinct imports, commands, or conventions, keep only the selection logic in SKILL.md and move each branch into its own reference file.

### Supporting files

- Merge scripts when they are truly variants of the same helper.
- Keep one canonical helper script instead of two near-duplicates.
- Move large repeated prose into a clearly named reference file if that keeps `SKILL.md` tighter.
- Update every path reference after moving or renaming files.
- Delete or archive dead supporting files only when they are clearly obsolete after the merge.

## Step 2A: Enforce size budget and progressive disclosure

Before drafting, set a target structure and size budget for the merged skill.

**Size budget:**

- Ideal main `SKILL.md`: 180 to 300 lines
- Soft cap: 350 lines — if the merged draft approaches this, split content into supporting files before finalizing
- Hard cap: 500 lines — do not finalize a merged skill above this limit

**Content classification:** Classify every surviving section into exactly one destination:

1. **Main `SKILL.md`**: frontmatter, use-when/do-not-use, decision tree or variant selection, core workflow, high-frequency defaults, validation checklist, references index
2. **`references/`**: variant-specific guidance, long explanations, helper catalogs, package or framework-specific material
3. **`examples/` or `references/examples.md`**: long code examples, sample outputs, example-heavy galleries
4. **`scripts/`**: deterministic or repetitive commands and transforms

**Split proactively when any of these are true:**

- The draft approaches 350 lines
- The merged skill supports multiple frameworks, package families, or strong variants with distinct conventions
- The main file contains long example galleries
- A section is mostly reference material rather than workflow guidance

## Step 3: Build a concrete merge brief before drafting

Before writing the merged skill, write a concise internal brief that includes:

- primary skill path
- secondary skill path
- target output path
- primary user intent of the merged skill
- what must be preserved from the primary skill
- what must be imported from the secondary skill
- what should be deleted, folded into references, or merged into scripts
- note that the secondary skill will be archived to `_archived/<secondary-name>/` inside the primary skill directory
- 2 to 4 realistic should-trigger prompts
- 1 to 2 realistic should-not-trigger prompts

Do not draft blindly before this brief is clear.

## Step 4: Draft the merged skill

Write the merged draft with the harness's own skill-authoring knowledge. Add these required Faire frontmatter fields — do not omit any:

```yaml
metadata:
  product_area: <owning team ProductArea enum value>
  id: <UUID v4 — copy from the primary skill; never generate a new one>
  version: <bump the primary skill's existing version integer by 1>
```

Preserve the primary skill as the destination and absorb the secondary skill selectively. Use a brief like this, adapted to the real paths and findings:

```text
Merge the skill at <primary-skill-dir> with the secondary skill at <secondary-skill-dir>.
Preserve the primary skill as the canonical destination unless there is a compelling reason not to.
Create one merged skill that keeps a single primary intent, deduplicates overlapping instructions, merges or replaces duplicated scripts, moves bulky repeated detail into references when useful, and improves the merged description so it triggers for the right requests without becoming overly broad.

Preserve from the primary skill:
- ...

Absorb from the secondary skill:
- ...

Do not keep:
- ...

Archive destination: <primary-skill-dir>/_archived/<secondary-skill-name>/ — copy the entire secondary skill directory here after the merge is reviewed.

Also produce:
- 2-4 should-trigger prompts
- 1-2 should-not-trigger prompts
Build the merged result using progressive disclosure:
- Target 180–300 lines for the main SKILL.md; if approaching 350, split before finalizing; never finalize above 500.
- Move variant-specific guidance, long example galleries, and package-specific material into references/.
- Reference every supporting file from SKILL.md with a note on when to read it.

- a short explanation of why the merged structure is better
```

## Step 5: Review and improve the merged draft

Review the merged draft with fresh eyes.

The merged result should:

- have a description that says what it does and when to use it
- keep one coherent primary job
- keep the main file focused instead of bloated
- reference supporting files clearly when they are needed
- preserve only the scripts and references that still pull their weight
- sound intentional, not stitched together

Specific review questions:

- Is the merged skill still one skill, or did it accidentally become two workflows glued together?
- Did the description become too broad?
- Did any strong trigger wording from the secondary skill get lost?
- Are there any duplicated instructions left?
- Are there dead file references?
- Could any long section move to `references/` without hurting usability?
- Is the primary skill still the obvious destination?

## Step 6: Apply changes

1. Update the primary skill in place.
2. Once the merged result looks coherent, copy the entire secondary skill directory into `_archived/<secondary-skill-name>/` inside the primary skill directory. Preserve all files.
3. Ask the user:
   > "The secondary skill has been archived to `<primary-skill-dir>/_archived/<secondary-skill-name>/`. Would you like to keep it for reference, or remove it completely?"
4. Act on the user's answer.

## Step 7: Validate the result

Before finishing, validate all of the following:

1. The merged skill still has valid frontmatter and a clear description.
2. The merged `SKILL.md` is focused and not just an appended combination of both source files.
3. Any referenced supporting files still exist at the paths used.
4. Any moved or merged scripts are actually the ones referenced by the merged skill.
5. The merged skill keeps one primary user intent.
6. The primary skill identity is preserved unless there was a deliberate, well-justified rename.
7. The secondary skill's unique value is either preserved in the merged result or explicitly called out as intentionally dropped.
8. The final merged skill follows good skill structure: concise main file, clear triggering, clear workflow, and clean supporting-file references.
9. Count lines in the merged `SKILL.md`. If over 350, do another split pass before finalizing. If over 500, do not finalize.
10. Confirm every supporting file is explicitly referenced from `SKILL.md` with a note about when to read it.
11. If any reference file exceeds 300 lines, add a table of contents.
12. Confirm example-heavy material is not bloating the main file.
13. Confirm variant-specific sections are not still inlined when they could be routed through a reference file.
14. Produce a before/after size summary: line count of the merged `SKILL.md` versus the combined line count of both source files.

## Final response

Always end with:

- the path of the merged skill
- the most important material kept from the secondary skill
- any content intentionally dropped
- confirmation of the archive path (`<primary-skill-dir>/_archived/<secondary-skill-name>/`)
- the question to the user: keep the archive for reference, or remove it completely?
- 2 to 4 should-trigger prompts for the merged skill
- 1 to 2 should-not-trigger prompts for the merged skill
- If the user wants regression tests, offer `skill-test-authoring` / promptfoo — do not write `evals/evals.json` (CI rejects committed eval artifacts).

## Example invocations

```text
/combine-two-skills .claude/skills/frontend-design .claude/skills/ui-polish
```

```text
/combine-two-skills plugins/my-plugin/skills/primary-skill plugins/my-plugin/skills/secondary-skill
```
