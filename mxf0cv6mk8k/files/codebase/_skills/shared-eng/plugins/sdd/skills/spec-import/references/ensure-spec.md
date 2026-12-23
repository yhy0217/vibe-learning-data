# Ensure Spec Directory

Read this file **before Step 2** of `spec-import`.

## Goal

Resolve the target spec directory for the import.

Output shape:

```text
SPEC_ID
SPEC_DIR
SPEC_NAME
SPEC_DESCRIPTION
```

## 1. If `--spec <id>` was passed

1. Verify `.specs/{id}/spec.json` exists.
2. If it does not exist, fail with:

```text
Spec directory `.specs/{id}/` not found. Remove `--spec` to create a new one.
```

3. Reuse that spec without further matching.

## 2. Default behavior: create a new spec

If `--spec` was not passed, default to creating a new spec.

Derive:

- `SPEC_NAME` from the imported PRD title when possible
- `SPEC_DESCRIPTION` from the PRD summary / opening paragraph / Opportunity

Then run:

```bash
spec-init --name "{kebab-name-from-prd-title}" --description "{description-from-prd}"
```

Important:

- **do not** pass `--ff`
- **do not** pass `--yes`
- let `spec-init` classify the spec type and show its confirmation UI

## 3. High-confidence overlap exception

Before creating a new spec, compare the imported feature name against existing
`.specs/*/` directory names.

### If there is a high-confidence overlap

#### Case A — prior import exists

If the matching spec's `spec.json` already contains `import_metadata`, silently
reuse that spec. This is a re-import path, not a new-spec path.

#### Case B — manual or non-import spec exists

If the matching spec has no `import_metadata`, ask the user whether to reuse it.

- yes → reuse it
- no → create a new spec

### If there is no overlap

Create a new spec.

## 4. Capturing outputs

After `spec-init` succeeds or reuse is chosen:

- store the resolved spec ID as `SPEC_ID`
- store the directory as `SPEC_DIR`
- keep the human-readable values for the final summary

## 5. Errors to surface

| Condition             | Message                                                                     |
| --------------------- | --------------------------------------------------------------------------- |
| explicit spec missing | `Spec directory .specs/{id}/ not found. Remove --spec to create a new one.` |
| spec-init fails       | `Failed to initialize spec directory: {error}`                              |

## 6. Success criteria for this step

This step is complete only when:

- a single spec directory is resolved
- the reuse/new-spec choice is unambiguous
- the next step has `SPEC_DIR` available for file writes
