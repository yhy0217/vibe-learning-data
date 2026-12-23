# Normalize Imported Artifacts

Read this file **before Step 3** of `spec-import`.

## Goal

Copy supported imported artifacts into `SPEC_DIR` in the correct filenames and
collect per-artifact import results.

Output shape:

```text
IMPORTED_ARTIFACTS
SKIPPED_ARTIFACTS
```

## 1. Supported artifact types

V1 supports only:

- `prd` → `prd.md`
- `frd` → `frd.md`

Reject any other artifact type with a clear message.

## 2. Supported formats

### `sdd-native`

This is the only supported format in V1.

Behavior:

- read the source markdown
- write it into `SPEC_DIR/{artifact}.md`
- preserve the source content as-is
- leave structural cleanup to the validation step

### `watson-blueprint-v1`

This format may point one target artifact at several source files (for example
overview, entities, and flows documents). When Watson support is added, the
normalizer should read all listed files together before attempting to synthesize
an SDD artifact such as `frd.md`.

V1 behavior:

Fail with:

```text
Watson blueprint normalization is not yet supported. Use sdd-native format or wait for a future version.
```

### Unknown formats

Fail with:

```text
Unsupported artifact format: `{format}`. Supported formats: `sdd-native`.
```

## 3. Convention-scan imports

If Step 1 came from loose-file discovery rather than a manifest:

- treat discovered `prd.md` / `frd.md` as `sdd-native`
- import them using the same rules as above

## 4. File conflict handling

If `SPEC_DIR/{artifact}.md` already exists, ask the user before overwriting.

Allowed choices:

- overwrite
- skip this file
- cancel the entire import

If the user skips, add the artifact to `SKIPPED_ARTIFACTS` and continue.

## 5. What this step must NOT do

- do not create an `edd.md`
- do not synthesize a missing FRD from a PRD-only import (FRD creation
  happens in Step 5 via `spec-draft`, not during normalization)
- do not perform structural fixes here

PRD-only imports get their FRD in Step 5 (Ensure FRD Exists).

## 6. Success criteria for this step

This step is complete only when:

- every supported source artifact was either written, skipped intentionally, or
  failed with a clear reason
- written files now live in `SPEC_DIR`
- the next step knows which files to validate
