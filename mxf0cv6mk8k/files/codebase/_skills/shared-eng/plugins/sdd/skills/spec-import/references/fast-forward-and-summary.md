# Fast-Forward and Summary

Read this file **before Step 6** of `spec-import`.

## Goal

Persist import metadata and show the final structured recap.

## 1. Update `spec.json`

Read the existing `spec.json` and merge in:

```json
{
  "import_metadata": {
    "source": "{manifest.source or convention-scan}",
    "format": "{resolved format}",
    "imported_at": "{ISO 8601 timestamp}",
    "manifest_path": "{absolute manifest path or null}",
    "artifacts": ["prd.md", "frd.md"]
  }
}
```

Rules:

- merge into the existing object
- do not remove existing fields
- only include successfully imported artifacts

## 2. Final summary template

Always end with a structured recap.

```text
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
Spec Import Complete: {spec-name}
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

Spec directory: {SPEC_DIR}

Imported artifacts:
  - prd.md
  - frd.md

FRD:
  - {Imported from manifest | Drafted via /spec-draft frd | FAILED: reason}

Validation:
  - {N} warnings auto-fixed
  - {M} warnings remaining / All clear

Project-docs PR:
  - {PR URL | Skipped | Failed with reason}

Next steps (unless {--no-continue} — omit engineering block when skipped):

  For you (PM — your part):
  1. {Review imported artifacts}
  2. {Hand the project-docs PR to engineering for review — you're done}

  For the reviewing engineer (after merging):
  3. {/spec-validate --deep — full quality check}
  4. {/spec-explore — ground the FRD in actual code}
  5. {/spec-draft frd — refine with code-grounded requirements}
  6. {/spec-continue — create the EDD}
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
```

## 3. Summary rules

- always show validation results
- always show the FRD outcome (imported, drafted, or failed)
- only show a PR URL when one exists
- if auto-push was skipped or failed, say so directly
- `--no-continue` suppresses further pipeline suggestions but does not affect FRD
- tailor the "Next steps" section: unless `--no-continue`, show the PM handoff
  first, then the engineering sequence: `/spec-validate --deep`, then
  `/spec-explore`, then `/spec-draft frd`, then `/spec-continue`

## 4. Success criteria for this step

This step is complete only when:

- `spec.json` contains `import_metadata`
- the user sees the correct next step
- the final summary matches what actually happened
