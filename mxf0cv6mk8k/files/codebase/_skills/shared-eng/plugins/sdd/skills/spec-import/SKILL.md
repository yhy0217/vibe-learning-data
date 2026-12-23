---
name: spec-import
description: >
  Import external artifacts into the SDD pipeline from a .spec-export.json
  manifest. Reads source files referenced in the manifest, generates
  SDD-compliant PRD and FRD, validates them, and fast-forwards the pipeline
  to the next step. Use when upstream tools (PM AI Toolkit, Watson/Loop) have
  produced artifacts outside SDD, or when the user says "import spec",
  "import artifacts", "bring in my PRD", "spec-import", or has a
  .spec-export.json file.
allowed-tools:
  - Read
  - Write
  - Edit
  - Grep
  - Glob
  - Bash(python3 *)
  - AskUserQuestion
  - Skill
metadata:
  product_area: AI_PLATFORM
  id: 6419fb27-0027-46fa-8c9d-a6982260d8af
  version: 1
---

# Spec Import

Import external PRD/FRD artifacts into the SDD pipeline.

This skill now follows the same architecture as `../spec-draft/SKILL.md`:

- `SKILL.md` is the orchestration layer
- detailed procedures live in `references/`
- scripts and schema stay bundled with the skill

When editing or reviewing this skill, read
[`references/reviewer-notes.md`](references/reviewer-notes.md) first.

## Usage

Invoked by `/spec-import`.

```bash
/spec-import
/spec-import --from path/to/.spec-export.json
/spec-import --from path/to/directory/
/spec-import --from path/to/.spec-export.json --spec 20260402-my-feature
/spec-import --from path/to/.spec-export.json --no-continue
```

### Supported flags

- `--from <path>` — `.spec-export.json` file or directory to import from
- `--spec <id>` — reuse an existing spec directory instead of creating one
- `--no-continue` — skip suggesting further pipeline steps (EDD, tasks)
  after import. Does NOT skip FRD creation — FRD is always required.

## Reference Index

Read each reference only when you reach that step.

| When you are about to...                                          | Read                                                                               |
| ----------------------------------------------------------------- | ---------------------------------------------------------------------------------- |
| resolve `--from`, auto-detect manifests, or convention-scan files | [`references/inspect-and-discovery.md`](references/inspect-and-discovery.md)       |
| create or reuse a spec directory                                  | [`references/ensure-spec.md`](references/ensure-spec.md)                           |
| copy imported artifacts into the spec directory                   | [`references/normalize-artifacts.md`](references/normalize-artifacts.md)           |
| run structural checks and auto-fix imported files                 | [`references/validate-import.md`](references/validate-import.md)                   |
| ensure FRD exists (draft it if PRD-only import)                   | Step 5 below (inline — no separate reference)                                      |
| write `import_metadata` and build the final recap                 | [`references/fast-forward-and-summary.md`](references/fast-forward-and-summary.md) |
| push imported artifacts to `Faire/project-docs`                   | [`references/project-docs-pr.md`](references/project-docs-pr.md)                   |
| edit/review the skill architecture or verify acceptance criteria  | [`references/reviewer-notes.md`](references/reviewer-notes.md)                     |

## Import Rules

These rules always apply:

1. **Manifest first.** `.spec-export.json` is the primary contract. Loose
   `prd.md` / `frd.md` discovery is fallback only.
2. **V1 imports `sdd-native` only.** `watson-blueprint-v1` and unknown formats
   must return clear "not yet supported" / unsupported errors.
3. **New spec by default.** Only reuse an existing spec when `--spec` was
   passed or a high-confidence overlap justifies reuse.
4. **Never create EDD here.** This skill imports PM-side artifacts only.
5. **Auto-fix fixable issues.** Missing frontmatter and missing/renamable
   sections should be patched automatically, then reported.
6. **Auto-push is best-effort.** A project-docs PR failure must never undo a
   successful import.
7. **FRD is mandatory.** Every successful import must end with both `prd.md`
   and `frd.md` in the spec directory. If the manifest only provides a PRD,
   auto-invoke `spec-draft frd` to create the FRD before completing.

## Flow At a Glance

```text
1. Inspect source
2. Ensure spec directory
3. Normalize imported artifacts
4. Validate and auto-fix
5. Ensure FRD exists
6. Fast-forward pipeline state
7. Offer project-docs PR
8. Show final summary
```

## Step 1 — Inspect Source

Before doing anything in this step, read
[`references/inspect-and-discovery.md`](references/inspect-and-discovery.md).

Goal:

- resolve `--from`, or auto-detect a manifest / loose artifacts
- validate the manifest structure and file references
- produce a normalized list of import candidates

Required output from this step:

- `IMPORT_SOURCE` — manifest path or scanned directory context
- `MANIFEST_SOURCE` — manifest `source`, or `convention-scan`
- `MANIFEST_VERSION` — manifest version, or `null` for convention scan
- `ARTIFACTS` — list of `(artifact_type, source_path, format)` entries

If this reference says the import cannot proceed, stop and surface the error.

## Step 2 — Ensure Spec Directory

Before creating or reusing a spec, read
[`references/ensure-spec.md`](references/ensure-spec.md).

Goal:

- honor `--spec` when provided
- otherwise create a new spec with `spec-init`
- reuse an existing spec only on a high-confidence overlap

Required output from this step:

- `SPEC_ID`
- `SPEC_DIR`
- `SPEC_NAME`
- `SPEC_DESCRIPTION`

## Step 3 — Normalize Imported Artifacts

Before writing any imported file, read
[`references/normalize-artifacts.md`](references/normalize-artifacts.md).

Goal:

- map supported artifact types into the spec directory
- prompt before overwriting existing files
- reject unsupported formats or unsupported artifact types cleanly

Required output from this step:

- imported files written to `SPEC_DIR`
- `IMPORTED_ARTIFACTS` — list of successfully written files
- `SKIPPED_ARTIFACTS` — list of skipped or rejected files with reasons

## Step 4 — Validate and Auto-Fix

Before validating imported files, read
[`references/validate-import.md`](references/validate-import.md).

Goal:

- fail empty / unreadable files
- auto-fix missing frontmatter and required headings when possible
- re-run the structural checks after patching
- optionally run `spec-validate --quick` as informational follow-up

Rules:

- treat validation per artifact, not all-or-nothing
- failed artifacts are excluded from the imported set
- auto-fixes should happen silently, then be summarized clearly

Required output from this step:

- `VALID_ARTIFACTS`
- `FAILED_ARTIFACTS`
- `AUTO_FIX_SUMMARY`

## Step 5 — Ensure FRD Exists

The FRD drafted here (when the manifest is PRD-only) captures **business and
functional requirements from the PRD**. It is PM-owned and intentionally not
code-grounded — `/spec-explore` has not run yet. The project-docs PR is reviewed
and merged by an engineer, who later refines the FRD via `/spec-explore` and
`/spec-draft frd` before the EDD. **If you are the PM running this import, your
part ends when you hand the project-docs PR off to engineering for review.**

**CRITICAL: Do not skip this step. Do not proceed to fast-forward or the
project-docs PR until it completes.**

Check whether `SPEC_DIR/frd.md` exists:

- **FRD already exists** (imported in Step 3) — no action needed. Record
  `FRD_OUTCOME = imported`.
- **FRD does not exist** (PRD-only import) — invoke:

  ```text
  Skill(skill="spec-draft", args="frd")
  ```

  After `spec-draft frd` returns, verify `SPEC_DIR/frd.md` exists:
  - exists and non-empty → record `FRD_OUTCOME = drafted`
  - missing or empty → record `FRD_OUTCOME = failed` and surface the error

This step runs regardless of `--no-continue`. FRD is a mandatory output.
The FRD must exist before the project-docs PR (Step 7) so the PR includes it.

## Step 6 — Fast-Forward Pipeline State

Before updating `spec.json`, read
[`references/fast-forward-and-summary.md`](references/fast-forward-and-summary.md).

Goal:

- write `import_metadata` into `spec.json`
- prepare the final structured recap

Continuation policy:

- FRD creation is already handled in Step 5
- `--no-continue` controls only whether to suggest next pipeline steps (validate, explore, EDD) in the summary
- nothing imported successfully → surface failure and stop

## Step 7 — Offer a project-docs PR

Only if at least one artifact imported successfully, and only if the user wants
to push, read [`references/project-docs-pr.md`](references/project-docs-pr.md).

Goal:

- resolve the target project folder in `Faire/project-docs`
- call the bundled PR creation script (`create_spec_pr.py`)
- surface the created or existing PR URL

Important:

- this is always best-effort
- failure here does not roll back the import
- you **must** run `create_spec_pr.py` — do not skip it because an unrelated PR
  exists in the session or on the same repo. Only `create_spec_pr.py` creates
  PRs on the correct `spec/<spec-id>` branch.

## Step 8 — Final Summary

After Steps 1-7 complete, always show a concise recap.

The summary must include:

- spec directory
- imported artifacts
- FRD outcome (`FRD_OUTCOME`: imported, drafted, or failed)
- validation / auto-fix delta
- project-docs PR URL or "skipped"/failure status
- context-dependent next steps (unless `--no-continue`): split by audience — **For you (PM — your part):** review imported artifacts; hand the project-docs PR to engineering for review — you're done. **For the reviewing engineer (after merging):** `/spec-validate --deep`, then `/spec-explore`, then `/spec-draft frd` to refine with code-grounded requirements, then `/spec-continue` to create the EDD

Use the exact summary guidance in
[`references/fast-forward-and-summary.md`](references/fast-forward-and-summary.md).

## Error Handling

Use the step references for detailed error text. At the top level, follow these
rules:

- **Step 1 / Step 2 errors are blocking.** Stop immediately.
- **Step 3 / Step 4 errors are per artifact.** Continue importing other valid
  artifacts when possible.
- **Step 5 errors (FRD creation failed) are blocking.** Surface the failure.
  The import cannot succeed without an FRD.
- **Step 7 errors are non-blocking.** Report the issue and continue.
- **Never claim success when nothing imported.** Surface the failure plainly.

## Success State

This skill succeeds only when all of the following are true:

- the source was resolved from a manifest or recognized fallback files
- a spec directory was created or reused correctly
- supported artifacts were imported into the spec directory
- imported files were validated and auto-fixed where possible
- `frd.md` exists in the spec directory (imported or drafted via `spec-draft frd`)
- `spec.json` was updated with `import_metadata`
- the user sees the right next step, plus any project-docs PR result

Keep this file focused on orchestration. If more detail is needed, add it under
`references/` instead of growing `SKILL.md`.
