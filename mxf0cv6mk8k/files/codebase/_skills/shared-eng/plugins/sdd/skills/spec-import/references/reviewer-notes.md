# Reviewer Notes

Read this file **when editing or reviewing** `spec-import`.

Normal `/spec-import` execution does **not** need this file.

## Architecture target

This skill should follow the same pattern as `../spec-draft/SKILL.md`:

- `SKILL.md` stays as the controller/orchestrator
- step details live under `references/`
- scripts remain in `scripts/`
- schemas remain in `schema/`

## Guardrail

Keep `SKILL.md` under 500 lines.

If a new behavior needs substantial explanation:

1. add or update a `references/*.md` file
2. add one clear instruction in `SKILL.md` telling the reader when to open it
3. avoid moving step-by-step detail back into `SKILL.md`

## Reference map

- `inspect-and-discovery.md` — source resolution and manifest parsing
- `ensure-spec.md` — spec creation/reuse logic
- `normalize-artifacts.md` — supported artifact types and file-write rules
- `validate-import.md` — structural checks and auto-fix logic
- Step 5 (Ensure FRD Exists) — inline in `SKILL.md`, no separate reference
- `fast-forward-and-summary.md` — `import_metadata` and summary template
- `project-docs-pr.md` — fuzzy matching and PR creation flow

## Key product decisions to preserve

- `.spec-export.json` is the primary import contract
- loose `prd.md` / `frd.md` scan is fallback only
- new spec is the default path
- `spec-init` should not be forced with `--ff --yes`
- V1 supports `sdd-native` only
- auto-fix is part of import, not a separate follow-up step
- FRD is a mandatory output — PRD-only imports MUST invoke `spec-draft frd`
  before completing
- `--no-continue` does not skip FRD creation, only further pipeline
  suggestions (EDD, tasks)
- FRD is created before the project-docs PR so the PR always includes it
- The FRD produced at import time is a **PM-drafted business-requirements
  artifact**. The project-docs PR is reviewed and merged by an engineer, who
  then refines the FRD via `/spec-explore` + `/spec-draft frd` before creating
  the EDD. Future changes to `spec-import` must preserve this **PM →
  eng-review+merge → eng-refine → EDD** lifecycle — in particular, PM-facing
  summaries end at the handoff to engineering, and eng-side commands must not
  be presented to the PM as their action items.
- PRD+FRD imports suggest EDD but do not auto-start it
- project-docs push is best-effort

## Acceptance checklist

- `SKILL.md` is under 500 lines
- each step tells the reader exactly which reference to open
- runtime behavior matches the 8-step flow
- no detailed step logic is stranded only in review comments or PR text
- FRD exists in spec directory at completion (imported or drafted)
